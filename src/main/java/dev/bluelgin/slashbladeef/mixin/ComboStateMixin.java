package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESArtsRuntime;
import dev.bluelgin.slashbladeef.combat.ESBranchRuntime;
import dev.bluelgin.slashbladeef.combat.ESComboFallbackRuntime;
import dev.bluelgin.slashbladeef.combat.ESRapidSlashRuntime;
import dev.bluelgin.slashbladeef.combat.ESTetraDangakuCompat;
import dev.bluelgin.slashbladeef.combat.ESTetraDangakuCompat.Callback;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import mods.flammpfeil.slashblade.slasharts.SlashArts;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Resharped executes combat through ComboState callbacks, including *every
 * inventory tick* (not only left-click). Gate those callbacks instead of
 * cancelling ItemSlashBlade#inventoryTick and losing passive blade mechanics.
 */
@Mixin(value = ComboState.class, remap = false)
public abstract class ComboStateMixin {
    @Inject(method = "clickAction", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$noNativeClick(LivingEntity user, CallbackInfo ci) {
        if (ESBranchRuntime.suppressNativeCallback(user)
                || (CombatOwnership.isManagedSword(user) && !ESArtsRuntime.mayRunNativeCallback(user)
                && (ESTetraDangakuCompat.hasLease(user)
                    ? !ESTetraDangakuCompat.callbackAllowed(user, (ComboState)(Object)this, Callback.CLICK)
                    : !ESComboFallbackRuntime.isNativeCallbackAllowed(user)
                        && !ESRapidSlashRuntime.allowNativeClick(user)))) ci.cancel();
    }

    @Inject(method = "tickAction", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$noNativeTick(LivingEntity user, CallbackInfo ci) {
        // Rapid/Rising native tick is allowed only for movement, sound and VFX.
        // Their EntitySlashEffect spawn is intercepted before world insertion.
        if (ESBranchRuntime.suppressNativeCallback(user)
                || (CombatOwnership.isManagedSword(user) && !ESArtsRuntime.mayRunNativeCallback(user)
                && (ESTetraDangakuCompat.hasLease(user)
                    ? !ESTetraDangakuCompat.callbackAllowed(user, (ComboState)(Object)this, Callback.TICK)
                    : !ESComboFallbackRuntime.isNativeCallbackAllowed(user)
                        && !ESRapidSlashRuntime.allowNativeTick(user)))) ci.cancel();
    }

    @Inject(method = "holdAction", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$noNativeHold(LivingEntity user, CallbackInfo ci) {
        if (CombatOwnership.isManagedSword(user) && !ESArtsRuntime.mayRunNativeCallback(user)
                && (ESTetraDangakuCompat.hasLease(user) || !ESComboFallbackRuntime.isNativeCallbackAllowed(user))) ci.cancel();
    }

    @Inject(method = "hitEffect", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$noNativeComboHitEffect(LivingEntity target, LivingEntity attacker,
                                                      CallbackInfo ci) {
        if (ESBranchRuntime.suppressNativeCallback(attacker)
                || (CombatOwnership.isManagedSword(attacker) && !ESArtsRuntime.mayRunNativeCallback(attacker)
                && (ESTetraDangakuCompat.hasLease(attacker)
                    ? !ESTetraDangakuCompat.callbackAllowed(attacker, (ComboState)(Object)this, Callback.HIT)
                    : !ESComboFallbackRuntime.isNativeCallbackAllowed(attacker)))) ci.cancel();
    }

    @Inject(method = "releaseAction", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$noNativeQuickCharge(LivingEntity user, int elapsed,
                                                    CallbackInfoReturnable<SlashArts.ArtsType> cir) {
        if (CombatOwnership.isManagedSword(user) && !ESArtsRuntime.mayRunNativeCallback(user)
                && !ESArtsRuntime.isSelecting(user) && (ESTetraDangakuCompat.hasLease(user)
                || !ESComboFallbackRuntime.isNativeCallbackAllowed(user))) cir.setReturnValue(SlashArts.ArtsType.Fail);
    }
}
