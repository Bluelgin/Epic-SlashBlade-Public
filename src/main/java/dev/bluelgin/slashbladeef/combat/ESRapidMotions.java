package dev.bluelgin.slashbladeef.combat;

import net.minecraft.resources.ResourceLocation;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationBuilder;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.api.animation.property.AnimationProperty.ActionAnimationProperty;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.DynamicAnimation;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.List;

/**
 * Paid dash family. Author the poses on the installed EF rig; the native
 * movement/launch callbacks own velocity, and each paid cut has one EF sweep.
 * The tiny powered turnaround and all three exits have no collision at all.
 */
final class ESRapidMotions {
    private ESRapidMotions() {}

    enum Beat {
        DASH("rapid_slash", .80F), QUICK("rapid_slash_quick", .19F),
        BRAKE("rapid_slash_end", 1.35F), RETURN("rapid_slash_end2", .75F),
        RISE("rising_star", 1.40F), FLOAT("rising_star_end", .48F);

        final ResourceLocation id;
        final float duration;
        AnimationAccessor<AttackAnimation> cut, sourceCut;
        AnimationAccessor<StaticAnimation> body, sourceBody;

        Beat(String name, float duration) {
            this.id = new ResourceLocation("slashblade", name);
            this.duration = duration;
        }

        AnimationAccessor<AttackAnimation> strike() {
            return ESCoreMotionConfig.nativeSourceMotion() && ESNativePlayback.prepare(sourceCut) ? sourceCut : cut;
        }

        AnimationAccessor<? extends StaticAnimation> motion() {
            return cut != null ? strike() : ESCoreMotionConfig.nativeSourceMotion()
                    && ESNativePlayback.prepare(sourceBody) ? sourceBody : body;
        }

        boolean playing(LivingEntityPatch<?> patch) {
            var motion = motion();
            if (patch == null || motion == null) return false;
            var player = patch.getAnimator().getPlayer(motion).orElse(null);
            return player != null && motion.equals(player.getRealAnimation());
        }

        boolean pastContact(LivingEntityPatch<?> patch) {
            var cut = strike();
            if (cut == null || !playing(patch)) return false;
            var player = patch.getAnimator().getPlayerFor(cut);
            return cut.equals(player.getAnimation()) && player.getElapsedTime() >= cut.get().phases[0].contact;
        }
    }

    static void registerInto(AnimationBuilder builder) {
        for (var beat : Beat.values()) {
            String path = "biped/rapid/" + beat.id.getPath();
            if (beat == Beat.DASH || beat == Beat.RISE) {
                beat.cut = builder.nextAccessor(path, accessor -> new Cut(beat, accessor, false));
                beat.sourceCut = builder.nextAccessor("biped/source/rapid/" + beat.id.getPath(), accessor -> new Cut(beat, accessor, true));
            } else {
                beat.body = builder.nextAccessor(path, accessor -> new Exit(beat, accessor, false));
                beat.sourceBody = builder.nextAccessor("biped/source/rapid/" + beat.id.getPath(), accessor -> new Exit(beat, accessor, true));
            }
        }
    }

    static boolean isPlaying(LivingEntityPatch<?> patch) {
        for (var beat : Beat.values()) if (beat.playing(patch)) return true;
        return false;
    }

    private static final class Cut extends AttackAnimation {
        private final Beat beat;
        private final boolean source;
        Cut(Beat beat, AnimationAccessor<AttackAnimation> accessor, boolean source) {
            super(.025F, accessor, Armatures.BIPED, beat == Beat.DASH
                    ? new Phase(0, .08F, .10F, .31F, .40F, beat.duration, Armatures.BIPED.get().toolR, null)
                    : new Phase(0, .04F, .08F, .29F, .48F, beat.duration, Armatures.BIPED.get().toolR, null));
            this.beat = beat;
            this.source = source;
            addProperty(ActionAnimationProperty.STOP_MOVEMENT, false);
            addProperty(ActionAnimationProperty.REMOVE_DELTA_MOVEMENT, false);
            addProperty(ActionAnimationProperty.MOVE_ON_LINK, false);
        }

        @Override public void loadAnimation() { animationClip = rapidClip(beat, getAccessor(), source); }
        @Override protected boolean shouldMove(float elapsed) { return false; }
        @Override public float getPlaySpeed(LivingEntityPatch<?> patch, DynamicAnimation animation) { return 1F; }
    }

    private static final class Exit extends StaticAnimation {
        private final Beat beat;
        private final boolean source;
        Exit(Beat beat, AnimationAccessor<StaticAnimation> accessor, boolean source) {
            super(.025F, false, accessor, Armatures.BIPED);
            this.beat = beat;
            this.source = source;
        }
        @Override public void loadAnimation() { animationClip = rapidClip(beat, getAccessor(), source); }
    }

    private static AnimationClip rapidClip(Beat beat, AnimationAccessor<?> accessor, boolean source) {
        if (source) {
            var clip = ESNativeClipSource.bake(accessor, beat.id.getPath(), beat.duration, false,
                    .04F, .08F, .10F, .29F, .31F);
            if (clip != null) return clip;
        }
        return bake(beat);
    }

    private record Key(float time, AnimationAccessor<? extends StaticAnimation> source, float at,
                       float fold, float twist, float wrist, float knee) {}

    private static List<Key> keys(Beat beat) {
        // The stock sheathed dash's ToolR spends the charge around ankle
        // height. Use a bent-knee return cut instead, with its forward
        // crossing retimed inside the admitted dash's EF contact window.
        var low = Animations.TACHI_AUTO2;
        var up = Animations.LONGSWORD_AUTO2;
        var ready = Animations.BIPED_HOLD_UCHIGATANA;
        float end = beat.duration;
        return switch (beat) {
            // Bank low under the leading shoulder, whip across, let the wrist trail the hips.
            case DASH -> List.of(new Key(0, low, .125F, 14, -10, -9, 12),
                    new Key(.08F, low, .19F, 24, -10, -12, 23),
                    new Key(.135F, low, .220F, 19, -11, -12, 19),
                    new Key(.19F, low, .246F, 17, -2, -5, 8),
                    new Key(.25F, low, .276F, 17, 10, -3, 0),
                    new Key(.31F, low, .316F, 15, 22, 6, -13),
                    new Key(.48F, low, .46F, 11, 27, 14, -20),
                    new Key(end, low, .52F, 8, 18, 9, -13));
            case QUICK -> List.of(new Key(0, low, .47F, 13, 25, 14, -18),
                    new Key(.05F, low, .14F, 21, -13, -20, 17),
                    new Key(end, low, .125F, 14, -10, -9, 12));
            case BRAKE -> List.of(new Key(0, low, .52F, 8, 18, 9, -13),
                    new Key(.21F, low, .53F, 12, 23, 15, -9),
                    new Key(.70F, ready, 0, 4, 13, 7, -5),
                    new Key(end, ready, .1F, 2, 9, 4, -2));
            case RETURN -> List.of(new Key(0, ready, .1F, 2, 9, 4, -2),
                    new Key(.21F, ready, .16F, 4, -5, -13, 1),
                    new Key(end, ready, .18F, 0, 0, 0, 0));
            // The held, confirmed connection folds the dash's ending posture into a vertical turn.
            case RISE -> List.of(new Key(0, low, .316F, 15, 22, 6, -13),
                    new Key(.08F, up, .15F, 12, 13, -11, -20),
                    new Key(.17F, up, .24F, -6, -10, -3, 9),
                    new Key(.29F, up, .37F, -16, -34, 29, 31),
                    new Key(.45F, up, .42F, -11, -46, 42, 23),
                    new Key(.72F, up, .56F, -5, -19, 20, 13),
                    new Key(end, ready, .12F, 3, -8, 6, 9));
            case FLOAT -> List.of(new Key(0, ready, .12F, 3, -8, 6, 9),
                    new Key(.18F, ready, .17F, 5, 4, -9, 4),
                    new Key(end, ready, .20F, 0, 0, 0, 0));
        };
    }

    private static AnimationClip bake(Beat beat) {
        var rig = Armatures.BIPED.get();
        var keys = keys(beat);
        var clip = new AnimationClip();
        for (Joint joint : List.of(rig.rootJoint, rig.torso, rig.chest, rig.head,
                rig.shoulderR, rig.armR, rig.elbowR, rig.handR, rig.toolR,
                rig.shoulderL, rig.armL, rig.elbowL, rig.handL,
                rig.thighR, rig.legR, rig.kneeR, rig.thighL, rig.legL, rig.kneeL)) {
            Keyframe[] frames = new Keyframe[keys.size()];
            int i = 0;
            for (var key : keys) frames[i++] = new Keyframe(key.time, pose(rig, joint, key));
            clip.addJointTransform(joint.getName(), new TransformSheet(frames));
        }
        clip.setClipTime(beat.duration);
        clip.setBaked();
        return clip;
    }

    private static JointTransform pose(HumanoidArmature rig, Joint joint, Key key) {
        // No Coord track, skill event or second gripping hand is imported.
        boolean left = joint == rig.shoulderL || joint == rig.armL || joint == rig.elbowL || joint == rig.handL;
        var clip = (left ? Animations.BIPED_HOLD_UCHIGATANA : key.source).get().getAnimationClip();
        var track = clip.getJointTransform(joint.getName());
        var pose = track == null ? JointTransform.empty()
                : track.getInterpolatedTransform(Math.min(key.at, clip.getClipTime())).copy();
        // Some reference poses carry a baked dash in the skeleton root.
        // Leave the crouch intact, but never offset the visible rig or the
        // sweep by an extra dash on top of the native movement.
        if (joint == rig.rootJoint) {
            pose.translation().x = 0F;
            pose.translation().z = 0F;
        }
        float d = (float) Math.PI / 180;
        var q = pose.rotation();
        if (joint == rig.torso) q.rotateX(key.fold * d * .65F).rotateY(key.twist * d * .55F);
        if (joint == rig.chest) q.rotateX(key.fold * d * .35F).rotateY(key.twist * d * .45F);
        if (joint == rig.head) q.rotateY(-key.twist * d * .74F).rotateX(-key.fold * d * .78F);
        if (joint == rig.armL) q.rotateY(-key.twist * d * .48F);
        if (joint == rig.shoulderR) q.rotateZ(-key.fold * d * .34F);
        if (joint == rig.armR) q.rotateZ(key.wrist * d * .45F);
        if (joint == rig.handR) q.rotateX(key.wrist * d * .55F);
        if (joint == rig.thighR) q.rotateX(key.knee * d);
        if (joint == rig.thighL) q.rotateX(-key.knee * d);
        return pose;
    }
}
