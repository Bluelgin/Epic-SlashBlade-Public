package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESNativePlayback;
import dev.bluelgin.slashbladeef.combat.ESNativePropMotion;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.init.DefaultResources;
import mods.flammpfeil.slashblade.item.SwordType;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/** Projects the installed holder onto the same two EF tool bones that were rendered. */
final class ESNativeEquipmentClient {
    private static final float OBJ = BladeDrawPose.OBJ_SCALE;
    private static final float HALF_PI = (float) (Math.PI / 2);
    private static final Quaternionf FITTED_HEMISPHERE =
            new Quaternionf().rotationY((float) Math.toRadians(82)).rotateZ((float) Math.toRadians(8));
    record Projection(ESNativePlayback playback, boolean exposed) {}

    private ESNativeEquipmentClient() {}

    static Projection apply(Matrix4f blade, Matrix4f sheath, LivingEntityPatch<?> patch,
                            OpenMatrix4f[] poses, ItemStack stack, ISlashBladeState item,
                            float partial, boolean explicitTransform) {
        if (explicitTransform || !(patch instanceof PlayerPatch<?> player)
                || CombatOwnership.isGuardActive(player)
                || SwordType.from(stack).contains(SwordType.NOSCABBARD)
                || !(patch.getArmature() instanceof HumanoidArmature rig)) return null;
        var play = ESNativePlayback.find(patch, partial);
        if (play == null) return null;
        var model = item.getModel().orElse(DefaultResources.resourceDefaultModel);
        // Do not apply the stock MMD holder to an unrelated OBJ, explicit
        // renderer correction, or a blade-only addon.
        if (!DefaultResources.resourceDefaultModel.equals(model)) return null;
        var anchors = BladeModelCalibration.forModel(model, BladeModelManager.getInstance().getModel(model));
        if (anchors == null || !anchors.hasSheath() || anchors.travel(item.isBroken()) * OBJ < .08F
                || anchors.travel(item.isBroken()) * OBJ > 2.6F) return null;
        int tool = rig.toolL.getId(), hand = rig.handL.getId(), torso = rig.torso.getId();
        if (!valid(poses, tool) || !valid(poses, hand) || !valid(poses, torso)) return null;

        var grip = new Vector3f(anchors.gripX(), anchors.gripY(), anchors.gripZ()).mul(OBJ);
        var left = OpenMatrix4f.exportToMojangMatrix(poses[tool]).rotateY(HALF_PI).translate(new Vector3f(grip).negate());
        if (!left.isFinite()) return null;
        var source = play.standby() ? null : ESNativePropMotion.sample(play.sourceFrame());
        if (!play.standby() && source == null) return null;
        float waist = Mth.clamp(play.waistWeight(), 0F, 1F);
        if (source != null && !source.seated()) waist = 0F;
        if (!Float.isFinite(waist)) return null;
        if (play.standby() || waist > 0) {
            var fitted = new Matrix4f();
            BladeDrawPose.orientSheath(fitted, rig, poses, anchors);
            if (!fitted.isFinite()) return null;
            Quaternionf seam = play.waistGuide();
            if (play.standby() || waist >= 1) left.set(fitted);
            else if (seam != null && seam.isFinite()) {
                // The fixed seam heading is baked against the armature; the
                // moving left wrist position still locates the measured grip.
                var heading = new Quaternionf(seam).rotateY(HALF_PI);
                joinWaist(left, fitted, grip, heading, waist);
            }
        }
        if (play.standby()) {
            sheath.set(left);
            blade.set(left);
            return new Projection(play, false);
        }

        var right = new Matrix4f(blade).translate(-anchors.handleX() * OBJ,
                -anchors.handleY() * OBJ, -anchors.handleZ() * OBJ);
        if (!right.isFinite()) return null;
        float release = BladeDrawPose.smooth(.014F, .55F, source.separation());
        var held = new Matrix4f(left);
        if (!source.seated()) {
            held.mul(source.relative());
            // Only during physical unseating/insertion is the installed
            // two-prop relation used. A drawn grip belongs to Tool_R.
            if (release >= 1F) held.set(right);
            else if (release > 0F) BladeDrawPose.blend(held, right, release);
        }
        if (!held.isFinite()) return null;
        sheath.set(left);
        blade.set(held);
        return new Projection(play, release >= .98F && waist == 0F && !play.linked());
    }

    private static boolean valid(OpenMatrix4f[] poses, int joint) {
        return joint >= 0 && joint < poses.length && poses[joint] != null;
    }

    /** A fixed hemisphere interpolation; JOML's per-frame shortest-path
     * slerp would choose a different arc if the live wrist reaches 180°. */
    static void joinWaist(Matrix4f moving, Matrix4f fitted, Vector3f grip, Quaternionf heading, float weight) {
        if (weight <= 0) return;
        if (weight >= 1) {
            moving.set(fitted);
            return;
        }
        Vector3f hand = moving.transformPosition(grip, new Vector3f())
                .lerp(fitted.transformPosition(grip, new Vector3f()), weight);
        Quaternionf target = fitted.getNormalizedRotation(new Quaternionf());
        orientSign(heading, FITTED_HEMISPHERE);
        orientSign(target, FITTED_HEMISPHERE);
        Quaternionf q = new Quaternionf(
                Mth.lerp(weight, heading.x, target.x), Mth.lerp(weight, heading.y, target.y),
                Mth.lerp(weight, heading.z, target.z), Mth.lerp(weight, heading.w, target.w)).normalize();
        moving.translationRotate(hand, q).translate(new Vector3f(grip).negate());
    }

    private static void orientSign(Quaternionf value, Quaternionf reference) {
        if (value.x * reference.x + value.y * reference.y + value.z * reference.z + value.w * reference.w < 0)
            value.set(-value.x, -value.y, -value.z, -value.w);
    }
}
