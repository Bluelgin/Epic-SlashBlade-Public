package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeRuntime;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "mods.flammpfeil.slashblade.util.AttackManager$1", remap = false)
public abstract class ESVoidFinishDefenseMixin {
    @Redirect(method = "lambda$tryDespawn$0(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;)V",
            at = @At(value = "INVOKE", target = "Lmods/flammpfeil/slashblade/util/AttackManager;doAttackWith(Lnet/minecraft/world/damagesource/DamageSource;FLnet/minecraft/world/entity/Entity;ZZ)V"),
            require = 1, allow = 1, remap = false)
    private void esb$trackExpiry(DamageSource source, float amount, Entity target, boolean force, boolean reset) {
        LocalStrikeRuntime.aroundVoidFinish((EntitySlashEffect)(Object)this,
                () -> AttackManager.doAttackWith(source, amount, target, force, reset));
    }
}
