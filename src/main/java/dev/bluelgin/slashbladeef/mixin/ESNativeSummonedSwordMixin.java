package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.defense.KnockbackSnapshot;
import dev.bluelgin.slashbladeef.combat.ability.sword.*;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.level.Level;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pinned base hurt site. Native pre/post-hit effects remain in their original
 * branches. A confirmed block intercepts exactly this sword, not its array. */
@Mixin(value=EntityAbstractSummonedSword.class,remap=false)
public abstract class ESNativeSummonedSwordMixin implements SwordHitAccess {
    @Shadow private boolean inGround;
    @Unique private Entity esb$target;
    @Unique private SwordCollision.Contact esb$sweptContact;
    @Unique private int esb$priorInvulnerability;
    @Unique private KnockbackSnapshot esb$knockback;
    @Unique private boolean esb$intercepted,esb$collision;
    @Unique private Vec3 esb$contact,esb$incoming,esb$reverse;
    @Unique private ServerPlayer esb$defender;
    @Override public boolean esb$intercepted(){return esb$intercepted;}
    @Override public boolean esb$grounded(){return inGround;}
    @Override public void esb$prepareKnockback(KnockbackSnapshot snapshot){esb$knockback=snapshot;}
    @Unique private EntityAbstractSummonedSword esb$sword(){return (EntityAbstractSummonedSword)(Object)this;}
    @Inject(method={"tick","m_8119_"},at=@At("HEAD"),remap=false)
    private void esb$observe(CallbackInfo ci){esb$collision=false;esb$sweptContact=null;SwordRuntime.ensure(esb$sword());}
    // Keep the predicate assembled by the native query, including native pierce history.
    @WrapOperation(method="getRayTrace",at={
            @At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/ProjectileUtil;m_37304_(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/EntityHitResult;"),
            @At(value="INVOKE",target="Lnet/minecraft/world/entity/projectile/ProjectileUtil;getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/EntityHitResult;")
    },require=1,allow=1,remap=false)
    private EntityHitResult esb$swordVolume(Level level,Entity projectile,Vec3 start,Vec3 end,AABB bounds,
                                           Predicate<Entity> eligible,Operation<EntityHitResult> original){
        var sword=esb$sword();
        SwordState state=SwordRuntime.ensure(sword);
        esb$sweptContact=null;
        if(state==null)return original.call(level,projectile,start,end,bounds,eligible);
        esb$sweptContact=SwordCollision.find(sword,state.kind(),start,end,eligible);
        return esb$sweptContact==null?null:esb$sweptContact.result();
    }
    // Native re-queries the same wall-clipped segment for pierce, but clears the chosen
    // HitResult slot at the loop back-edge. Put the original wall back once for native dispatch.
    @WrapOperation(method={"tick","m_8119_"},at=@At(value="INVOKE",
            target="Lmods/flammpfeil/slashblade/entity/EntityAbstractSummonedSword;getRayTrace(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/EntityHitResult;"),
            require=1,allow=1,remap=false)
    private EntityHitResult esb$keepNativeWall(EntityAbstractSummonedSword sword,Vec3 start,Vec3 end,
                                                Operation<EntityHitResult> original,
                                                @Local(ordinal=0) LocalRef<HitResult> nativeHit,
                                                @Share("esbPendingSwordWall") LocalRef<BlockHitResult> pendingWall){
        if(sword.getPierce()<=0||SwordRuntime.observed(sword)==null)return original.call(sword,start,end);
        if(nativeHit.get() instanceof BlockHitResult block && block.getType()==HitResult.Type.BLOCK){
            pendingWall.set(block);
        }
        EntityHitResult entity=original.call(sword,start,end);
        if(entity==null){
            if(nativeHit.get()==null)nativeHit.set(pendingWall.get());
            pendingWall.set(null);
        }
        return entity;
    }
    // Actual native tick dispatch, not a third-party force-hit call.
    @Inject(method={"tick","m_8119_"},at=@At(value="INVOKE",
            target="Lmods/flammpfeil/slashblade/entity/EntityAbstractSummonedSword;m_6532_(Lnet/minecraft/world/phys/HitResult;)V"),remap=false)
    private void esb$nativeCollision(CallbackInfo ci){esb$collision=true;}
    @Inject(method={"tick","m_8119_"},at=@At(value="INVOKE",
            target="Lmods/flammpfeil/slashblade/entity/EntityAbstractSummonedSword;m_6532_(Lnet/minecraft/world/phys/HitResult;)V",shift=At.Shift.AFTER),remap=false)
    private void esb$collisionReturned(CallbackInfo ci){esb$collision=false;}
    @Inject(method={"tick","m_8119_"},at=@At("RETURN"),remap=false)
    private void esb$resumeReflection(CallbackInfo ci){
        esb$collision=false;
        esb$sweptContact=null;
        if(esb$defender==null)return;
        var sword=esb$sword();var defender=esb$defender;var reverse=esb$reverse;var contact=esb$contact;
        esb$defender=null;esb$reverse=null;esb$contact=null;
        if(!sword.isRemoved()&&SwordRuntime.reflect(sword,defender,contact,reverse))esb$intercepted=false;
        else if(!sword.isRemoved())sword.discard();
    }
    @Inject(method={"onHitEntity","m_5790_"},at=@At("HEAD"),cancellable=true,remap=false)
    private void esb$beforeHit(EntityHitResult result,CallbackInfo ci){
        if(esb$intercepted){ci.cancel();return;}
        esb$target=result.getEntity();esb$priorInvulnerability=esb$target.invulnerableTime;
        esb$contact=result.getLocation();esb$incoming=esb$sword().getDeltaMovement();
        if(!(esb$target instanceof LivingEntity living)||esb$knockback!=null&&!esb$knockback.matches(living))esb$knockback=null;
    }
    @WrapOperation(method={"onHitEntity","m_5790_"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/Entity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z"),require=1,allow=1,remap=false)
    private boolean esb$nativeHurt(Entity target,DamageSource source,float amount,Operation<Boolean> original){
        var sword=esb$sword();
        if(sword.level().isClientSide())return original.call(target,source,amount);
        var snap=target==esb$target?esb$knockback:null;esb$knockback=null;
        var result=SwordDefense.hurt(sword,target,source,amount,
                target==esb$target?esb$priorInvulnerability:null,snap,
                esb$contact==null?target.position():esb$contact,()->original.call(target,source,amount));
        esb$intercepted=result.intercepted();
        if(result.outcome()==DefenseScope.Outcome.PARRY&&target instanceof ServerPlayer defender
                &&ESCoreMotionConfig.reflectSummonedBasic()&&defender.isAlive()){
            SwordState state=SwordRuntime.observed(sword);
            if(state!=null&&!state.owner().equals(defender.getUUID())
                    &&SwordReflection.eligible(state.kind(),SwordKind.phase(sword),sword.getPierce(),sword.isNoClip(),
                    state.reflections(),esb$collision,esb$incoming)
                    &&esb$contact!=null&&Double.isFinite(esb$contact.lengthSqr())){
                esb$defender=defender;esb$reverse=SwordReflection.reversed(esb$incoming);
            }
        }
        return result.hurt();
    }
    @Inject(method={"onHitEntity","m_5790_"},at=@At("RETURN"),remap=false)
    private void esb$afterHit(EntityHitResult result,CallbackInfo ci){
        esb$target=null;esb$knockback=null;
        if(esb$intercepted){
            if(esb$defender==null)esb$sword().discard();
            else {
                if(esb$sweptContact!=null&&esb$sweptContact.result()==result)esb$contact=esb$sweptContact.anchor();
                // The pinned nonpiercing tick exits its collision loop and
                // rereads velocity before movement. No unchecked residual.
                esb$sword().setPos(esb$contact.x,esb$contact.y,esb$contact.z);
                esb$sword().setDeltaMovement(Vec3.ZERO);
            }
        }
        if(esb$defender==null)esb$contact=null;
        esb$incoming=null;
    }
    @Inject(method={"onHitBlock","m_8060_"},at=@At("HEAD"),cancellable=true,remap=false)
    private void esb$wall(BlockHitResult hit,CallbackInfo ci){
        if(esb$intercepted){ci.cancel();return;}
        SwordRuntime.impact(esb$sword(),SwordNetwork.Event.WALL,null,hit.getLocation());
    }
    @Inject(method="burst()V",at=@At("HEAD"),cancellable=true,remap=false)
    private void esb$burst(CallbackInfo ci){
        // The native failure branch can burst if velocity is near zero;
        // never turn a confirmed defense into an unguarded potion AoE.
        if(esb$intercepted){ci.cancel();return;}
        SwordRuntime.impact(esb$sword(),SwordNetwork.Event.BURST,null,esb$sword().position());
    }
}
