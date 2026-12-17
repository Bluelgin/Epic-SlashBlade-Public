package dev.bluelgin.slashbladeef.combat;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.model.armature.HumanoidArmature;

import java.util.ArrayList;
import java.util.List;

/**
 * Hand-keyed body study of a compact iaijutsu draw on the EF biped.
 * One pose and attachment score, in the existing native stages' ticks. Feet
 * move only in pose space; there is no root travel, hit, event or time change.
 */
final class ESJudgementChoreography {
    private static final float DEG = (float) (Math.PI / 180.0);
    // EF's forearms end at the held item after the Hand joint (elbow pivot).
    private static final float RIGHT_PALM = .26F;
    private static final float LEFT_PALM = .21F;
    private static final float SOLE = .375F;
    private static final float LEAN_SPLIT = .67F;
    private static final float UNSCORED = -1F;

    private ESJudgementChoreography() {}

    /** Palms are in model space relative to the current hip; +X is right, -Z forward. */
    private record Reach(float x, float y, float z) {
        Vector3f from(Vector3f hip) { return new Vector3f(hip).add(x, y, z); }
    }

    /**
     * Sink/lean, counter-turn, gate and draw palms, right grip roll, pitch at the
     * scabbard, then signed foot stagger. The off hand is always a gate, never
     * another striking hand. Shapes are chosen per action, not EF swing retimes.
     */
    private enum Shape {
        QUIET       (.022F,  2,  -5, -.29F,.24F,-.16F,  .18F,.30F,-.23F,   0,  0, .09F),
        GATHER      (.066F,  7,  10, -.31F,.25F,-.17F, -.17F,.28F,-.24F, -15,  1, .15F),
        COILED      (.075F,  8,  15, -.27F,.28F,-.15F, -.17F,.31F,-.25F, -20,  1, .15F),
        UNLATCH     (.076F,  7,  15, -.33F,.24F,-.07F, -.14F,.27F,-.27F, -19,  0, .15F),
        CLEAR       (.093F,  7,   1, -.35F,.22F, .05F,  .24F,.28F,-.39F,  -4,  0, .15F),
        LEVEL       (.089F,  6, -22, -.36F,.20F, .06F,  .49F,.34F,-.28F,  18,  0, .15F),
        STILL       (.052F,  2, -12, -.33F,.23F, .03F,  .47F,.27F,-.25F,  11,  4, .15F),
        RETURN      (.037F,  0,  -5, -.29F,.28F,-.14F,  .31F,.36F,-.28F,   0,  8, .15F),
        GUIDE       (.033F,  2,   4, -.25F,.30F,-.22F,  .23F,.60F,-.34F, -11, 37, .15F),
        TIP         (.032F,  2,   5, -.24F,.32F,-.22F,  .01F,.76F,-.32F, -25, 54, .15F),
        CLICK       (.032F,  1,   5, -.24F,.31F,-.21F, -.18F,.40F,-.25F, -26, 52, .15F),
        SETTLE      (.023F,  0,   0, -.27F,.25F,-.15F, -.20F,.30F,-.24F, -22,  9, .09F),

        AIR_CLOSED  (.039F,  4,  11, -.26F,.30F,-.22F, -.15F,.36F,-.32F, -17, -4, .14F),
        AIR_CLEAR   (.045F,  7,  -1, -.35F,.26F,-.10F,  .22F,.29F,-.42F,  -2, -3, .14F),
        AIR_OPEN    (.038F,  9, -18, -.36F,.25F,-.04F,  .46F,.24F,-.36F,  12, -4, .14F),
        AIR_STILL   (.027F,  3, -10, -.31F,.26F,-.14F,  .36F,.28F,-.31F,   7,  4, .13F),
        AIR_RETURN  (.026F,  1,  -4, -.28F,.32F,-.21F,  .21F,.39F,-.30F,  -3, 13, .10F),
        AIR_TIP     (.025F,  2,   2, -.25F,.33F,-.21F, -.01F,.70F,-.32F, -21, 47, .10F),

        JUST_CLOSED (.073F,  9,  12, -.28F,.29F,-.15F, -.17F,.32F,-.235F,-25,  0, .14F),
        JUST_CLEAR  (.080F,  7,   1, -.37F,.22F,-.04F,  .28F,.28F,-.36F,  -7,  0, .14F),
        JUST_OPEN   (.077F,  4, -16, -.37F,.21F,-.01F,  .46F,.30F,-.27F,  12, -1, .14F),
        JUST_STOP   (.063F,  2, -11, -.34F,.24F,-.07F,  .42F,.28F,-.25F,   7,  3, .14F),
        JUST_RETURN (.037F,  1,  -5, -.29F,.28F,-.15F,  .30F,.33F,-.30F,   2,  8, .14F),

        SUPER_LOW   (.238F, 24,  26, -.29F,.24F,-.09F, -.20F,.24F,-.21F, -30, -9, .28F),
        SUPER_COIL  (.246F, 26,  31, -.32F,.21F,-.08F, -.18F,.22F,-.24F, -32, -9, .28F),
        SUPER_FLASH (.202F, 15,  -2, -.39F,.20F, .07F,  .29F,.37F,-.40F,  -5, -7, .28F),
        SUPER_OPEN  (.184F,  8, -33, -.40F,.21F, .10F,  .54F,.41F,-.33F,  20, -5, .28F),
        SUPER_REFORM(.098F,  4,  -7, -.32F,.26F,-.06F,  .34F,.39F,-.27F,  12,  5, .20F);

        final float sink, lean, turn, wrist, pitch, stagger;
        final Reach gate, grip;

        Shape(float sink, float lean, float turn, float lx, float ly, float lz,
              float rx, float ry, float rz, float wrist, float pitch, float stagger) {
            this.sink = sink;
            this.lean = lean;
            this.turn = turn;
            this.gate = new Reach(lx, ly, lz);
            this.grip = new Reach(rx, ry, rz);
            this.wrist = wrist;
            this.pitch = pitch;
            this.stagger = stagger;
        }
    }

    private record Key(float tick, Shape shape, float draw, float seat) {}

    private static Key hold(float t, Shape shape) { return draw(t, shape, 0); }
    private static Key body(float t, Shape shape) { return new Key(t, shape, UNSCORED, UNSCORED); }
    private static Key draw(float t, Shape shape, float draw) { return new Key(t, shape, draw, UNSCORED); }
    private static Key seat(float t, Shape shape, float seat) { return new Key(t, shape, UNSCORED, seat); }

    private static final List<Key> GROUND_READY = List.of(hold(0, Shape.QUIET),
            hold(3, Shape.GATHER), hold(7, Shape.COILED), hold(16, Shape.COILED));
    private static final List<Key> GROUND_DRAW = List.of(draw(0, Shape.COILED, 0),
            draw(.42F, Shape.UNLATCH, .016F), draw(1.12F, Shape.CLEAR, .055F),
            draw(1.82F, Shape.LEVEL, .095F), draw(3.6F, Shape.LEVEL, .095F),
            draw(6.6F, Shape.STILL, .095F), draw(9, Shape.RETURN, .095F));
    private static final List<Key> AIR_DRAW = List.of(draw(0, Shape.AIR_CLOSED, 0),
            draw(.84F, Shape.AIR_CLEAR, .055F), draw(1.54F, Shape.AIR_OPEN, .095F),
            draw(2.9F, Shape.AIR_OPEN, .095F), draw(5.2F, Shape.AIR_STILL, .095F),
            draw(7, Shape.AIR_RETURN, .095F));
    private static final List<Key> JUST_DRAW = List.of(draw(0, Shape.JUST_CLOSED, 0),
            draw(.29F, Shape.JUST_CLOSED, .018F), draw(.84F, Shape.JUST_CLEAR, .055F),
            draw(1.30F, Shape.JUST_OPEN, .095F), draw(2.1F, Shape.JUST_OPEN, .095F),
            draw(4, Shape.JUST_STOP, .095F));
    private static final List<Key> JUST_EASE = List.of(body(0, Shape.JUST_STOP),
            body(2.4F, Shape.JUST_STOP), body(5, Shape.JUST_RETURN));
    private static final List<Key> SUPER = List.of(draw(0, Shape.SUPER_LOW, 0),
            draw(.32F, Shape.SUPER_COIL, .012F), draw(.86F, Shape.SUPER_FLASH, .055F),
            draw(1.48F, Shape.SUPER_OPEN, .095F), draw(2.14F, Shape.SUPER_OPEN, .095F),
            draw(3.3F, Shape.SUPER_REFORM, .095F), draw(4, Shape.RETURN, .095F));

    private static final List<Key> GROUND_SEAT = List.of(seat(0, Shape.RETURN, 0),
            seat(4.2F, Shape.GUIDE, .18F), seat(7.2F, Shape.TIP, .29F),
            seat(9.8F, Shape.TIP, .29F), seat(12.1F, Shape.CLICK, .45F),
            seat(14.7F, Shape.CLICK, .45F), seat(17.2F, Shape.SETTLE, .45F),
            seat(20.1F, Shape.SETTLE, .20F), seat(23, Shape.QUIET, 0));
    private static final List<Key> AIR_SEAT = List.of(seat(0, Shape.AIR_RETURN, 0),
            seat(3.6F, Shape.AIR_TIP, .20F), seat(6, Shape.AIR_TIP, .29F),
            seat(8.6F, Shape.TIP, .29F), seat(11.8F, Shape.CLICK, .45F),
            seat(14.7F, Shape.CLICK, .45F), seat(18.2F, Shape.SETTLE, .45F),
            seat(20.8F, Shape.SETTLE, .18F), seat(23, Shape.QUIET, 0));
    private static final List<Key> JUST_SEAT = List.of(seat(0, Shape.JUST_RETURN, 0),
            seat(3.4F, Shape.GUIDE, .21F), seat(6.2F, Shape.TIP, .29F),
            seat(9.8F, Shape.TIP, .29F), seat(11.4F, Shape.CLICK, .45F),
            seat(14.7F, Shape.CLICK, .45F), seat(17.2F, Shape.SETTLE, .45F),
            seat(20.1F, Shape.SETTLE, .20F), seat(23, Shape.QUIET, 0));

    private static List<Key> keys(ESNativeArtStage stage) {
        return switch (stage) {
            case JUDGEMENT_CUT -> GROUND_READY;
            case JUDGEMENT_CUT_SLASH -> GROUND_DRAW;
            case JUDGEMENT_CUT_SLASH_AIR -> AIR_DRAW;
            case JUDGEMENT_CUT_SLASH_JUST -> JUST_DRAW;
            case JUDGEMENT_CUT_SLASH_JUST2 -> JUST_EASE;
            case JUDGEMENT_CUT_END -> SUPER;
            case JUDGEMENT_CUT_SHEATH -> GROUND_SEAT;
            case JUDGEMENT_CUT_SHEATH_AIR -> AIR_SEAT;
            case JUDGEMENT_CUT_SLASH_JUST_SHEATH -> JUST_SEAT;
            default -> List.of();
        };
    }

    static boolean contains(ESNativeArtStage stage) { return !keys(stage).isEmpty(); }
    static float draw(ESNativeArtStage stage, float tick) { return attachment(stage, tick, Key::draw, UNSCORED); }
    static float seat(ESNativeArtStage stage, float tick) { return attachment(stage, tick, Key::seat, UNSCORED); }
    static float pitch(ESNativeArtStage stage, float tick) { return attachment(stage, tick, k -> k.shape.pitch, 0); }

    private interface Channel { float value(Key key); }

    private static float attachment(ESNativeArtStage stage, float tick, Channel channel, float fallback) {
        var score = keys(stage);
        if (score.isEmpty()) return fallback;
        var from = score.get(0);
        for (int index = 1; index < score.size(); index++) {
            var to = score.get(index);
            if (tick <= to.tick) {
                float p = Math.max(0, (tick - from.tick) / (to.tick - from.tick));
                return channel.value(from) + p * (channel.value(to) - channel.value(from));
            }
            from = to;
        }
        return channel.value(from);
    }

    static AnimationClip bake(ESNativeArtStage stage, HumanoidArmature rig) {
        List<Key> keys = keys(stage);
        List<Pose> poses = new ArrayList<>(keys.size());
        for (Key key : keys) poses.add(pose(rig, key.shape, stage == ESNativeArtStage.JUDGEMENT_CUT_SLASH_AIR
                || (stage == ESNativeArtStage.JUDGEMENT_CUT_SHEATH_AIR && key.tick < 9)));
        AnimationClip clip = new AnimationClip();
        // Same two visual bridge ticks as the existing native-art clips.
        float end = (stage.ticks + 2) * .05F;
        for (int id = 0; id < rig.getJointNumber(); id++) {
            var joint = rig.searchJointById(id);
            if (joint == null) continue;
            List<Keyframe> frames = new ArrayList<>(keys.size() + 1);
            for (int i = 0; i < keys.size(); i++) frames.add(new Keyframe(keys.get(i).tick * .05F,
                    poses.get(i).orElseEmpty(joint.getName())));
            frames.add(new Keyframe(end, poses.get(poses.size() - 1).orElseEmpty(joint.getName()).copy()));
            clip.addJointTransform(joint.getName(), new TransformSheet(frames));
        }
        clip.setClipTime(end);
        clip.setBaked();
        return clip;
    }

    private static Pose pose(HumanoidArmature rig, Shape shape, boolean air) {
        var neutral = Animations.BIPED_HOLD_UCHIGATANA.get().getRawPose(0);
        var out = new Pose();
        for (int i = 0; i < rig.getJointNumber(); i++) {
            var joint = rig.searchJointById(i);
            if (joint != null) out.putJointData(joint.getName(), neutral.orElseEmpty(joint.getName()).copy());
        }

        Vector3f leftFoot = point(rig, out, rig.legL, SOLE);
        Vector3f rightFoot = point(rig, out, rig.legR, SOLE);
        Quaternionf head = rotation(rig, out, rig.head);
        var root = out.get(rig.rootJoint.getName()).translation();
        root.x = root.z = 0;
        root.y -= shape.sink;
        rotate(rig, out, rig.torso, new Quaternionf().rotateY(shape.turn * DEG * LEAN_SPLIT)
                .rotateX(-shape.lean * DEG * LEAN_SPLIT));
        rotate(rig, out, rig.chest, new Quaternionf().rotateY(shape.turn * DEG * (1 - LEAN_SPLIT))
                .rotateX(-shape.lean * DEG * (1 - LEAN_SPLIT)));
        // Eyes stay ahead. This avoids copying a full Battojutsu body turn.
        rotate(rig, out, rig.head, head.mul(rotation(rig, out, rig.head).invert()));

        // A small stagger, planted within each phase. In the air fold one
        // knee up; this is not a second source of hover or vertical velocity.
        float spread = shape.stagger * .24F;
        leftFoot.add(-spread, air ? .23F : 0, -shape.stagger);
        rightFoot.add(spread, air ? .07F : 0, shape.stagger * .72F);
        solve(rig, out, rig.thighL, rig.legL, leftFoot, new Vector3f(-.13F, 0, -1), SOLE);
        solve(rig, out, rig.thighR, rig.legR, rightFoot, new Vector3f(.13F, 0, -1), SOLE);

        Vector3f hip = position(rig, out, rig.rootJoint);
        solve(rig, out, rig.armL, rig.handL, shape.gate.from(hip), new Vector3f(-.65F, -.40F, .45F), LEFT_PALM);
        solve(rig, out, rig.armR, rig.handR, shape.grip.from(hip), new Vector3f(.66F, -.35F, .35F), RIGHT_PALM);
        // Roll the blade about the forearm axis without moving the palm.
        out.get(rig.handR.getName()).rotation().rotateY(-shape.wrist * DEG);
        directBlade(rig, out, shape);
        return out;
    }

    private static void directBlade(HumanoidArmature rig, Pose pose, Shape shape) {
        Vector3f aim = switch (shape) {
            // The fitted render projection controls the actual slide through
            // the opening. These directions keep its detached continuation
            // in the hand, without sampling the swing from a different weapon.
            case QUIET -> new Vector3f(.24F, -.21F, -.94F);
            case GATHER, COILED, UNLATCH, AIR_CLOSED, JUST_CLOSED, SUPER_LOW, SUPER_COIL ->
                    new Vector3f(-.22F, -.09F, .97F);
            case CLEAR, AIR_CLEAR, JUST_CLEAR, SUPER_FLASH -> new Vector3f(.28F, .02F, -.96F);
            case LEVEL, JUST_OPEN -> new Vector3f(.93F, -.03F, -.36F);
            case AIR_OPEN -> new Vector3f(.83F, -.24F, -.49F);
            case SUPER_OPEN -> new Vector3f(.86F, .10F, -.49F);
            case STILL, AIR_STILL, JUST_STOP -> new Vector3f(.72F, -.12F, -.67F);
            case RETURN, AIR_RETURN, JUST_RETURN, SUPER_REFORM -> new Vector3f(.16F, .14F, -.97F);
            case GUIDE, TIP, AIR_TIP, CLICK, SETTLE ->
                    point(rig, pose, rig.handL, LEFT_PALM).sub(position(rig, pose, rig.toolR));
        };
        if (aim.lengthSquared() < .001F) return;
        // Native OBJ axis (-X) becomes Tool_R -Z after the renderer's yaw.
        Vector3f actual = bound(rig, pose, rig.toolR).transformDirection(0, 0, -1, new Vector3f()).normalize();
        rotate(rig, pose, rig.toolR, new Quaternionf().rotationTo(actual, aim.normalize()));
    }

    private static void solve(HumanoidArmature rig, Pose pose, Joint upper, Joint lower,
                              Vector3f target, Vector3f bend, float lowerLength) {
        Vector3f origin = position(rig, pose, upper);
        Vector3f current = position(rig, pose, lower).sub(origin);
        Vector3f axis = target.sub(origin);
        float upperLength = current.length(), distance = axis.length();
        if (upperLength < .001F || distance < .001F) return;
        axis.div(distance);
        distance = Math.max(Math.abs(upperLength - lowerLength) + .002F,
                Math.min(distance, upperLength + lowerLength - .002F));
        bend.fma(-bend.dot(axis), axis);
        if (bend.lengthSquared() < .001F) return;
        bend.normalize();
        float reach = (upperLength * upperLength + distance * distance - lowerLength * lowerLength) / (2 * distance);
        Vector3f next = new Vector3f(axis).mul(reach)
                .fma((float)Math.sqrt(Math.max(0, upperLength * upperLength - reach * reach)), bend);
        rotate(rig, pose, upper, new Quaternionf().rotationTo(current.normalize(), new Vector3f(next).normalize()));
        Vector3f after = bound(rig, pose, lower).transformDirection(0, 1, 0, new Vector3f()).normalize();
        rotate(rig, pose, lower, new Quaternionf().rotationTo(after, axis.mul(distance).sub(next).normalize()));
    }

    private static Matrix4f bound(HumanoidArmature rig, Pose pose, Joint joint) {
        var m = rig.getBoundTransformFor(pose, joint);
        // Avoid EF's shared mutable export buffer during animation load.
        return new Matrix4f().set(m.m00, m.m01, m.m02, m.m03, m.m10, m.m11, m.m12, m.m13,
                m.m20, m.m21, m.m22, m.m23, m.m30, m.m31, m.m32, m.m33);
    }

    private static Vector3f point(HumanoidArmature rig, Pose pose, Joint joint, float offset) {
        return bound(rig, pose, joint).transformPosition(0, offset, 0, new Vector3f());
    }

    private static Vector3f position(HumanoidArmature rig, Pose pose, Joint joint) {
        return bound(rig, pose, joint).getTranslation(new Vector3f());
    }

    private static Quaternionf rotation(HumanoidArmature rig, Pose pose, Joint joint) {
        return bound(rig, pose, joint).getNormalizedRotation(new Quaternionf());
    }

    private static void rotate(HumanoidArmature rig, Pose pose, Joint joint, Quaternionf delta) {
        var basis = rotation(rig, pose, joint);
        // EF's JointTransform.toMatrix consumes the conjugate of JOML's
        // physical quaternion. Convert a post-rotation in this joint's
        // model basis to the equivalent stored, pre-multiplied delta.
        var local = new Quaternionf(basis).invert().mul(delta).mul(basis);
        pose.get(joint.getName()).rotation().premul(local.conjugate()).normalize();
    }
}
