package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.MomentumScoring;
import dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeDefense;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

@Mixin(value = AttackManager.class, remap = false)
abstract class ESMomentumMeleeMixin {
    @WrapOperation(method = "lambda$doMeleeAttack$3(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;FLmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;)V", at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/util/AttackHelper;attack(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;F)V"), require = 1, allow = 1, remap = false)
    private static void es$identifyNativeMelee(LivingEntity attacker, Entity target, float ratio, Operation<Void> original) {
        LocalStrikeDefense.aroundMelee(attacker, target, () -> MomentumScoring.melee(attacker, target, true, () -> {
            original.call(attacker, target, ratio);
            return null;
        }));
    }
}
