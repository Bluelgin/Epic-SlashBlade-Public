package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import mods.flammpfeil.slashblade.ability.Untouchable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.entity.living.LivingEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Native "untouchable" is a damage-event cancellation and can make EF dodges
 * invulnerable without their own timing. Leave its stored capability intact;
 * EF mode uses EF evasion/parry instead of a second invulnerability engine.
 */
@Mixin(value = Untouchable.class, remap = false)
public abstract class UntouchableMixin {
    @Inject(method = "doUntouchable", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$noExtraIFrames(LivingEntity self, Entity other,
                                              CallbackInfoReturnable<Boolean> cir) {
        if (CombatOwnership.isManagedSword(self)) cir.setReturnValue(false);
    }

    @Inject(method = "onPlayerJump", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$noFreeJumpIFrames(LivingEvent.LivingJumpEvent event, CallbackInfo ci) {
        if (CombatOwnership.isManagedSword(event.getEntity())) ci.cancel();
    }
}
