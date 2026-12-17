package dev.bluelgin.slashbladeef.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.bluelgin.slashbladeef.client.ESNativeTachiTrail;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.client.animation.property.TrailInfo;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.List;

/** Complete the Tachi clip entry before EF's native playable/particle dispatch check. */
@Mixin(value = StaticAnimation.class, remap = false)
public abstract class ESNativeTachiTrailStartMixin {
    @ModifyExpressionValue(method = "lambda$begin$6", at = @At(value = "INVOKE",
            target = "Ljava/util/Iterator;next()Ljava/lang/Object;"), remap = false)
    private Object es$tachiTrailStyle(Object original, LivingEntityPatch<?> patch, List<TrailInfo> entries) {
        return ESNativeTachiTrail.prepare((TrailInfo) original, patch,
                ((StaticAnimation) (Object) this).getAccessor(), false);
    }
}
