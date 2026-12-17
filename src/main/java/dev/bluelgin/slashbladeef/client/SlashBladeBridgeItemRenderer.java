package dev.bluelgin.slashbladeef.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.client.renderer.layers.LayerMainBlade;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.item.SwordType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import yesman.epicfight.api.client.animation.property.TrailInfo;
import yesman.epicfight.api.utils.math.MathUtils;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.client.ClientEngine;
import yesman.epicfight.client.renderer.patched.item.RenderItemBase;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/**
 * Supplies EF hand poses to the native SlashBlade rendering layer.
 */
public final class SlashBladeBridgeItemRenderer extends RenderItemBase {
    private static final ThreadLocal<Attachments> ATTACHMENTS = new ThreadLocal<>();
    private static final int BLADE_YAW = -90;
    private static final int SHEATH_YAW = 90;
    private LayerMainBlade<LivingEntity, EntityModel<LivingEntity>> bladeLayer;
    private final boolean customSheathTransform;
    private final boolean customBladeTransform;
    private final boolean generatedCoreTrail;

    private record Attachment(Matrix4f pose, Matrix3f normal) {}
    private record Attachments(Attachment blade, Attachment sheath) {}

    public SlashBladeBridgeItemRenderer(JsonElement config) {
        super(withBladeAxis(config));
        // Respect addon-supplied trail metadata, even when ESB experiments are off.
        generatedCoreTrail = !config.getAsJsonObject().has("trail");
        customBladeTransform = config.getAsJsonObject().has("transforms")
                && config.getAsJsonObject().getAsJsonObject("transforms").has("mainhand");
        customSheathTransform = config.getAsJsonObject().has("transforms")
                && config.getAsJsonObject().getAsJsonObject("transforms").has("offhand");
    }

    @Override
    public TrailInfo trailInfo() {
        // Auto-generated native EF trail metadata is opt-in. Explicit addon
        // trail metadata must keep its original behavior by default.
        return generatedCoreTrail && !ESCoreMotionConfig.tintNativeEfTrails()
                ? null : super.trailInfo();
    }

    /**
     * EF's JSON renderer supports per-bone correction transforms. Supply our
     * OBJ axis correction for addon fallback renderers and common base items,
     * but honor custom transforms already provided by addon JSON.
     */
    private static JsonElement withBladeAxis(JsonElement original) {
        JsonObject obj = original.getAsJsonObject().deepCopy();
        JsonObject transforms = obj.has("transforms")
                ? obj.getAsJsonObject("transforms") : new JsonObject();

        if (!transforms.has("mainhand")) {
            JsonObject right = new JsonObject();
            right.add("Tool_R", yawTransform(BLADE_YAW));
            right.add("Tool_L", yawTransform(BLADE_YAW));
            transforms.add("mainhand", right);
        }
        if (!transforms.has("offhand")) {
            JsonObject left = new JsonObject();
            // The sheath opening faces the draw hand in the offhand pose.
            left.add("Tool_L", yawTransform(SHEATH_YAW));
            left.add("Tool_R", yawTransform(SHEATH_YAW));
            transforms.add("offhand", left);
        }
        obj.add("transforms", transforms);
        if (!obj.has("trail")) {
            // Native EF 1.20.1 Uchigatana item-skin trail shape (client only).
            // Actual particle emission still requires an EF animation trail event.
            JsonObject trail = new JsonObject();
            JsonArray color = new JsonArray();
            color.add(255); color.add(255); color.add(255);
            trail.add("color", color);
            JsonArray start = new JsonArray();
            start.add(0.0); start.add(0.0); start.add(-0.2);
            trail.add("begin_pos", start);
            JsonArray end = new JsonArray();
            end.add(0.0); end.add(-0.22); end.add(-1.25);
            trail.add("end_pos", end);
            trail.addProperty("lifetime", 3);
            trail.addProperty("interpolations", 6);
            trail.addProperty("texture_path", "epicfight:textures/particle/swing_trail.png");
            trail.addProperty("particle_type", "epicfight:swing_trail");
            obj.add("trail", trail);
        }
        return obj;
    }

    private static JsonObject yawTransform(int yaw) {
        JsonObject transform = new JsonObject();
        JsonArray rotation = new JsonArray();
        rotation.add(0);
        rotation.add(yaw);
        rotation.add(0);
        transform.add("rotation", rotation);
        return transform;
    }

    @Override
    public void renderItemInHand(ItemStack stack, LivingEntityPatch<?> patch,
                                 InteractionHand hand, OpenMatrix4f[] poses,
                                 MultiBufferSource buffer, PoseStack matrices,
                                 int light, float partialTicks) {
        LivingEntity entity = patch.getOriginal();
        var state = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (hand != InteractionHand.MAIN_HAND || stack != entity.getMainHandItem()
                || !CombatOwnership.isManagedSword(entity) || state == null) {
            super.renderItemInHand(stack, patch, hand, poses, buffer, matrices, light, partialTicks);
            return;
        }
        Matrix4f blade = OpenMatrix4f.exportToMojangMatrix(
                getCorrectionMatrix(patch, InteractionHand.MAIN_HAND, poses));
        Matrix4f sheath = OpenMatrix4f.exportToMojangMatrix(
                getCorrectionMatrix(patch, InteractionHand.OFF_HAND, poses));
        Matrix4f heldBlade = new Matrix4f(blade);
        var nativeMotion = ESNativeEquipmentClient.apply(blade, sheath, patch, poses, stack, state,
                partialTicks, customBladeTransform || customSheathTransform);
        if (nativeMotion == null) {
            boolean sheathing = false;
            boolean tachiFusion = ESCoreMotionConfig.sheathPresentationEnabled();
            if ((tachiFusion || !customSheathTransform)
                    && !SwordType.from(stack).contains(SwordType.NOSCABBARD)) {
                sheathing = BladeDrawPose.adjust(blade, sheath, patch, poses, state, partialTicks,
                        tachiFusion, customSheathTransform);
            }
            sheathing |= ESArtsChargeClient.adjustBlade(blade, heldBlade, sheath, patch, poses, state, partialTicks);
            if (ESGuardVisualClient.useHeldBlade(patch, sheathing)) blade.set(heldBlade);
            ESLegacyTrailClient.begin(entity, patch, stack, state, matrices, partialTicks);
        } else {
            ESLegacyTrailClient.beginConverted(entity, patch, stack, state, matrices, partialTicks, nativeMotion);
        }
        Attachments previous = ATTACHMENTS.get();
        ATTACHMENTS.set(new Attachments(
                attachment(matrices, blade), attachment(matrices, sheath)));
        try (var wavePose=ESWavePoseClient.begin(entity,stack,state,matrices,partialTicks)) {
            nativeLayer(entity).render(matrices, buffer, light, entity,
                    0, 0, partialTicks, 0, 0, 0);
        } finally {
            ESLegacyTrailClient.end(matrices, buffer);
            if (previous == null) ATTACHMENTS.remove();
            else ATTACHMENTS.set(previous);
        }
        if (entity instanceof net.minecraft.world.entity.player.Player player)
            ESWaveBladeLight.render(player, matrices, buffer, partialTicks);
        ESArtsChargeClient.renderGlow(blade, sheath, patch, state, matrices, buffer, partialTicks);
    }

    private static Attachment attachment(PoseStack matrices, Matrix4f transform) {
        matrices.pushPose();
        try {
            MathUtils.mulStack(matrices, OpenMatrix4f.importFromMojangMatrix(transform));
            return new Attachment(new Matrix4f(matrices.last().pose()), new Matrix3f(matrices.last().normal()));
        } finally {
            matrices.popPose();
        }
    }

    @SuppressWarnings("unchecked")
    private LayerMainBlade<LivingEntity, EntityModel<LivingEntity>> nativeLayer(LivingEntity entity) {
        if (bladeLayer == null) {
            var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
            bladeLayer = new LayerMainBlade<>((RenderLayerParent<LivingEntity, EntityModel<LivingEntity>>) renderer);
        }
        return bladeLayer;
    }

    public static boolean usesNativeLayer(LivingEntity entity) {
        return CombatOwnership.isManagedSword(entity)
                && entity.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).isPresent()
                && rendererFor(entity.getMainHandItem()) != null;
    }

    static SlashBladeBridgeItemRenderer rendererFor(ItemStack stack) {
        return ClientEngine.getInstance().renderEngine.getItemRenderer(stack)
                instanceof SlashBladeBridgeItemRenderer renderer ? renderer : null;
    }

    Matrix4f chargeSheath(PlayerPatch<?> player, HumanoidArmature armature,
                          OpenMatrix4f[] poses, BladeModelCalibration.Anchors anchors) {
        if (customSheathTransform) {
            return OpenMatrix4f.exportToMojangMatrix(getCorrectionMatrix(player, InteractionHand.OFF_HAND, poses));
        }
        Matrix4f sheath = new Matrix4f();
        BladeDrawPose.orientSheath(sheath, armature, poses, anchors);
        return sheath;
    }

    public static void attach(PoseStack matrices, InteractionHand hand, double nativeScale) {
        Attachments attachments = ATTACHMENTS.get();
        if (attachments == null) return;
        Attachment source = hand == InteractionHand.MAIN_HAND ? attachments.blade() : attachments.sheath();
        matrices.last().pose().set(source.pose());
        matrices.last().normal().set(source.normal());
        matrices.scale((float) nativeScale, (float) nativeScale, (float) nativeScale);
        if (hand == InteractionHand.MAIN_HAND) {
            ESLegacyTrailClient.capture(matrices);
            ESWavePoseClient.capture(matrices);
        }
    }
}
