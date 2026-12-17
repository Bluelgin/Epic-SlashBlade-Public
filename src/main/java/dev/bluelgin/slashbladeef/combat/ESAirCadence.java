package dev.bluelgin.slashbladeef.combat;

import java.util.HashMap;
import java.util.Map;

/**
 * Resharped .65 aerial graph. Times here shape EF clips, never schedule damage.
 * A short recovery opens the next input before the pose is done, especially at
 * A2: fast continuation is A3, waiting for A2_END opens B3 in the native graph.
 * Body clips span the native timeout (+ a small handshake margin), so an actual
 * timeout can take over without guessing that the last animation was ours.
 */
enum ESAirCadence {
    A1("aerial_rave_a1", 17, 3, 2),
    A1_END("aerial_rave_a1_end", 7),
    A2("aerial_rave_a2", 9, 3, 2),
    A2_WAIT("aerial_rave_a2_end", 16),
    A2_END("aerial_rave_a2_end2", 7),
    A3("aerial_rave_a3", 21, 6, 2, 3),
    A3_END("aerial_rave_a3_end", 7),
    B3("aerial_rave_b3", 27, 7, 3, 6),
    B3_END("aerial_rave_b3_end", 4),
    B4("aerial_rave_b4", 27, 9, 6, 7),
    B4_END("aerial_rave_b4_end", 7),
    UPPER("upperslash", 42, 7, 4),
    UPPER_END("upperslash_end", 23),
    LIFT("upperslash_jump", 11),
    LIFT_END("upperslash_jump_end", 3),
    // START and LOOP area hits are dynamic (even native ticks) and may each
    // end with a ground contact. Re-sample one posed phase, don't invent ticks.
    DIVE("aerial_cleave", 10, 10, 0),
    DESCENT("aerial_cleave_loop", 26, 26, 0),
    LAND("aerial_cleave_landing", 31, 4, 0),
    LAND_END("aerial_cleave_end", 18),
    ENEMY_STEP(6), KICK_JUMP(7), TRICK_UP(8), TRICK_DOWN(7), AIR_TRICK(7),
    STEP_FRONT(7), STEP_BACK(7), STEP_LEFT(7), STEP_RIGHT(7);

    private static final Map<String, ESAirCadence> NATIVE = new HashMap<>();
    static {
        for (var value : values()) {
            if (value.id != null && NATIVE.put(value.id, value) != null)
                throw new IllegalStateException("Duplicate aerial combo: " + value.id);
        }
    }

    final String id;
    final float duration;
    final float recovery;
    private final int[] ticks;

    ESAirCadence(int duration) { this(null, duration); }
    ESAirCadence(String id, int duration) { this(id, duration, 0); }
    ESAirCadence(String id, int duration, int recovery, int... ticks) {
        this.id = id;
        this.duration = duration / 20.0F;
        this.recovery = recovery / 20.0F;
        this.ticks = ticks;
    }

    static ESAirCadence of(String namespace, String path) {
        return "slashblade".equals(namespace) ? NATIVE.get(path) : null;
    }

    boolean continuesTo(ESAirCadence next) {
        return switch (this) {
            case A1 -> next == A1_END;
            case A2 -> next == A2_WAIT;
            case A2_WAIT -> next == A2_END;
            case A3 -> next == A3_END;
            case B3 -> next == B3_END;
            case B4 -> next == B4_END;
            case UPPER -> next == LIFT || next == UPPER_END;
            case LIFT -> next == LIFT_END;
            case DIVE -> next == DESCENT || next == LAND;
            case DESCENT -> next == LAND;
            case LAND -> next == LAND_END;
            default -> false;
        };
    }

    /** Never convert mobility, the wait for B3 or the upper-jump impulse into a strike. */
    boolean seatsBlade() {
        return switch (this) {
            case A1_END, A2_END, A3_END, B3_END, B4_END, LIFT_END, UPPER_END, LAND_END -> true;
            default -> false;
        };
    }

    int phases() { return ticks.length; }
    boolean isDive() { return this == DIVE || this == DESCENT; }
    float contact(int i) {
        // The landing click fires immediately, before EF's first visual tick.
        return ticks[i] == 0 ? 0.05F : ticks[i] / 20.0F;
    }
    float start(int i) { return i == 0 ? 0 : contact(i - 1) + 0.002F; }
    float preDelay(int i) { return Math.max(start(i), contact(i) - 0.065F); }
    float end(int i) { return i + 1 == phases() ? duration : start(i + 1); }

    /** The actual native timeline tick, not the potentially delayed EF display clock. */
    int phase(long nativeTick) {
        return phases() == 2 && nativeTick >= ticks[1] ? 1 : 0;
    }
}
