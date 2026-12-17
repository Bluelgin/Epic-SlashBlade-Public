package dev.bluelgin.slashbladeef.combat.ability.sword;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/** Explicit server-owned composition parameters, not a replacement for
 * native input routines. Keep native array motion and actual mount semantics. */
public record SwordSpec(SwordKind kind,int count,UUID target,Vec3 offset,Vec3 direction,
                        float speed,int standbyTicks,double damage,int pierce,Integer color,
                        float roll,boolean critical,boolean noClip){
    public SwordSpec {
        Objects.requireNonNull(kind);Objects.requireNonNull(offset);Objects.requireNonNull(direction);
        if(count<1||count>16||!Double.isFinite(offset.lengthSqr())||offset.lengthSqr()>16
                ||!Double.isFinite(direction.lengthSqr())||direction.lengthSqr()<1e-10
                ||!Float.isFinite(speed)||speed<.05f||speed>8||!Double.isFinite(damage)||damage<0||damage>32
                ||pierce<0||pierce>8||!Float.isFinite(roll)||standbyTicks<0||standbyTicks>40)
            throw new IllegalArgumentException("sword specification bounds");
        if(kind==SwordKind.BASIC&&(count!=1||target!=null||standbyTicks!=0))
            throw new IllegalArgumentException("basic uses one explicit direction");
        if(kind!=SwordKind.BASIC&&(speed!=3f||!offset.equals(Vec3.ZERO)||!direction.equals(new Vec3(0,0,1))))
            throw new IllegalArgumentException("arrays use native trajectory");
        if(kind==SwordKind.STORM&&target==null||kind!=SwordKind.STORM&&kind!=SwordKind.HEAVY_RAIN&&target!=null)
            throw new IllegalArgumentException("array carrier");
        if(kind!=SwordKind.SPIRAL&&kind!=SwordKind.BLISTERING&&standbyTicks!=0)
            throw new IllegalArgumentException("only owner standby has explicit duration");
    }
    public static SwordSpec basic(Vec3 offset,Vec3 direction,float speed,double damage,Integer color){
        return new SwordSpec(SwordKind.BASIC,1,null,offset,direction,speed,0,damage,0,color,0,false,false);
    }
    public static SwordSpec array(SwordKind kind,int count,UUID target,int standbyTicks,double damage,Integer color){
        if(kind==SwordKind.BASIC)throw new IllegalArgumentException("array kind");
        return new SwordSpec(kind,count,target,Vec3.ZERO,new Vec3(0,0,1),3f,standbyTicks,damage,0,color,0,false,false);
    }
    /** Spiral and Storm overload native Delay as angular slot, not ticks. */
    public int nativeDelay(int index){
        if(index<0||index>=count)throw new IllegalArgumentException("slot");
        return kind==SwordKind.SPIRAL||kind==SwordKind.STORM?360/count*index:index;
    }
}
