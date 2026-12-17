package dev.bluelgin.slashbladeef.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.client.SlashBladeBridgeItemRenderer;
import jp.nyatla.nymmd.MmdMotionPlayerGL2;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.client.renderer.layers.LayerMainBlade;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LayerMainBlade.class, remap = false)
public abstract class LayerMainBladeMixin {
    private static final String DRAW_GROUP =
            "Lmods/flammpfeil/slashblade/client/renderer/util/BladeRenderState;renderOverrided"
            + "(Lnet/minecraft/world/item/ItemStack;"
            + "Lmods/flammpfeil/slashblade/client/renderer/model/obj/WavefrontObject;"
            + "Ljava/lang/String;Lnet/minecraft/resources/ResourceLocation;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V";

    @Inject(method = "lambda$render$4", at = @At(value = "INVOKE", target = DRAW_GROUP, ordinal = 0))
    private void sbef$attachBlade(ISlashBladeState state, LivingEntity entity, float partialTicks,
            PoseStack matrices, float offset, double motionScale, double nativeScale,
            ItemStack stack, MultiBufferSource buffers, int light, MmdMotionPlayerGL2 motion, CallbackInfo ci) {
        SlashBladeBridgeItemRenderer.attach(matrices, InteractionHand.MAIN_HAND, nativeScale);
    }

    @Inject(method = "lambda$render$4", at = @At(value = "INVOKE", target = DRAW_GROUP, ordinal = 1))
    private void sbef$attachSheath(ISlashBladeState state, LivingEntity entity, float partialTicks,
            PoseStack matrices, float offset, double motionScale, double nativeScale,
            ItemStack stack, MultiBufferSource buffers, int light, MmdMotionPlayerGL2 motion, CallbackInfo ci) {
        SlashBladeBridgeItemRenderer.attach(matrices, InteractionHand.OFF_HAND, nativeScale);
    }
}
