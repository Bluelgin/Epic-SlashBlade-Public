package dev.bluelgin.slashbladeef.combat.ability.sword;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Detached provenance; never reissues a paid native cast on load. */
public record SwordState(SwordKind kind,UUID owner,UUID originalOwner,UUID cast,UUID action,boolean paid,int index,int reflections){
    public static final String KEY="ESBSummonedSword";
    public SwordState {
        Objects.requireNonNull(kind);Objects.requireNonNull(owner);Objects.requireNonNull(originalOwner);Objects.requireNonNull(cast);Objects.requireNonNull(action);
        if(index< -1||index>255||reflections<0||reflections>SwordReflection.MAX_REFLECTIONS
                ||reflections>0&&kind!=SwordKind.BASIC||reflections==0&&!owner.equals(originalOwner))
            throw new IllegalArgumentException("sword provenance");
    }
    public SwordState(SwordKind kind,UUID owner,UUID cast,UUID action,boolean paid,int index){
        this(kind,owner,owner,cast,action,paid,index,0);
    }
    public SwordState reflect(UUID defender){
        if(kind!=SwordKind.BASIC||reflections>=SwordReflection.MAX_REFLECTIONS||owner.equals(defender))
            throw new IllegalStateException("sword reflection limit");
        return new SwordState(kind,defender,originalOwner,cast,action,paid,index,reflections+1);
    }
    public void save(CompoundTag persistent){
        CompoundTag tag=new CompoundTag();tag.putInt("Version",2);tag.putUUID("OriginalOwner",originalOwner);tag.putInt("Reflections",reflections);tag.putString("Kind",kind.name());
        tag.putUUID("Owner",owner);tag.putUUID("Cast",cast);tag.putUUID("Action",action);
        tag.putBoolean("Paid",paid);tag.putInt("Index",index);persistent.put(KEY,tag);
    }
    public static SwordState read(CompoundTag persistent){
        if(!persistent.contains(KEY,10))return null;
        var tag=persistent.getCompound(KEY);
        int version=tag.getInt("Version");
        if((version!=1&&version!=2)||version==2&&!tag.hasUUID("OriginalOwner")||!tag.hasUUID("Owner")||!tag.hasUUID("Cast")||!tag.hasUUID("Action"))return null;
        try{return new SwordState(SwordKind.valueOf(tag.getString("Kind")),tag.getUUID("Owner"),
                version==1?tag.getUUID("Owner"):tag.getUUID("OriginalOwner"),tag.getUUID("Cast"),tag.getUUID("Action"),
                tag.getBoolean("Paid"),tag.getInt("Index"),version==1?0:tag.getInt("Reflections"));}
        catch(IllegalArgumentException invalid){return null;}
    }
}
