package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESBasicSwordMotions;
import dev.bluelgin.slashbladeef.combat.ESBladeMotions;
import dev.bluelgin.slashbladeef.combat.ESBranchMotions;
import dev.bluelgin.slashbladeef.combat.ESCoreArtMotions;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.init.DefaultResources;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.item.SwordType;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.types.LinkAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.api.client.animation.ClientAnimator;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/** Render-only left-hand brace for the managed Tachi A1–A3 chain and native Tachi guard. */
final class ESTachiGripClient {
    // Match BladeDrawPose's calibrated palm point on the EF forearm joint.
    private static final float PALM_FROM_ELBOW = 0.21F;
    private static final float EPSILON = 0.001F;
    private static final Map<HumanoidArmature, Support> SUPPORT = new WeakHashMap<>();

    private record Support(WeakReference<AnimationClip> clip, OpenMatrix4f[] pose,
                           Matrix4f forearmAtHip, Vector3f elbowAtHip) {}

    private ESTachiGripClient() {}

    static void prepare(PlayerPatch<?> player, HumanoidArmature armature, OpenMatrix4f[] poses,
                        float partialTicks) {
        float weight = braceWeight(player, partialTicks);
        if (weight > 0.0F) apply(armature, poses, weight);
    }

    static float braceWeight(PlayerPatch<?> player, float partialTicks) {
        var entity = player.getOriginal();
        if (!ESCoreMotionConfig.tachiSheathFusion() || !entity.isAlive() || entity.isPassenger()
                || !(player.getAnimator() instanceof ClientAnimator animator)
                || !CombatOwnership.isManagedSword(entity)) return 0.0F;
        // Actual native guard animation takes priority over stale lower layers.
        if (ESGuardVisualClient.tachiGuardPresentation(player)) return hasScabbard(player) ? 1.0F : 0.0F;
        if (!entity.onGround() || entity.isUsingItem() || player.getEntityState().hurt()
                || CombatOwnership.isGuardActive(player) || player.isHoldingAny()) return 0.0F;

        var stock = animator.baseLayer.animationPlayer;
        var animation = stock.getRealAnimation();
        boolean tachi = isTachi(animation);
        float weight = 1.0F;
        if (!tachi) {
            // Only the natural hold/locomotion link inherits a short grip fade.
            // Draw, dash, air and all SA start with their unmodified pose.
            if (!isHoldOrLocomotion(animation)
                    || !(stock.getAnimation().get() instanceof LinkAnimation link)
                    || !isTachi(link.getFromAnimation())) return 0.0F;
            float age = Mth.lerp(partialTicks, stock.getPrevElapsedTime(), stock.getElapsedTime());
            weight = 1.0F - BladeDrawPose.smooth(0.0F, link.getTotalTime(), age);
            animation = link.getFromAnimation().get().getRealAnimation();
        }
        if (weight <= 0.0F || !Float.isFinite(weight)
                || ESTachiSheathClient.insertionAge(entity, partialTicks) >= 0.0F
                || ESBasicSwordMotions.drawTime(player, partialTicks) >= 0.0F
                || ESBladeMotions.isPlaying(player) || ESCoreArtMotions.isPlaying(player)
                || ESBranchMotions.isPlaying(player)) return 0.0F;

        return admitted(player, animation) && hasScabbard(player) ? weight : 0.0F;
    }

    private static boolean hasScabbard(PlayerPatch<?> player) {
        var entity = player.getOriginal();
        var stack = entity.getMainHandItem();
        if (SwordType.from(stack).contains(SwordType.NOSCABBARD)
                || !SlashBladeBridgeItemRenderer.usesNativeLayer(entity)) return false;
        var blade = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (blade == null) return false;
        var modelId = blade.getModel().orElse(DefaultResources.resourceDefaultModel);
        var anchors = BladeModelCalibration.forModel(modelId, BladeModelManager.getInstance().getModel(modelId));
        return anchors != null && anchors.hasSheath();
    }

    private static boolean isTachi(AssetAccessor<?> animation) {
        return Animations.TACHI_AUTO1.equals(animation) || Animations.TACHI_AUTO2.equals(animation)
                || Animations.TACHI_AUTO3.equals(animation);
    }

    private static boolean isHoldOrLocomotion(AssetAccessor<?> animation) {
        return Animations.BIPED_HOLD_UCHIGATANA.equals(animation) || Animations.BIPED_IDLE.equals(animation)
                || Animations.BIPED_WALK_UCHIGATANA.equals(animation) || Animations.BIPED_WALK.equals(animation)
                || Animations.BIPED_RUN_UCHIGATANA.equals(animation) || Animations.BIPED_RUN.equals(animation);
    }

    private static boolean admitted(PlayerPatch<?> player, AssetAccessor<?> animation) {
        if (ESBasicSwordMotions.matchesTachiGroundAsset(player, animation)) return true;
        // The base animation packet can arrive before the next Combo snapshot (notably a remote A1).
        // Never extend this tolerance to a known special chain or a third-party combo.
        var combo = player.getOriginal().getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getComboSeq()).orElse(null);
        return combo != null && "slashblade".equals(combo.getNamespace())
                && ("standby".equals(combo.getPath()) || "none".equals(combo.getPath()));
    }

    static void apply(HumanoidArmature armature, OpenMatrix4f[] poses, float weight) {
        if (!has(poses, armature.rootJoint) || !has(poses, armature.chest)
                || !has(poses, armature.armL) || !has(poses, armature.handL)
                || !hasBranch(poses, armature.shoulderL)) return;
        var hold = Animations.BIPED_HOLD_UCHIGATANA.get();
        AnimationClip clip = hold.getAnimationClip();
        Support support = SUPPORT.get(armature);
        if (support == null || support.clip.get() != clip) {
            var sample = armature.getPoseAsTransformMatrix(hold.getRawPose(0), false);
            if (!hasBranch(sample, armature.shoulderL) || !has(sample, armature.chest)
                    || !has(sample, armature.rootJoint)) return;
            Matrix4f center = matrix(sample, armature.rootJoint).invert();
            Matrix4f forearm = matrix(sample, armature.handL);
            Vector3f elbowAtHip = center.transformPosition(forearm.getTranslation(new Vector3f()));
            support = new Support(new WeakReference<>(clip), sample, new Matrix4f(center).mul(forearm), elbowAtHip);
            SUPPORT.put(armature, support);
        }

        Matrix4f chest = matrix(poses, armature.chest);
        OpenMatrix4f[] target = weight < 1.0F ? poses.clone() : poses;
        // Keep the shoulder connected to the real moving chest. Its lower links
        // then drive the palm toward the stock hold grip relative to the pelvis,
        // not the winding-up arm or the chest's much larger attack yaw.
        ESArtsChargeClient.blendArm(armature.shoulderL, target, support.pose, chest,
                matrix(support.pose, armature.chest), chest, 1.0F);
        Matrix4f hip = matrix(poses, armature.rootJoint);
        aimArm(armature, target, new Matrix4f(hip).mul(support.forearmAtHip),
                hip.transformPosition(support.elbowAtHip, new Vector3f()));
        if (weight < 1.0F) {
            ESArtsChargeClient.blendArm(armature.shoulderL, poses, target, chest, chest, chest, weight);
        }
    }

    private static void aimArm(HumanoidArmature armature, OpenMatrix4f[] pose, Matrix4f holdForearm,
                               Vector3f elbowHint) {
        Matrix4f forearm = matrix(pose, armature.handL);
        Vector3f shoulder = matrix(pose, armature.armL).getTranslation(new Vector3f());
        Vector3f elbow = forearm.getTranslation(new Vector3f());
        Vector3f currentPalm = palm(forearm);
        Vector3f targetPalm = palm(holdForearm);
        Vector3f upper = new Vector3f(elbow).sub(shoulder);
        float upperLength = upper.length();
        float forearmLength = currentPalm.distance(elbow);
        Vector3f axis = targetPalm.sub(shoulder, new Vector3f());
        float rawDistance = axis.length();
        if (!Float.isFinite(rawDistance) || !Float.isFinite(upperLength) || !Float.isFinite(forearmLength)
                || rawDistance < EPSILON || upperLength < EPSILON || forearmLength < EPSILON) return;

        axis.div(rawDistance);
        float distance = Mth.clamp(rawDistance, Math.abs(upperLength - forearmLength) + EPSILON,
                upperLength + forearmLength - EPSILON);
        Vector3f bend = elbowHint.sub(shoulder);
        bend.fma(-bend.dot(axis), axis);
        if (bend.lengthSquared() < EPSILON * EPSILON) {
            bend.set(upper).fma(-upper.dot(axis), axis);
            if (bend.lengthSquared() < EPSILON * EPSILON) return;
        }
        bend.normalize();
        float along = (upperLength * upperLength + distance * distance - forearmLength * forearmLength)
                / (2.0F * distance);
        float offset = Mth.sqrt(Math.max(0.0F, upperLength * upperLength - along * along));
        Vector3f aimedUpper = new Vector3f(axis).mul(along).fma(offset, bend);
        ESGuardVisualClient.rotateBranch(pose, armature.armL, shoulder,
                new Quaternionf().rotationTo(upper.normalize(), aimedUpper.normalize()));

        forearm = matrix(pose, armature.handL);
        elbow = forearm.getTranslation(elbow);
        Vector3f aim = new Vector3f(shoulder).fma(distance, axis).sub(elbow).normalize();
        Quaternionf desired = holdForearm.getNormalizedRotation(new Quaternionf());
        Vector3f desiredAxis = desired.transform(new Vector3f(0, 1, 0));
        Quaternionf rotate = new Quaternionf().rotationTo(desiredAxis, aim).mul(desired)
                .mul(forearm.getNormalizedRotation(new Quaternionf()).invert());
        // Tool_L belongs to this branch too: authored custom offhand corrections
        // still follow the same hand, rather than being replaced or world-pinned.
        ESGuardVisualClient.rotateBranch(pose, armature.handL, elbow, rotate);
    }

    private static Vector3f palm(Matrix4f forearm) {
        return forearm.transformPosition(0, PALM_FROM_ELBOW, 0, new Vector3f());
    }

    private static Matrix4f matrix(OpenMatrix4f[] poses, Joint joint) {
        return OpenMatrix4f.exportToMojangMatrix(poses[joint.getId()]);
    }

    private static boolean has(OpenMatrix4f[] poses, Joint joint) {
        return joint != null && joint.getId() >= 0 && joint.getId() < poses.length && poses[joint.getId()] != null;
    }

    private static boolean hasBranch(OpenMatrix4f[] poses, Joint joint) {
        if (!has(poses, joint)) return false;
        for (Joint child : joint.getSubJoints()) {
            if (!hasBranch(poses, child)) return false;
        }
        return true;
    }
}
