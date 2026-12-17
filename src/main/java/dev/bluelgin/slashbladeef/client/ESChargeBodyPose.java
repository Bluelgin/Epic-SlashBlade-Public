package dev.bluelgin.slashbladeef.client;

import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.model.armature.HumanoidArmature;

/** Model-space support pose. Never moves the entity, camera or collision box. */
final class ESChargeBodyPose {
    // EF's biped has no ankle joint: the sole is the end of the lower-leg bone.
    private static final float SHIN_LENGTH = 0.375F;

    private ESChargeBodyPose() {}

    static void apply(HumanoidArmature arm, OpenMatrix4f[] poses, float age,
                      int first, int second, int full, float weight, float moving,
                      float grounded, boolean deep) {
        float establish = BladeDrawPose.smooth(0, first, age);
        float gather = BladeDrawPose.smooth(first, second, age);
        float contain = BladeDrawPose.smooth(second, full, age);
        float load = (0.18F * establish + 0.36F * gather + 0.46F * contain) * weight;
        float support = load * grounded;
        Vector3f left = sole(poses, arm.legL);
        Vector3f right = sole(poses, arm.legR);
        Vector3f center = new Vector3f(left).add(right).mul(0.5F);
        // Keep the incoming walk's lift and phase, with a smaller stride. At rest
        // establish a modest stagger instead of sliding the feet every frame.
        float stance = establish * weight * grounded * (1 - moving);
        left.add(-0.025F * stance, 0, -0.085F * stance);
        right.add(0.025F * stance, 0, 0.085F * stance);
        left.z = Mth.lerp(0.25F * moving * support, left.z, center.z);
        right.z = Mth.lerp(0.25F * moving * support, right.z, center.z);

        Vector3f pelvis = position(poses, arm.rootJoint);
        float drop = (deep ? 0.30F : 0.22F) * support;
        // Slightly relax the sink while stepping, without standing back up.
        drop *= 1 - 0.20F * moving;
        Matrix4f sink = new Matrix4f().translation(0, -drop, 0.045F * support)
                .translate(pelvis).rotateY(-0.09F * support).translate(new Vector3f(pelvis).negate());
        ESGuardVisualClient.transformBranch(poses, arm.rootJoint, sink);

        Quaternionf head = matrix(poses, arm.head).getUnnormalizedRotation(new Quaternionf());
        rotate(poses, arm.torso, new Quaternionf().rotateX(-0.16F * load).rotateY(0.16F * load));
        float breath = age >= full ? Mth.sin((age - full) * 0.18F) * 0.006F : 0;
        float impact = age >= full && age < full + 3
                ? Mth.sin((age - full) * Mth.PI / 3) * 0.018F : 0;
        rotate(poses, arm.chest, new Quaternionf().rotateX((-0.035F + breath - impact) * load)
                .rotateY(0.06F * load));
        // Keep the incoming aim, rather than tipping the face into the floor.
        Quaternionf after = matrix(poses, arm.head).getUnnormalizedRotation(new Quaternionf());
        rotate(poses, arm.head, new Quaternionf(head).mul(after.invert()));
        if (support > 0) {
            solveLeg(poses, arm.thighL, arm.legL, left, SHIN_LENGTH);
            solveLeg(poses, arm.thighR, arm.legR, right, SHIN_LENGTH);
        }
    }

    private static void solveLeg(OpenMatrix4f[] poses, Joint thigh, Joint shin, Vector3f target, float lower) {
        Vector3f hip = position(poses, thigh);
        Vector3f knee = position(poses, shin);
        Vector3f upper = new Vector3f(knee).sub(hip);
        float length = upper.length();
        Vector3f axis = new Vector3f(target).sub(hip);
        float distance = axis.length();
        if (length < 0.001F || distance < 0.001F) return;
        axis.div(distance);
        distance = Mth.clamp(distance, Math.abs(length - lower) + 0.001F, length + lower - 0.001F);
        // Knees bend forward. Preserve a small lateral component from the walk.
        Vector3f bend = new Vector3f(0, 0, -1).fma(-axis.z * -1, axis);
        if (bend.lengthSquared() < 0.001F) bend.set(1, 0, 0).fma(-axis.x, axis);
        bend.normalize();
        float along = (length * length + distance * distance - lower * lower) / (2 * distance);
        float height = Mth.sqrt(Math.max(0, length * length - along * along));
        Vector3f newUpper = new Vector3f(axis).mul(along).fma(height, bend);
        ESGuardVisualClient.rotateBranch(poses, thigh, hip,
                new Quaternionf().rotationTo(upper.normalize(), new Vector3f(newUpper).normalize()));
        Vector3f newKnee = position(poses, shin);
        Vector3f direction = new Vector3f(target).sub(newKnee).normalize();
        Vector3f current = matrix(poses, shin).transformDirection(0, 1, 0, new Vector3f()).normalize();
        ESGuardVisualClient.rotateBranch(poses, shin, newKnee, new Quaternionf().rotationTo(current, direction));
    }

    static Vector3f sole(OpenMatrix4f[] poses, Joint shin) {
        return matrix(poses, shin).transformPosition(0, SHIN_LENGTH, 0, new Vector3f());
    }

    private static void rotate(OpenMatrix4f[] poses, Joint joint, Quaternionf rotation) {
        ESGuardVisualClient.rotateBranch(poses, joint, position(poses, joint), rotation);
    }

    private static Vector3f position(OpenMatrix4f[] poses, Joint joint) {
        return matrix(poses, joint).getTranslation(new Vector3f());
    }

    private static Matrix4f matrix(OpenMatrix4f[] poses, Joint joint) {
        return OpenMatrix4f.exportToMojangMatrix(poses[joint.getId()]);
    }
}
