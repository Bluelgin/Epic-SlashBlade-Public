package dev.bluelgin.slashbladeef.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.client.ESLegacyTrailClient;
import dev.bluelgin.slashbladeef.client.ESNativeTachiTrail;
import dev.bluelgin.slashbladeef.client.SlashBladeBridgeItemRenderer;
import net.minecraft.client.Camera;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.api.client.animation.property.TrailInfo;
import yesman.epicfight.client.particle.AbstractTrailParticle;
import yesman.epicfight.world.capabilities.entitypatch.EntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

/**
 * Opt-in EF CORE native trail tint; unlike Nightfall, this depends ONLY on EF.
 * Clone the per-particle TrailInfo, never modify shared animation metadata.
 */
@Mixin(value = AbstractTrailParticle.class, remap = false)
public abstract class ESCoreTrailTintMixin {
    @Shadow(remap = false) @Final @Mutable
    protected TrailInfo trailInfo;

    @Unique private boolean es$replacedByBasicRibbon;

    @Inject(method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;Lyesman/epicfight/world/capabilities/entitypatch/EntityPatch;Lyesman/epicfight/api/client/animation/property/TrailInfo;)V",
            at = @At("TAIL"), remap = false)
    private void es$coreWorldTrail(ClientLevel level, EntityPatch<?> patch,
                                   TrailInfo info, CallbackInfo ci) {
        if (ESNativeTachiTrail.isPreparedParticle(info)) return;
        if (patch instanceof LivingEntityPatch<?> living
                && SlashBladeBridgeItemRenderer.usesNativeLayer(living.getOriginal())) {
            var blade = living.getOriginal().getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
            es$replacedByBasicRibbon = blade != null && ESLegacyTrailClient.hasBasicRibbon(blade);
        }
        if (!es$replacedByBasicRibbon) es$color(patch);
    }

    @Inject(method = {"render", "m_5744_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void es$hideReplacedTrail(VertexConsumer vertices, Camera camera, float partialTick, CallbackInfo ci) {
        if (es$replacedByBasicRibbon) ci.cancel();
    }

    @Inject(method = "<init>(Lyesman/epicfight/world/capabilities/entitypatch/EntityPatch;Lyesman/epicfight/api/client/animation/property/TrailInfo;)V",
            at = @At("TAIL"), remap = false)
    private void es$corePreviewTrail(EntityPatch<?> patch, TrailInfo info, CallbackInfo ci) {
        es$color(patch);
    }

    private void es$color(EntityPatch<?> patch) {
        if (!ESCoreMotionConfig.tintNativeEfTrails() || patch == null
                || !(patch.getOriginal() instanceof LivingEntity owner)
                || !CombatOwnership.isManagedSword(owner)
                || !(owner.getMainHandItem().getItem() instanceof ItemSlashBlade)
                || trailInfo == null) return;
        ISlashBladeState state = owner.getMainHandItem()
                .getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) return;
        int rgb = state.getColorCode() & 0xFFFFFF;
        float r = ((rgb >>> 16) & 255) / 255.0F;
        float g = ((rgb >>> 8) & 255) / 255.0F;
        float b = (rgb & 255) / 255.0F;
        this.trailInfo = this.trailInfo.unpackAsBuilder().r(r).g(g).b(b).create();
        ((Particle)(Object)this).setColor(r, g, b);
    }
}
