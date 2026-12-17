package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import mods.flammpfeil.slashblade.ability.Guard;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Epic Fight owns guard, parry, stamina and guard-break resolution in battle mode. */
@Mixin(value = Guard.class, remap = false)
public abstract class GuardMixin {
    @Inject(method = "onLivingAttack", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$noSecondGuard(LivingAttackEvent event, CallbackInfo ci) {
        if (CombatOwnership.isManagedSword(event.getEntity())) ci.cancel();
    }
}
