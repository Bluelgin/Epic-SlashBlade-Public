package dev.bluelgin.slashbladeef.config;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

import java.util.List;

public final class BladeMomentumConfig {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();
    static {
        BUILDER.comment("Blade Momentum 2.0. V1 balances were transient; V1 costs are not reinterpreted as points.")
                .push("skill_points_v2");
    }
    public static final ForgeConfigSpec.IntValue POINT_CAPACITY = BUILDER.defineInRange("capacity", 4, 1, 8);
    public static final ForgeConfigSpec.ConfigValue<List<? extends Integer>> POINT_RANK_HIT = BUILDER
            .comment("Percent progress: NONE, D, C, B, A, S, SS, SSS. Invalid list lengths use the defaults.")
            .defineList("rank_hit_percent", List.of(8, 10, 12, 14, 16, 20, 22, 25),
                    v -> v instanceof Integer i && i >= 0 && i <= 100);
    public static final ForgeConfigSpec.IntValue POINT_PARRY = percent("perfect_guard_percent", 35);
    public static final ForgeConfigSpec.IntValue POINT_KILL = percent("kill_percent", 20);
    public static final ForgeConfigSpec.IntValue POINT_TARGET_TICKS = BUILDER.defineInRange("same_target_ticks", 6, 0, 1000);
    public static final ForgeConfigSpec.IntValue POINT_ACTION_LIMIT = percent("per_action_percent", 50);
    public static final ForgeConfigSpec.IntValue POINT_SECOND_LIMIT = BUILDER.defineInRange("per_20_ticks_percent", 90, 0, 400);
    public static final ForgeConfigSpec.IntValue IDLE_TICKS = BUILDER.defineInRange("decay_delay_ticks", 80, 0, 10000);
    public static final ForgeConfigSpec.IntValue DECAY = percent("decay_per_second_percent", 5);

    public static final ForgeConfigSpec.IntValue POINT_ART = points("normal_sa", 1);
    public static final ForgeConfigSpec.IntValue POINT_JUST = points("just_sa", 1);
    public static final ForgeConfigSpec.IntValue POINT_FOCUS = points("focus_sa", 1);
    public static final ForgeConfigSpec.IntValue POINT_ENHANCED = points("enhanced_sa", 2);
    public static final ForgeConfigSpec.IntValue POINT_SUPER = points("super_sa", 3);
    public static final ForgeConfigSpec.IntValue POINT_UNLEASH = points("unleash_sa_reserved", 4);
    public static final ForgeConfigSpec.IntValue RAPID_STAMINA = BUILDER.defineInRange("rapid_slash_stamina", 5, 0, 1000);
    public static final ForgeConfigSpec.IntValue RISING_STAMINA = BUILDER.defineInRange("rising_star_stamina", 3, 0, 1000);
    public static final ForgeConfigSpec.IntValue POINT_SUMMONED = percent("summoned_sword_progress_percent", 1);
    public static final ForgeConfigSpec.IntValue POINT_SPIRAL = points("spiral_swords", 1);
    public static final ForgeConfigSpec.IntValue POINT_STORM = points("storm_swords", 1);
    public static final ForgeConfigSpec.IntValue POINT_BLISTERING = points("blistering_swords", 1);
    public static final ForgeConfigSpec.IntValue POINT_HEAVY_RAIN = points("heavy_rain_swords", 1);
    public static final ForgeConfigSpec.DoubleValue POINT_SPIRAL_UPKEEP = BUILDER
            .defineInRange("spiral_progress_percent_per_sword_per_second", 0.15, 0.0, 100.0);
    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> ART_OVERRIDES = BUILDER
            .comment("Exact SA ID and admitted mode, whole skill points, e.g. example:moon_cut@normal=1.",
                    "Modes: normal, just, focus, enhanced, super. No blade IDs.")
            .defineListAllowEmpty(List.of("art_point_overrides"), List::of, entry -> entry instanceof String s && parse(s) != null);
    static { BUILDER.pop(); }
    private static final ForgeConfigSpec SPEC = BUILDER.build();
    private static final List<Integer> DEFAULT_RANK = List.of(8,10,12,14,16,20,22,25);

    private BladeMomentumConfig() {}

    private static ForgeConfigSpec.IntValue points(String name, int value) {
        return BUILDER.defineInRange(name, value, 0, 8);
    }

    private static ForgeConfigSpec.IntValue percent(String name, int value) {
        return BUILDER.defineInRange(name, value, 0, 100);
    }

    private record Override(ResourceLocation art, String mode, int points) {}

    private static Override parse(String value) {
        int at = value.indexOf('@');
        int equals = value.indexOf('=');
        if (at < 1 || equals <= at + 1 || value.indexOf(':') >= at || value.indexOf(':') < 1) return null;
        ResourceLocation id = ResourceLocation.tryParse(value.substring(0, at));
        String mode = value.substring(at + 1, equals);
        if (id == null || !List.of("normal", "just", "focus", "enhanced", "super").contains(mode)) return null;
        try {
            int cost = Integer.parseInt(value.substring(equals + 1));
            return cost >= 0 && cost <= 8 ? new Override(id, mode, cost) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    public static int rankHit(int rank) {
        return resolveRankHit(POINT_RANK_HIT.get(), rank);
    }

    static int resolveRankHit(List<? extends Integer> configured, int rank) {
        int index = Math.max(0, Math.min(DEFAULT_RANK.size() - 1, rank));
        return configured != null && configured.size() == DEFAULT_RANK.size() ? configured.get(index) : DEFAULT_RANK.get(index);
    }

    public static int pointArtCost(ResourceLocation art, boolean superArt, boolean just, int effectiveStage) {
        String mode = superArt ? "super" : effectiveStage >= 3 ? "enhanced" : effectiveStage == 2 ? "focus"
                : just ? "just" : "normal";
        if (art != null) {
            for (String config : ART_OVERRIDES.get()) {
                Override override = parse(config);
                if (override != null && art.equals(override.art()) && mode.equals(override.mode())) return override.points();
            }
        }
        return switch (mode) {
            case "super" -> POINT_SUPER.get();
            case "enhanced" -> POINT_ENHANCED.get();
            case "focus" -> POINT_FOCUS.get();
            case "just" -> POINT_JUST.get();
            default -> POINT_ART.get();
        };
    }

    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, SPEC,
                "sb_ef_bridge-momentum-server.toml");
    }
}
