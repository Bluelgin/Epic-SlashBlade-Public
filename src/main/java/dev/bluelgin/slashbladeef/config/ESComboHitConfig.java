package dev.bluelgin.slashbladeef.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/**
 * Server-side hit ownership for verified SlashBlade melee combo states.
 * Toggle OFF to restore original native-complex fallback while a particular
 * animation/collider is being calibrated. Does not change native SA entities.
 */
public final class ESComboHitConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue EF_COMPLEX_MELEE;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.push("melee");
        EF_COMPLEX_MELEE = builder.comment(
                "In EF battle mode, execute audited SlashBlade complex-melee strike slots",
                "through the actual EF weapon collider and attack path, NOT damaging",
                "native SlashEffect entities. Native Combo timing/movement is retained.",
                "Special Arts, native/mining mode, and other mods are unaffected.",
                "Set false to restore native-complex melee fallback for diagnostics.")
                .define("ef_complex_melee", true);
        builder.pop();
        SPEC = builder.build();
    }

    private ESComboHitConfig() {}

    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, SPEC,
                "sb_ef_bridge-server.toml");
    }

    public static boolean enabled() {
        return EF_COMPLEX_MELEE.get();
    }
}
