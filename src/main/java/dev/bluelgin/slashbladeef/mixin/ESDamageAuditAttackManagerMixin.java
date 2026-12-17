package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ESDamageAuditRuntime;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Attribute native direct Combo areaAttack -> doMeleeAttack to the native
 * path without affecting any target selection, hit logic, or damage value.
 * The five-argument overload owns the actual hit; the shorter one delegates.
 */
@Mixin(value = AttackManager.class, remap = false)
public abstract class ESDamageAuditAttackManagerMixin {
    @Inject(method = "doMeleeAttack(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;ZZF)V",
            at = @At("HEAD"), remap = false)
    private static void es$auditNativeMeleeBegin(LivingEntity attacker, Entity target,
            boolean forceHit, boolean resetHit, float comboRatio, CallbackInfo ci) {
        ESDamageAuditRuntime.enter(ESDamageAuditRuntime.Scope.NATIVE_COMBO);
    }

    @Inject(method = "doMeleeAttack(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;ZZF)V",
            at = @At("RETURN"), remap = false)
    private static void es$auditNativeMeleeEnd(LivingEntity attacker, Entity target,
            boolean forceHit, boolean resetHit, float comboRatio, CallbackInfo ci) {
        ESDamageAuditRuntime.exit(ESDamageAuditRuntime.Scope.NATIVE_COMBO);
    }
}
