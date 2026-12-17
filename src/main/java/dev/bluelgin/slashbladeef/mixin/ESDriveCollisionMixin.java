package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.AbilityRuntime;
import dev.bluelgin.slashbladeef.combat.ability.AbilityDispatcher;
import dev.bluelgin.slashbladeef.combat.ability.wave.*;
import dev.bluelgin.slashbladeef.combat.ability.defense.NativeProjectileGuard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.function.Predicate;
import net.minecraftforge.event.ForgeEventFactory;

@Mixin(value=EntityDrive.class,remap=false)
public abstract class ESDriveCollisionMixin implements WaveAccess {
    @Unique private boolean es$checked,es$waitingOwner;
    @Unique private long es$motionTick=Long.MIN_VALUE;
    @Unique private WaveTickTrace es$trace;
    @Unique private boolean es$selectedContact;
    @Override public WaveTickTrace esb$tickTrace(){return es$trace;}
    @Unique private void es$beginTrace(EntityDrive drive){
        if(es$state==null||!(drive.level() instanceof net.minecraft.server.level.ServerLevel level))return;
        Vec3 p=drive.position(),v=drive.getDeltaMovement();
        es$trace=new WaveTickTrace(level.getServer().getTickCount(),new WaveGeometry.V(p.x,p.y,p.z),new WaveGeometry.V(v.x,v.y,v.z));
        es$selectedContact=false;
    }
    @Override public void esb$prepareMotion(){
        EntityDrive drive=(EntityDrive)(Object)this;
        if(es$state==null||!es$state.definition().dynamic()||drive.level().isClientSide()
                ||!drive.isAlive()||!(drive.level() instanceof net.minecraft.server.level.ServerLevel level)
                ||es$motionTick==level.getServer().getTickCount())return;
        es$motionTick=level.getServer().getTickCount();
        var before=drive.getDeltaMovement();
        try{
            var next=WaveMotion.next(es$state.definition(),drive.getBaseSize(),new WaveGeometry.V(before.x,before.y,before.z));
            if((float)next.width()!=drive.getBaseSize())drive.setBaseSize((float)next.width());
            Vec3 motion=new Vec3(next.velocity().x(),next.velocity().y(),next.velocity().z());
            if(motion.distanceToSqr(before)>1e-10){drive.setDeltaMovement(motion);drive.hasImpulse=true;}
        }catch(IllegalArgumentException invalid){/* keep native motion */}
    }
    @Unique private WaveState es$state;
    @Unique private WavePersistence.Saved es$restored;
    @Unique private int es$queries,es$oldInvulnerability;
    @Unique private Entity es$hitTarget,es$contactEntity;
    @Unique private Vec3 es$contactCenter,es$nextVelocity,es$hitPoint;
    @Unique private double es$contactFraction;
    @Unique private boolean es$terminalEvent,es$wallAttempted;
    @Unique private WaveCollision.WallContact es$wall;
    @Unique private WaveGeometry.Shape es$meshShape;
    @Unique private WaveGeometry.Frame es$meshFrame;
    @Unique private WaveMeshSweep.Prepared es$mesh;
    @Unique private java.util.List<WaveClashMath.Facet> es$facets;
    @Override public WaveMeshSweep.Prepared esb$preparedMesh(WaveGeometry.Shape shape,WaveGeometry.Frame frame){
        if(es$mesh==null||!shape.equals(es$meshShape)||!frame.equals(es$meshFrame)){
            es$mesh=WaveMeshSweep.mesh(shape,frame);es$meshShape=shape;es$meshFrame=frame;es$facets=null;
        }
        return es$mesh;
    }
    @Override public java.util.List<WaveClashMath.Facet> esb$clashFacets(WaveGeometry.Shape shape,WaveGeometry.Frame frame){
        var mesh=esb$preparedMesh(shape,frame);
        if(es$facets==null)es$facets=WaveClashMath.facets(mesh.triangles());
        return es$facets;
    }
    @Override public void esb$recordWall(WaveCollision.WallContact wall){es$wall=wall;}
    @Override public void esb$nativeWallAttempted(){es$wallAttempted=true;if(es$trace!=null)es$trace.uncertain();}
    @Override public void esb$nativeEntityCanceled(Entity entity){
        if(es$state!=null)es$state.attempt(WaveTargets.identity(entity));
        if(es$trace!=null&&(!es$selectedContact||es$contactEntity!=entity))es$trace.uncertain();
        es$selectedContact=false;
    }
    @Override public boolean esb$isManagedWave(){return es$state!=null;}
    @Override public WaveState esb$waveState(){return es$state;}

    @Inject(method={"tick","m_8119_"},at=@At("HEAD"),cancellable=true,remap=false)
    private void es$firstWaveTick(CallbackInfo ci){
        EntityDrive drive=(EntityDrive)(Object)this;
        if(drive.level().isClientSide())return;
        es$queries=0;es$contactEntity=null;es$contactCenter=null;es$contactFraction=0;
        es$wall=null;es$wallAttempted=false;
        if(es$checked){es$reconcileOwner(drive);esb$prepareMotion();es$beginTrace(drive);return;}
        es$checked=true;
        if(es$restored!=null&&ESCoreMotionConfig.reconstructDrive()&&drive.getClass()==EntityDrive.class
                ){
            try{es$restored.state().definition().shape(drive.getBaseSize(),drive.getRotationRoll());es$state=es$restored.state();
                drive.tickCount=Math.max(drive.tickCount,es$restored.age());}catch(IllegalArgumentException invalid){/* native */}
        }else es$state=AbilityRuntime.activate(drive);
        boolean restored=es$restored!=null&&es$state==es$restored.state();
        es$restored=null;
        es$waitingOwner=restored;
        if(es$state!=null&&drive.getLifetime()<drive.tickCount){
            es$terminalEvent=true;WaveNetwork.impact(drive,WaveNetwork.Kind.EXPIRE,drive.position());
            drive.discard();ci.cancel();return;
        }
        es$reconcileOwner(drive);
        if(es$state!=null){
            esb$prepareMotion();es$beginTrace(drive);WaveClashRuntime.track(drive);WaveNetwork.adopted(drive);
            WaveNetwork.impact(drive,restored?WaveNetwork.Kind.RESTORE:WaveNetwork.Kind.EMIT,drive.position());
        }
    }

    @Unique private void es$reconcileOwner(EntityDrive drive){
        if(es$state==null||!(drive.level() instanceof net.minecraft.server.level.ServerLevel level))return;
        Entity owner=drive.getShooter();
        if(es$waitingOwner){
            // Pinned Resharped caches owner by transient entity ID; recover its UUID from our save.
            if(owner==null||!owner.getUUID().equals(es$state.owner()))owner=level.getEntity(es$state.owner());
            if(owner!=null&&owner.getUUID().equals(es$state.owner())){
                drive.setShooter(owner);es$waitingOwner=false;
            }
            return;
        }
        if(owner!=null&&es$state.rebind(owner.getUUID()))WaveNetwork.adopted(drive);
    }

    @Inject(method={"tick","m_8119_"},at=@At("RETURN"),remap=false)
    private void es$afterTick(CallbackInfo ci){
        EntityDrive drive=(EntityDrive)(Object)this;
        if(es$state==null)return;
        if(es$nextVelocity!=null){
            if(drive.isAlive())drive.setDeltaMovement(es$nextVelocity);
            es$nextVelocity=null;es$wall=null;
        }
        // Native pierce loop can lose a pending wall after replacing it with an entity hit.
        // Offer exactly one original Forge block impact, only if it was not already attempted.
        if(drive.isAlive()&&es$wall!=null&&!es$wallAttempted){
            es$wallAttempted=true;
            if(!ForgeEventFactory.onProjectileImpact(drive,es$wall.hit())){
                Vec3 center=es$wall.centerEnd();
                drive.setPos(center.x,center.y,center.z);
                es$terminalEvent=true;
                WaveNetwork.impact(drive,WaveNetwork.Kind.WALL,es$wall.hit().getLocation());
                drive.discard();
            }
        }
        if(es$trace!=null){if(es$wall!=null||es$wallAttempted)es$trace.uncertain();es$trace.complete();}
        if(drive.isRemoved()&&!es$terminalEvent){
            es$terminalEvent=true;WaveNetwork.impact(drive,WaveNetwork.Kind.EXPIRE,drive.position());
        }
    }

    @Inject(method="getRayTrace",at=@At("HEAD"),cancellable=true,remap=false)
    private void es$sweep(Vec3 start,Vec3 end,CallbackInfoReturnable<EntityHitResult> cir){
        EntityDrive drive=(EntityDrive)(Object)this;
        // The client cannot apply LivingEntity damage. Native Drive retries the
        // same unconsumed entity forever when pierce > 0; server owns impacts.
        if(drive.level().isClientSide()&&drive.getClass()==EntityDrive.class){
            cir.setReturnValue(null);return;
        }
        if(es$state==null)return;
        ESWaveNativeAccess access=(ESWaveNativeAccess)(Object)drive;
        es$selectedContact=false;
        if(++es$queries>16||es$state.full()){if(es$trace!=null)es$trace.uncertain();cir.setReturnValue(null);return;}
        // Never turn an unresolved saved owner into an anonymous damage source.
        es$reconcileOwner(drive);
        Entity shooter=drive.getShooter();
        if(shooter==null||es$waitingOwner){if(es$trace!=null)es$trace.uncertain();cir.setReturnValue(null);return;}
        if(drive.isNoClip())end=start.add(drive.getDeltaMovement());
        else if(es$wall!=null)end=es$wall.centerEnd();
        Predicate<Entity> eligible=e->e.isAlive()&&!e.isSpectator()&&e.isPickable()
                &&e!=shooter&&!WaveTargets.otherWave(e)&&!access.es$alreadyHit(e)&&es$state.canAttempt(WaveTargets.identity(e));
        var result=WaveCollision.find(drive,start,end,eligible);
        if(!result.supported()){
            // An adopted Drive needs a ribbon witness. Native ray padding can
            // select a target outside that ribbon when the sweep is incomplete.
            if(es$trace!=null)es$trace.uncertain();
            cir.setReturnValue(null);
            return;
        }
        EntityHitResult hit=result.hit();
        if(hit!=null){
            Vec3 delta=end.subtract(start);
            double fraction=result.fraction();
            if(es$wall!=null&&fraction>=1-1e-7){cir.setReturnValue(null);return;}
            es$contactEntity=hit.getEntity();es$contactFraction=fraction*(es$wall==null?1:es$wall.fraction());es$contactCenter=start.add(delta.scale(fraction));
            es$selectedContact=true;if(es$trace!=null)es$trace.contact(es$contactFraction);
        }
        cir.setReturnValue(hit);
    }

    @Inject(method={"onHitEntity","m_5790_"},at=@At("HEAD"),remap=false)
    private void es$recordHit(EntityHitResult hit,CallbackInfo ci){
        if(es$state==null){
            es$hitTarget=null;
            if(ESCoreMotionConfig.inheritedProjectileGuard()&&hit.getEntity() instanceof ServerPlayer){
                es$hitTarget=hit.getEntity();es$oldInvulnerability=es$hitTarget.invulnerableTime;
            }
            return;
        }
        if(es$trace!=null&&(!es$trace.active()||!es$selectedContact||es$contactEntity!=hit.getEntity()))es$trace.uncertain();
        es$selectedContact=false;
        es$hitTarget=hit.getEntity();es$oldInvulnerability=es$hitTarget.invulnerableTime;es$hitPoint=hit.getLocation();
        es$state.attempt(WaveTargets.identity(es$hitTarget)); // explicit force-hit is still native
    }

    // Exact SRG invocation verified in pinned 8090912. Native damage calculation
    // and success-dependent side effects remain in the original method.
    @WrapOperation(method={"onHitEntity","m_5790_"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/Entity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z"),require=1,allow=1,remap=false)
    private boolean es$waveHurt(Entity target,DamageSource source,float amount,Operation<Boolean> original){
        EntityDrive drive=(EntityDrive)(Object)this;
        if(es$state==null){
            Integer prior=es$hitTarget==target?es$oldInvulnerability:null;
            es$hitTarget=null;
            return NativeProjectileGuard.hurt(NativeProjectileGuard.Carrier.DRIVE,drive,target,source,amount,
                    drive::getShooter,prior,()->original.call(target,source,amount));
        }
        int oldInvuln=es$hitTarget==target?es$oldInvulnerability:0;
        Vec3 center=es$contactEntity==target&&es$contactCenter!=null?es$contactCenter:drive.position();
        double fraction=es$contactEntity==target?es$contactFraction:0;
        Vec3 impactPoint=es$hitTarget==target&&es$hitPoint!=null?es$hitPoint:target.position();
        try(var scope=WaveImpactScope.open(drive,target,source,es$state)){
            boolean hurt=original.call(target,source,amount);
            scope.hurtResult(source,target,hurt);
            if(hurt){
                if(es$state.phase()==0 && amount>0 && Float.isFinite(amount)
                        && source.getDirectEntity()==drive && source.getEntity()==drive.getShooter()
                        && source.getEntity()!=null && drive.level() instanceof net.minecraft.server.level.ServerLevel level)
                    AbilityDispatcher.nativeHit(level,drive.getUUID(),es$state.action(),source.getEntity().getUUID());
                WaveNetwork.impact(drive,WaveNetwork.Kind.HIT,impactPoint);
                return true;
            }
            var outcome=scope.outcome();
            target.invulnerableTime=Math.max(oldInvuln,target.invulnerableTime);
            if(outcome==WaveImpactScope.Outcome.NONE)return false;
            if(outcome==WaveImpactScope.Outcome.PARRY&&target instanceof ServerPlayer defender
                    &&drive.isAlive()&&drive.getDeltaMovement().lengthSqr()>1e-10
                    &&es$state.reflect(defender.getUUID())){
                if(drive.level() instanceof net.minecraft.server.level.ServerLevel level)
                    AbilityDispatcher.disarmNativeHit(level,drive.getUUID(),es$state.action());
                Vec3 reversed=drive.getDeltaMovement().scale(-1);
                drive.setShooter(defender);es$waitingOwner=false;drive.resetAlreadyHits();
                // Stop at contact this tick. Resume reversed flight through the normal
                // swept collision path next tick; never tunnel on an unchecked residual.
                drive.setPos(center.x,center.y,center.z);
                drive.setDeltaMovement(Vec3.ZERO);
                es$nextVelocity=reversed.scale(.99);es$queries=16;es$wall=null;
                drive.hasImpulse=true;
                WaveNetwork.adopted(drive);
                WaveNetwork.impact(drive,WaveNetwork.Kind.PARRY,impactPoint);
                return false;
            }
            WaveNetwork.Kind kind=outcome==WaveImpactScope.Outcome.GUARD_BREAK?WaveNetwork.Kind.GUARD_BREAK:
                    outcome==WaveImpactScope.Outcome.PARRY?WaveNetwork.Kind.PARRY:WaveNetwork.Kind.GUARD;
            WaveNetwork.impact(drive,kind,impactPoint);es$terminalEvent=true;drive.discard();
            return false;
        }
    }

    @Inject(method={"onHitEntity","m_5790_"},at=@At("RETURN"),remap=false)
    private void esb$clearInheritedContact(EntityHitResult hit,CallbackInfo ci){
        if(es$state==null)es$hitTarget=null;
    }
    @Inject(method={"onHitBlock","m_8060_"},at=@At("HEAD"),remap=false)
    private void es$wall(BlockHitResult hit,CallbackInfo ci){
        if(es$state!=null&&!es$terminalEvent){
            es$terminalEvent=true;WaveNetwork.impact((EntityDrive)(Object)this,WaveNetwork.Kind.WALL,hit.getLocation());
        }
    }
    @Inject(method={"addAdditionalSaveData","m_7380_"},at=@At("RETURN"),remap=false)
    private void es$saveWave(CompoundTag tag,CallbackInfo ci){WavePersistence.save(tag,es$state!=null?es$state:es$restored==null?null:es$restored.state(),
            es$restored==null?((EntityDrive)(Object)this).tickCount:es$restored.age());}
    @Inject(method={"readAdditionalSaveData","m_7378_"},at=@At("RETURN"),remap=false)
    private void es$readWave(CompoundTag tag,CallbackInfo ci){es$restored=WavePersistence.read(tag);}
}
