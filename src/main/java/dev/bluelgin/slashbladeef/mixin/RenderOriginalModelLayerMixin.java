package dev.bluelgin.slashbladeef.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.client.SlashBladeBridgeItemRenderer;
import mods.flammpfeil.slashblade.client.renderer.layers.LayerMainBlade;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.client.renderer.patched.layer.RenderOriginalModelLayer;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

@Mixin(value = RenderOriginalModelLayer.class, remap = false)
public abstract class RenderOriginalModelLayerMixin {
    @Inject(method = "renderLayer", at = @At("HEAD"), cancellable = true)
    private void sbef$skipDuplicateBladeLayer(LivingEntityPatch<?> patch, LivingEntity entity,
            RenderLayer<?, ?> layer, PoseStack matrices, MultiBufferSource buffers, int light,
            OpenMatrix4f[] poses, float bob, float yaw, float pitch, float partialTicks, CallbackInfo ci) {
        if (layer instanceof LayerMainBlade<?, ?> && SlashBladeBridgeItemRenderer.usesNativeLayer(entity)) {
            ci.cancel();
        }
    }
}
