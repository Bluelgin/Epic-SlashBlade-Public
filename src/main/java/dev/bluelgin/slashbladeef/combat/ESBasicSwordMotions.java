package dev.bluelgin.slashbladeef.combat;

import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import dev.bluelgin.slashbladeef.combat.ESBladeTempo.Tier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import yesman.epicfight.api.animation.property.AnimationProperty.ActionAnimationProperty;
import yesman.epicfight.api.animation.property.AnimationProperty.AttackPhaseProperty;
import yesman.epicfight.api.animation.types.EntityState;
import yesman.epicfight.api.utils.math.ValueModifier;
import yesman.epicfight.api.utils.math.Vec3f;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationPlayer;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationBuilder;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.LivingMotions;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.api.animation.property.AnimationProperty.AttackAnimationProperty;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.AttackAnimation.Phase;
import yesman.epicfight.api.animation.types.BasicAttackAnimation;
import yesman.epicfight.api.animation.types.DynamicAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.skill.SkillDataKeys;
import yesman.epicfight.skill.SkillSlots;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;

/**
 * Three-hit EF sword profile sampled from EF Core BIPED clips. A4 remains available to operator previews.
 * EF owns normal attack movement, contact and recovery. SlashBlade tracks
 * combo progression and its Shift/EX successors.
 */
public final class ESBasicSwordMotions {
    private static final float FPS = 30.0F;
    private static final float A2_WINDUP_END = 0.15F;
    private static final int INPUT_BUFFER_TICKS = 3;
    private static final float FOLLOWUP_BASIS_ATTACK_SPEED = 1.6F;
    private static final float OPENING_SPEED_FACTOR = 0.70F;
    private static final float FINISHER_SPEED_FACTOR = 0.45F;
    private static final float LEGACY_A4_PLAY_SPEED = 1.10F;

    private enum Motion {
        A1(0.0F), DRAW(0.0F), A2(0.0F), A3(0.84F), A4(0.52F);

        final float duration;
        final EnumMap<Tier, AnimationAccessor<? extends AttackAnimation>> animations = new EnumMap<>(Tier.class);

        Motion(float duration) {
            this.duration = duration;
        }
    }

    private ESBasicSwordMotions() {}

    /** EF permits exactly one builder per namespace. */
    static void registerInto(AnimationBuilder builder) {
        for (Motion motion : Motion.values()) {
            for (Tier tier : Tier.values()) {
                String path = "biped/combat/basic_" + motion.name().toLowerCase(Locale.ROOT);
                if (tier != Tier.BALANCED) path += "_" + tier.name().toLowerCase(Locale.ROOT);
                if (motion != Motion.A3 && motion != Motion.A4) {
                    motion.animations.put(tier, builder.<BasicAttackAnimation>nextAccessor(path,
                            accessor -> new OpeningAnimation(motion, tier, accessor)));
                } else {
                    motion.animations.put(tier, builder.<BasicAttackAnimation>nextAccessor(path,
                            accessor -> new BasicSwordAnimation(motion, tier, accessor)));
                }
            }
        }
    }

    public static AnimationAccessor<? extends AttackAnimation> forCombo(ResourceLocation combo) {
        return forCombo(combo, Tier.BALANCED);
    }

    static AnimationAccessor<? extends AttackAnimation> forCombo(ResourceLocation combo, Tier tier) {
        Motion motion = motionForCombo(combo);
        return motion == null ? null : motion.animations.get(tier);
    }

    static AnimationAccessor<? extends AttackAnimation> drawOpening(Tier tier) {
        return Motion.DRAW.animations.get(tier);
    }

    public static boolean isSheathed(PlayerPatch<?> patch) {
        var passive = patch.getSkill(SkillSlots.WEAPON_PASSIVE);
        return (passive != null && passive.getDataManager()
                .getDataValueOptional(SkillDataKeys.SHEATH.get()).orElse(false))
                || Animations.BIPED_HOLD_UCHIGATANA_SHEATHING.equals(
                        patch.getAnimator().getLivingAnimation(LivingMotions.IDLE, null));
    }

    public static float drawTime(PlayerPatch<?> patch, float partialTicks) {
        for (var draw : Motion.DRAW.animations.values()) {
            var playback = patch.getAnimator().getPlayer(draw).orElse(null);
            if (playback != null && draw.equals(playback.getRealAnimation())) {
                return draw.equals(playback.getAnimation())
                        ? Mth.lerp(partialTicks, playback.getPrevElapsedTime(), playback.getElapsedTime()) : 0;
            }
        }
        return -1;
    }

    private static Motion motionForCombo(ResourceLocation combo) {
        if (combo == null || !"slashblade".equals(combo.getNamespace())) return null;
        return switch (combo.getPath()) {
            case "combo_a1" -> Motion.A1;
            case "combo_a2" -> Motion.A2;
            case "combo_a3" -> Motion.A3;
            case "combo_a4" -> Motion.A4;
            default -> null;
        };
    }

    static AnimationAccessor<? extends AttackAnimation> tachiFor(ResourceLocation combo) {
        Motion motion = motionForCombo(combo);
        if (motion == Motion.A1) return Animations.TACHI_AUTO1;
        if (motion == Motion.A2) return Animations.TACHI_AUTO2;
        if (motion == Motion.A3) return Animations.TACHI_AUTO3;
        return null;
    }

    static boolean isDraw(AssetAccessor<?> animation) {
        return Motion.DRAW.animations.containsValue(animation);
    }

    static ResourceLocation tachiComboFor(AssetAccessor<?> animation) {
        int stage = tachiStage(animation);
        return stage > 0 ? new ResourceLocation("slashblade", "combo_a" + stage) : null;
    }

    public static boolean matchesTachiGroundAsset(LivingEntityPatch<?> patch, AssetAccessor<?> animation) {
        if (patch == null || !ESCoreMotionConfig.tachiSheathFusion()
                || !CombatOwnership.isManagedSword(patch.getOriginal()) || tachiStage(animation) == 0) return false;
        var combo = patch.getOriginal().getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getComboSeq()).orElse(null);
        return combo != null && "slashblade".equals(combo.getNamespace())
                && combo.getPath().matches("combo_a[123](_end[23]?)?");
    }

    private static int tachiStage(AssetAccessor<?> animation) {
        if (Animations.TACHI_AUTO1.equals(animation)) return 1;
        if (Animations.TACHI_AUTO2.equals(animation)) return 2;
        if (Animations.TACHI_AUTO3.equals(animation)) return 3;
        return 0;
    }

    public static boolean isTachiGround(LivingEntityPatch<?> patch) {
        var playback = tachiPlayback(patch);
        return playback != null;
    }

    private static AnimationPlayer tachiPlayback(LivingEntityPatch<?> patch) {
        if (patch == null || !ESCoreMotionConfig.tachiSheathFusion()
                || !CombatOwnership.isManagedSword(patch.getOriginal())) return null;
        var combo = patch.getOriginal().getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getComboSeq()).orElse(null);
        if (combo == null || !"slashblade".equals(combo.getNamespace())
                || !combo.getPath().matches("combo_a[123](_end[23]?)?")) return null;
        var motion = switch (combo.getPath().charAt(7)) {
            case '1' -> Animations.TACHI_AUTO1;
            case '2' -> Animations.TACHI_AUTO2;
            default -> Animations.TACHI_AUTO3;
        };
        var playback = patch.getAnimator().getPlayer(motion).orElse(null);
        return playback != null && motion.equals(playback.getRealAnimation()) ? playback : null;
    }

    public static boolean isForCombo(ResourceLocation combo,
                                     AssetAccessor<?> accessor) {
        Motion motion = motionForCombo(combo);
        return ((motion == Motion.A3 || motion == Motion.A4) && motion.animations.containsValue(accessor))
                || (ESCoreMotionConfig.tachiSheathFusion() && accessor != null && accessor.equals(tachiFor(combo)));
    }

    static int minimumIntervalTicks(ResourceLocation combo, AssetAccessor<?> accessor,
                                    LivingEntityPatch<?> patch) {
        if ((!isForCombo(combo, accessor) && !isOpening(combo, accessor)
                && !ESBranchMotions.isBranch(accessor))
                || !(accessor.get() instanceof AttackAnimation attack)) return 0;
        float speed = attack.getPlaySpeed(patch, attack);
        if (!Float.isFinite(speed) || speed <= 0.0F) speed = 1.0F;
        return Math.max(1, Mth.ceil(attack.phases[0].recovery * 20.0F / speed));
    }

    public static int inputBufferTicks() { return INPUT_BUFFER_TICKS; }

    public static int currentId(LivingEntityPatch<?> patch) {
        var playback = currentPlayback(patch);
        return playback != null && playback.getRealAnimation() instanceof AnimationAccessor<?> accessor ? accessor.id() : -1;
    }

    public static boolean isCurrent(LivingEntityPatch<?> patch, int animationId) {
        var playback = currentPlayback(patch);
        return animationId >= 0 && currentId(patch) == animationId;
    }

    private static boolean isOpening(ResourceLocation combo, AssetAccessor<?> accessor) {
        Motion motion = motionForCombo(combo);
        return ((motion == Motion.A1 || motion == Motion.A2) && motion.animations.containsValue(accessor))
                || (motion == Motion.A1 && Motion.DRAW.animations.containsValue(accessor));
    }

    /** Presentation lookup: exact registered ground motion, not a weapon or combo-name guess. */
    public static int presentationStage(LivingEntityPatch<?> patch) {
        var playback = currentPlayback(patch);
        if (playback == null) return 0;
        var animation = playback.getRealAnimation();
        if (Motion.A1.animations.containsValue(animation) || Motion.DRAW.animations.containsValue(animation)) return 1;
        if (Motion.A2.animations.containsValue(animation)) return 2;
        if (Motion.A3.animations.containsValue(animation)) return 3;
        return tachiStage(animation);
    }

    /** Extra sample window for the exact resolved motion. It is render-only. */
    public static boolean inPresentationSwing(LivingEntityPatch<?> patch, int stage, float partialTick) {
        if (stage < 1 || stage > 3) return false;
        var playback = currentPlayback(patch);
        if (playback == null || !playback.getAnimation().equals(playback.getRealAnimation())
                || !(playback.getRealAnimation().get() instanceof AttackAnimation attack)) return false;
        var phase = attack.phases[0];
        float age = Mth.lerp(partialTick, playback.getPrevElapsedTime(), playback.getElapsedTime());
        return ESGroundSequencePace.ribbonWindow(age, phase.preDelay, phase.contact, phase.recovery);
    }

    public static boolean isPlaying(LivingEntityPatch<?> patch) {
        return currentPlayback(patch) != null;
    }

    static ResourceLocation currentCombo(LivingEntityPatch<?> patch) {
        var playback = currentPlayback(patch);
        if (playback == null) return null;
        int tachi = tachiStage(playback.getRealAnimation());
        if (tachi > 0) return new ResourceLocation("slashblade", "combo_a" + tachi);
        for (Motion motion : Motion.values()) {
            if (motion.animations.containsValue(playback.getRealAnimation())) {
                return new ResourceLocation("slashblade", "combo_"
                        + (motion == Motion.DRAW ? "a1" : motion.name().toLowerCase(Locale.ROOT)));
            }
        }
        return null;
    }

    private static AnimationPlayer currentPlayback(LivingEntityPatch<?> patch) {
        if (patch == null) return null;
        for (Motion motion : Motion.values()) {
            for (var animation : motion.animations.values()) {
                var playback = patch.getAnimator().getPlayer(animation).orElse(null);
                if (playback != null && animation.equals(playback.getRealAnimation())) return playback;
            }
        }
        return tachiPlayback(patch);
    }

    public static int ticksToRecovery(LivingEntityPatch<?> patch) {
        var playback = currentPlayback(patch);
        if (playback == null || !playback.getAnimation().equals(playback.getRealAnimation())
                || !(playback.getRealAnimation().get() instanceof AttackAnimation attack)) return -1;
        float speed = attack.getPlaySpeed(patch, attack);
        if (!Float.isFinite(speed) || speed <= 0.0F) return -1;
        return Mth.ceil((attack.phases[0].recovery - playback.getElapsedTime()) * 20.0F / speed);
    }

    /** Use the existing EF damage-confirmed playback, never add a second sound. */
    private static boolean useContactAudio(LivingEntityPatch<?> patch, Phase phase) {
        return ESCoreMotionConfig.basicContactAudio() && patch instanceof PlayerPatch<?> player
                && CombatOwnership.isManagedSword(player.getOriginal())
                && phase.getProperty(AttackPhaseProperty.HIT_SOUND).isEmpty();
    }

    private static final class OpeningAnimation extends BasicAttackAnimation {
        private final Motion motion;
        private final Tier tier;

        OpeningAnimation(Motion motion, Tier tier, AnimationAccessor<BasicAttackAnimation> accessor) {
            super(motion == Motion.A1 ? 0.035F : 0.055F,
                    motion == Motion.A1 ? ESAttackRhythm.openingTime(false, 0.15F) : motion == Motion.DRAW ? 0.10F : a2Time(0.05F),
                    motion == Motion.A1 ? ESAttackRhythm.openingTime(false, 0.25F) : motion == Motion.DRAW ? 0.20F : a2Time(A2_WINDUP_END),
                    motion == Motion.A1 ? 0.49F : motion == Motion.DRAW ? 0.48F : 0.64F,
                    null, Armatures.BIPED.get().toolR, accessor, Armatures.BIPED);
            this.motion = motion;
            this.tier = tier;
            setResourceLocation("epicfight", switch (motion) {
                case DRAW -> "biped/combat/uchigatana_sheath_auto";
                case A1 -> "biped/combat/uchigatana_auto1";
                default -> "biped/combat/sword_auto2";
            });
            addProperty(AttackAnimationProperty.BASIS_ATTACK_SPEED, motion != Motion.A2 ? 2.0F : FOLLOWUP_BASIS_ATTACK_SPEED);
            addProperty(AttackAnimationProperty.ATTACK_SPEED_FACTOR, OPENING_SPEED_FACTOR);
            if (motion != Motion.A2) addProperty(AttackPhaseProperty.DAMAGE_MODIFIER, ValueModifier.multiplier(0.90F));
            addProperty(ActionAnimationProperty.STOP_MOVEMENT, true);
            addProperty(ActionAnimationProperty.MOVE_ON_LINK, false);
            addProperty(ActionAnimationProperty.COORD_GET, (animation, patch, sheet, previous, current) ->
                    groundedStep(patch, previous, current, phases[0].contact,
                            motion == Motion.A2 ? 0.12F : 0.14F));
            commitment(phases[0]);
        }

        private void commitment(Phase phase) {
            stateSpectrumBlueprint.removeState(EntityState.MOVEMENT_LOCKED)
                    .newTimePair(0.0F, ESAttackRhythm.mobilityEnd(phase.recovery)).addState(EntityState.MOVEMENT_LOCKED, true);
            stateSpectrumBlueprint.removeState(EntityState.TURNING_LOCKED)
                    .newTimePair(0.05F, ESAttackRhythm.mobilityEnd(phase.recovery)).addState(EntityState.TURNING_LOCKED, true);
            stateSpectrumBlueprint.removeState(EntityState.CAN_SKILL_EXECUTION)
                    .newTimePair(0.0F, ESAttackRhythm.mobilityEnd(phase.recovery)).addState(EntityState.CAN_SKILL_EXECUTION, false);
        }

        @Override
        protected SoundEvent getHitSound(LivingEntityPatch<?> patch, Phase phase) {
            return useContactAudio(patch, phase) ? ESBasicContactSounds.get(false) : super.getHitSound(patch, phase);
        }

        @Override
        public void tick(LivingEntityPatch<?> patch) {
            brake(patch, this);
            super.tick(patch);
        }

        @Override
        public void linkTick(LivingEntityPatch<?> patch, AssetAccessor<? extends DynamicAnimation> animation) {
            brake(patch, this);
            super.linkTick(patch, animation);
        }

        @Override
        public void loadAnimation() {
            super.loadAnimation();
            if (motion == Motion.DRAW) return;
            AnimationClip original = getAnimationClip();
            AnimationClip retimed = new AnimationClip();
            float clipEnd = Math.max(ESAttackRhythm.openingTime(motion == Motion.A2, original.getClipTime()),
                    ESAttackRhythm.mobilityEnd(phases[0].recovery) + .04F);
            original.getJointTransforms().forEach((joint, sheet) -> {
                java.util.TreeSet<Float> times = new java.util.TreeSet<>();
                for (Keyframe frame : sheet.getKeyframes()) times.add(frame.time());
                for (float time = 0; time < original.getClipTime(); time += 1 / FPS) times.add(time);
                for (float knot : new float[]{0, .05F, .15F, .25F, .32F, .42F}) {
                    if (knot <= original.getClipTime()) times.add(knot);
                }
                var frames = times.stream().map(time -> new Keyframe(
                        ESAttackRhythm.openingTime(motion == Motion.A2, time),
                        supportedPose(sheet.getInterpolatedTransform(time), joint,
                                ESAttackRhythm.openingTime(motion == Motion.A2, time), phases[0],
                                motion == Motion.A2 ? -1 : 1))).toArray(Keyframe[]::new);
                if (frames[frames.length - 1].time() < clipEnd) {
                    frames = java.util.Arrays.copyOf(frames, frames.length + 1);
                    frames[frames.length - 1] = new Keyframe(clipEnd,
                            sheet.getInterpolatedTransform(original.getClipTime()).copy());
                }
                retimed.addJointTransform(joint, new TransformSheet(frames));
            });
            retimed.setClipTime(clipEnd);
            retimed.setBaked();
            this.animationClip = retimed;
        }

        @Override
        public float getPlaySpeed(LivingEntityPatch<?> patch, DynamicAnimation animation) {
            float speed = ESAttackRhythm.cappedSpeed(super.getPlaySpeed(patch, animation) * tier.rate, tier.rate);
            return ESGroundSequencePace.rate(speed, motion == Motion.A2 ? 2 : 1,
                    ESCoreMotionConfig.basicSwordMeasuredPace());
        }
    }

    private static float a2Time(float originalTime) {
        return ESAttackRhythm.openingTime(true, originalTime);
    }

    private static final class BasicSwordAnimation extends BasicAttackAnimation {
        private final Motion motion;
        private final Tier tier;

        BasicSwordAnimation(Motion motion, Tier tier, AnimationAccessor<BasicAttackAnimation> accessor) {
            super(0.05F, accessor, Armatures.BIPED, phase(motion));
            this.motion = motion;
            this.tier = tier;
            addProperty(AttackAnimationProperty.BASIS_ATTACK_SPEED, FOLLOWUP_BASIS_ATTACK_SPEED);
            if (motion == Motion.A3) addProperty(AttackAnimationProperty.ATTACK_SPEED_FACTOR, FINISHER_SPEED_FACTOR);
            Phase phase = phases[0];
            addProperty(AttackPhaseProperty.DAMAGE_MODIFIER,
                    ValueModifier.multiplier(motion == Motion.A3 ? 1.25F : 1.85F));
            addProperty(ActionAnimationProperty.REMOVE_DELTA_MOVEMENT, false);
            if (motion == Motion.A3) addProperty(ActionAnimationProperty.STOP_MOVEMENT, true);
            addProperty(ActionAnimationProperty.MOVE_ON_LINK, false);
            addProperty(ActionAnimationProperty.COORD_GET, (animation, patch, sheet, previous, current) -> {
                return groundedStep(patch, previous, current, phase.contact,
                        motion == Motion.A3 ? 0.16F : 0.28F);
            });
            stateSpectrumBlueprint.removeState(EntityState.TURNING_LOCKED)
                    .newTimePair(motion == Motion.A3 ? 0.05F : phase.preDelay,
                            motion == Motion.A3 ? ESAttackRhythm.mobilityEnd(phase.recovery) : phase.contact)
                    .addState(EntityState.TURNING_LOCKED, true);
            stateSpectrumBlueprint.removeState(EntityState.MOVEMENT_LOCKED)
                    .newTimePair(0.0F, motion == Motion.A3 ? ESAttackRhythm.mobilityEnd(phase.recovery) : phase.contact)
                    .addState(EntityState.MOVEMENT_LOCKED, true);
            if (motion == Motion.A3) {
                stateSpectrumBlueprint.removeState(EntityState.CAN_SKILL_EXECUTION)
                        .newTimePair(0.0F, ESAttackRhythm.mobilityEnd(phase.recovery)).addState(EntityState.CAN_SKILL_EXECUTION, false);
            }
        }

        @Override
        protected SoundEvent getHitSound(LivingEntityPatch<?> patch, Phase phase) {
            return motion == Motion.A3 && useContactAudio(patch, phase)
                    ? ESBasicContactSounds.get(true) : super.getHitSound(patch, phase);
        }

        @Override
        public void tick(LivingEntityPatch<?> patch) {
            if (motion == Motion.A3) brake(patch, this);
            super.tick(patch);
        }

        @Override
        public void linkTick(LivingEntityPatch<?> patch, AssetAccessor<? extends DynamicAnimation> animation) {
            if (motion == Motion.A3) brake(patch, this);
            super.linkTick(patch, animation);
        }

        @Override
        public void loadAnimation() {
            this.animationClip = compose(motion, Armatures.BIPED.get());
        }

        @Override
        protected boolean shouldMove(float elapsed) {
            // Leave room for the final tick to reach the end of the easing curve.
            return elapsed <= phases[0].contact + 0.085F;
        }

        @Override
        public float getPlaySpeed(LivingEntityPatch<?> patch, DynamicAnimation animation) {
            float speed = super.getPlaySpeed(patch, animation) * tier.rate;
            return motion == Motion.A4 ? speed * LEGACY_A4_PLAY_SPEED
                    : ESGroundSequencePace.rate(ESAttackRhythm.cappedSpeed(speed, tier.rate), 3,
                            ESCoreMotionConfig.basicSwordMeasuredPace());
        }
    }

    private static float stepProgress(float time, float end) {
        float fraction = Mth.clamp((time - 0.06F) / (end - 0.075F), 0.0F, 1.0F);
        return fraction * fraction * (3.0F - 2.0F * fraction);
    }

    private static Vec3f groundedStep(LivingEntityPatch<?> patch, float previous, float current,
                                      float contact, float distance) {
        if (!patch.getOriginal().onGround()) return new Vec3f(0, 0, 0);
        float end = contact + 0.035F;
        float step = distance * (stepProgress(current, end) - stepProgress(previous, end));
        float yaw = patch.getYRot() * Mth.DEG_TO_RAD;
        return new Vec3f(-Mth.sin(yaw) * step, 0, Mth.cos(yaw) * step);
    }

    private static void brake(LivingEntityPatch<?> patch, AttackAnimation animation) {
        var playback = patch.getAnimator().getPlayerFor(animation.getAccessor());
        if (patch.getOriginal().onGround() && playback.getElapsedTime() < ESAttackRhythm.mobilityEnd(animation.phases[0].recovery)) {
            var velocity = patch.getOriginal().getDeltaMovement();
            patch.getOriginal().setDeltaMovement(0, velocity.y, 0);
        }
    }

    private static Phase phase(Motion motion) {
        return motion == Motion.A3
                ? new Phase(0.0F, 0.085F, 0.12F, 0.24F, 0.68F, motion.duration,
                        Armatures.BIPED.get().toolR, null)
                : new Phase(0.0F, 0.08F, 0.11F, 0.23F, 0.35F, motion.duration,
                        Armatures.BIPED.get().toolR, null);
    }

    private static AnimationClip compose(Motion motion, HumanoidArmature armature) {
        AnimationClip output = new AnimationClip();
        List<Joint> joints = List.of(armature.rootJoint, armature.torso, armature.chest,
                armature.head, armature.shoulderR, armature.armR, armature.elbowR,
                armature.handR, armature.toolR, armature.shoulderL, armature.armL,
                armature.elbowL, armature.handL, armature.thighR, armature.thighL,
                armature.legR, armature.legL, armature.kneeR, armature.kneeL);
        float contactEnd = phase(motion).contact;
        int frameCount = Math.max(2, Math.round(motion.duration * FPS));
        java.util.TreeSet<Float> times = new java.util.TreeSet<>();
        for (int frame = 0; frame <= frameCount; frame++) times.add(motion.duration * frame / frameCount);
        if (motion == Motion.A3) {
            for (TransformSheet sheet : Animations.SWORD_AUTO3.get().getAnimationClip().getJointTransforms().values()) {
                for (Keyframe frame : sheet.getKeyframes()) {
                    if (frame.time() >= .04F && frame.time() <= .53F) {
                        times.add(ESAttackRhythm.finisherTime(frame.time()));
                    }
                }
            }
        }
        // Preserve authored speed changes and contact anchors in the baked clip.
        for (float knot : new float[]{.035F, .05F, .065F, .085F, .12F, .20F, .24F, .38F, .60F, .68F, .80F}) {
            if (knot < motion.duration) times.add(knot);
        }
        for (Joint joint : joints) {
            List<Keyframe> frames = new ArrayList<>(times.size());
            for (float time : times) {
                JointTransform transform = sample(motion, joint, time, contactEnd, armature);
                if (motion == Motion.A3) transform = supportedPose(transform, joint.getName(), time, phase(motion), 1);
                frames.add(new Keyframe(time, transform));
            }
            output.addJointTransform(joint.getName(), new TransformSheet(frames));
        }
        output.setClipTime(motion.duration);
        output.setBaked();
        return output;
    }

    private static JointTransform sample(Motion motion, Joint joint, float time,
                                         float contactEnd, HumanoidArmature armature) {
        boolean third = motion == Motion.A3;
        float sourceContact = third ? 0.18F : 0.30F;
        float sourceStart = third ? 0.04F : 0.1167F;
        float sourceTime = third ? ESAttackRhythm.finisherSource(time) : time <= contactEnd
                ? Mth.lerp(time / contactEnd, sourceStart, sourceContact)
                : Mth.lerp((time - contactEnd) / (motion.duration - contactEnd),
                        sourceContact, third ? 0.53F : 0.58F);
        var source = third ? Animations.SWORD_AUTO3 : Animations.UCHIGATANA_AUTO2;
        if (joint == armature.shoulderL || joint == armature.armL
                || joint == armature.elbowL || joint == armature.handL) {
            JointTransform hold = pose(Animations.UCHIGATANA_SHEATHING_AUTO, joint, 0.12F);
            float support = third ? .18F * (float)Math.sin(Math.PI * time / motion.duration) : 0;
            return JointTransform.interpolate(hold, pose(source, joint, sourceTime), support);
        }
        JointTransform next = pose(source, joint, sourceTime);
        float transition = third ? (joint == armature.rootJoint ? 0.065F
                : joint == armature.torso || joint == armature.chest ? 0.05F : 0.035F) : 0.10F;
        if (time >= transition) return next;

        // Begin from the previous stage's actionable recovery pose.
        var previous = third ? Animations.SWORD_AUTO2 : Animations.SWORD_AUTO3;
        return JointTransform.interpolate(pose(previous, joint, third ? ESAttackRhythm.openingSource(true, 0.64F) : 0.26F),
                next, time / transition);
    }

    private static JointTransform supportedPose(JointTransform original, String joint, float time,
                                                Phase phase, float direction) {
        JointTransform result = original.copy();
        float load = ESAttackRhythm.bodyLoad(time, phase.preDelay, phase.contact, phase.recovery);
        // Keep EF's foot/root support and wrist/tool relationship. These small
        // opposing torso/chest loads settle before either hit boundary.
        if (joint.equals(Armatures.BIPED.get().torso.getName())) {
            result.rotation().rotateY(-direction * .055F * load);
        } else if (joint.equals(Armatures.BIPED.get().chest.getName())) {
            result.rotation().rotateX(-.045F * load).rotateY(direction * .085F * load);
        }
        return result;
    }

    private static JointTransform pose(AnimationAccessor<? extends AttackAnimation> source,
                                       Joint joint, float time) {
        AnimationClip clip = source.get().getAnimationClip();
        TransformSheet sheet = clip.getJointTransform(joint.getName());
        return sheet == null ? JointTransform.empty() : sheet.getInterpolatedTransform(
                Math.max(0.0F, Math.min(time, clip.getClipTime())));
    }
}

