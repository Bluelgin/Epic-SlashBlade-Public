package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationBuilder;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.api.animation.property.AnimationProperty.ActionAnimationProperty;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.AttackAnimation.Phase;
import yesman.epicfight.api.animation.types.BasicAttackAnimation;
import yesman.epicfight.api.animation.types.DynamicAnimation;
import yesman.epicfight.api.animation.types.EntityState;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

import java.util.EnumMap;
import java.util.List;
import java.util.TreeSet;

/**
 * The stock A1/A2 click is a single EF attack. All later attacks are EF
 * poses and collider samples driven ONLY by an observed Resharped callback.
 * The score never chooses the next action, starts a charge or advances NBT.
 */
public final class ESGroundMotions {
    private static final String PREFIX = "es_ground_";
    private static final EnumMap<ESGroundScore, AnimationAccessor<BasicAttackAnimation>> CUTS =
            new EnumMap<>(ESGroundScore.class);
    private static final EnumMap<ESGroundScore, AnimationAccessor<StaticAnimation>> TAILS =
            new EnumMap<>(ESGroundScore.class);

    private static final EnumMap<ESGroundScore, AnimationAccessor<BasicAttackAnimation>> SOURCE_CUTS =
            new EnumMap<>(ESGroundScore.class);
    private static final EnumMap<ESGroundScore, AnimationAccessor<StaticAnimation>> SOURCE_TAILS =
            new EnumMap<>(ESGroundScore.class);
    private static AnimationAccessor<BasicAttackAnimation> draw, sourceDraw;
    private ESGroundMotions() {}

    static void registerInto(AnimationBuilder builder) {
        draw = builder.nextAccessor("biped/ground/draw_a1",
                accessor -> new GroundCut(ESGroundScore.A1, accessor, true, false));
        sourceDraw = builder.nextAccessor("biped/source/ground/draw_a1",
                accessor -> new GroundCut(ESGroundScore.A1, accessor, true, true));
        for (var score : ESGroundScore.values()) {
            String path = "biped/ground/" + score.path;
            if (score.strikes()) {
                CUTS.put(score, builder.<BasicAttackAnimation>nextAccessor(path,
                        accessor -> new GroundCut(score, accessor, false, false)));
                SOURCE_CUTS.put(score, builder.<BasicAttackAnimation>nextAccessor("biped/source/" + path.substring(6),
                        accessor -> new GroundCut(score, accessor, false, true)));
            } else {
                TAILS.put(score, builder.<StaticAnimation>nextAccessor(path,
                        accessor -> new ReturnPose(score, accessor, false)));
                SOURCE_TAILS.put(score, builder.<StaticAnimation>nextAccessor("biped/source/" + path.substring(6),
                        accessor -> new ReturnPose(score, accessor, true)));
            }
        }
    }

    private static <A extends StaticAnimation> AnimationAccessor<A> prefer(
            AnimationAccessor<A> source, AnimationAccessor<A> fallback) {
        return ESCoreMotionConfig.nativeSourceMotion() && ESNativePlayback.prepare(source) ? source : fallback;
    }

    static AnimationAccessor<? extends AttackAnimation> drawOpening() { return prefer(sourceDraw, draw); }

    private static AnimationAccessor<BasicAttackAnimation> cut(ESGroundScore score) {
        return score == null ? null : prefer(SOURCE_CUTS.get(score), CUTS.get(score));
    }

    private static AnimationAccessor<StaticAnimation> tail(ESGroundScore score) {
        return score == null ? null : prefer(SOURCE_TAILS.get(score), TAILS.get(score));
    }

    public static float drawTime(LivingEntityPatch<?> patch, float partialTicks) {
        var draw = drawOpening();
        if (draw == null || patch == null) return -1;
        var player = patch.getAnimator().getPlayer(draw).orElse(null);
        if (player == null || !draw.equals(player.getRealAnimation())) return -1;
        if (!draw.equals(player.getAnimation())) return 0;
        return player.getPrevElapsedTime() + (player.getElapsedTime() - player.getPrevElapsedTime()) * partialTicks;
    }

    private static ESGroundScore find(ResourceLocation id) {
        return id != null && "slashblade".equals(id.getNamespace()) ? ESGroundScore.find(id.getPath()) : null;
    }

    static String motionName(ResourceLocation id) {
        var score = find(id);
        return score != null && score.strikes() && ESCoreMotionConfig.fullNativeActionsEnabled()
                ? PREFIX + score.path : null;
    }

    static AnimationAccessor<? extends AttackAnimation> asset(String name) {
        if (name == null || !name.startsWith(PREFIX)) return null;
        return cut(ESGroundScore.find(name.substring(PREFIX.length())));
    }

    static boolean transition(ResourceLocation previous, ResourceLocation observed) {
        var from = find(previous);
        var to = find(observed);
        return from != null && to != null && from.followsWith(to.path)
                && ESCoreMotionConfig.fullNativeActionsEnabled();
    }

    static AnimationAccessor<? extends StaticAnimation> transitionMotion(ResourceLocation id) {
        var score = find(id);
        return score == null ? null : score.strikes() ? cut(score) : tail(score);
    }

    static boolean isCurrent(LivingEntityPatch<?> patch, ResourceLocation id) {
        return playing(patch, transitionMotion(id));
    }

    static boolean isPlaying(LivingEntityPatch<?> patch) {
        if (patch == null) return false;
        if (playing(patch, drawOpening())) return true;
        for (var score : ESGroundScore.values())
            if (playing(patch, score.strikes() ? cut(score) : tail(score))) return true;
        return false;
    }

    /** Sample the actual synchronized EF playhead, not server or item age.
     * A link into a pose has not reached the sheath yet. */
    public static float sheathAge(LivingEntityPatch<?> patch, float partialTicks) {
        if (patch == null || patch.getEntityState().hurt()) return -1;
        for (var entry : TAILS.entrySet()) {
            if (entry.getKey().shape != ESGroundScore.Shape.SHEATHE) continue;
            var motion = tail(entry.getKey());
            var player = patch.getAnimator().getPlayer(motion).orElse(null);
            if (player == null || !motion.equals(player.getRealAnimation())) continue;
            if (!motion.equals(player.getAnimation())) return 0;
            float age = player.getPrevElapsedTime()
                    + (player.getElapsedTime() - player.getPrevElapsedTime()) * partialTicks;
            return Math.max(0, Math.min(.45F, age));
        }
        return -1;
    }

    /** Extra visual pitch in radians for the C return only, or -1 when not active. */
    public static float sheathPitch(LivingEntityPatch<?> patch, float partialTicks) {
        if (!playing(patch, tail(ESGroundScore.C_END))) return -1;
        float age = sheathAge(patch, partialTicks);
        return age < 0 ? -1 : ESGroundStaging.sheathPitch(age);
    }

    private static boolean playing(LivingEntityPatch<?> patch, AnimationAccessor<? extends StaticAnimation> motion) {
        if (patch == null || motion == null) return false;
        var player = patch.getAnimator().getPlayer(motion).orElse(null);
        return player != null && motion.equals(player.getRealAnimation());
    }

    static boolean isTimed(AttackAnimation animation) {
        return animation instanceof GroundCut cut && !cut.score.opens();
    }

    /** No attack begin/end event, item-use cancellation, cost or damage on a passive tail. */
    private static final class ReturnPose extends StaticAnimation {
        private final ESGroundScore score;
        private final boolean source;
        ReturnPose(ESGroundScore score, AnimationAccessor<StaticAnimation> accessor, boolean source) {
            super(.08F, false, accessor, Armatures.BIPED);
            this.score = score;
            this.source = source;
        }

        @Override public void loadAnimation() { animationClip = groundClip(score, getAccessor(), false, source); }
    }

    private static final class GroundCut extends BasicAttackAnimation {
        private final ESGroundScore score;
        private final boolean fromSheath, source;

        GroundCut(ESGroundScore score, AnimationAccessor<BasicAttackAnimation> accessor, boolean fromSheath, boolean source) {
            super(.035F, accessor, Armatures.BIPED, contacts(score));
            this.score = score;
            this.fromSheath = fromSheath;
            this.source = source;
            addProperty(ActionAnimationProperty.MOVE_ON_LINK, false);
            addProperty(ActionAnimationProperty.REMOVE_DELTA_MOVEMENT, false);
            if (!score.opens()) {
                // B2-6 have a four-tick native re-input gate and time out on
                // tick seven. Binding every phase's recovery would eat it.
                stateSpectrumBlueprint.newTimePair(0, score.release)
                        .addState(EntityState.MOVEMENT_LOCKED, true)
                        .addState(EntityState.UPDATE_LIVING_MOTION, false)
                        .addState(EntityState.CAN_BASIC_ATTACK, false)
                        .addState(EntityState.CAN_SKILL_EXECUTION, false)
                        .addState(EntityState.INACTION, true);
                for (Phase phase : phases) {
                    stateSpectrumBlueprint.newTimePair(phase.preDelay, phase.contact)
                            .addState(EntityState.ATTACKING, true)
                            .addState(EntityState.PHASE_LEVEL, 2);
                }
            } else {
                // The non-attacking follow-through includes both native ends;
                // keep the arms moving but do not freeze feet for the whole clip.
                stateSpectrumBlueprint.removeState(EntityState.INACTION)
                        .newTimePair(0, score.release).addState(EntityState.INACTION, true);
                stateSpectrumBlueprint.removeState(EntityState.TURNING_LOCKED)
                        .newTimePair(phases[0].preDelay, score.release).addState(EntityState.TURNING_LOCKED, true);
            }
        }

        @Override public void loadAnimation() { animationClip = groundClip(score, getAccessor(), fromSheath, source); }
        @Override protected boolean shouldMove(float elapsed) { return false; }

        @Override public float getPlaySpeed(LivingEntityPatch<?> patch, DynamicAnimation animation) {
            // Fixed native branch windows. A tempo multiplier could push EF
            // recovery past A2 -> A3 or B2 -> B3 on slower add-on blades.
            return 1F;
        }

        @Override
        protected void attackTick(LivingEntityPatch<?> patch, AssetAccessor<? extends DynamicAnimation> animation) {
            // EF may still be ticking a link after a hand/mode change. The
            // animation argument can be the link, not the committed asset.
            if (!score.opens() || !(patch instanceof ServerPlayerPatch server)
                    || !ESCoreMotionConfig.fullNativeActionsEnabled()) return;
            ServerPlayer player = server.getOriginal();
            if (!MomentumScoring.ownsOpening(player, getAccessor(), score)
                    || ESAnimationProfiles.isPreviewActive(player) || ESArtsRuntime.isNativeArtActive(player)
                    || CombatOwnership.isGuardActive(server) || server.getEntityState().hurt()
                    || server.getEntityState().knockDown()) return;
            super.attackTick(patch, animation);
        }
    }

    private static AnimationClip groundClip(ESGroundScore score, AnimationAccessor<?> accessor,
                                              boolean draw, boolean source) {
        if (source) {
            var contacts = new float[score.windows.size() * 3];
            int i = 0;
            for (var w : score.windows) {
                contacts[i++] = w.from();
                contacts[i++] = (w.from() + w.to()) * .5F;
                contacts[i++] = w.to();
            }
            var clip = ESNativeClipSource.bake(accessor, score.path, score.duration, draw, contacts);
            if (clip != null) return clip;
        }
        return bake(score, draw);
    }

    private static Phase[] contacts(ESGroundScore score) {
        Phase[] phases = new Phase[score.windows.size()];
        float start = 0;
        for (int i = 0; i < phases.length; i++) {
            var window = score.windows.get(i);
            float end = i + 1 < phases.length ? score.windows.get(i + 1).from() : score.duration;
            float recovery = Math.max(window.to(), Math.min(score.release, end));
            phases[i] = new Phase(start, start, window.from(), window.to(), recovery, end,
                    !score.opens(), InteractionHand.MAIN_HAND, Armatures.BIPED.get().toolR, null);
            start = end;
        }
        return phases;
    }

    /**
     * Build original pacing from the installed EF rig. Never play the source
     * skill, transfer its Coord/root displacement or write into its joint data.
     * Keep every contact boundary and midpoint, even B1's two 25 ms passes.
     */
    private static AnimationClip bake(ESGroundScore score, boolean fromSheath) {
        HumanoidArmature rig = Armatures.BIPED.get();
        var times = new TreeSet<Float>();
        for (int frame = 0; frame / 60F < score.duration; frame++) times.add(frame / 60F);
        for (var window : score.windows) {
            times.add(window.from());
            times.add((window.from() + window.to()) / 2);
            times.add(window.to());
        }
        times.add(score.duration);
        AnimationClip clip = new AnimationClip();
        var joints = List.of(rig.rootJoint, rig.torso, rig.chest, rig.head,
                rig.shoulderR, rig.armR, rig.elbowR, rig.handR, rig.toolR,
                rig.shoulderL, rig.armL, rig.elbowL, rig.handL,
                rig.thighR, rig.legR, rig.kneeR, rig.thighL, rig.legL, rig.kneeL);
        Keyframe[][] frames = new Keyframe[joints.size()][times.size()];
        boolean staged = ESGroundStaging.applies(score, fromSheath);
        int i = 0;
        for (float t : times) {
            Pose key = new Pose();
            for (Joint joint : joints) {
                JointTransform transform = basePose(score, fromSheath, rig, joint, t);
                if (score == ESGroundScore.C_END && t < .19F) {
                    // Continue the previous cut's held position before lifting.
                    var last = basePose(ESGroundScore.C, false, rig, joint, ESGroundScore.C.duration);
                    transform = blend(last, transform, t, .025F, .19F);
                }
                key.putJointData(joint.getName(), transform);
            }
            if (staged) ESGroundStaging.shape(score, fromSheath, t, rig, key);
            for (int j = 0; j < joints.size(); j++) {
                frames[j][i] = new Keyframe(t, key.get(joints.get(j).getName()));
            }
            i++;
        }
        for (int j = 0; j < joints.size(); j++) {
            clip.addJointTransform(joints.get(j).getName(), new TransformSheet(frames[j]));
        }
        clip.setClipTime(score.duration);
        clip.setBaked();
        return clip;
    }

    private static JointTransform basePose(ESGroundScore score, boolean fromSheath,
                                           HumanoidArmature rig, Joint joint, float t) {
        JointTransform base = fromSheath
                ? cut(Animations.UCHIGATANA_SHEATHING_AUTO, joint, t, 0, .105F, .225F, score.span)
                : pose(score, rig, joint, t);
        return accent(rig, joint, base, ESGroundAccent.sample(score, t));
    }

    private static JointTransform accent(HumanoidArmature rig, Joint j, JointTransform base, ESGroundAccent a) {
        JointTransform copy = base.copy();
        // Static returns do not run ActionAnimation.correctRootJoint. Strip
        // borrowed travel on every clip so a transition cannot move the body
        // away from the server position. Preserve the vertical weight shift.
        if (j == rig.rootJoint) copy.translation().x = copy.translation().z = 0;
        var q = copy.rotation();
        float deg = (float) (Math.PI / 180);
        if (j == rig.torso) q.rotateX(deg * a.lean() * .58F).rotateY(deg * a.turn() * .42F);
        else if (j == rig.chest) q.rotateX(deg * a.lean() * .42F).rotateY(deg * a.turn() * .58F);
        else if (j == rig.head) q.rotateY(deg * a.turn() * -.75F).rotateX(deg * a.lean() * -.6F);
        else if (j == rig.shoulderR) q.rotateZ(deg * a.shoulder() * .38F);
        else if (j == rig.armR) q.rotateZ(deg * a.shoulder() * .62F);
        else if (j == rig.handR) q.rotateZ(deg * a.wrist());
        else if (j == rig.armL) q.rotateX(deg * a.brace()).rotateY(deg * a.turn() * -.28F);
        return copy;
    }

    private static JointTransform pose(ESGroundScore s, HumanoidArmature rig, Joint j, float t) {
        boolean offhand = j == rig.shoulderL || j == rig.armL || j == rig.elbowL || j == rig.handL;
        if (offhand && s.shape != ESGroundScore.Shape.SHEATHE) return sample(Animations.UCHIGATANA_SHEATHING_AUTO, j, .12F);
        return switch (s.shape) {
            case OPEN -> cut(s == ESGroundScore.A1 ? Animations.UCHIGATANA_AUTO1 : Animations.UCHIGATANA_AUTO2,
                    j, t, 0, .105F, .225F, s.span);
            case CROSS -> {
                boolean ex = s == ESGroundScore.A4_EX;
                float a = s.windows.get(0).from();
                float b = s.windows.get(1).from();
                var first = cut(ex ? Animations.TACHI_AUTO1 : Animations.UCHIGATANA_AUTO1,
                        j, t, 0, a, a + .05F, b + .1F);
                var second = cut(ex ? Animations.TACHI_AUTO2 : Animations.UCHIGATANA_AUTO2,
                        j, t, a + .05F, b, b + .05F, s.span);
                yield blend(first, second, t, a + .05F, b);
            }
            // Nearby contacts on a single wide sweep share one arc, not
            // several entire full-body swings compressed into 50 milliseconds.
            case DRAW -> cut(Animations.TACHI_AUTO3, j, t, 0, .10F, .20F, s.span);
            case SPIN -> cut(s == ESGroundScore.A4 ? Animations.LONGSWORD_AUTO3 : Animations.UCHIGATANA_AUTO3,
                    j, t, 0, s.windows.get(0).from(), s.windows.get(1).to(), s.span);
            case CRESCENDO -> cut(Animations.TACHI_AUTO3, j, t, 0, .75F, 1F, s.span);
            case RUSH -> rush(s, rig, j, t);
            case FINALE -> blend(rush(s, rig, j, t), cut(Animations.UCHIGATANA_AUTO3, j, t,
                    .40F, .60F, .70F, s.span), t, .40F, .60F);
            case PAUSE -> sample(Animations.UCHIGATANA_AUTO2, j, .44F + .08F * (t / s.span));
            case RECOVER -> sample(Animations.UCHIGATANA_AUTO2, j, .52F + .33F * (t / s.span));
            case SHEATHE -> sample(Animations.BIPED_UCHIGATANA_SCRAP, j, Math.min(.45F, t));
        };
    }

    private static JointTransform rush(ESGroundScore s, HumanoidArmature rig, Joint j, float t) {
        boolean backhand = s == ESGroundScore.B3 || s == ESGroundScore.B5 || s == ESGroundScore.B7;
        var source = backhand ? Animations.TACHI_AUTO2 : Animations.UCHIGATANA_AUTO1;
        float a = s.windows.get(0).from();
        float z = s.shape == ESGroundScore.Shape.FINALE ? .40F : s.windows.get(s.windows.size() - 1).to();
        // Plant the lower body for the whole burst. The wrist changes
        // direction on each beat; the shoulder never restarts from idle.
        if (j != rig.armR && j != rig.elbowR && j != rig.handR && j != rig.toolR) {
            return cut(source, j, t, 0, a, z, z + .18F);
        }
        // Hold the last beat into recovery. B7 has a deliberate four-tick
        // break before its separate finishing cut, not a backwards sweep.
        t = Math.min(t, z);
        var sourcePhase = source.get().phases[0];
        if (t < a) return sample(source, j, sourcePhase.preDelay * (t / a));
        int index = 0;
        for (var beat : s.windows) {
            if (beat.to() >= t) {
                float fraction = unit(t, beat.from(), beat.to());
                float q = (index & 1) == 0 ? fraction : 1F - fraction;
                float extent = j == rig.armR ? .40F : .76F;
                return sample(source, j, sourcePhase.preDelay + (sourcePhase.contact - sourcePhase.preDelay)
                        * (.50F + (q - .50F) * extent));
            }
            index++;
        }
        return sample(source, j, (index & 1) == 0 ? sourcePhase.preDelay : sourcePhase.contact);
    }

    private static JointTransform cut(AnimationAccessor<? extends AttackAnimation> source, Joint j, float t,
                                      float start, float from, float to, float end) {
        var phase = source.get().phases[0];
        float tail = source.get().getAnimationClip().getClipTime();
        // EF's second Uchi sweep already crossed centre as its native hurt
        // interval begins. Tachi III reaches centre at the end of that interval.
        // Retime their poses, not the player, collider, damage or native events.
        float enter = phase.preDelay, exit = phase.contact;
        if (source == Animations.UCHIGATANA_AUTO2) {
            enter = .13F;
            exit = .235F;
        } else if (source == Animations.TACHI_AUTO3) {
            enter = .26F;
            exit = .39F;
        }
        float at;
        if (t < from) at = enter * unit(t, start, from);
        else if (t < to) at = enter + unit(t, from, to) * (exit - enter);
        else at = exit + (tail - exit) * unit(t, to, end);
        return sample(source, j, at);
    }

    private static float unit(float t, float a, float b) {
        return b <= a ? 1 : Math.max(0, Math.min(1, (t - a) / (b - a)));
    }

    private static JointTransform blend(JointTransform from, JointTransform to, float t, float a, float b) {
        float u = unit(t, a, b);
        return JointTransform.interpolate(from, to, u * u * (3 - 2 * u));
    }

    private static JointTransform sample(AnimationAccessor<? extends StaticAnimation> source, Joint joint, float t) {
        AnimationClip clip = source.get().getAnimationClip();
        var track = clip.getJointTransform(joint.getName());
        return track == null ? JointTransform.empty() : track.getInterpolatedTransform(Math.min(t, clip.getClipTime()));
    }
}
