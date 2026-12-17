package dev.bluelgin.slashbladeef.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.client.ESGuardVisualClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.model.Armature;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.client.renderer.FirstPersonRenderer;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;

/** First-person rendering builds its own matrices and skips PrepareModelEvent. */
@Mixin(value = FirstPersonRenderer.class, remap = false)
abstract class ESGuardFirstPersonMixin {
    @Redirect(method = "render(Lnet/minecraft/client/player/LocalPlayer;"
            + "Lyesman/epicfight/client/world/capabilites/entitypatch/player/LocalPlayerPatch;"
            + "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;Lcom/mojang/blaze3d/vertex/PoseStack;IF)V",
            at = @At(value = "INVOKE", target = "Lyesman/epicfight/api/model/Armature;getPoseAsTransformMatrix"
                    + "(Lyesman/epicfight/api/animation/Pose;Z)[Lyesman/epicfight/api/utils/math/OpenMatrix4f;"),
            require = 2)
    private OpenMatrix4f[] es$prepareGuardArm(Armature armature, Pose pose, boolean applyOrigin,
            LocalPlayer player, LocalPlayerPatch patch, LivingEntityRenderer<?, ?> renderer,
            MultiBufferSource buffer, PoseStack matrices, int light, float partialTicks) {
        OpenMatrix4f[] rendered = armature.getPoseAsTransformMatrix(pose, applyOrigin);
        ESGuardVisualClient.prepareArm(patch, rendered, partialTicks, true);
        return rendered;
    }
}
