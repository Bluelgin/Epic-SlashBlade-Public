package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.init.DefaultResources;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import yesman.epicfight.api.animation.AnimationPlayer;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.api.client.animation.property.TrailInfo;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.particle.EpicFightParticles;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.List;

/** Native EF Tachi underlay and authored Battojutsu dash trail for managed blades. */
public final class ESNativeTachiTrail {
    // Stock EF Diamond Tachi geometry only when an OBJ or Tool_R correction is unavailable.
    // Keep the native texture, clip timings, smoothing and lifetime.
    private static final Vec3 BASE = new Vec3(0, 0, -0.20);
    private static final Vec3 TIP = new Vec3(0, 0.40, -1.75);
    private static final ResourceLocation TEXTURE =
            new ResourceLocation("epicfight", "textures/particle/swing_trail.png");

    // The broad ESB ribbon follows the rendered blade's measured edge. Place
    // the native underlay just inside that span rather than on a second plane.
    private static final double NATIVE_NEAR_INSET = 0.08;
    private static final double NATIVE_TIP_INSET = 0.025;

    // EF's particle provider immediately hands the same instance to the world-trail
    // constructor. Identity, not equality, exempts that one trail from ribbon replacement.
    private static final ThreadLocal<WeakReference<TrailInfo>> PENDING = new ThreadLocal<>();

    private ESNativeTachiTrail() {}

    public static int stage(AssetAccessor<?> animation) {
        if (Animations.TACHI_AUTO1.equals(animation)) return 1;
        if (Animations.TACHI_AUTO2.equals(animation)) return 2;
        if (Animations.TACHI_AUTO3.equals(animation)) return 3;
        return 0;
    }

    // Observers may see the animation spawn packet before the blade's
    // next native Combo snapshot, notably the first A1 after drawing.
    private static boolean admitted(LivingEntityPatch<?> patch, AssetAccessor<?> animation) {
        if (patch == null || stage(animation) == 0 || !ESCoreMotionConfig.tachiSheathFusion()
                || !CombatOwnership.isManagedSword(patch.getOriginal())) return false;
        var combo = patch.getOriginal().getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getComboSeq()).orElse(null);
        if (combo == null || !"slashblade".equals(combo.getNamespace())) return false;
        String path = combo.getPath();
        return path.equals("none") || path.equals("standby") || path.matches("combo_a[123](_end[23]?)?");
    }

    static AnimationPlayer playback(LivingEntityPatch<?> patch) {
        for (var animation : List.of(Animations.TACHI_AUTO1, Animations.TACHI_AUTO2, Animations.TACHI_AUTO3)) {
            if (!admitted(patch, animation)) continue;
            var playback = patch.getAnimator().getPlayer(animation).orElse(null);
            if (playback != null && animation.equals(playback.getRealAnimation())) return playback;
        }
        return null;
    }

    public static TrailInfo prepare(TrailInfo source, LivingEntityPatch<?> patch,
                                    AssetAccessor<?> animation, boolean particle) {
        if (source == null || source.hand() != InteractionHand.MAIN_HAND
                || !"Tool_R".equals(source.joint())) return source;
        if (Animations.BATTOJUTSU_DASH.equals(animation) && patch != null
                && CombatOwnership.isManagedSword(patch.getOriginal())) {
            // Pinned EF authors the entire katana trail, but its type is normally
            // supplied by a native Uchigatana's skin. Fill that missing default
            // for ESB; do not refit the intentionally broad dash sweep like an A swing.
            var builder = source.unpackAsBuilder().type(EpicFightParticles.SWING_TRAIL.get()).updateInterval(1);
            if (particle && ESCoreMotionConfig.tintNativeEfTrails()) {
                var blade = patch.getOriginal().getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
                if (blade != null) {
                    int color = blade.getColorCode();
                    builder.r(((color >>> 16) & 255) / 255F).g(((color >>> 8) & 255) / 255F).b((color & 255) / 255F);
                }
            }
            return remember(builder.create(), particle);
        }
        if (!admitted(patch, animation)) return source;
        var builder = source.unpackAsBuilder().startPos(BASE).endPos(TIP)
                .type(EpicFightParticles.SWING_TRAIL.get()).texture(TEXTURE).interpolations(4)
                .lifetime(6).updateInterval(1);
        if (particle) {
            var stack = patch.getOriginal().getMainHandItem();
            var blade = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
            if (blade != null) {
                var modelId = blade.getModel().orElse(DefaultResources.resourceDefaultModel);
                var model = BladeModelManager.getInstance().getModel(modelId);
                var anchors = BladeModelCalibration.forModel(modelId, model);
                var renderer = SlashBladeBridgeItemRenderer.rendererFor(stack);
                if (anchors != null && renderer != null) {
                    var span = modelSpan(patch, renderer, anchors, blade.isBroken());
                    if (span != null) builder.startPos(span.near()).endPos(span.tip());
                }
                int sampled = anchors == null ? -1 : BladeTrailColor.sampledColor(model,
                        blade.getTexture().orElse(DefaultResources.resourceDefaultTexture), anchors, blade.isBroken());
                int rgb = sampled < 0 ? blade.getColorCode() & 0xFFFFFF : sampled;
                // A lighter native underlayer, without altering the primary ESB ribbon.
                builder.r(tone((rgb >>> 16) & 255)).g(tone((rgb >>> 8) & 255)).b(tone(rgb & 255));
            }
        }
        return remember(builder.create(), particle);
    }

    private static TrailInfo remember(TrailInfo result, boolean particle) {
        if (particle && result.playable()) PENDING.set(new WeakReference<>(result));
        return result;
    }

    static boolean battoPlaying(LivingEntityPatch<?> patch) {
        if (!CombatOwnership.isManagedSword(patch.getOriginal())) return false;
        var playback = patch.getAnimator().getPlayer(Animations.BATTOJUTSU_DASH).orElse(null);
        return playback != null && Animations.BATTOJUTSU_DASH.equals(playback.getRealAnimation());
    }

    private record Span(Vec3 near, Vec3 tip) {}

    private static Span modelSpan(LivingEntityPatch<?> patch, SlashBladeBridgeItemRenderer renderer,
                                  BladeModelCalibration.Anchors anchors, boolean broken) {
        var armature = patch.getArmature();
        var tool = patch.getParentJointOfHand(InteractionHand.MAIN_HAND);
        if (tool == null || !"Tool_R".equals(tool.getName())) return null;
        double tipX = broken ? anchors.brokenTipX() : anchors.tipX();
        double nearX = anchors.mouthX() + (tipX - anchors.mouthX()) * ESLegacyTrailClient.RIBBON_NEAR_FRACTION;
        if (nearX <= tipX) return null;

        // RenderItemBase composes the animated parent joint with its item-skin
        // correction. EF's trail particle already supplies the animated
        // Tool_R; substitute identity joints to read only the skin correction.
        // This also respects resource-pack rotations, translations and scales.
        var rest = new OpenMatrix4f[armature.getJointNumber()];
        Arrays.fill(rest, OpenMatrix4f.IDENTITY);
        var correction = renderer.getCorrectionMatrix(patch, InteractionHand.MAIN_HAND, rest);
        double scale = BladeDrawPose.OBJ_SCALE;
        Vec3 near = OpenMatrix4f.transform(correction,
                new Vec3(nearX * scale, anchors.gripY() * scale, anchors.gripZ() * scale));
        Vec3 tip = OpenMatrix4f.transform(correction,
                new Vec3(tipX * scale, anchors.gripY() * scale, anchors.gripZ() * scale));
        double span = near.distanceToSqr(tip);
        if (!Double.isFinite(span) || span < 0.08 * 0.08 || span > 8.0 * 8.0) return null;
        return new Span(near.lerp(tip, NATIVE_NEAR_INSET), tip.lerp(near, NATIVE_TIP_INSET));
    }

    public static boolean isPreparedParticle(TrailInfo info) {
        var reference = PENDING.get();
        if (reference == null || reference.get() != info) return false;
        PENDING.remove();
        return true;
    }

    private static float tone(int channel) {
        return 0.22F + 0.78F * channel / 255.0F;
    }
}
