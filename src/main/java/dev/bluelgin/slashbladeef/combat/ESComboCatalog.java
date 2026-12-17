package dev.bluelgin.slashbladeef.combat;

import net.minecraft.resources.ResourceLocation;
import java.util.Set;

/**
 * Explicit audited registry snapshot for Resharped 1.9.65.
 * There are 92 native state IDs (some entries split registrations across lines).
 * States without hit callbacks are still tracked, but they are not EF attacks.
 *
 * NATIVE_COMPLEX is an intentional fidelity fallback: native timed/multi-hit/hold
 * callbacks run and the concurrent EF animation is visual-only. Once ES has an
 * accurate multi-phase EF combat executor, these IDs can migrate individually.
 */
public final class ESComboCatalog {
    public enum Role { IDLE, EF_MELEE, NATIVE_COMPLEX, NATIVE_ART, TRANSITION, UNKNOWN }

    private static final Set<String> VANILLA = Set.of(
        "none", "standby", "combo_a1", "combo_a1_end", "combo_a1_end2", 
        "combo_a2", "combo_a2_end", "combo_a2_end2", "combo_c", "combo_c_end", 
        "combo_a3", "combo_a3_end", "combo_a3_end2", "combo_a3_end3", "combo_a4", 
        "combo_a4_end", "combo_a4_ex", "combo_a4_ex_end", "combo_a4_ex_end2", "combo_a5ex", 
        "combo_a5ex_end", "combo_b1", "combo_b1_end", "combo_b1_end2", "combo_b1_end3", 
        "combo_b2", "combo_b3", "combo_b4", "combo_b5", "combo_b6", 
        "combo_b7", "combo_b7_end", "combo_b_end", "combo_b_end2", "combo_b_end3", 
        "aerial_rave_a1", "aerial_rave_a1_end", "aerial_rave_a2", "aerial_rave_a2_end", "aerial_rave_a2_end2", 
        "aerial_rave_a3", "aerial_rave_a3_end", "aerial_rave_b3", "aerial_rave_b3_end", "aerial_rave_b4", 
        "aerial_rave_b4_end", "upperslash", "upperslash_end", "upperslash_jump", "upperslash_jump_end", 
        "aerial_cleave", "aerial_cleave_loop", "aerial_cleave_landing", "aerial_cleave_end", "rapid_slash", 
        "rapid_slash_quick", "rapid_slash_end", "rapid_slash_end2", "rising_star", "rising_star_end", 
        "judgement_cut", "judgement_cut_slash", "judgement_cut_sheath", "judgement_cut_slash_air", "judgement_cut_sheath_air", 
        "judgement_cut_slash_just", "judgement_cut_slash_just2", "judgement_cut_slash_just_sheath", "void_slash", "void_slash_sheath", 
        "sakura_end_left", "sakura_end_right", "sakura_end_finish", "sakura_end_finish2", "sakura_end_left_air", 
        "sakura_end_right_air", "sakura_end_finish_air", "sakura_end_finish2_air", "circle_slash", "circle_slash_end", 
        "circle_slash_end2", "drive_horizontal", "drive_horizontal_end", "drive_vertical", "drive_vertical_end", 
        "wave_edge_vertical", "judgement_cut_end", "piercing", "piercing_2", "piercing_just", 
        "piercing_end", "piercing_end2"
    );
    private static final Set<String> ARTS = Set.of(
        "judgement_cut", "judgement_cut_slash", "judgement_cut_sheath", "judgement_cut_slash_air", "judgement_cut_sheath_air", 
        "judgement_cut_slash_just", "judgement_cut_slash_just2", "judgement_cut_slash_just_sheath", "void_slash", "void_slash_sheath", 
        "sakura_end_left", "sakura_end_right", "sakura_end_finish", "sakura_end_finish2", "sakura_end_left_air", 
        "sakura_end_right_air", "sakura_end_finish_air", "sakura_end_finish2_air", "circle_slash", "circle_slash_end", 
        "circle_slash_end2", "drive_horizontal", "drive_horizontal_end", "drive_vertical", "drive_vertical_end", 
        "wave_edge_vertical", "judgement_cut_end", "piercing", "piercing_2", "piercing_just", 
        "piercing_end", "piercing_end2"
    );
    private static final Set<String> NATIVE = Set.of(
        "combo_c", "combo_c_end", "combo_a3", "combo_a3_end", "combo_a3_end2", 
        "combo_a3_end3", "combo_a4", "combo_a4_end", "combo_a4_ex", "combo_a4_ex_end", 
        "combo_a4_ex_end2", "combo_a5ex", "combo_a5ex_end", "combo_b1", "combo_b1_end", 
        "combo_b1_end2", "combo_b1_end3", "combo_b2", "combo_b3", "combo_b4", 
        "combo_b5", "combo_b6", "combo_b7", "combo_b7_end", "combo_b_end", 
        "combo_b_end2", "combo_b_end3", "aerial_rave_a1", "aerial_rave_a1_end", "aerial_rave_a2", 
        "aerial_rave_a2_end", "aerial_rave_a2_end2", "aerial_rave_a3", "aerial_rave_a3_end", "aerial_rave_b3", 
        "aerial_rave_b3_end", "aerial_rave_b4", "aerial_rave_b4_end", "upperslash", "upperslash_end", 
        "upperslash_jump", "upperslash_jump_end", "aerial_cleave", "aerial_cleave_loop", "aerial_cleave_landing", 
        "aerial_cleave_end", "rapid_slash", "rapid_slash_quick", "rapid_slash_end", "rapid_slash_end2", 
        "rising_star", "rising_star_end"
    );

    private ESComboCatalog() {}

    public static boolean isVanilla(ResourceLocation combo) {
        return combo != null && "slashblade".equals(combo.getNamespace())
                && VANILLA.contains(combo.getPath());
    }

    public static Role role(ResourceLocation combo) {
        if (!isVanilla(combo)) return Role.UNKNOWN;
        String p = combo.getPath();
        if ("none".equals(p) || "standby".equals(p)) return Role.IDLE;
        if (ARTS.contains(p)) return Role.NATIVE_ART;
        if (NATIVE.contains(p)) return Role.NATIVE_COMPLEX;
        if (p.contains("_end") || p.contains("_sheath") || p.contains("_finish"))
            return Role.TRANSITION;
        return Role.EF_MELEE;
    }

    public static boolean needsNativeComboCallbacks(ResourceLocation combo) {
        return role(combo) == Role.NATIVE_COMPLEX;
    }

    public static int vanillaStateCount() { return VANILLA.size(); }
}
