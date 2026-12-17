package dev.bluelgin.slashbladeef.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESComboCatalog;
import dev.bluelgin.slashbladeef.config.ESLegacyTrailConfig;
import mods.flammpfeil.slashblade.client.renderer.entity.SlashEffectRenderer;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Visual replacement only. For native complex fallback attacks, preserve the
 * underlying Resharped entity and ALL its damage/knockback logic. Hide only
 * the modern slash mesh when an ES blade-bone trail is being rendered.
 *
 * Native mode, other weapons and NATIVE_ART states are never hidden.
 */
@Mixin(value = SlashEffectRenderer.class, remap = false)
public abstract class ESLegacySlashEffectRendererMixin {
    @Inject(method = "render(Lmods/flammpfeil/slashblade/entity/EntitySlashEffect;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void es$hideModernComplexMeleeMesh(EntitySlashEffect effect,
            float yaw, float partialTicks, PoseStack matrices,
            MultiBufferSource buffers, int light, CallbackInfo ci) {
        if (!ESLegacyTrailConfig.hideNative()
                || !(effect.getShooter() instanceof LivingEntity user)
                || !CombatOwnership.isManagedSword(user)) return;
        var current = user.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getComboSeq()).orElse(null);
        if (ESComboCatalog.role(current) == ESComboCatalog.Role.NATIVE_COMPLEX) {
            ci.cancel();
        }
    }
}
