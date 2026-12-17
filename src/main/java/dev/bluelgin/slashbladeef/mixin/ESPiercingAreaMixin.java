package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeRuntime;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.function.Consumer;

/** Pinned Piercing continuation and Just callbacks, not every living area attack. */
@Mixin(value = ComboStateRegistry.class, remap = false)
public abstract class ESPiercingAreaMixin {
    @Redirect(method = {"lambda$static$385(Lnet/minecraft/world/entity/LivingEntity;)V",
                        "lambda$static$388(Lnet/minecraft/world/entity/LivingEntity;)V"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;m_19920_(FLnet/minecraft/world/phys/Vec3;)V"),
            require = 2, allow = 2, remap = false)
    private static void esb$recordImpulse(LivingEntity attacker, float scale, Vec3 direction) {
        var before = attacker.getDeltaMovement();
        attacker.moveRelative(scale, direction);
        LocalStrikeRuntime.afterPiercingMotion(attacker, before);
    }

    @Redirect(method = {"lambda$static$385(Lnet/minecraft/world/entity/LivingEntity;)V",
                        "lambda$static$388(Lnet/minecraft/world/entity/LivingEntity;)V"},
            at = @At(value = "INVOKE", target = "Lmods/flammpfeil/slashblade/util/AttackManager;areaAttack(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;FZZZ)Ljava/util/List;"),
            require = 2, allow = 2, remap = false)
    private static List<Entity> esb$recordPiercing(LivingEntity attacker, Consumer<LivingEntity> beforeHit,
            float ratio, boolean force, boolean reset, boolean mute) {
        return LocalStrikeRuntime.aroundDirect(attacker, LocalStrikeRuntime.Family.PIERCING,
                () -> AttackManager.areaAttack(attacker, beforeHit, ratio, force, reset, mute));
    }
}
