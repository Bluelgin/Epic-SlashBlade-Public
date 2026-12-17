package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESBasicSwordMotions;
import yesman.epicfight.gameasset.ColliderPreset;
import dev.bluelgin.slashbladeef.geometry.BladeGeometryProfiles;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import yesman.epicfight.api.collider.Collider;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

/**
 * Only intercept EF's *default weapon collider* lookup. Attack phases with an
 * explicit collider (Battojutsu, boss skills, add-on EF attack definitions)
 * never call this lookup and retain their bespoke collision shapes.
 */
@Mixin(value = LivingEntityPatch.class, remap = false)
public abstract class LivingEntityPatchColliderMixin {
    @Inject(method = "getColliderMatching", at = @At("RETURN"), cancellable = true, remap = false)
    private void sb_ef_bridge$bladeCollider(InteractionHand hand, CallbackInfoReturnable<Collider> cir) {
        if (hand != InteractionHand.MAIN_HAND) return;
        var patch = (LivingEntityPatch<?>)(Object)this;
        LivingEntity living = patch.getOriginal();
        if (!CombatOwnership.isManagedSword(living)) return;
        if (ESBasicSwordMotions.isTachiGround(patch)) {
            cir.setReturnValue(ColliderPreset.TACHI);
            return;
        }
        Collider adapted = BladeGeometryProfiles.match(living.getMainHandItem());
        if (adapted != null) cir.setReturnValue(adapted);
    }
}
