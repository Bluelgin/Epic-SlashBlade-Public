package dev.bluelgin.slashbladeef.combat;

import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import jp.nyatla.nymmd.MmdVmdMotion_BasicClass;
import jp.nyatla.nymmd.types.BoneKeyFrame;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationRegistryEvent;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.Pose;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.api.animation.property.AnimationProperty.StaticAnimationProperty;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.DynamicAnimation;
import yesman.epicfight.api.animation.types.EntityState;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntFunction;

/** Supplies the biped poses for SlashBlade's dedicated attacks on both sides. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ESBladeMotions {
    private static final String PLAYER_MOTION = "/assets/slashblade/model/pa/player_motion.vmd";
    private static final float FPS = 30.0F;
    private static final Map<String, String> BONE_MAP = Map.of(
            "body", "Root", "torso", "Torso", "head", "Head",
            "right arm", "Arm_R", "left arm", "Arm_L",
            "right leg", "Thigh_R", "left leg", "Thigh_L");

    enum Motion {
        UPPERSLASH(1600, 1617, 0.20F, 0.34F, 17.0F / FPS),
        UPPERSLASH_JUMP(1700, 1713, 0.02F, 0.26F, 0.43F,
                aim(0, 16, -14), aim(3, 4, 38), aim(7, -9, 78), aim(13, 0, 49)),
        AERIAL_CLEAVE(1800, 1812, 0.08F, 0.38F, 0.40F,
                aim(0, 25, 24), aim(4, 12, 75), aim(7, 0, 16), aim(11, 0, -54), aim(12, 0, -54)),
        // Pose sampled by the native dive and landing hit slots.
        AERIAL_CLEAVE_HIT_POSE(1812, 1817, 0.0F, 0.16F, 0.17F,
                aim(0, 0, -54), aim(5, 0, -54));

        final int firstFrame;
        final int lastFrame;
        final float preDelay;
        final float contact;
        final float recovery;
        final Aim[] bladeAim;
        AnimationAccessor<AttackAnimation> animation;

        Motion(int firstFrame, int lastFrame, float preDelay, float contact, float recovery, Aim... bladeAim) {
            this.firstFrame = firstFrame;
            this.lastFrame = lastFrame;
            this.preDelay = preDelay;
            this.contact = contact;
            this.recovery = recovery;
            this.bladeAim = bladeAim;
        }

        float duration() { return (lastFrame - firstFrame) / FPS; }

        Vector3f bladeDirection(int frame) {
            Aim first = bladeAim[0];
            for (int i = 1; i < bladeAim.length; i++) {
                Aim second = bladeAim[i];
                if (frame <= second.frame()) {
                    float alpha = (float) (frame - first.frame()) / (second.frame() - first.frame());
                    return first.direction().lerp(second.direction(), alpha).normalize();
                }
                first = second;
            }
            return first.direction();
        }
    }

    private record Aim(int frame, Vector3f vector) {
        Vector3f direction() { return new Vector3f(vector); }
    }

    private static Aim aim(int frame, float yaw, float pitch) {
        double h = Math.toRadians(yaw);
        double v = Math.toRadians(pitch);
        return new Aim(frame, new Vector3f((float) (Math.sin(h) * Math.cos(v)),
                (float) Math.sin(v), (float) (-Math.cos(h) * Math.cos(v))));
    }

    private ESBladeMotions() {}

    public static boolean isPlaying(LivingEntityPatch<?> patch) {
        if (ESGroundMotions.isPlaying(patch) || ESAirMotions.isPlaying(patch)
                || ESRapidMotions.isPlaying(patch) || ESTetraDangakuCompat.isPlaying(patch)) return true;
        for (Motion motion : Motion.values()) {
            if (motion.animation == null) continue;
            var player = patch.getAnimator().getPlayer(motion.animation).orElse(null);
            if (player != null && motion.animation.equals(player.getRealAnimation())) return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void register(AnimationRegistryEvent event) {
        event.newBuilder(SlashBladeEpicFightBridge.MOD_ID, builder -> {
            for (Motion motion : Motion.values()) {
                motion.animation = builder.nextAccessor("biped/combat/" + motion.name().toLowerCase(Locale.ROOT),
                        accessor -> new BladeAttack(motion, accessor));
            }
            ESCoreArtMotions.registerInto(builder);
            ESBasicSwordMotions.registerInto(builder);
            ESBranchMotions.registerInto(builder);
            // Keep IDs stable on both sides, including when the server opts out.
            ESNativeStanding.registerInto(builder);
            ESGroundMotions.registerInto(builder);
            ESAirMotions.registerInto(builder);
            ESNativeArtMotions.registerInto(builder);
            ESRapidMotions.registerInto(builder);
            ESTetraDangakuCompat.registerInto(builder);
        });
    }

    private static final class BladeAttack extends AttackAnimation {
        private final Motion motion;

        BladeAttack(Motion motion, AnimationAccessor<AttackAnimation> accessor) {
            super(0.05F, accessor, Armatures.BIPED, new Phase(0.0F, motion.preDelay, motion.contact,
                    motion.recovery, motion.recovery, Armatures.BIPED.get().toolR, null));
            this.motion = motion;
            if (motion == Motion.AERIAL_CLEAVE) {
                // EF ends playback when elapsed time exceeds the clip length.
                // Hold the last frame in midair while the native combo continues its dive.
                addProperty(StaticAnimationProperty.ELAPSED_TIME_MODIFIER,
                        (animation, patch, speed, previous, elapsed) -> Pair.of(previous,
                                animation == this && !patch.getOriginal().onGround()
                                        ? Math.min(elapsed, getTotalTime()) : elapsed));
                // The attack phase ends at this frame, but the client must keep it
                // instead of switching to its ordinary fall animation.
                newTimePair(motion.duration(), Float.MAX_VALUE)
                        .addState(EntityState.UPDATE_LIVING_MOTION, false);
            }
        }

        @Override
        public void loadAnimation() {
            var armature = Armatures.BIPED.get();
            if (motion == Motion.UPPERSLASH) {
                animationClip = longswordUppercut(armature);
                return;
            }
            animationClip = retarget(motion, armature);
            if (motion == Motion.AERIAL_CLEAVE) applyGreatswordDownstroke(animationClip, armature);
        }

        @Override
        protected boolean shouldMove(float elapsed) { return false; }

        @Override
        public float getPlaySpeed(LivingEntityPatch<?> patch, DynamicAnimation animation) {
            // The native dive loop starts damaging targets four ticks into the action.
            return switch (motion) {
                case AERIAL_CLEAVE -> 2.0F;
                case UPPERSLASH_JUMP -> 1.25F;
                default -> 1.0F;
            };
        }

        @Override
        protected void attackTick(LivingEntityPatch<?> patch, AssetAccessor<? extends DynamicAnimation> animation) {
            // The original ComboState schedules the hits and their knockback.
        }
    }

    private static AnimationClip longswordUppercut(HumanoidArmature armature) {
        Motion motion = Motion.UPPERSLASH;
        int frames = motion.lastFrame - motion.firstFrame;
        AnimationClip clip = new AnimationClip();
        AnimationClip longsword = Animations.LONGSWORD_AUTO2.get().getAnimationClip();
        // Hold the low windup until the native hit slot, then keep EF's authored upswing speed.
        copyJointTracks(clip, longsword, frames, frame -> {
            float time = frame / FPS;
            return time < 0.20F ? 0.12F + time * 0.4F : time;
        }, List.of(armature.rootJoint, armature.torso, armature.chest, armature.head,
                armature.thighR, armature.legR, armature.kneeR,
                armature.thighL, armature.legL, armature.kneeL,
                armature.shoulderR, armature.armR, armature.handR, armature.elbowR, armature.toolR));

        // The longsword is two-handed. Keep SlashBlade's independent scabbard arm.
        List<Keyframe> leftArm = new ArrayList<>();
        Quaternionf bind = boundRotation(armature, Pose.EMPTY_POSE, armature.armL);
        for (int frame = 0; frame <= frames; frame++) {
            Quaternionf rotation = sample(VmdSource.TRACKS.get("left arm"), motion.firstFrame + frame, false);
            Quaternionf local = new Quaternionf(bind).invert().mul(rotation).mul(bind);
            leftArm.add(new Keyframe(frame / FPS, toJointRotation(local)));
        }
        clip.addJointTransform(armature.armL.getName(), new TransformSheet(leftArm));
        clip.setClipTime(motion.duration());
        clip.setBaked();
        return clip;
    }

    private static void applyGreatswordDownstroke(AnimationClip clip, HumanoidArmature armature) {
        AnimationClip dash = Animations.GREATSWORD_DASH.get().getAnimationClip();
        int frames = Motion.AERIAL_CLEAVE.lastFrame - Motion.AERIAL_CLEAVE.firstFrame;
        // Use the windup and impact of EF's dash attack, leaving the left hand
        // on the scabbard. Coord drives EF's lunge and is deliberately not sampled.
        copyJointTracks(clip, dash, frames, frame -> 0.20F + (0.52F - 0.20F) * Math.min(frame, 10) / 10,
                List.of(armature.rootJoint, armature.torso, armature.chest, armature.head,
                        armature.shoulderR, armature.armR, armature.handR, armature.toolR));
        clip.setBaked();
    }

    private static void copyJointTracks(AnimationClip target, AnimationClip source, int frames,
            IntFunction<Float> sourceTime, List<Joint> joints) {
        for (Joint joint : joints) {
            TransformSheet track = source.getJointTransform(joint.getName());
            if (track == null) continue;
            List<Keyframe> keys = new ArrayList<>();
            for (int frame = 0; frame <= frames; frame++) {
                keys.add(new Keyframe(frame / FPS, track.getInterpolatedTransform(sourceTime.apply(frame))));
            }
            target.addJointTransform(joint.getName(), new TransformSheet(keys));
        }
    }

    private static AnimationClip retarget(Motion motion, HumanoidArmature armature) {
        Map<String, List<Keyframe>> tracks = new HashMap<>();
        Map<String, Quaternionf> bindRotations = new HashMap<>();
        BONE_MAP.forEach((source, joint) -> {
            tracks.put(joint, new ArrayList<>());
            bindRotations.put(joint, boundRotation(armature, Pose.EMPTY_POSE, armature.searchJointByName(joint)));
        });
        String tool = armature.toolR.getName();
        tracks.put(tool, new ArrayList<>());

        for (int frame = 0; frame <= motion.lastFrame - motion.firstFrame; frame++) {
            Pose pose = new Pose();
            int vmdFrame = motion.firstFrame + frame;
            float time = frame / FPS;
            BONE_MAP.forEach((source, joint) -> {
                Quaternionf sample = sample(VmdSource.TRACKS.get(source), vmdFrame, source.equals("body"));
                Quaternionf bind = bindRotations.get(joint);
                Quaternionf local = new Quaternionf(bind).invert().mul(sample).mul(bind);
                JointTransform transform = toJointRotation(local);
                pose.putJointData(joint, transform);
                tracks.get(joint).add(new Keyframe(time, transform));
            });

            // Match the same Tool_R axis used by the rendered blade and the calibrated EF collider.
            Quaternionf toolBasis = boundRotation(armature, pose, armature.toolR);
            Vector3f desired = toolBasis.transformInverse(motion.bladeDirection(frame));
            Quaternionf grip = new Quaternionf().rotationTo(new Vector3f(0, 0, -1), desired);
            tracks.get(tool).add(new Keyframe(time, toJointRotation(grip)));
        }
        AnimationClip clip = new AnimationClip();
        tracks.forEach((joint, keys) -> clip.addJointTransform(joint, new TransformSheet(keys)));
        clip.setClipTime(motion.duration());
        clip.setBaked();
        return clip;
    }

    private static Quaternionf boundRotation(HumanoidArmature armature, Pose pose, Joint joint) {
        var matrix = armature.getBoundTransformFor(pose, joint);
        return new Matrix3f(matrix.m00, matrix.m01, matrix.m02,
                matrix.m10, matrix.m11, matrix.m12, matrix.m20, matrix.m21, matrix.m22)
                .getNormalizedRotation(new Quaternionf());
    }

    private static JointTransform toJointRotation(Quaternionf rotation) {
        // EF's OpenMatrix4f.fromQuaternion uses the inverse of JOML's convention.
        return JointTransform.rotation(rotation.conjugate());
    }

    private static Quaternionf sample(BoneKeyFrame[] keys, int frame, boolean body) {
        if (keys == null || keys.length == 0) return new Quaternionf();
        BoneKeyFrame previous = keys[0];
        for (BoneKeyFrame next : keys) {
            if (frame <= next.fFrameNo) {
                if (next.fFrameNo <= previous.fFrameNo) return rotation(next, body);
                float alpha = (frame - previous.fFrameNo) / (next.fFrameNo - previous.fFrameNo);
                return rotation(previous, body).slerp(rotation(next, body), alpha);
            }
            previous = next;
        }
        return rotation(previous, body);
    }

    private static Quaternionf rotation(BoneKeyFrame key, boolean body) {
        var q = key.vec4Rotate;
        // Resharped uses different axis signs for the player root and its model parts.
        return new Quaternionf((float) (body ? -q.x : q.x), (float) (body ? q.y : -q.y),
                (float) -q.z, (float) q.w).normalize();
    }

    private static final class VmdSource {
        static final Map<String, BoneKeyFrame[]> TRACKS = read();

        private static Map<String, BoneKeyFrame[]> read() {
            try (InputStream stream = ComboStateRegistry.class.getResourceAsStream(PLAYER_MOTION)) {
                var vmd = new MmdVmdMotion_BasicClass(Objects.requireNonNull(stream, PLAYER_MOTION));
                Map<String, BoneKeyFrame[]> tracks = new HashMap<>();
                for (var motion : vmd.refMotionDataArray()) tracks.put(motion.szBoneName, motion.pKeyFrames);
                return Map.copyOf(tracks);
            } catch (Exception error) {
                LogUtils.getLogger().error("Could not read Resharped player motion {}", PLAYER_MOTION, error);
                return Map.of();
            }
        }
    }
}
