package dev.bluelgin.slashbladeef.combat;

import net.minecraft.resources.ResourceLocation;
import java.util.Map;

/**
 * Declarative, audited visual ownership for SlashBlade Combos.
 *
 * NORMAL: client EF Tool_R blade trail only.
 * HYBRID: the same legacy trail plus ONE short, detached 1.20.1 slash arc.
 * SPECIAL_ART: native SlashBlade SA owns its own unique visual and damage.
 *
 * These are appearance contracts, NOT damage/Combo/execution policies. Never
 * use the visual profile to spawn a native EntitySlashEffect or perform hits.
 * A future addon visual profile can be registered only after review, rather
 * than implicitly turning all unfamiliar Combo IDs into hybrid attacks.
 */
public final class ESVisualStyleProfiles {
    public enum Mode { LEGACY, HYBRID, SPECIAL_ART }

    public record Profile(Mode mode, int modernArcCount,
                          float modernArcScale, float modernArcBrightness,
                          int modernArcLifetime) {
        public Profile {
            if (modernArcCount < 0 || modernArcCount > 1
                    || modernArcScale <= 0 || modernArcBrightness < 0 || modernArcBrightness > 1
                    || modernArcLifetime < 1) throw new IllegalArgumentException("Unsafe ES visual profile");
            if (mode != Mode.HYBRID && modernArcCount != 0)
                throw new IllegalArgumentException("Only hybrid moves have a modern overlay");
        }
    }

    private static final Profile LEGACY = new Profile(Mode.LEGACY, 0, 1.0F, 1.0F, 8);
    private static final Profile NATIVE_SA = new Profile(Mode.SPECIAL_ART, 0, 1.0F, 1.0F, 8);

    // Only the two explicitly approved combo states get doubled sword light.
    // Keep them in a tiny table, not spread across render callbacks.
    private static final Map<ResourceLocation, Profile> BY_COMBO = Map.of(
        new ResourceLocation("slashblade", "rapid_slash"),
            new Profile(Mode.HYBRID, 1, 1.18F, 0.46F, 6),
        new ResourceLocation("slashblade", "rising_star"),
            new Profile(Mode.HYBRID, 1, 1.10F, 0.42F, 6)
    );

    private ESVisualStyleProfiles() {}

    public static Profile forCombo(ResourceLocation combo) {
        if (combo == null) return LEGACY;
        if (ESComboCatalog.role(combo) == ESComboCatalog.Role.NATIVE_ART) return NATIVE_SA;
        return BY_COMBO.getOrDefault(combo, LEGACY);
    }

    /** This gate is strictly for the cosmetic, client-only modern overlay. */
    public static boolean allowsModernOverlay(ResourceLocation combo) {
        Profile profile = forCombo(combo);
        return profile.mode() == Mode.HYBRID && profile.modernArcCount() == 1;
    }

    /**
     * Tint strength rather than lying about alpha support of SlashEffectRenderer.
     * Actual shader transparency is still controlled by the native renderer's
     * lifetime fade, so these are approximate brightness presets, not opacity.
     */
    public static int tintForOverlay(int rgb, float brightness) {
        float weight = Math.max(0F, Math.min(1F, brightness));
        int red = Math.round(((rgb >>> 16) & 255) * weight);
        int green = Math.round(((rgb >>> 8) & 255) * weight);
        int blue = Math.round((rgb & 255) * weight);
        return (red << 16) | (green << 8) | blue;
    }
}
