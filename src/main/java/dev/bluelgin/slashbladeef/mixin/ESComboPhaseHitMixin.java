package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ESComboPhaseRuntime;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Consumer;

/**
 * Only the final native slash factory / direct melee-area overloads are
 * intercepted, never an SA emitter or a client-only render path.
 *
 * Original ComboState tick/click callbacks still determine the hit TIMES,
 * movement, progression and sounds. Each strike now uses EF collider + damage
 * rather than spawning a server EntitySlashEffect with its own repeated scan.
 */
@Mixin(value = AttackManager.class, remap = false)
public abstract class ESComboPhaseHitMixin {
    @Redirect(
            method = "doSlash(Lnet/minecraft/world/entity/LivingEntity;FILnet/minecraft/world/phys/Vec3;ZZDLmods/flammpfeil/slashblade/util/KnockBacks;)Lmods/flammpfeil/slashblade/entity/EntitySlashEffect;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            remap = false)
    private static boolean es$efMeleeInsteadOfDamagingSlash(Level level, Entity entity) {
        // Use the final event-adjusted damage and knockback, after DoSlashEvent.
        if (entity instanceof EntitySlashEffect slash && ESComboPhaseRuntime.routeSlash(slash)) return false;
        return level.addFreshEntity(entity);
    }

    @Redirect(method = "doVoidSlashAttack(Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1, allow = 1, remap = false)
    private static boolean esb$recordVoid(Level level, Entity entity) {
        return dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeRuntime.insert(level, entity,
                dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeRuntime.Family.VOID);
    }

    @Inject(
            method = "areaAttack(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;FZZZLjava/util/List;)Ljava/util/List;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private static void es$efCleaveInsteadOfNativeArea(LivingEntity attacker,
            Consumer<LivingEntity> beforeHit, float ratio,
            boolean forceHit, boolean resetHit, boolean mute,
            List<Entity> excluded, CallbackInfoReturnable<List<Entity>> cir) {
        if (!ESComboPhaseRuntime.isAerialCleave(attacker)) return;
        List<Entity> hits = ESComboPhaseRuntime.routeStrike(attacker, ratio, beforeHit, excluded);
        if (hits != null) cir.setReturnValue(hits);
    }
}
