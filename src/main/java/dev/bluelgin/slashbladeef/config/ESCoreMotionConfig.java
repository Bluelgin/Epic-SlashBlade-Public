package dev.bluelgin.slashbladeef.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/**
 * Explicit experimental switches for EF CORE resources. No Nightfall dependency.
 * Server chooses the art animation; client chooses only its visual trail tint.
 */
public final class ESCoreMotionConfig {
    private static final ForgeConfigSpec SERVER_SPEC;
    private static final ForgeConfigSpec CLIENT_SPEC;
    private static final ForgeConfigSpec.BooleanValue COMPOSITE_SA_VISUALS;
    private static final ForgeConfigSpec.BooleanValue DEMO_BLADES, ADDON_API, INHERITED_PROJECTILE_GUARD, INHERITED_AREA_GUARD;
    private static final ForgeConfigSpec.BooleanValue RECONSTRUCT_LOCAL_STRIKE, LOCAL_STRIKE_DEFENSE;
    private static final ForgeConfigSpec.BooleanValue RECONSTRUCT_DRIVE;
    private static final ForgeConfigSpec.BooleanValue RECONSTRUCT_CUT;
    private static final ForgeConfigSpec.BooleanValue CUT_DEFENSE;
    private static final ForgeConfigSpec.BooleanValue RECONSTRUCT_SUMMONED;
    private static final ForgeConfigSpec.BooleanValue SUMMONED_DEFENSE;
    private static final ForgeConfigSpec.BooleanValue SUMMONED_REFLECT;
    private static final ForgeConfigSpec.BooleanValue FULL_NATIVE_ACTIONS, NATIVE_SOURCE_MOTION;
    private static final ForgeConfigSpec.BooleanValue BASIC_SWORD_A_CHAIN;
    private static final ForgeConfigSpec.BooleanValue BASIC_MEASURED_PACE, TACHI_SHEATH_FUSION;
    private static final ForgeConfigSpec.BooleanValue BASIC_SWORD_DERIVATIONS, BASIC_CONTACT_AUDIO;
    private static final ForgeConfigSpec.BooleanValue V_DODGE_INTEGRATION;
    private static final ForgeConfigSpec.BooleanValue TINT_NATIVE_EF_TRAILS;
    private static final ForgeConfigSpec.IntValue MOMENTUM_HUD_RIGHT;
    private static final ForgeConfigSpec.IntValue MOMENTUM_HUD_BOTTOM;
    private static final ForgeConfigSpec.DoubleValue SKILL_POINT_CUE_VOLUME;
    private static final ForgeConfigSpec.BooleanValue IMPACT_FEEDBACK;
    private static final ForgeConfigSpec.BooleanValue BASIC_IMPACT_POLISH, FORGED_CONTACT_SERVER, FORGED_CONTACT_CLIENT, SA_CHARGE_ART, SA_AXIS_INSERT, EXTENDED_DRIVE_CHARGE;
    private static final ForgeConfigSpec.EnumValue<GroundImpactHold> BASIC_FINISHER_HOLD;
    public enum GroundImpactHold { SHORT, LONG }
    public enum ChargeDepth { MEDIUM, DEEP }
    private static final ForgeConfigSpec.EnumValue<ChargeDepth> CHARGE_DEPTH;

    static {
        ForgeConfigSpec.Builder server = new ForgeConfigSpec.Builder();
        server.push("ef_core");
        COMPOSITE_SA_VISUALS = server.comment(
                "Experimental: select ESB's EF-only composed visual animations",
                "for Sakura End, Circle Slash and Piercing.",
                "Original Resharped SA logic, damage and movement remain authoritative.",
                "Default OFF until real client and multiplayer animation validation.")
                .define("composite_sa_visuals", false);
        FULL_NATIVE_ACTIONS = server.comment(
                "Experimental: follow Resharped's actual ground and air chains, recovery and native Sword Arts.",
                "Takes precedence over basic_sword_a_chain, its derivations and basic_tachi_sheath_fusion.",
                "Unknown combo nodes are not treated as basic hits. Use mining mode for unadapted add-ons.",
                "Default ON for installations that use the supported native graph.")
                .define("full_native_actions", true);
        NATIVE_SOURCE_MOTION = server.comment(
                "Use the installed Resharped 1.9.65 motion as input to the EF biped.",
                "Requires full_native_actions. Unsupported motion assets keep the ordinary presentation.")
                .define("native_source_motion", true);
        BASIC_SWORD_A_CHAIN = server.comment(
                "Experimental EF Core three-hit ground sequence and normal dash/air variants.",
                "A1/A2 use EF source clips. A3 is a single finishing cut with clearer recovery.",
                "The stock A4/A4_EX successor starts a fresh ground chain.",
                "Default OFF pending real-client and multiplayer acceptance.")
                .define("basic_sword_a_chain", false);
        TACHI_SHEATH_FUSION = server.comment("Preview EF Uchigatana idle sheathing plus native Tachi ground A1–A3.",
                "Requires basic_sword_a_chain. Includes native sheathed air/dash openers, Rapid Slash draw, quicker ground A1/A2 and Tachi guard presentation. Sword Arts and defense rules are unchanged.")
                .define("basic_tachi_sheath_fusion", false);
        BASIC_MEASURED_PACE = server.comment("Opt-in measured pacing for existing ground A2/A3 only.",
                "Preserves A1, blade tempo tiers and the native Epic Fight playback clock.")
                .define("basic_sword_measured_pace", false);
        BASIC_CONTACT_AUDIO = server.comment("Replace only the implicit Epic Fight hit cue for ESB ground A1-A3.",
                "It is a presentation option; no sound is added on a miss and swing audio is not changed.")
                .define("basic_contact_audio", false);
        BASIC_SWORD_DERIVATIONS = server.comment(
                "After A2, Alt + left-click sweeps, including while moving forward.",
                "Requires basic_sword_a_chain. Ground-only; no Nightfall dependency.",
                "External ComboState overrides remain eligible.",
                "Default OFF pending real client and multiplayer acceptance.")
                .define("basic_sword_derivations", false);
        V_DODGE_INTEGRATION = server.comment(
                "Route ground SlashBlade V special-move to the equipped Epic Fight DODGE skill.",
                "Uses EF stamina, dodge animation, and skillbook. Preserves native",
                "Shift+W+V AirTrick/TrickUp and airborne Shift+S+V TrickDown.",
                "While wielding SlashBlade in EF mode, EF's old ALT dodge is suppressed.",
                "Experimental: OFF until client/multiplayer acceptance.")
                .define("v_dodge_integration", false);
        FORGED_CONTACT_SERVER = server.comment("Preview forged A1–A3 contact particles for tracking clients.")
                .define("basic_forged_contact", false);
        EXTENDED_DRIVE_CHARGE = server.comment("Experimental paid horizontal Drive only: native fast release, focused and full hold.")
                .define("extended_horizontal_drive_charge", false);
        server.pop();
        server.push("reconstruction");
        ADDON_API = server.comment("Experimental: explicitly authorized addon plans inside a paid native SA cast. No implicit replacement.")
                .define("addon_api", false);
        INHERITED_PROJECTILE_GUARD = server.comment(
                "Experimental EF guard at inherited native flight hurt call sites, including add-on projectiles.",
                "Does not adopt entities or change their lifecycle, collision, damage, or cast ownership.")
                .define("inherited_projectile_guard", false);
        INHERITED_AREA_GUARD = server.comment(
                "Experimental guard for compatible inherited native area hits.",
                "Does not change target selection or independently implemented damage/effects.")
                .define("inherited_area_guard", false);
        DEMO_BLADES = server.comment("Operator-only creative development blades; sample composition overrides managed Normal/Just only.")
                .define("demo_blades", false);
        RECONSTRUCT_LOCAL_STRIKE = server.comment("Experimental local-arc provenance and explicit typed strikes; native inputs unchanged.")
                .define("local_strike", false);
        LOCAL_STRIKE_DEFENSE = server.comment("Experimental per-hit EF defense for audited native local SA paths; requires local_strike.")
                .define("local_strike_defense", false);
        RECONSTRUCT_DRIVE = server.comment(
                "Experimental native Drive/WaveEdge charge profile and swept ribbon hit selection.",
                "Preserves native entity and damage authority. Default OFF pending pinned-JAR/client validation.")
                .define("drive", false);
        RECONSTRUCT_CUT = server.comment("Experimental native spatial cut provenance and typed composition; native hits unchanged.")
                .define("spatial_cut", false);
        CUT_DEFENSE = server.comment("Experimental: EF Guard/Parrying against adopted spatial cuts; local to each target and phase.")
                .define("spatial_cut_defense", false);
        RECONSTRUCT_SUMMONED = server.comment("Experimental native summoned sword lifecycle and composition.")
                .define("summoned_swords", false);
        SUMMONED_DEFENSE = server.comment("Experimental native sword guard/parry interception; no AoE on confirmed block.")
                .define("summoned_sword_defense", false);
        SUMMONED_REFLECT = server.comment("Experimental basic nonpiercing native flight reflection on confirmed EF parry.")
                .define("summoned_sword_reflection", false);
        server.pop();
        SERVER_SPEC = server.build();

        ForgeConfigSpec.Builder client = new ForgeConfigSpec.Builder();
        client.push("ef_core");
        TINT_NATIVE_EF_TRAILS = client.comment(
                "Experimental: tint genuine Epic Fight trail particles per SlashBlade color.",
                "Does not create new particles or replace their meshes; default OFF.",
                "For comparison, you may disable the separate legacy trail in its own client config.")
                .define("tint_native_ef_trails", false);
        IMPACT_FEEDBACK = client.comment("Brief local pose accent on confirmed basic melee hits; no world slowdown or camera shake.")
                .define("impact_feedback", true);
        BASIC_IMPACT_POLISH = client.comment("Opt-in ground A1-A3 contact sparks on a confirmed hit only.")
                .define("basic_impact_polish", false);
        BASIC_FINISHER_HOLD = client.comment("SHORT 45ms or LONG 60ms owner pose-only A3 preview; not hit timing.")
                .defineEnum("basic_finisher_hold", GroundImpactHold.SHORT);
        CHARGE_DEPTH = client.comment("Visual SA charge crouch depth. Does not change hitbox or release timing.")
                .defineEnum("sa_charge_depth", ChargeDepth.MEDIUM);
        FORGED_CONTACT_CLIENT = client.comment("Show the forged contact cue when the server sends it.")
                .define("basic_forged_contact", false);
        SA_CHARGE_ART = client.comment("Preview sheath-mouth SA charge art and a small shared-hand seating pose.")
                .define("sa_charge_art", false);
        SA_AXIS_INSERT = client.comment("Preview tip-led sheath alignment with axial travel for measured blade models.")
                .define("sa_axis_insert", false);
        client.pop();
        client.push("blade_momentum_hud");
        MOMENTUM_HUD_RIGHT = client.defineInRange("right_margin", 16, 0, 1000);
        MOMENTUM_HUD_BOTTOM = client.defineInRange("bottom_margin", 62, 12, 1000);
        SKILL_POINT_CUE_VOLUME = client.comment("UI feedback only; 0 disables resource cues.")
                .defineInRange("skill_point_cue_volume", 0.72D, 0.0D, 1.0D);
        client.pop();
        CLIENT_SPEC = client.build();
    }

    private ESCoreMotionConfig() {}

    public static void register() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER,
                SERVER_SPEC, "sb_ef_bridge-core-server.toml");
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT,
                CLIENT_SPEC, "sb_ef_bridge-core-client.toml");
    }

    public static boolean basicContactAudio() { return BASIC_CONTACT_AUDIO.get(); }

    public static boolean tachiSheathFusion() {
        return basicSwordAChain() && TACHI_SHEATH_FUSION.get();
    }

    /** Idle/guard presentation is independent of how the next swing is selected. */
    public static boolean sheathPresentationEnabled() {
        return fullNativeActionsEnabled() || tachiSheathFusion();
    }

    public static boolean basicSwordMeasuredPace() {
        return basicSwordAChain() && BASIC_MEASURED_PACE.get();
    }

    public static boolean fullNativeActionsEnabled() {
        return FULL_NATIVE_ACTIONS.get();
    }

    public static boolean nativeSourceMotion() {
        return fullNativeActionsEnabled() && NATIVE_SOURCE_MOTION.get();
    }

    public static boolean basicSwordAChain() {
        // These two selectors have incompatible successors after A2 and A3.
        return !fullNativeActionsEnabled() && BASIC_SWORD_A_CHAIN.get();
    }

    public static boolean basicSwordDerivations() {
        return basicSwordAChain() && BASIC_SWORD_DERIVATIONS.get();
    }

    public static boolean vDodgeIntegration() {
        return V_DODGE_INTEGRATION.get();
    }

    public static boolean compositeSaVisuals() {
        return COMPOSITE_SA_VISUALS.get();
    }

    public static boolean demoBlades() { return DEMO_BLADES.get(); }
    public static boolean addonApi() { return ADDON_API.get(); }
    public static boolean inheritedProjectileGuard() { return INHERITED_PROJECTILE_GUARD.get(); }
    public static boolean inheritedAreaGuard() { return INHERITED_AREA_GUARD.get(); }
    public static boolean reconstructLocalStrike() { return RECONSTRUCT_LOCAL_STRIKE.get(); }
    public static boolean reconstructDrive() { return RECONSTRUCT_DRIVE.get(); }
    public static boolean reconstructCut() { return RECONSTRUCT_CUT.get(); }
    public static boolean reconstructLocalDefense() { return reconstructLocalStrike() && LOCAL_STRIKE_DEFENSE.get(); }
    public static boolean reconstructCutDefense() { return reconstructCut() && CUT_DEFENSE.get(); }
    public static boolean reconstructSummoned() { return RECONSTRUCT_SUMMONED.get(); }
    public static boolean reconstructSummonedDefense() { return reconstructSummoned() && SUMMONED_DEFENSE.get(); }
    public static boolean reflectSummonedBasic() { return reconstructSummonedDefense() && SUMMONED_REFLECT.get(); }

    public static boolean impactFeedback() { return IMPACT_FEEDBACK.get(); }
    public static boolean forgedContactServer() { return FORGED_CONTACT_SERVER.get(); }
    public static boolean forgedContactClient() { return FORGED_CONTACT_CLIENT.get(); }

    public static boolean extendedDriveCharge() { return EXTENDED_DRIVE_CHARGE.get(); }
    public static boolean saAxisInsert() { return SA_AXIS_INSERT.get(); }

    public static boolean saChargeArt() { return SA_CHARGE_ART.get(); }

    public static boolean basicImpactPolish() { return BASIC_IMPACT_POLISH.get(); }
    public static boolean longBasicFinisherHold() { return BASIC_FINISHER_HOLD.get() == GroundImpactHold.LONG; }

    public static int momentumHudRight() { return MOMENTUM_HUD_RIGHT.get(); }
    public static boolean deepChargePose() { return CHARGE_DEPTH.get() == ChargeDepth.DEEP; }
    public static float skillPointCueVolume() { return SKILL_POINT_CUE_VOLUME.get().floatValue(); }

    public static int momentumHudBottom() { return MOMENTUM_HUD_BOTTOM.get(); }

    public static boolean tintNativeEfTrails() {
        return TINT_NATIVE_EF_TRAILS.get();
    }
}
