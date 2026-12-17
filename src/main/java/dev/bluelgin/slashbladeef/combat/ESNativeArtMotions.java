package dev.bluelgin.slashbladeef.combat;

import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationBuilder;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.api.animation.types.EntityState;
import yesman.epicfight.api.animation.types.MainFrameAnimation;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.client.animation.Layer;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

import static yesman.epicfight.gameasset.Animations.*;

/**
 * Original body score built from poses on the installed EF rig. One EF action
 * notification per accepted art; timeout poses are NOT attacks or new skills.
 * No Coord tracks, callbacks, hit phases, locomotion, resource or target writes.
 */
public final class ESNativeArtMotions {
    private static final EnumMap<ESNativeArtStage, AnimationAccessor<? extends StaticAnimation>> CLIPS =
            new EnumMap<>(ESNativeArtStage.class);

    private ESNativeArtMotions() {}

    static void registerInto(AnimationBuilder builder) {
        for (var stage : ESNativeArtStage.values()) {
            String path = "biped/native_art/" + stage.path;
            CLIPS.put(stage, stage.entry()
                    ? builder.<MainFrameAnimation>nextAccessor(path, accessor -> new Entry(stage, accessor))
                    : builder.<StaticAnimation>nextAccessor(path, accessor -> new Follow(stage, accessor)));
        }
    }

    static boolean registered(ESNativeArtStage stage) {
        return stage != null && CLIPS.containsKey(stage) && CLIPS.get(stage).isPresent();
    }

    static void play(ServerPlayerPatch patch, ESNativeArtStage stage) {
        patch.playAnimationSynchronized(CLIPS.get(stage), 0F);
    }

    static boolean owns(LivingEntityPatch<?> patch, ESNativeArtStage stage) {
        return patch != null && registered(stage)
                && CLIPS.get(stage).equals(patch.getAnimator().getPlayerFor(null).getRealAnimation());
    }

    static void stop(ServerPlayerPatch patch, ESNativeArtStage stage) {
        if (owns(patch, stage)) patch.stopPlaying(CLIPS.get(stage));
    }

    // Inspect only the current base-layer accessor. In particular, do not scan
    // or instantiate every unloaded clip on a client's item render hot path.
    private static ESNativeArtStage current(LivingEntityPatch<?> patch) {
        if (patch == null) return null;
        var animation = patch.getAnimator().getPlayerFor(null).getRealAnimation();
        if (animation == null) return null;
        var clip = animation.get();
        if (clip instanceof Entry entry) return entry.stage;
        if (clip instanceof Follow follow) return follow.stage;
        return null;
    }

    static boolean isPlaying(LivingEntityPatch<?> patch) { return current(patch) != null; }

    private static float seconds(LivingEntityPatch<?> patch, float partialTicks) {
        var playback = patch.getAnimator().getPlayerFor(null);
        return playback.getRealAnimation().equals(playback.getAnimation())
                ? Mth.lerp(partialTicks, playback.getPrevElapsedTime(), playback.getElapsedTime()) : 0F;
    }

    public static float sheathAge(LivingEntityPatch<?> patch, float partialTicks) {
        var stage = current(patch);
        if (stage == null) return -1F;
        float time = seconds(patch, partialTicks);
        return ESJudgementChoreography.contains(stage)
                ? ESJudgementChoreography.seat(stage, time * 20F) : stage.insertion(time);
    }

    /** Additional sheath pitch in radians; zero for unscored or custom assets. */
    public static float sheathPitch(LivingEntityPatch<?> patch, float partialTicks) {
        var stage = current(patch);
        return stage == null ? 0 : (float) Math.toRadians(
                ESJudgementChoreography.pitch(stage, seconds(patch, partialTicks) * 20F));
    }

    /** Measured scabbard-axis draw, then let the animated wrist carry the blade. */
    public static float drawAge(LivingEntityPatch<?> patch, float partialTicks) {
        var stage = current(patch);
        if (stage == null) return -1F;
        float time = seconds(patch, partialTicks);
        if (ESJudgementChoreography.contains(stage)) return ESJudgementChoreography.draw(stage, time * 20F);
        return stage == ESNativeArtStage.VOID_SLASH ? Math.max(0, time - .68F) : -1F;
    }

    private static void bodyOnly(StaticAnimation clip) {
        // No EF self-movement, parry/dodge lock or second input clock. The
        // server gates only basic returns using the actual native state age.
        clip.newTimePair(0, Float.MAX_VALUE).addState(EntityState.UPDATE_LIVING_MOTION, false);
    }

    private static final class Entry extends MainFrameAnimation {
        final ESNativeArtStage stage;
        Entry(ESNativeArtStage stage, AnimationAccessor<MainFrameAnimation> accessor) {
            super(.035F, accessor, Armatures.BIPED);
            this.stage = stage;
            bodyOnly(this);
        }
        @Override public void loadAnimation() { animationClip = compose(stage, Armatures.BIPED.get()); }
    }

    private static final class Follow extends StaticAnimation {
        final ESNativeArtStage stage;
        Follow(ESNativeArtStage stage, AnimationAccessor<StaticAnimation> accessor) {
            super(.035F, false, accessor, Armatures.BIPED);
            this.stage = stage;
            bodyOnly(this);
        }
        @Override public void loadAnimation() { animationClip = compose(stage, Armatures.BIPED.get()); }
        @Override @OnlyIn(Dist.CLIENT) public Layer.Priority getPriority() { return Layer.Priority.HIGHEST; }
    }

    /** Native ticks, EF source seconds, then additional authored angles in degrees. */
    private record Key(float tick, AnimationAccessor<? extends StaticAnimation> pose, float at,
                       float coil, float lean, float wrist, float turn) {}

    private static Key key(float tick, AnimationAccessor<? extends StaticAnimation> pose, float at,
                           float coil, float lean, float wrist) {
        return new Key(tick, pose, at, coil, lean, wrist, 0);
    }

    private static Key orbit(float tick, float angle, float reach) {
        return new Key(tick, TACHI_AUTO3, .28F + reach * .02F, 9, -8, -15, angle);
    }

    private static List<Key> score(ESNativeArtStage stage) {
        return switch (stage) {
            // The hand-keyed iaijutsu study is resolved in compose, below.
            case JUDGEMENT_CUT, JUDGEMENT_CUT_SLASH, JUDGEMENT_CUT_SLASH_AIR, JUDGEMENT_CUT_SLASH_JUST,
                 JUDGEMENT_CUT_SLASH_JUST2, JUDGEMENT_CUT_END, JUDGEMENT_CUT_SHEATH, JUDGEMENT_CUT_SHEATH_AIR,
                 JUDGEMENT_CUT_SLASH_JUST_SHEATH -> throw new IllegalStateException("Missing judgement score: " + stage);
            case VOID_SLASH -> List.of(
                    key(0, BATTOJUTSU, .20F, -4, -3, 4),
                    key(12, BATTOJUTSU, .60F, -22, -9, 14),
                    key(14, BATTOJUTSU, .66F, -21, -8, 10),
                    key(16, BATTOJUTSU, .74F, 24, -3, -16),
                    key(19, BATTOJUTSU, .80F, 27, -1, -10),
                    key(39, BATTOJUTSU, .89F, 21, 1, -7),
                    key(52, BATTOJUTSU, 1.05F, 5, -1, 8));
            case SAKURA_END_LEFT -> List.of(
                    key(0, TACHI_AUTO2, .17F, 15, -10, 17),
                    key(2, TACHI_AUTO2, .28F, -9, -7, 4),
                    key(5, TACHI_AUTO2, .43F, -20, -4, -10));
            case SAKURA_END_RIGHT -> List.of(
                    key(0, TACHI_AUTO1, .22F, -19, -4, -16),
                    key(3, TACHI_AUTO1, .39F, 19, -11, 14),
                    key(9, TACHI_AUTO1, .59F, 11, -6, 7));
            case SAKURA_END_LEFT_AIR -> List.of(
                    key(0, UCHIGATANA_AIR_SLASH, 0, -17, -8, 23),
                    key(2, UCHIGATANA_AIR_SLASH, .16F, 23, -12, -10),
                    key(6, UCHIGATANA_AIR_SLASH, .26F, 19, -5, -19));
            case SAKURA_END_RIGHT_AIR -> List.of(
                    key(0, SWORD_AIR_SLASH, .06F, 13, 3, -22),
                    key(3, SWORD_AIR_SLASH, .23F, -22, -10, 12),
                    key(7, SWORD_AIR_SLASH, .38F, -10, -6, 4));
            case SAKURA_END_FINISH -> List.of(
                    key(0, TACHI_AUTO1, .59F, 11, -6, 7),
                    key(10, TACHI_AUTO1, .72F, 14, -3, 9),
                    key(26, TACHI_AUTO1, .90F, 8, 0, 7),
                    key(43, TACHI_AUTO1, 1.17F, 1, 2, 0));
            case SAKURA_END_FINISH_AIR -> List.of(
                    key(0, SWORD_AIR_SLASH, .38F, -10, -6, 4),
                    key(6, SWORD_AIR_SLASH, .44F, -6, -4, 3),
                    key(15, SWORD_AIR_SLASH, .56F, 1, 2, 0));
            // One continuous turn, four angular landmarks at the native ticks.
            case CIRCLE_SLASH -> List.of(
                    key(0, TACHI_AUTO3, .07F, -13, -7, 4),
                    key(3, TACHI_AUTO3, .205F, -22, -12, 18),
                    orbit(4, 0, 0), orbit(5, -90, 1), orbit(6, -180, 1), orbit(7, -270, 0),
                    orbit(8, -360, -.5F), key(13, TACHI_AUTO3, .49F, 8, -4, -8));
            case CIRCLE_SLASH_END -> List.of(
                    key(0, TACHI_AUTO3, .49F, 8, -4, -8),
                    key(5, TACHI_AUTO3, .67F, 12, -2, -5),
                    key(15, TACHI_AUTO3, 1.12F, 0, 0, 4));
            // A single local opening. Recovery must not follow the launched wave.
            case DRIVE_HORIZONTAL -> List.of(
                    key(0, TACHI_AUTO1, .12F, -25, -8, -8),
                    key(2, TACHI_AUTO1, .35F, -2, -7, -15),
                    key(3, TACHI_AUTO1, .42F, 21, -3, -7),
                    key(9, TACHI_AUTO1, .68F, 16, -1, 12),
                    key(40, TACHI_AUTO1, 1.17F, 1, 0, 1));
            case DRIVE_VERTICAL -> List.of(
                    key(0, TACHI_AUTO3, .15F, -15, 5, 12),
                    key(2, TACHI_AUTO3, .25F, -4, -1, 3),
                    key(3, TACHI_AUTO3, .32F, 14, -16, -6),
                    key(10, TACHI_AUTO3, .55F, 5, -14, -8),
                    key(40, TACHI_AUTO3, 1.10F, 0, 0, 0));
            case WAVE_EDGE_VERTICAL -> List.of(
                    key(0, GREATSWORD_DASH, .22F, -21, 8, 14),
                    key(2, GREATSWORD_DASH, .44F, -5, -2, 8),
                    key(3, GREATSWORD_DASH, .52F, 13, -21, -8),
                    key(6, GREATSWORD_DASH, .60F, 18, -17, -5),
                    key(11, GREATSWORD_DASH, .71F, 6, -9, 0),
                    key(40, GREATSWORD_DASH, 1.52F, 1, 0, 2));
            case PIERCING -> List.of(
                    key(0, SPEAR_ONEHAND_AUTO, .02F, -9, 2, 6),
                    key(14, SPEAR_ONEHAND_AUTO, .18F, -17, -8, 7),
                    key(22, SPEAR_ONEHAND_AUTO, .32F, -21, -14, 12));
            case PIERCING_2 -> List.of(
                    key(0, SPEAR_ONEHAND_AUTO, .32F, -21, -14, 12),
                    key(2, SPEAR_ONEHAND_AUTO, .43F, 9, -19, -9),
                    key(6, SPEAR_ONEHAND_AUTO, .61F, 7, -16, -4),
                    key(15, SPEAR_ONEHAND_AUTO, .76F, 5, -9, 1));
            case PIERCING_JUST -> List.of(
                    key(0, SPEAR_ONEHAND_AUTO, .35F, -15, -12, 14),
                    key(1, SPEAR_ONEHAND_AUTO, .415F, 11, -22, -6),
                    key(3, SPEAR_ONEHAND_AUTO, .46F, 16, -18, -9),
                    key(15, SPEAR_ONEHAND_AUTO, .76F, 5, -9, 1));
            case PIERCING_END -> List.of(
                    key(0, SPEAR_ONEHAND_AUTO, .76F, 5, -9, 1),
                    key(3, SPEAR_ONEHAND_AUTO, .97F, -2, -3, 5),
                    key(7, SPEAR_ONEHAND_AUTO, 1.15F, 1, 0, 0));
            case VOID_SLASH_SHEATH, SAKURA_END_FINISH2, SAKURA_END_FINISH2_AIR, CIRCLE_SLASH_END2,
                 DRIVE_HORIZONTAL_END, DRIVE_VERTICAL_END, PIERCING_END2 -> seat(stage);
        };
    }

    private static List<Key> seat(ESNativeArtStage stage) {
        float span = stage.ticks - 1;
        float ease = switch (stage) {
            case SAKURA_END_FINISH2_AIR -> 10;
            case VOID_SLASH_SHEATH, DRIVE_HORIZONTAL_END -> -9;
            default -> 5;
        };
        return List.of(key(0, BIPED_UCHIGATANA_SCRAP, 0, ease, -3, 7),
                key(span * .23F, BIPED_UCHIGATANA_SCRAP, .22F, ease * .4F, -7, -5),
                key(span * .48F, BIPED_UCHIGATANA_SCRAP, .46F, -4, -4, 2),
                key(span * .68F, BIPED_UCHIGATANA_SCRAP, .50F, -3, -2, 0),
                key(span, BIPED_HOLD_UCHIGATANA, .05F, 0, 0, 0));
    }

    private static JointTransform sample(Key key, Joint joint, HumanoidArmature rig) {
        boolean braced = joint == rig.shoulderL || joint == rig.armL || joint == rig.elbowL
                || joint == rig.handL || joint == rig.toolL;
        // No two-handed borrowed grip. Only authored katana/scabbard poses
        // may drive the left arm, even while a thrust or a wave is playing.
        boolean independent = braced && key.pose != BIPED_UCHIGATANA_SCRAP
                && key.pose != BIPED_HOLD_UCHIGATANA && key.pose != BATTOJUTSU
                && key.pose != UCHIGATANA_SHEATH_AIR_SLASH;
        var clip = (independent ? UCHIGATANA_SHEATHING_AUTO : key.pose).get().getAnimationClip();
        var track = clip.getJointTransform(joint.getName());
        var transform = track == null ? JointTransform.empty()
                : track.getInterpolatedTransform(independent ? .12F : Math.min(key.at, clip.getClipTime())).copy();
        var rot = transform.rotation();
        float rad = (float)Math.PI / 180F;
        if (joint == rig.rootJoint) {
            transform.translation().x = transform.translation().z = 0;
            rot.rotateY(key.turn * rad);
        } else if (joint == rig.torso) {
            rot.rotateY(key.coil * .62F * rad).rotateX(key.lean * rad);
        } else if (joint == rig.chest) {
            rot.rotateY(key.coil * .38F * rad);
        } else if (joint == rig.head) {
            rot.rotateY(-key.coil * .7F * rad).rotateX(-key.lean * .75F * rad);
        } else if (joint == rig.shoulderR) {
            rot.rotateY(key.coil * .25F * rad);
        } else if (joint == rig.handR) {
            rot.rotateZ(key.wrist * rad);
        } else if (joint == rig.armL) {
            rot.rotateY(-key.coil * .45F * rad);
        }
        return transform;
    }

    private static AnimationClip compose(ESNativeArtStage stage, HumanoidArmature rig) {
        if (ESJudgementChoreography.contains(stage)) return ESJudgementChoreography.bake(stage, rig);
        var clip = new AnimationClip();
        var score = score(stage);
        // Two extra visual ticks bridge the end-of-tick resolver. They cannot
        // extend a native window, and are stopped on the observed transition.
        float end = (stage.ticks + 2) * .05F;
        for (Joint joint : List.of(rig.rootJoint, rig.torso, rig.chest, rig.head,
                rig.shoulderR, rig.armR, rig.elbowR, rig.handR, rig.toolR,
                rig.shoulderL, rig.armL, rig.elbowL, rig.handL, rig.toolL,
                rig.thighR, rig.thighL, rig.kneeR, rig.kneeL, rig.legR, rig.legL)) {
            var keys = new ArrayList<Keyframe>(score.size() + 1);
            for (var key : score) keys.add(new Keyframe(key.tick * .05F, sample(key, joint, rig)));
            keys.add(new Keyframe(end, sample(score.get(score.size() - 1), joint, rig)));
            clip.addJointTransform(joint.getName(), new TransformSheet(keys));
        }
        clip.setClipTime(end);
        clip.setBaked();
        return clip;
    }
}
