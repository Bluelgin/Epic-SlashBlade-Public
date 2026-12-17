package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.resources.ResourceLocation;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationBuilder;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.DynamicAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.ArrayList;
import java.util.List;

/**
 * Experimental EF-only, visual-only Sword Art clips. Each clip is made from
 * existing Epic Fight BIPED tracks (no Nightfall assets and no bundled copies).
 *
 * SlashBlade continues to own SA choice, native callbacks, costs, projectiles
 * and damage. This renderer contributes no new entity, collider or hit event.
 */
public final class ESCoreArtMotions {
    private static final float FPS = 30.0F;
    private static final float JOIN_BLEND = 0.075F;

    private enum Art {
        SAKURA_END(0.86F),
        CIRCLE_SLASH(1.02F),
        PIERCING(0.61F);

        final float duration;
        AnimationAccessor<AttackAnimation> animation;
        Art(float duration) { this.duration = duration; }
    }

    /** A bounded segment of a genuine EF attack clip. No innate skill is invoked. */
    private record Segment(AnimationAccessor<? extends AttackAnimation> source,
                           float duration, float from, float to) {}

    private ESCoreArtMotions() {}

    /**
     * Epic Fight permits exactly ONE builder for a mod namespace. Extend the
     * existing ESBladeMotions builder rather than registering a second one.
     */
    static void registerInto(AnimationBuilder builder) {
        for (Art art : Art.values()) {
            art.animation = builder.nextAccessor(
                    "biped/core_art/" + art.name().toLowerCase(java.util.Locale.ROOT),
                    accessor -> new CoreArtAnimation(art, accessor));
        }
    }

    /** Null for unknown/addon SAs: never misrepresent an uninspected skill. */
    public static AnimationAccessor<? extends AttackAnimation> forArt(ResourceLocation id) {
        if (id == null || !"slashblade".equals(id.getNamespace())) return null;
        return switch (id.getPath()) {
            case "sakura_end" -> Art.SAKURA_END.animation;
            case "circle_slash" -> Art.CIRCLE_SLASH.animation;
            case "piercing" -> Art.PIERCING.animation;
            default -> null;
        };
    }

    public static boolean isPlaying(LivingEntityPatch<?> patch) {
        if (patch == null) return false;
        if (ESNativeArtMotions.isPlaying(patch)) return true;
        for (Art art : Art.values()) {
            if (art.animation == null) continue;
            var playback = patch.getAnimator().getPlayer(art.animation).orElse(null);
            if (playback != null && art.animation.equals(playback.getRealAnimation())) return true;
        }
        return false;
    }

    private static final class CoreArtAnimation extends AttackAnimation {
        private final Art art;

        CoreArtAnimation(Art art, AnimationAccessor<AttackAnimation> accessor) {
            // Intentionally null EF collider; original SA retains the ONLY damage path.
            super(0.05F, accessor, Armatures.BIPED,
                    new Phase(0.0F, 0.08F, 0.16F, art.duration, art.duration,
                            Armatures.BIPED.get().toolR, null));
            this.art = art;
        }

        @Override
        public void loadAnimation() {
            this.animationClip = compose(art, Armatures.BIPED.get());
        }

        @Override
        protected boolean shouldMove(float elapsed) {
            // Native SA movement is authoritative; EF coordinates are display-only.
            return false;
        }

        @Override
        protected void attackTick(LivingEntityPatch<?> patch,
                                  AssetAccessor<? extends DynamicAnimation> animation) {
            // Absolutely no EF attack callback or second hit stream.
        }
    }

    private static List<Segment> recipe(Art art) {
        return switch (art) {
            case SAKURA_END -> List.of(
                    new Segment(Animations.TACHI_AUTO2, 0.33F, 0.07F, 0.39F),
                    new Segment(Animations.LONGSWORD_AUTO3, 0.35F, 0.06F, 0.42F),
                    new Segment(Animations.UCHIGATANA_SHEATHING_AUTO, 0.18F, 0.02F, 0.25F));
            case CIRCLE_SLASH -> List.of(
                    new Segment(Animations.TACHI_AUTO3, 0.26F, 0.06F, 0.39F),
                    new Segment(Animations.SWORD_AUTO3, 0.26F, 0.06F, 0.40F),
                    new Segment(Animations.TACHI_AUTO1, 0.26F, 0.05F, 0.37F),
                    new Segment(Animations.UCHIGATANA_AUTO3, 0.24F, 0.08F, 0.40F));
            case PIERCING -> List.of(
                    new Segment(Animations.SPEAR_ONEHAND_AUTO, 0.26F, 0.04F, 0.29F),
                    new Segment(Animations.LONGSWORD_DASH, 0.35F, 0.04F, 0.43F));
        };
    }

    private static AnimationClip compose(Art art, HumanoidArmature armature) {
        List<Segment> segments = recipe(art);
        AnimationClip output = new AnimationClip();
        List<Joint> joints = List.of(armature.rootJoint, armature.torso, armature.chest,
                armature.head, armature.shoulderR, armature.armR, armature.elbowR,
                armature.handR, armature.toolR, armature.shoulderL, armature.armL,
                armature.elbowL, armature.handL, armature.thighR, armature.thighL,
                armature.legR, armature.legL);
        int frames = Math.max(2, Math.round(art.duration * FPS));
        for (Joint joint : joints) {
            List<Keyframe> keys = new ArrayList<>(frames + 1);
            for (int frame = 0; frame <= frames; frame++) {
                float time = Math.min(art.duration, frame / FPS);
                JointTransform transform = sample(segments, joint, time, armature);
                keys.add(new Keyframe(time, transform));
            }
            output.addJointTransform(joint.getName(), new TransformSheet(keys));
        }
        output.setClipTime(art.duration);
        output.setBaked();
        return output;
    }

    private static JointTransform sample(List<Segment> segments, Joint joint,
                                          float time, HumanoidArmature armature) {
        // The off-hand holds the original scabbard, not a borrowed two-hand grip.
        if (joint == armature.shoulderL || joint == armature.armL
                || joint == armature.elbowL || joint == armature.handL) {
            return frame(Animations.UCHIGATANA_SHEATHING_AUTO, joint, 0.12F);
        }

        float start = 0.0F;
        for (int i = 0; i < segments.size(); i++) {
            Segment current = segments.get(i);
            float end = start + current.duration();
            if (time <= end || i == segments.size() - 1) {
                float local = Math.max(0.0F, time - start);
                float portion = Math.min(1.0F, local / current.duration());
                float sourceTime = current.from() + (current.to() - current.from()) * portion;
                JointTransform value = frame(current.source(), joint, sourceTime);
                if (i > 0 && local < JOIN_BLEND) {
                    Segment previous = segments.get(i - 1);
                    JointTransform previousEnd = frame(previous.source(), joint, previous.to());
                    return JointTransform.interpolate(previousEnd, value, local / JOIN_BLEND);
                }
                return value;
            }
            start = end;
        }
        return JointTransform.empty();
    }

    private static JointTransform frame(AnimationAccessor<? extends AttackAnimation> source,
                                        Joint joint, float at) {
        AnimationClip sourceClip = source.get().getAnimationClip();
        TransformSheet track = sourceClip.getJointTransform(joint.getName());
        if (track == null) return JointTransform.empty();
        float sample = Math.max(0.0F, Math.min(at, sourceClip.getClipTime()));
        return track.getInterpolatedTransform(sample);
    }
}
