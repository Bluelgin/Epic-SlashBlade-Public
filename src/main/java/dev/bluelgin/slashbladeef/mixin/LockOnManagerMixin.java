package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import mods.flammpfeil.slashblade.ability.LockOnManager;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** EF's target-lock and camera own battle mode; native sneak-lock owns mining mode. */
@Mixin(value = LockOnManager.class, remap = false)
public abstract class LockOnManagerMixin {
    @Inject(method = "onInputChange", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$useEpicFightTargetLock(InputCommandEvent event, CallbackInfo ci) {
        if (CombatOwnership.isManagedSword(event.getEntity())) ci.cancel();
    }
}
