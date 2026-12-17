package dev.bluelgin.slashbladeef.combat;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.model.armature.HumanoidArmature;

/**
 * Hand-authored blocking for the first draw/return phrase. Coordinates
 * belong to EF's rig, not to imported game animation. The lower body has
 * its own intent; don't turn or move the entity in order to plant a foot.
 */
final class ESGroundStaging {
    private ESGroundStaging() {}
    private static final float RAD = (float) Math.PI / 180;
    // End of EF's shin, after the auxiliary "Knee" deformation joint.
    private static final float SOLE = .37472F;

    static boolean applies(ESGroundScore score, boolean drawn) {
        return drawn || score == ESGroundScore.A2 || score == ESGroundScore.C || score == ESGroundScore.C_END;
    }

    static void shape(ESGroundScore s, boolean drawn, float t, HumanoidArmature rig, Pose pose) {
        if (drawn) {
            float preload = pulse(t, 0, .039F, .055F, .074F);
            float release = pulse(t, .27F, .34F, .41F, .63F);
            acting(rig, pose, -16 * preload + 15 * release, 17 * preload - 12 * release, 12 * preload);
            // Hands meet by the left hip before the existing renderer aligns
            // the blade to the mouth; no new hit or draw state is emitted.
            float grip = 1 - ease(t, .035F, .074F);
            hands(rig, pose, -.18F, 1.00F, -.13F, -.02F, 1.04F, -.21F, grip);
        } else if (s == ESGroundScore.A2) {
            float wind = pulse(t, 0, .035F, .055F, .074F);
            float hang = pulse(t, .27F, .33F, .52F, .66F);
            acting(rig, pose, 13 * wind - 20 * hang, -14 * wind + 15 * hang, 7 * wind + 7 * hang);
        } else if (s == ESGroundScore.C) {
            float coil = pulse(t, 0, .028F, .045F, .074F);
            float land = pulse(t, .255F, .37F, .64F, 1.60F);
            acting(rig, pose, -14 * coil + 18 * land, 16 * coil - 14 * land, 16 * coil + 8 * land);
        } else if (s == ESGroundScore.C_END) {
            float prepare = ease(t, .02F, .16F);
            float seat = ease(t, .29F, .45F);
            float relax = 1 - ease(t, .45F, .66F);
            float lift = pulse(t, .045F, .215F, .27F, .45F);
            acting(rig, pose, -14 * lift, 13 * lift, 7 * lift);
            // Opening hand moves less than the sword hand. Lift -> hold ->
            // press, not both hands turning towards idle on the same beat.
            hands(rig, pose, -.21F, .95F + .11F * lift, -.13F,
                    .13F - .24F * seat, .98F + .51F * lift, -.18F - .12F * lift, prepare * relax);
        }
        // Support foot fixes the lower body through a strike while the
        // established upper-body and Tool_R tracks remain untouched there.
        if (s != ESGroundScore.C_END) {
            boolean leftLead = drawn || s == ESGroundScore.C;
            float lock = pulse(t, .0F, .075F, .30F, drawn ? .53F : .54F);
            sole(rig, pose, leftLead, -.22F, lock);
            sole(rig, pose, !leftLead, .13F, .70F * lock);
        }

    }

    static float sheathPitch(float t) {
        return .38F * pulse(t, .07F, .23F, .29F, .45F);
    }

    private static void acting(HumanoidArmature r, Pose p, float hip, float shoulder, float lean) {
        // Rotate torso against pelvis while keeping the eyes forward.
        p.get(r.rootJoint.getName()).rotation().rotateY(hip * RAD);
        p.get(r.torso.getName()).rotation().rotateX(lean * .52F * RAD).rotateY(-.66F * hip * RAD);
        p.get(r.chest.getName()).rotation().rotateX(lean * .48F * RAD).rotateY(shoulder * RAD);
        p.get(r.head.getName()).rotation().rotateY(-(.34F * hip + shoulder) * RAD).rotateX(-lean * .8F * RAD);
    }

    private static void sole(HumanoidArmature r, Pose p, boolean left, float z, float weight) {
        if (weight <= 0) return;
        Joint hip = left ? r.thighL : r.thighR, shin = left ? r.legL : r.legR;
        aim(r, p, hip, shin, SOLE, new Vector3f(left ? -.20F : .20F, .023F, z),
                new Vector3f(0, 0, -1), weight);
    }

    private static void hands(HumanoidArmature r, Pose p, float lx, float ly, float lz,
                              float rx, float ry, float rz, float weight) {
        if (weight <= 0) return;
        aim(r, p, r.armL, r.handL, .21F, new Vector3f(lx, ly, lz), new Vector3f(-1, -1, 0), weight);
        aim(r, p, r.armR, r.handR, .272858F, new Vector3f(rx, ry, rz), new Vector3f(1, -1, 0), weight);
    }

    /** A two-segment visual constraint resolved once for each authored key. */
    private static void aim(HumanoidArmature rig, Pose pose, Joint upper, Joint lower, float length,
                            Vector3f target, Vector3f pole, float weight) {
        var a = bind(rig, pose, upper);
        var b = bind(rig, pose, lower);
        Vector3f root = a.getTranslation(new Vector3f());
        Vector3f hinge = b.getTranslation(new Vector3f());
        Vector3f tip = b.transformPosition(0, length, 0, new Vector3f());
        target = new Vector3f(tip).lerp(target, weight);
        Vector3f axis = new Vector3f(target).sub(root);
        float distance = axis.length();
        float first = root.distance(hinge), second = hinge.distance(tip);
        if (!Float.isFinite(distance) || distance < .001F || first < .001F || second < .001F) return;
        axis.div(distance);
        distance = Math.min(first + second - .001F, Math.max(Math.abs(first - second) + .001F, distance));
        pole.fma(-pole.dot(axis), axis);
        if (pole.lengthSquared() < .001F) return;
        pole.normalize();
        // Retain the old bend plane when releasing the constraint, even
        // when the support ankle has barely moved. No one-frame knee flip.
        Vector3f oldPole = new Vector3f(hinge).sub(root);
        oldPole.fma(-oldPole.dot(axis), axis);
        if (oldPole.lengthSquared() > .00001F && weight < 1) {
            oldPole.normalize();
            float bendAngle = (float) Math.atan2(axis.dot(oldPole.cross(pole, new Vector3f())), oldPole.dot(pole));
            new Quaternionf().rotationAxis(bendAngle * weight, axis).transform(oldPole, pole);
        }
        float along = (distance * distance + first * first - second * second) / (2 * distance);
        float bend = (float) Math.sqrt(Math.max(0, first * first - along * along));
        Vector3f nextHinge = new Vector3f(root).fma(along, axis).fma(bend, pole);
        orient(pose, upper, a, hinge.sub(root), nextHinge.sub(root));
        b = bind(rig, pose, lower);
        Vector3f joint = b.getTranslation(new Vector3f());
        orient(pose, lower, b, b.transformDirection(0, 1, 0, new Vector3f()),
                root.fma(distance, axis).sub(joint));
    }

    private static Matrix4f bind(HumanoidArmature rig, Pose pose, Joint joint) {
        var m = rig.getBoundTransformFor(pose, joint);
        // Avoid EF's shared upload buffer while asset baking can be parallel.
        return new Matrix4f(m.m00, m.m01, m.m02, m.m03, m.m10, m.m11, m.m12, m.m13,
                m.m20, m.m21, m.m22, m.m23, m.m30, m.m31, m.m32, m.m33);
    }

    private static void orient(Pose pose, Joint joint, Matrix4f world, Vector3f old, Vector3f next) {
        var inverse = world.getNormalizedRotation(new Quaternionf()).invert();
        inverse.transform(old).normalize();
        inverse.transform(next).normalize();
        // EF's joint matrix encodes the inverse of the stored quaternion.
        // To append a local matrix delta, prepend its inverse to the key.
        var correction = new Quaternionf().rotationTo(old, next).conjugate();
        pose.get(joint.getName()).rotation().premul(correction).normalize();
    }

    private static float ease(float t, float from, float to) {
        float u = Math.max(0, Math.min(1, (t - from) / (to - from)));
        return u * u * (3 - 2 * u);
    }

    private static float pulse(float t, float begin, float peak, float hold, float end) {
        return ease(t, begin, peak) * (1 - ease(t, hold, end));
    }
}
