package dev.bluelgin.slashbladeef.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESAirMobility;
import net.minecraft.world.entity.LivingEntity;
import mods.flammpfeil.slashblade.ability.EnemyStep;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Opt in only for a validated airborne jump. Native owns the one displacement. */
@Mixin(value = EnemyStep.class, remap = false)
public abstract class EnemyStepMixin {
    @Inject(method = "onInputChange", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$useEpicFightAirMovement(InputCommandEvent event, CallbackInfo ci) {
        if (CombatOwnership.isManagedSword(event.getEntity())
                && !ESAirMobility.allowJump(event, false)) ci.cancel();
    }

    @WrapOperation(method = "onInputChange", at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/ability/Untouchable;setUntouchable(Lnet/minecraft/world/entity/LivingEntity;I)V"),
            require = 1, allow = 1, remap = false)
    private void es$playConfirmedJump(LivingEntity entity, int ticks, Operation<Void> original) {
        if (!ESAirMobility.jumpConfirmed(entity, false)) original.call(entity, ticks);
    }
}
