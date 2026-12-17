package dev.bluelgin.slashbladeef.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.client.ESCombatPresentation;
import mods.flammpfeil.slashblade.client.renderer.entity.SummonedSwordRenderer;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SummonedSwordRenderer.class, remap = false)
public abstract class ESSwordRendererMixin {
    @Inject(method = "render(Lmods/flammpfeil/slashblade/entity/EntityAbstractSummonedSword;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        at = @At("HEAD"), cancellable = false)
    private void esb$render(EntityAbstractSummonedSword entity, float yaw, float partial, PoseStack pose,
                            MultiBufferSource buffers, int light, CallbackInfo ci) {
        ESCombatPresentation.sword(entity, partial);
    }
}
