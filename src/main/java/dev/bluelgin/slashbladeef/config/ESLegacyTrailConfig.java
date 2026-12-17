package dev.bluelgin.slashbladeef.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/**
 * EF battle mode visual-only trail renderer. These options are CLIENT-side
 * and never affect hit authority, combat events, damage, NBT or multiplayer.
 */
public final class ESLegacyTrailConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue LEGACY_TRAIL;
    public static final ForgeConfigSpec.BooleanValue BASIC_POLISH, BASIC_RAZOR_EDGE, BASIC_FULL_SWING, BASIC_AUTHORED_RIBBON, BASIC_DOUBLE_FLOW;
    public static final ForgeConfigSpec.BooleanValue BASIC_CLASSIC_AFTERGLOW;
    public static final ForgeConfigSpec.BooleanValue HIDE_NATIVE_MELEE_SLASH;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.comment("Epic SlashBlade client appearance: independent of combat damage")
                .push("legacy_trail");
        LEGACY_TRAIL = b.comment(
                "Use the pose-driven blade trail. A1-A4 use the blade texture; other swings use the classic fan.",
                "The source implementation is credited in docs/legacy-trail.md.",
                "Rapid Slash and Rising Star keep one subdued modern arc when enabled.",
                "false uses the previous 1.20.1 visual-only slash appearance.")
                .define("enabled", true);
        BASIC_POLISH = b.comment("Try the layered ground A1-A3 ribbon and reduced first-person glare.",
                "Confirmed-hit sparks use the existing EF impact feedback switch; no gameplay changes.")
                .define("basic_polish", false);
        BASIC_RAZOR_EDGE = b.comment("Opt-in razor edge and a traveling highlight for approved A1-A3.",
                "Reuses the same pose sweep and depth test; does not add a second trail.")
                .define("basic_razor_edge", false);
        BASIC_FULL_SWING = b.comment("Sample the authored A1-A3 swing through the contact window, even on a miss.",
                "Uses one pose-driven trail; does not create hits, add particles or affect gameplay.")
                .define("basic_full_swing_trail", false);
        BASIC_AUTHORED_RIBBON = b.comment("Use the authored A1–A3 ribbon masks instead of the procedural color bands.",
                "Requires basic_polish; only changes the look of the same existing pose sweep.")
                .define("basic_authored_ribbon", false);
        BASIC_DOUBLE_FLOW = b.comment("Preview double-flow ground ribbons with weapon-driven tint.",
                "Requires basic_polish. Does not change the pose sweep or combat.")
                .define("basic_double_flow", false);
        BASIC_CLASSIC_AFTERGLOW = b.comment(
                "One faint classic SlashBlade fan behind the main ESB ground A1-A3 ribbon.",
                "Uses visible blade metal color; no effect on SA, spinning Guard, or native mode.")
                .define("basic_classic_afterglow", true);
        HIDE_NATIVE_MELEE_SLASH = b.comment(
                "When the legacy trail is enabled, hide the newer SlashEffect MESH for",
                "native-complex melee states in EF mode. The native entity and all",
                "original hit callbacks still execute! Special Arts are not hidden.")
                .define("hide_modern_melee", true);
        b.pop();
        SPEC = b.build();
    }

    private ESLegacyTrailConfig() {}

    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, SPEC,
                "sb_ef_bridge-client.toml");
    }

    public static boolean enabled() {
        return LEGACY_TRAIL.get();
    }

    public static boolean basicPolish() { return BASIC_POLISH.get(); }
    public static boolean basicRazorEdge() { return BASIC_RAZOR_EDGE.get(); }
    public static boolean basicFullSwing() { return basicPolish() && BASIC_FULL_SWING.get(); }

    public static boolean basicAuthoredRibbon() { return basicPolish() && BASIC_AUTHORED_RIBBON.get(); }

    public static boolean basicDoubleFlow() { return basicPolish() && BASIC_DOUBLE_FLOW.get(); }

    public static boolean basicClassicAfterglow() { return BASIC_CLASSIC_AFTERGLOW.get(); }

    public static boolean hideNative() {
        return enabled() && HIDE_NATIVE_MELEE_SLASH.get();
    }
}
