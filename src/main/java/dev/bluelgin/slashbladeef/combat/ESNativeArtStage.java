package dev.bluelgin.slashbladeef.combat;

import java.util.Locale;

/**
 * Body score for Resharped 1.9.65. These are NOT selectors, scheduled hits or timers
 * that advance the native combo. Only a real accepted transition can change a stage.
 *
 * Durations size the visual clips: first tick strictly past getTimeoutMS().
 * A negative return tick means the native selector still points at itself (or,
 * for Sakura Left, the paid second cut). No ordinary attack may manufacture that cut.
 */
enum ESNativeArtStage {
    JUDGEMENT_CUT(16, -1, "judgement_cut"),
    JUDGEMENT_CUT_SLASH(9, -1),
    JUDGEMENT_CUT_SHEATH(24, 0),
    JUDGEMENT_CUT_SLASH_AIR(7, -1, "judgement_cut"),
    JUDGEMENT_CUT_SHEATH_AIR(24, 0),
    JUDGEMENT_CUT_SLASH_JUST(4, -1, "judgement_cut"),
    JUDGEMENT_CUT_SLASH_JUST2(5, -1),
    JUDGEMENT_CUT_SLASH_JUST_SHEATH(24, 0),
    VOID_SLASH(52, -1, "void_slash"),
    VOID_SLASH_SHEATH(15, 0),
    SAKURA_END_LEFT(5, -1, "sakura_end"),
    SAKURA_END_RIGHT(9, 0),
    SAKURA_END_FINISH(43, 0),
    SAKURA_END_FINISH2(23, 0),
    SAKURA_END_LEFT_AIR(6, -1, "sakura_end"),
    SAKURA_END_RIGHT_AIR(7, 0),
    SAKURA_END_FINISH_AIR(15, 0),
    SAKURA_END_FINISH2_AIR(7, 0),
    CIRCLE_SLASH(13, -1, "circle_slash"),
    CIRCLE_SLASH_END(15, 0),
    CIRCLE_SLASH_END2(16, 0),
    // TimeoutNext.buildFromFrame(15) = 10 ticks. Wave returns through Drive's tail.
    DRIVE_HORIZONTAL(40, 10, "drive_horizontal"),
    DRIVE_HORIZONTAL_END(20, 0),
    DRIVE_VERTICAL(40, 10, "drive_vertical"),
    DRIVE_VERTICAL_END(23, 0),
    WAVE_EDGE_VERTICAL(40, 10, "wave_edge"),
    JUDGEMENT_CUT_END(4, -1, "super"),
    PIERCING(22, -1, "piercing"),
    // TimeoutNext.buildFromFrame(10) floors to six, not seven ticks.
    PIERCING_2(15, 6),
    PIERCING_JUST(15, 6, "piercing"),
    PIERCING_END(7, 0),
    PIERCING_END2(17, 0);

    final String path = name().toLowerCase(Locale.ROOT);
    final int ticks;
    private final int returnTick;
    private final String source;

    ESNativeArtStage(int ticks, int returnTick) {
        this(ticks, returnTick, null);
    }

    ESNativeArtStage(int ticks, int returnTick, String source) {
        this.ticks = ticks;
        this.returnTick = returnTick;
        this.source = source;
    }

    boolean entry() { return source != null; }
    boolean canResume(long elapsed) { return returnTick >= 0 && elapsed >= returnTick; }
    boolean sheath() { return successor() == null; }

    // Both ids passed here have already been checked for the slashblade namespace
    // and the art has been checked against the actual native registry object.
    static ESNativeArtStage accepted(String art, String combo, boolean superArt) {
        if (combo == null || art == null) return null;
        boolean known = "none".equals(art);
        for (var stage : values()) {
            if (stage == JUDGEMENT_CUT_END || !art.equals(stage.source)) continue;
            known = true;
            if (!superArt && stage.path.equals(combo)) return stage;
        }
        return known && superArt && JUDGEMENT_CUT_END.path.equals(combo) ? JUDGEMENT_CUT_END : null;
    }

    /** A whitelist, not a transition request. Never start a predicted follow-up. */
    ESNativeArtStage successor() {
        return switch (this) {
            case JUDGEMENT_CUT -> JUDGEMENT_CUT_SLASH;
            case JUDGEMENT_CUT_SLASH, JUDGEMENT_CUT_END -> JUDGEMENT_CUT_SHEATH;
            case JUDGEMENT_CUT_SLASH_AIR -> JUDGEMENT_CUT_SHEATH_AIR;
            case JUDGEMENT_CUT_SLASH_JUST -> JUDGEMENT_CUT_SLASH_JUST2;
            case JUDGEMENT_CUT_SLASH_JUST2 -> JUDGEMENT_CUT_SLASH_JUST_SHEATH;
            case VOID_SLASH -> VOID_SLASH_SHEATH;
            case SAKURA_END_LEFT -> SAKURA_END_RIGHT;
            case SAKURA_END_RIGHT -> SAKURA_END_FINISH;
            case SAKURA_END_FINISH -> SAKURA_END_FINISH2;
            case SAKURA_END_LEFT_AIR -> SAKURA_END_RIGHT_AIR;
            case SAKURA_END_RIGHT_AIR -> SAKURA_END_FINISH_AIR;
            case SAKURA_END_FINISH_AIR -> SAKURA_END_FINISH2_AIR;
            case CIRCLE_SLASH -> CIRCLE_SLASH_END;
            case CIRCLE_SLASH_END -> CIRCLE_SLASH_END2;
            case DRIVE_HORIZONTAL -> DRIVE_HORIZONTAL_END;
            case DRIVE_VERTICAL, WAVE_EDGE_VERTICAL -> DRIVE_VERTICAL_END;
            case PIERCING -> PIERCING_2;
            case PIERCING_2, PIERCING_JUST -> PIERCING_END;
            case PIERCING_END -> PIERCING_END2;
            case JUDGEMENT_CUT_SHEATH, JUDGEMENT_CUT_SHEATH_AIR, JUDGEMENT_CUT_SLASH_JUST_SHEATH,
                 VOID_SLASH_SHEATH, SAKURA_END_FINISH2, SAKURA_END_FINISH2_AIR, CIRCLE_SLASH_END2,
                 DRIVE_HORIZONTAL_END, DRIVE_VERTICAL_END, PIERCING_END2 -> null;
        };
    }

    ESNativeArtStage observed(String nativePath) {
        var next = successor();
        return next != null && next.path.equals(nativePath) ? next : null;
    }

    // Local scrap clip seconds. Seat, pause, then recover to ready without
    // changing the persistent EF SHEATH bit or unlocking a draw attack.
    float insertion(float seconds) {
        if (!sheath()) return -1F;
        float progress = Math.min(1F, Math.max(0, seconds * 20F / Math.max(1, ticks - 1)));
        return .5F * Math.min(1F, Math.min(progress / .52F, (1F - progress) / .32F));
    }
}
