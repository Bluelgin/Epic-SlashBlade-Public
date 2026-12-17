package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.cut.*;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import net.minecraft.nbt.CompoundTag;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Narrow the native candidate lists before callbacks, keeping native phase timing and hit counts. */
@Mixin(value=EntityJudgementCut.class,remap=false)
public abstract class ESJudgementCutMixin implements CutAccess {
    @Unique private CutState esb$cut;
    @Unique private CutState.Saved esb$savedCut;
    @Unique private boolean esb$cutChecked,esb$cutEnded;
    @Unique private boolean esb$cutSuper;
    @Override public boolean esb$isSuperCut(){return esb$cutSuper;}
    @Override public void esb$markSuperCut(){esb$cutSuper=true;}
    @Override public CutState esb$cutState(){return esb$cut;}
    @Inject(method={"tick","m_8119_"},at=@At("HEAD"),remap=false)
    private void esb$cutStart(CallbackInfo ci){
        EntityJudgementCut self=(EntityJudgementCut)(Object)this;
        if(self.level().isClientSide())return;
        if(esb$cutChecked){
            // Do not mislabel a native add-on owner transfer as the old cast.
            if(esb$cut!=null&&self.getShooter()!=null&&!self.getShooter().getUUID().equals(esb$cut.owner())){
                CutNetwork.publish(self,CutNetwork.Kind.END);esb$cut=null;
            }
            return;
        }
        esb$cutChecked=true;
        boolean restoring=esb$savedCut!=null;
        esb$cut=restoring?CutRuntime.restore(self,esb$savedCut):CutRuntime.activate(self);
        esb$savedCut=null;
        if(esb$cut!=null)CutNetwork.publish(self,restoring?CutNetwork.Kind.RESTORE:CutNetwork.Kind.START);
    }
    // The candidate filter runs before the native callback and damage loop.
    @WrapOperation(method={"tick","m_8119_"},at=@At(value="INVOKE",
            target="Lmods/flammpfeil/slashblade/util/AttackManager;areaAttack(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Consumer;DZZFLjava/util/List;)Ljava/util/List;"),require=1,allow=1,remap=false)
    private java.util.List<net.minecraft.world.entity.Entity> esb$cutPulse(net.minecraft.world.entity.Entity direct,
            java.util.function.Consumer<net.minecraft.world.entity.LivingEntity> before,double reach,
            boolean force,boolean reset,float scale,java.util.List<net.minecraft.world.entity.Entity> excluded,
            Operation<java.util.List<net.minecraft.world.entity.Entity>> original){
        var self=(EntityJudgementCut)(Object)this;
        var hits=CutCollision.pulse(self,()->CutDefense.aroundArea(direct,before,callback->
                original.call(direct,callback,reach,force,reset,scale,excluded)));
        if(esb$cut!=null&&!self.level().isClientSide()){
            CutRuntime.pulse(self);
            if(CutRuntime.allowPhasePacket(self))CutNetwork.publish(self,CutNetwork.Kind.PULSE);
        }
        return hits;
    }
    @WrapOperation(method={"tick","m_8119_"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require=1,allow=1,remap=false)
    private boolean esb$cutChild(Level level,Entity child,Operation<Boolean> original){
        EntityJudgementCut self=(EntityJudgementCut)(Object)this;
        if(esb$cut!=null&&!level.isClientSide()&&child.getClass()==EntitySlashEffect.class){
            var stamp=CutCollision.Child.from(self,(EntitySlashEffect)child);
            if(stamp!=null)((CutChildAccess)(Object)child).esb$setCutCollision(stamp);
        }
        boolean added=original.call(level,child);
        if(added&&esb$cut!=null&&!level.isClientSide()){
            CutRuntime.child(self,child);
            if(CutRuntime.allowPhasePacket(self))CutNetwork.publish(self,CutNetwork.Kind.CHILD);
        }
        return added;
    }
    // Publish the native expiry burst at its original phase boundary.
    @Inject(method="burst()V",at=@At("HEAD"),remap=false)
    private void esb$cutBurst(CallbackInfo ci){
        EntityJudgementCut self=(EntityJudgementCut)(Object)this;
        if(esb$cut==null||self.level().isClientSide())return;
        CutRuntime.burst(self);
        if(CutRuntime.allowPhasePacket(self))CutNetwork.publish(self,CutNetwork.Kind.BURST);
    }
    @WrapOperation(method="burst()V",at=@At(value="INVOKE",
            target="Lmods/flammpfeil/slashblade/entity/EntityJudgementCut;burst(Ljava/util/List;Lnet/minecraft/world/entity/Entity;)V"),
            require=1,allow=1,remap=false)
    private void esb$burstVolume(EntityJudgementCut self,List<net.minecraft.world.effect.MobEffectInstance> effects,
            Entity focused,Operation<Void> original){
        CutCollision.burst(self,()->original.call(self,effects,focused));
    }
    @WrapOperation(method="burst(Ljava/util/List;Lnet/minecraft/world/entity/Entity;)V",at=@At(value="INVOKE",
            target="Lmods/flammpfeil/slashblade/util/TargetSelector;getTargettableEntitiesWithinAABB(Lnet/minecraft/world/level/Level;DLnet/minecraft/world/entity/Entity;)Ljava/util/List;"),
            require=1,allow=1,remap=false)
    private List<Entity> esb$burstCandidates(Level level,double reach,Entity direct,Operation<List<Entity>> original){
        return CutCollision.select(direct,()->original.call(level,reach,direct));
    }
    @Inject(method={"tick","m_8119_"},at=@At("RETURN"),remap=false)
    private void esb$cutEnd(CallbackInfo ci){
        EntityJudgementCut self=(EntityJudgementCut)(Object)this;
        if(esb$cut!=null&&!esb$cutEnded&&self.isRemoved()){
            esb$cutEnded=true;
            CutRuntime.ended(self);
            CutNetwork.publish(self,CutNetwork.Kind.END);
        }
    }
    @Inject(method={"addAdditionalSaveData","m_7380_"},at=@At("RETURN"),remap=false)
    private void esb$saveCut(CompoundTag tag,CallbackInfo ci){
        if(esb$cut!=null)esb$cut.save(tag,((EntityJudgementCut)(Object)this).tickCount);
        else if(esb$savedCut!=null)esb$savedCut.state().save(tag,esb$savedCut.age());
        if(esb$cutSuper&&(esb$cut!=null||esb$savedCut!=null))tag.putBoolean("ESBSpatialCutSuper",true);
    }
    @Inject(method={"readAdditionalSaveData","m_7378_"},at=@At("RETURN"),remap=false)
    private void esb$loadCut(CompoundTag tag,CallbackInfo ci){
        esb$savedCut=CutState.read(tag);
        esb$cutSuper=esb$savedCut!=null&&tag.getBoolean("ESBSpatialCutSuper");
    }
}
