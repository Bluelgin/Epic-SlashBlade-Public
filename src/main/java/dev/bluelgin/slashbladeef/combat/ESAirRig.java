package dev.bluelgin.slashbladeef.combat;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.model.armature.HumanoidArmature;

import java.util.ArrayList;
import java.util.List;

/**
 * Original pose scores on the installed EF biped. The Yamato-derived sword
 * silhouette is hand keyed; standalone native mobility uses local EF anchor
 * poses for the skeleton. No external tracks, Coord or animation events.
 */
final class ESAirRig {
    private static final float DEG = (float) (Math.PI / 180.0);
    private ESAirRig() {}

    // Time is relative to this clip (seconds). Anchor time is in EF source
    // seconds. Signed knee chooses which leg folds and which trails behind.
    private record Key(float time, AnimationAccessor<? extends StaticAnimation> anchor, float at,
                       float lean, float turn, float bank, float knee, float arc) {}

    private static Key k(float time, AnimationAccessor<? extends StaticAnimation> anchor, float at,
                         int lean, int turn, int bank, int knee, int arc) {
        return new Key(time, anchor, at, lean, turn, bank, knee, arc);
    }

    private static Key[] keys(ESAirCadence beat) {
        var jump = Animations.BIPED_JUMP;
        var ready = Animations.BIPED_HOLD_UCHIGATANA;
        float end = beat.duration;
        return switch (beat) {
            case ENEMY_STEP, KICK_JUMP, TRICK_UP -> {
                int fold = beat == ESAirCadence.ENEMY_STEP ? 34 : beat == ESAirCadence.KICK_JUMP ? -38 : 19;
                int turn = beat == ESAirCadence.KICK_JUMP ? -27 : 14;
                yield new Key[] {
                        k(0, jump, .01F, 17, -turn, -5, fold, -6),
                        k(.10F, jump, .13F, -9, turn, 11, -fold / 2, 17),
                        k(end, jump, .30F, -2, turn / 2, 4, -fold / 3, 4)};
            }
            case TRICK_DOWN -> new Key[] {
                    k(0, jump, .23F, 13, -16, -12, -22, -7),
                    k(.11F, Animations.BIPED_LANDING, .08F, 11, 11, 7, -14, 14),
                    k(end, ready, .12F, 4, 4, 1, 0, 2)};
            case AIR_TRICK, STEP_FRONT, STEP_BACK, STEP_LEFT, STEP_RIGHT -> {
                var step = switch (beat) {
                    case STEP_LEFT -> Animations.BIPED_STEP_LEFT;
                    case STEP_RIGHT -> Animations.BIPED_STEP_RIGHT;
                    case STEP_BACK -> Animations.BIPED_STEP_BACKWARD;
                    default -> Animations.BIPED_STEP_FORWARD;
                };
                int turn = beat == ESAirCadence.STEP_RIGHT ? -14 : 14;
                yield new Key[] {
                        k(0, step, 0, 5, -turn, 0, 0, -4),
                        k(.13F, step, .15F, 10, turn, turn / 2, beat == ESAirCadence.AIR_TRICK ? 28 : 0, 8),
                        k(end, step, .34F, 0, 0, 0, 0, 2)};
            }
            // Sword phrases have their own fully authored poses.
            default -> throw new IllegalArgumentException("No anchored mobility pose for " + beat);
        };
    }

    private record Frame(float time, Pose pose) {}

    static AnimationClip bake(ESAirCadence beat) {
        var rig = Armatures.BIPED.get();
        var joints = List.of(rig.rootJoint, rig.torso, rig.chest, rig.head,
                rig.shoulderR, rig.armR, rig.handR, rig.elbowR, rig.toolR,
                rig.shoulderL, rig.armL, rig.handL, rig.elbowL,
                rig.thighR, rig.legR, rig.kneeR, rig.thighL, rig.legL, rig.kneeL);
        List<Frame> frames = new ArrayList<>();
        var authored = ESAirSwordScore.keys(beat);
        if (authored != null) {
            for (var key : authored) frames.add(new Frame(key.time(), swordPose(rig, joints, key.shape())));
        } else {
            for (var key : keys(beat)) {
                var pose = new Pose();
                for (var joint : joints) pose.putJointData(joint.getName(), pose(key, rig, joint));
                frames.add(new Frame(key.time, pose));
            }
        }
        var clip = new AnimationClip();
        for (var joint : joints) {
            List<Keyframe> track = new ArrayList<>(frames.size());
            for (var frame : frames)
                track.add(new Keyframe(frame.time, frame.pose.get(joint.getName())));
            clip.addJointTransform(joint.getName(), new TransformSheet(track));
        }
        clip.setClipTime(beat.duration);
        clip.setBaked();
        return clip;
    }

    /**
     * Bake each authored posture in the installed biped rig. The two arm
     * segments retain their true lengths. In particular, the hilt cannot be
     * translated beyond the wrist; solver targets are only guides for rotation.
     * There is no per-tick IK and no root motion track.
     */
    private static Pose swordPose(HumanoidArmature rig, List<Joint> joints, ESAirSwordScore.Shape frame) {
        Pose pose = new Pose();
        var steady = Animations.BIPED_HOLD_UCHIGATANA.get().getAnimationClip();
        for (var joint : joints) {
            boolean sheathArm = joint == rig.shoulderL || joint == rig.armL
                    || joint == rig.handL || joint == rig.elbowL;
            var transform = sheathArm ? steady.getJointTransform(joint.getName()) : null;
            pose.putJointData(joint.getName(), transform == null ? JointTransform.empty()
                    : transform.getInterpolatedTransform(0).copy());
        }

        JointTransform root = pose.get(rig.rootJoint.getName());
        root.translation().x = root.translation().z = 0.0F;
        root.translation().y = frame.height() - rig.rootJoint.getLocalTransform().m31;
        // Bank in character space so the B branch turns the body, not its facing/input.
        root.rotation().rotationY(frame.yaw() * DEG).rotateZ(frame.bank() * DEG).conjugate();
        rotation(pose, rig.torso).rotateX(-frame.lean() * DEG * .65F)
                .rotateY(frame.bank() * DEG * -.26F).conjugate();
        rotation(pose, rig.chest).rotateX(-frame.lean() * DEG * .35F).conjugate();
        rotation(pose, rig.head).rotateX(frame.lean() * DEG * .48F)
                .rotateZ(-frame.bank() * DEG * .43F).conjugate();

        leg(pose, rig.thighR, rig.legR, rig.kneeR, frame.thighR(), frame.bendR(), -7);
        leg(pose, rig.thighL, rig.legL, rig.kneeL, frame.thighL(), frame.bendL(), 7);
        swordArm(rig, pose, frame.blade());
        return pose;
    }

    private static void leg(Pose pose, Joint thigh, Joint shin, Joint knee, int lift, int bend, int spread) {
        rotation(pose, thigh).rotateX(lift * DEG).rotateZ(spread * DEG).conjugate();
        rotation(pose, shin).rotateX(-bend * DEG).conjugate();
        rotation(pose, knee).rotateX(-bend * DEG * .44F).conjugate();
    }

    private static void swordArm(HumanoidArmature rig, Pose pose, ESAirSwordScore.Blade blade) {
        var boundRoot = boundRotation(rig, pose, rig.rootJoint);
        Vector3f start = position(rig, pose, rig.armR);
        Vector3f reach = boundRoot.transform(new Vector3f(blade.side(), blade.up(), -blade.forward()));
        Vector3f upper = localOrigin(rig.handR);
        Vector3f lower = localOrigin(rig.toolR);
        float one = upper.length();
        float two = lower.length();
        float length = Math.max(Math.abs(one - two) + .002F, Math.min(reach.length(), one + two - .002F));
        Vector3f line = reach.normalize();
        // Elbow stays on the outside of the shoulder, even on the cross-body cuts.
        Vector3f pole = boundRoot.transform(new Vector3f(1, -.65F, .19F));
        if (pole.fma(-pole.dot(line), line).lengthSquared() < .0001F) {
            boundRoot.transform(pole.set(0, 1, 0));
            pole.fma(-pole.dot(line), line);
        }
        pole.normalize();
        float shoulderToBend = (one * one - two * two + length * length) / (2 * length);
        float bend = (float) Math.sqrt(Math.max(0, one * one - shoulderToBend * shoulderToBend));
        Vector3f upperAim = new Vector3f(line).mul(shoulderToBend).fma(bend, pole);
        aim(rig, pose, rig.armR, upper, upperAim);

        Vector3f grip = new Vector3f(start).fma(length, line);
        Vector3f lowerAim = grip.sub(position(rig, pose, rig.handR));
        aim(rig, pose, rig.handR, lower, lowerAim);

        float az = blade.azimuth() * DEG;
        float el = blade.elevation() * DEG;
        float horizontal = (float) Math.cos(el);
        var tip = boundRoot.transform(new Vector3f((float) Math.sin(az) * horizontal,
                (float) Math.sin(el), -(float) Math.cos(az) * horizontal));
        // Resharped's stock skin correction and EF's Tachi collider both
        // point along Tool_R local -Z. Rotate the edge with the moving wrist.
        aim(rig, pose, rig.toolR, new Vector3f(0, 0, -1), tip);
    }

    private static void aim(HumanoidArmature rig, Pose pose, Joint joint, Vector3f local, Vector3f direction) {
        var target = boundRotation(rig, pose, joint).transformInverse(direction).normalize();
        // JointTransform's quaternion is inverse to the active rotation in
        // the exported, column-vector matrix. Compose that inverse on the left.
        rotation(pose, joint).premul(new Quaternionf().rotationTo(local.normalize(), target).conjugate()).normalize();
    }

    private static Quaternionf boundRotation(HumanoidArmature rig, Pose pose, Joint joint) {
        return OpenMatrix4f.exportToMojangMatrix(rig.getBoundTransformFor(pose, joint))
                .getNormalizedRotation(new Quaternionf()).normalize();
    }

    private static Quaternionf rotation(Pose pose, Joint joint) {
        return pose.get(joint.getName()).rotation();
    }

    private static Vector3f position(HumanoidArmature rig, Pose pose, Joint joint) {
        var matrix = rig.getBoundTransformFor(pose, joint);
        return new Vector3f(matrix.m30, matrix.m31, matrix.m32);
    }

    private static Vector3f localOrigin(Joint joint) {
        var matrix = joint.getLocalTransform();
        return new Vector3f(matrix.m30, matrix.m31, matrix.m32);
    }

    private static JointTransform pose(Key key, HumanoidArmature rig, Joint joint) {
        boolean offHand = joint == rig.armL || joint == rig.shoulderL || joint == rig.handL || joint == rig.elbowL;
        // The scabbard stays at the hip, even when a source anchor is two-handed.
        var anchor = offHand ? Animations.BIPED_HOLD_UCHIGATANA : key.anchor;
        var clip = anchor.get().getAnimationClip();
        var sheet = clip.getJointTransform(joint.getName());
        JointTransform transform = sheet == null ? JointTransform.empty()
                : sheet.getInterpolatedTransform(Math.min(key.at, clip.getClipTime())).copy();
        var rotation = transform.rotation();
        if (joint == rig.rootJoint) {
            // Preserve the body's vertical crouch, but never carry an anchor's
            // travel into links, recovery poses or a sampled contact frame.
            transform.translation().x = transform.translation().z = 0.0F;
            rotation.rotateY(key.turn * DEG * .35F).rotateZ(key.bank * DEG);
        } else if (joint == rig.torso) rotation.rotateX(key.lean * DEG).rotateY(key.turn * DEG * .65F);
        else if (joint == rig.head) rotation.rotateY(-key.turn * DEG * .50F).rotateX(-key.lean * DEG * .60F);
        else if (joint == rig.armR) rotation.rotateZ(key.arc * DEG * .60F);
        else if (joint == rig.handR) rotation.rotateX(key.arc * DEG * .40F);
        else if (joint == rig.armL) rotation.rotateY(-key.turn * DEG * .40F);
        else if (joint == rig.thighR) rotation.rotateX(key.knee * DEG);
        else if (joint == rig.thighL) rotation.rotateX(-key.knee * DEG);
        else if (joint == rig.legR) rotation.rotateX(-Math.max(0, key.knee) * DEG * .8F);
        else if (joint == rig.legL) rotation.rotateX(Math.min(0, key.knee) * DEG * .8F);
        return transform;
    }
}
