package dev.bluelgin.slashbladeef.client;

import com.google.gson.JsonParser;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

/** Open material namespace: assets/<namespace>/es_wave_materials/<path>.json. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.MOD)
public final class ESWaveMaterials {
    public record Material(double flow,double trail,double brightness,double sharpness,double density,double body,double fragments,double impact,double erosion) {
        public Material(double flow,double trail,double brightness){this(flow,trail,brightness,1,1,1,.4,1,1);}
    }
    private static final Material DEFAULT=new Material(1,1,1,1,1,1,.4,1,1);
    private static final Map<String,Material> CACHE=new HashMap<>();
    private ESWaveMaterials(){}
    @SubscribeEvent public static void register(RegisterClientReloadListenersEvent e){
        e.registerReloadListener((ResourceManagerReloadListener)manager->CACHE.clear());
    }
    public static Material get(String id){
        var found=CACHE.get(id);if(found!=null)return found;
        if(CACHE.size()>=256)return DEFAULT;
        Material result=DEFAULT;
        try {
            ResourceLocation key=new ResourceLocation(id);
            var resource=Minecraft.getInstance().getResourceManager().getResource(new ResourceLocation(key.getNamespace(),"es_wave_materials/"+key.getPath()+".json"));
            if(resource.isPresent())try(var reader=resource.get().openAsReader()){
                var json=JsonParser.parseReader(reader).getAsJsonObject();
                result=new Material(value(json,"flow",1,.1,4),value(json,"trail",1,0,2),value(json,"brightness",1,.25,1.5),value(json,"edge_sharpness",1,.3,2),value(json,"energy_density",1,.25,2),value(json,"body_thickness",1,.25,2),value(json,"fragmentation",.4,0,1),value(json,"impact_intensity",1,.25,2),value(json,"erosion",1,.25,2));
            }
        }catch(Exception ignored){ /* Invalid resource retains visible fallback. */ }
        if(CACHE.size()<256)CACHE.put(id,result);
        return result;
    }
    private static double value(com.google.gson.JsonObject j,String key,double fallback,double low,double high){
        double v=j.has(key)?j.get(key).getAsDouble():fallback;
        return Double.isFinite(v)?Math.max(low,Math.min(high,v)):fallback;
    }
}
