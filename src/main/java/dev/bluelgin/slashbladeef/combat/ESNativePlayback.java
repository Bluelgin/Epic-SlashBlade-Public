package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import net.minecraft.resources.ResourceLocation;
import org.joml.Quaternionf;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Shared prop timeline: only the synchronized EF player's clock owns time. */
public record ESNativePlayback(ResourceLocation combo, float sourceFrame, float elapsed,
                               boolean standby, float waistWeight, boolean linked, Quaternionf waistGuide) {
    private static final Map<AssetAccessor<?>, ESNativeClipSource.Track> CLIPS = new ConcurrentHashMap<>();
    static void register(AnimationAccessor<?> id, ESNativeClipSource.Track track) { CLIPS.put(id, track); }
    static void remove(AnimationAccessor<?> id) { CLIPS.remove(id); }
    public static boolean owns(AssetAccessor<?> animation) { return animation != null && CLIPS.containsKey(animation); }

    public static boolean stockSeatedOpening(yesman.epicfight.api.animation.types.AttackAnimation animation) {
        if (animation == null || !ESCoreMotionConfig.nativeSourceMotion()) return false;
        var track = CLIPS.get(animation.getAccessor());
        if (track == null) return false;
        return track.id.getPath().equals("combo_a1") || track.id.getPath().equals("combo_a2");
    }


    // EF lazily loads a procedural clip on first use. Asking whether that bake
    // occurred before ever loading the asset silently makes the old path win.
    static boolean prepare(AnimationAccessor<? extends yesman.epicfight.api.animation.types.StaticAnimation> id) {
        if (id == null || !id.isPresent() || !ESNativeClipSource.available()) return false;
        id.get().getAnimationClip();
        return owns(id);
    }


    public static ESNativePlayback find(LivingEntityPatch<?> patch, float partialTick) {
        if (patch == null || !ESCoreMotionConfig.nativeSourceMotion()
                || patch.getEntityState().hurt() || patch.getEntityState().knockDown()) return null;
        var player = patch.getAnimator().getPlayerFor(null);
        if (player == null) return null;
        var accessor = player.getRealAnimation();
        var track = accessor == null ? null : CLIPS.get(accessor);
        if (track == null && !patch.getEntityState().inaction()
                && patch.getOriginal().onGround() && ESNativeStanding.accessor() != null) {
            var idle = patch.getAnimator().getPlayer(ESNativeStanding.accessor()).orElse(null);
            if (idle != null && ESNativeStanding.accessor().equals(idle.getRealAnimation())) {
                player = idle;
                accessor = idle.getRealAnimation();
                track = CLIPS.get(accessor);
            }
        }
        if (track == null) return null;
        boolean linked = !accessor.equals(player.getAnimation());
        float alpha = Math.min(1F, Math.max(0F, partialTick));
        float time = linked ? 0F : player.getPrevElapsedTime()
                + (player.getElapsedTime() - player.getPrevElapsedTime()) * alpha;
        return track.play(Math.min(track.duration, Math.max(0F, time)), linked);
    }
}
