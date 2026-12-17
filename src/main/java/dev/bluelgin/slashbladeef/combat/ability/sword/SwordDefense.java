package dev.bluelgin.slashbladeef.combat.ability.sword;

import dev.bluelgin.slashbladeef.combat.ability.defense.*;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import java.util.function.BooleanSupplier;

public final class SwordDefense {
    public record Result(boolean hurt,DefenseScope.Outcome outcome){
        public boolean intercepted(){return outcome!=DefenseScope.Outcome.NONE;}
    }
    private SwordDefense(){}
    /** Native special hit routines set a transient knockback factor before
     * invoking base onHitEntity. Capture the exact write, without changing it
     * on unguarded hits. Native StunManager only affects PathfinderMob. */
    public static void beforeKnockback(EntityAbstractSummonedSword sword,LivingEntity target,Runnable callback){
        if(!ESCoreMotionConfig.reconstructSummonedDefense()||!(target instanceof ServerPlayer)
                ||SwordRuntime.ensure(sword)==null){callback.run();return;}
        KnockbackSnapshot snap=KnockbackSnapshot.capture(target,callback);
        ((SwordHitAccess)(Object)sword).esb$prepareKnockback(snap);
    }
    /** The sole native Entity.hurt call. Never issue another hurt or alter
     * native invulnerability except restoring the pre-native value on block. */
    public static Result hurt(EntityAbstractSummonedSword sword,Entity target,DamageSource source,float amount,
                              Integer priorInvulnerability,KnockbackSnapshot snapshot,Vec3 contact,BooleanSupplier original){
        SwordState state=SwordRuntime.ensure(sword);
        if(state==null)
            return new Result(NativeProjectileGuard.hurt(NativeProjectileGuard.Carrier.SUMMONED_SWORD,
                    sword,target,source,amount,sword::getShooter,priorInvulnerability,original),DefenseScope.Outcome.NONE);
        Entity owner=source.getEntity();
        if(!ESCoreMotionConfig.reconstructSummonedDefense()||!(target instanceof ServerPlayer)
                ||source.getDirectEntity()!=sword||!DefenseScope.supports(source)||owner==null
                ||!owner.getUUID().equals(state.owner())||owner==target){
            boolean accepted=original.getAsBoolean();
            if(accepted)SwordRuntime.impact(sword,SwordNetwork.Event.HIT,target,contact);
            return new Result(accepted,DefenseScope.Outcome.NONE);
        }
        Vec3 motion=sword.getDeltaMovement();
        double horizontal=motion.x*motion.x+motion.z*motion.z;
        DefensePolicy policy=new DefensePolicy(true,horizontal>1e-10&&Double.isFinite(horizontal)
                ?DefensePolicy.Direction.TRAVEL:DefensePolicy.Direction.RADIAL,
                DefensePolicy.Reaction.PROJECTILE,sword.getIsCritical()?1.25f:1f);
        try(var scope=DefenseScope.open(sword,target,source,policy,motion,snapshot==null?null:snapshot::detach)){
            boolean accepted;
            try{
                accepted=original.getAsBoolean();
                DefenseScope.hurtResult(source,target,accepted);
            }finally{
                if(snapshot!=null)snapshot.finish(scope.canceledHit());
            }
            DefenseDiagnostics.record(source,target,scope);
            if(accepted){SwordRuntime.impact(sword,SwordNetwork.Event.HIT,target,contact);return new Result(true,DefenseScope.Outcome.NONE);}
            if(!scope.canceledHit())return new Result(false,DefenseScope.Outcome.NONE);
            if(priorInvulnerability!=null)target.invulnerableTime=Math.max(priorInvulnerability,target.invulnerableTime);
            SwordNetwork.Event kind=switch(scope.outcome()){
                case GUARD -> SwordNetwork.Event.GUARD;
                case PARRY -> SwordNetwork.Event.PARRY;
                case GUARD_BREAK -> SwordNetwork.Event.GUARD_BREAK;
                default -> throw new IllegalStateException("unconfirmed defense");
            };
            SwordRuntime.impact(sword,kind,target,contact);
            return new Result(false,scope.outcome());
        }
    }
}
