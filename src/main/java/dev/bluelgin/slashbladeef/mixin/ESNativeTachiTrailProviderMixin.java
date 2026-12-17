package dev.bluelgin.slashbladeef.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.bluelgin.slashbladeef.client.ESNativeTachiTrail;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.client.animation.property.TrailInfo;
import yesman.epicfight.client.particle.AnimationTrailParticle;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

/** The EF provider reloads the original metadata; apply the same style and sample the current blade. */
@Mixin(value = AnimationTrailParticle.Provider.class, remap = false)
public abstract class ESNativeTachiTrailProviderMixin {
    @ModifyExpressionValue(method = "createParticle", at = @At(value = "INVOKE", target =
            "Lyesman/epicfight/world/capabilities/entitypatch/EntityDecorations;getModifiedTrailInfo(Lyesman/epicfight/api/client/animation/property/TrailInfo;Lyesman/epicfight/world/capabilities/item/CapabilityItem;)Lyesman/epicfight/api/client/animation/property/TrailInfo;"), remap = false)
    private TrailInfo es$tachiTrailColor(TrailInfo original, @Local LivingEntityPatch<?> patch,
                                        @Local AnimationAccessor<?> animation) {
        return ESNativeTachiTrail.prepare(original, patch, animation, true);
    }
}
