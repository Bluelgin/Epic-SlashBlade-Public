package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ESDamageAuditRuntime;
import dev.bluelgin.slashbladeef.combat.ESComboPhaseRuntime;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutChildAccess;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutCollision;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutDefense;
import dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeRuntime;
import dev.bluelgin.slashbladeef.combat.ability.local.DriveOpeningCollision;
import dev.bluelgin.slashbladeef.combat.ability.defense.NativeAreaGuard;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import java.util.List;
import java.util.function.Consumer;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Native SlashEffect.tick may damage through the shooter
 * itself, so the event's DamageSource alone cannot distinguish it from EF.
 */
@Mixin(value = EntitySlashEffect.class, remap = false)
public abstract class ESDamageAuditSlashEffectMixin implements CutChildAccess, DriveOpeningCollision.Access {
    @Unique private DriveOpeningCollision.Stamp esb$driveOpening;

    @Override public void esb$setDriveOpening(DriveOpeningCollision.Stamp stamp) {
        esb$driveOpening = stamp;
    }
    @Unique private CutCollision.Child esb$cutCollision;

    @Override public void esb$setCutCollision(CutCollision.Child stamp) {
        esb$cutCollision = stamp;
    }

    @Inject(method = {"tick", "m_8119_"}, at = @At("HEAD"), remap = false)
    private void es$auditSlashTickBegin(CallbackInfo ci) {
        ESComboPhaseRuntime.enterNativeEffect();
        ESDamageAuditRuntime.enter(ESDamageAuditRuntime.Scope.NATIVE_SLASH_EFFECT);
    }

    // Cut children retain their extra tracked policy; the native operation
    // remains the same for every caller.
    @WrapOperation(method={"tick","m_8119_"},at=@At(value="INVOKE",
            target="Lmods/flammpfeil/slashblade/util/AttackManager;areaAttack(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Consumer;DZZLjava/util/List;)Ljava/util/List;"),require=1,allow=1,remap=false)
    private java.util.List<net.minecraft.world.entity.Entity> esb$cutChildArea(net.minecraft.world.entity.Entity direct,
            java.util.function.Consumer<net.minecraft.world.entity.LivingEntity> before,double reach,
            boolean force,boolean reset,java.util.List<net.minecraft.world.entity.Entity> excluded, Operation<List<Entity>> original){
        var self=(EntitySlashEffect)(Object)this;
        return LocalStrikeRuntime.aroundEffect(self, direct, () ->
                CutCollision.child(self, esb$cutCollision, () ->
                        CutDefense.aroundArea(direct,before,callback->
                                original.call(direct,callback,reach,force,reset,excluded))));
    }

    @WrapOperation(method={"tick","m_8119_"},at=@At(value="INVOKE",
            target="Lmods/flammpfeil/slashblade/util/AttackManager;areaAttack(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;FZZZLjava/util/List;)Ljava/util/List;"),
            require=1, allow=1, remap=false)
    private List<Entity> esb$observeShooterArea(LivingEntity shooter, Consumer<LivingEntity> before,
            float ratio, boolean force, boolean reset, boolean mute, List<Entity> excluded, Operation<List<Entity>> original) {
        var self = (EntitySlashEffect)(Object)this;
        return LocalStrikeRuntime.aroundEffect(self, shooter,
                () -> NativeAreaGuard.arcMelee(self, shooter,
                        ESCoreMotionConfig.inheritedAreaGuard() ? self.getShooter() : null,
                        () -> DriveOpeningCollision.around(self, esb$driveOpening, shooter,
                                () -> original.call(shooter, before, ratio, force, reset, mute, excluded))));
    }

    @Inject(method = {"tick", "m_8119_"}, at = @At("RETURN"), remap = false)
    private void es$auditSlashTickEnd(CallbackInfo ci) {
        ESDamageAuditRuntime.exit(ESDamageAuditRuntime.Scope.NATIVE_SLASH_EFFECT);
        ESComboPhaseRuntime.exitNativeEffect();
    }
}
