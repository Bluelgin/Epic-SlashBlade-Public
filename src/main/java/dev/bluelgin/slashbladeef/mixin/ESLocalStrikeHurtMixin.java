package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeDefense;
import mods.flammpfeil.slashblade.util.AttackHelper;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

@Mixin(value = AttackHelper.class, remap = false)
public abstract class ESLocalStrikeHurtMixin {
    @WrapOperation(method = "attack(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z"),
            require = 1, allow = 1, remap = false)
    private static boolean esb$scopedLocalHurt(Entity target, DamageSource source, float amount,
                                             Operation<Boolean> original, LivingEntity attacker, Entity originalTarget, float ratio) {
        return LocalStrikeDefense.meleeHurt(attacker, target, source, amount, () -> original.call(target, source, amount));
    }
}
