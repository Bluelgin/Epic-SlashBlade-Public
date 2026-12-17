package dev.bluelgin.slashbladeef.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.client.ESCombatPresentation;
import mods.flammpfeil.slashblade.client.renderer.entity.JudgementCutRenderer;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = JudgementCutRenderer.class, remap = false)
public abstract class ESCutRendererMixin {
    @Inject(method = "render(Lmods/flammpfeil/slashblade/entity/EntityJudgementCut;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        at = @At("HEAD"), cancellable = true)
    private void esb$render(EntityJudgementCut entity, float yaw, float partial, PoseStack pose,
                            MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (ESCombatPresentation.cut(entity, partial)) ci.cancel();
    }
}
