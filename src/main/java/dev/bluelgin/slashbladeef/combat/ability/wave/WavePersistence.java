package dev.bluelgin.slashbladeef.combat.ability.wave;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import java.util.LinkedHashSet;
import java.util.UUID;

/** Versioned data on the transient native entity only, not on sword items. */
public final class WavePersistence {
    private static final String KEY="ESBWave";
    private WavePersistence(){}
    public record Saved(WaveState state,int age){}
    public static void save(CompoundTag parent,WaveState state,int age){
        if(state==null||state.pressure()<=0)return;
        CompoundTag tag=new CompoundTag();
        tag.putInt("Version",5);writeDefinition(tag,state.definition());tag.putLong("ChargeSession",state.chargeSession());tag.putInt("Age",Math.max(0,Math.min(200,age)));tag.putUUID("Cast",state.cast());tag.putUUID("Action",state.action());
        tag.putUUID("OriginalOwner",state.originalOwner());tag.putUUID("Owner",state.owner());
        tag.putInt("Stage",state.stage());tag.putInt("Phase",state.phase());tag.putDouble("Pressure",state.pressure());
        ListTag hits=new ListTag();
        for(UUID hit:state.hits())hits.add(StringTag.valueOf(hit.toString()));
        tag.put("Hits",hits);parent.put(KEY,tag);
    }
    private static void writeDefinition(CompoundTag parent,WaveDefinition d){
        CompoundTag t=new CompoundTag();t.putString("Material",d.material());t.putDouble("Curvature",d.curvature());
        t.putDouble("Thickness",d.thickness());t.putDouble("WidthScale",d.widthScale());t.putDouble("SpeedScale",d.speedScale());
        t.putDouble("LifetimeScale",d.lifetimeScale());t.putInt("MinimumPierce",d.minimumPierce());t.putDouble("PressureScale",d.pressureScale());
        t.putDouble("GrowthPerTick",d.growthPerTick());t.putDouble("SpeedPerTick",d.speedPerTick());t.putDouble("TurnPerTick",d.turnPerTick());
        t.putBoolean("EnhancedGuard",d.enhancedGuard());t.putBoolean("Reflect",d.reflect());t.putBoolean("Clash",d.clash());
        parent.put("Definition",t);
    }
    private static WaveDefinition readDefinition(CompoundTag parent){
        CompoundTag t=parent.getCompound("Definition");
        return new WaveDefinition(t.getString("Material"),t.getDouble("Curvature"),t.getDouble("Thickness"),
                t.getDouble("WidthScale"),t.getDouble("SpeedScale"),t.getDouble("LifetimeScale"),t.getInt("MinimumPierce"),
                t.getDouble("PressureScale"),t.getBoolean("EnhancedGuard"),t.getBoolean("Reflect"),t.getBoolean("Clash"),
                t.getDouble("GrowthPerTick"),t.contains("SpeedPerTick",Tag.TAG_DOUBLE)?t.getDouble("SpeedPerTick"):1,t.getDouble("TurnPerTick"));
    }
    public static Saved read(CompoundTag parent){
        if(!parent.contains(KEY,Tag.TAG_COMPOUND))return null;
        CompoundTag tag=parent.getCompound(KEY);
        int version=tag.getInt("Version");
        if((version!=1&&version!=2&&version!=3&&version!=4&&version!=5)||!tag.hasUUID("Cast")||!tag.hasUUID("Action")
                ||!tag.hasUUID("OriginalOwner")||!tag.hasUUID("Owner"))return null;
        ListTag hits=tag.getList("Hits",Tag.TAG_STRING);
        if(hits.size()>WaveState.MAX_HITS)return null;
        try{
            var uuids=new LinkedHashSet<UUID>();
            for(int i=0;i<hits.size();i++)uuids.add(UUID.fromString(hits.getString(i)));
            int age=version==1?0:tag.getInt("Age");
            if(age<0||age>200)return null;
            return new Saved(new WaveState(tag.getUUID("Cast"),tag.getUUID("Action"),tag.getUUID("OriginalOwner"),
                    tag.getUUID("Owner"),tag.getInt("Stage"),tag.getInt("Phase"),tag.getDouble("Pressure"),uuids,version>=3?tag.getLong("ChargeSession"):0,version>=4?readDefinition(tag):WaveDefinition.DEFAULT),age);
        }catch(IllegalArgumentException ex){return null;}
    }
}
