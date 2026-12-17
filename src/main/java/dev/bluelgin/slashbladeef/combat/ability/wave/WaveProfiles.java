package dev.bluelgin.slashbladeef.combat.ability.wave;

import com.google.gson.*;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;
import java.util.function.Supplier;

/** Experimental server-side capability selection. Call around a synchronous
 * native factory or explicitly on its returned native Drive before first tick.
 * No new projectile, new resource debit, or weapon-name routing. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class WaveProfiles {
    private static final ResourceLocation DEFAULT_ID=new ResourceLocation("sb_ef_bridge","default");
    private static volatile Map<ResourceLocation,WaveDefinition> profiles=Map.of();
    private record Scoped(WaveDefinition definition,boolean activeCharge){}
    private static final ThreadLocal<Scoped> SCOPE=new ThreadLocal<>();
    private static final org.slf4j.Logger LOG=com.mojang.logging.LogUtils.getLogger();
    private WaveProfiles(){}
    public static WaveDefinition find(ResourceLocation id){
        return DEFAULT_ID.equals(id)?profiles.getOrDefault(id,WaveDefinition.DEFAULT):profiles.get(id);
    }
    public static WaveDefinition current(){
        Scoped chosen=SCOPE.get();return chosen==null?find(DEFAULT_ID):chosen.definition();
    }
    public static boolean activeChargeAllowed(){Scoped s=SCOPE.get();return s==null||s.activeCharge();}
    public static String status(){return "wave_profiles="+profiles.size()+" "+profiles.keySet().stream().sorted().toList();}
    public static <T> T withProfile(ResourceLocation id,Supplier<T> factory){
        Objects.requireNonNull(factory);
        WaveDefinition chosen=find(id);
        if(chosen==null)throw new IllegalArgumentException("unknown wave profile "+id);
        return withDefinition(chosen,true,factory);
    }
    static <T> T withDefinition(WaveDefinition definition,boolean activeCharge,Supplier<T> factory){
        Scoped previous=SCOPE.get();SCOPE.set(new Scoped(Objects.requireNonNull(definition),activeCharge));
        try{return factory.get();}finally{if(previous==null)SCOPE.remove();else SCOPE.set(previous);}
    }
    public static void withProfile(ResourceLocation id,Runnable factory){withProfile(id,()->{factory.run();return null;});}
    public static boolean select(EntityDrive drive,ResourceLocation id){
        WaveDefinition chosen=find(id);
        return chosen!=null&&dev.bluelgin.slashbladeef.combat.ability.AbilityRuntime.selectWave(drive,chosen);
    }
    @SubscribeEvent public static void reload(AddReloadListenerEvent event){
        event.addListener(new SimpleJsonResourceReloadListener(new Gson(),"es_wave_profiles"){
            @Override protected void apply(Map<ResourceLocation,JsonElement> data,ResourceManager resources,ProfilerFiller profiler){
                install(data);
            }
        });
    }
    private static void install(Map<ResourceLocation,JsonElement> data){
        var accepted=new LinkedHashMap<ResourceLocation,WaveDefinition>();
        for(var entry:data.entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()){
            if(accepted.size()>=256)break;
            try{
                if(entry.getValue().toString().length()>4096)throw new IllegalArgumentException("oversized");
                JsonObject j=entry.getValue().getAsJsonObject();
                Set<String> keys=Set.of("material","curvature","thickness","width_scale","speed_scale","lifetime_scale",
                        "minimum_pierce","pressure_scale","enhanced_guard","reflect","clash",
                        "growth_per_tick","speed_per_tick","turn_per_tick");
                if(!keys.containsAll(j.keySet()))throw new IllegalArgumentException("unknown fields");
                accepted.put(entry.getKey(),new WaveDefinition(str(j,"material","sb_ef_bridge:default"),
                        num(j,"curvature",.35),num(j,"thickness",.10),num(j,"width_scale",1),
                        num(j,"speed_scale",1),num(j,"lifetime_scale",1),integer(j,"minimum_pierce",0),
                        num(j,"pressure_scale",1),bool(j,"enhanced_guard",true),bool(j,"reflect",true),bool(j,"clash",true),
                        num(j,"growth_per_tick",0),num(j,"speed_per_tick",1),num(j,"turn_per_tick",0)));
            }catch(RuntimeException ex){LOG.warn("Ignoring invalid ESB wave profile {}: {}",entry.getKey(),ex.getMessage());}
        }
        profiles=Map.copyOf(accepted);
    }
    private static double num(JsonObject j,String k,double d){
        if(!j.has(k))return d;
        if(!j.get(k).isJsonPrimitive()||!j.getAsJsonPrimitive(k).isNumber())throw new IllegalArgumentException(k);
        return j.get(k).getAsDouble();
    }
    private static int integer(JsonObject j,String k,int d){
        double n=num(j,k,d);if(n!=Math.rint(n)||n<0||n>8)throw new IllegalArgumentException(k);return (int)n;
    }
    private static boolean bool(JsonObject j,String k,boolean d){
        if(!j.has(k))return d;
        if(!j.get(k).isJsonPrimitive()||!j.getAsJsonPrimitive(k).isBoolean())throw new IllegalArgumentException(k);
        return j.get(k).getAsBoolean();
    }
    private static String str(JsonObject j,String k,String d){
        if(!j.has(k))return d;
        if(!j.get(k).isJsonPrimitive()||!j.getAsJsonPrimitive(k).isString())throw new IllegalArgumentException(k);
        return j.get(k).getAsString();
    }
}
