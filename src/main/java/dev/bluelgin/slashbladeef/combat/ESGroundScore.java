package dev.bluelgin.slashbladeef.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Resharped .65 ground choreography. Frame spans time the poses only.
 * The native graph, not this table, decides input/timeout/PowerBladeEvent.
 * A1 and A2 include both passive ends in their continuous EF clip.
 * All other transitions are a whitelist for observing actual native changes.
 */
enum ESGroundScore {
    A1(40, .285F, Shape.OPEN, null),
    A2(51, .305F, Shape.OPEN, null),
    C(59, .49F, Shape.DRAW, "c_end"),
    C_END(29, 0, Shape.SHEATHE, null),
    A3(18, .365F, Shape.CROSS, "a3_end"),
    A3_END(12, 0, Shape.PAUSE, "a3_end2"),
    A3_END2(51, 0, Shape.RECOVER, "a3_end3"),
    A3_END3(25, 0, Shape.SHEATHE, null),
    A4(76, .68F, Shape.SPIN, "a4_end"),
    A4_END(32, 0, Shape.SHEATHE, null),
    A4_EX(39, .77F, Shape.CROSS, "a4_ex_end"),
    A4_EX_END(38, 0, Shape.RECOVER, "a4_ex_end2"),
    A4_EX_END2(17, 0, Shape.SHEATHE, null),
    A5EX(113, 1.075F, Shape.CRESCENDO, "a5ex_end"),
    A5EX_END(48, 0, Shape.SHEATHE, null),
    B1(20, .40F, Shape.RUSH, "b1_end"),
    B1_END(23, .57F, Shape.SPIN, "b1_end2"),
    B1_END2(21, 0, Shape.RECOVER, "b1_end3"),
    B1_END3(23, 0, Shape.SHEATHE, null),
    B2(10, .165F, Shape.RUSH, "b_end"),
    B3(10, .165F, Shape.RUSH, "b_end"),
    B4(10, .165F, Shape.RUSH, "b_end"),
    B5(10, .165F, Shape.RUSH, "b_end"),
    B6(10, .165F, Shape.RUSH, "b_end"),
    B7(54, 1.06F, Shape.FINALE, "b7_end"),
    B7_END(23, 0, Shape.SHEATHE, null),
    B_END(23, .57F, Shape.SPIN, "b_end2"),
    B_END2(21, 0, Shape.RECOVER, "b_end3"),
    B_END3(23, 0, Shape.SHEATHE, null);

    enum Shape { OPEN, CROSS, DRAW, SPIN, CRESCENDO, RUSH, FINALE, PAUSE, RECOVER, SHEATHE }
    record Window(float from, float to) {
        Window {
            if (from < 0 || to <= from) throw new IllegalArgumentException("Invalid contact window");
        }
    }

    private static final Map<String, ESGroundScore> BY_ID = Stream.of(values())
            .collect(Collectors.toUnmodifiableMap(s -> s.path, Function.identity()));

    final String path;
    final String nextTail;
    final float span;
    final float duration;
    final float release;
    final Shape shape;
    final List<Window> windows;

    ESGroundScore(int frames, float release, Shape shape, String tail) {
        this.path = "combo_" + name().toLowerCase(Locale.ROOT);
        this.nextTail = tail == null ? null : "combo_" + tail;
        this.span = frames / 30F;
        // Keep the last pose alive over the native strict 'timeout < elapsed'
        // boundary and one EF link tick. This does NOT extend input lockout.
        this.duration = span + (tail != null ? .15F : shape == Shape.SHEATHE ? .10F : 0);
        this.release = release;
        this.shape = shape;
        if (shape == Shape.OPEN) {
            windows = List.of(new Window(.105F, .225F));
        } else {
            List<Window> beats = new ArrayList<>();
            for (var slot : ESComboPhasePlan.slotsForPath(path)) {
                for (int sub = 0; sub < slot.strikes(); sub++) {
                    // A native tick can contain two slashes. Give each its own
                    // fraction, never advance a synthetic hit counter.
                    float start = (slot.tick() + (float) sub / slot.strikes()) / 20F;
                    float end = (slot.tick() + (float) (sub + 1) / slot.strikes()) / 20F;
                    beats.add(new Window(start, end));
                }
            }
            windows = List.copyOf(beats);
        }
    }

    static ESGroundScore find(String path) {
        return path == null ? null : BY_ID.get(path);
    }

    boolean strikes() { return !windows.isEmpty(); }
    boolean opens() { return shape == Shape.OPEN; }

    boolean followsWith(String observed) {
        return nextTail != null && nextTail.equals(observed);
    }
}
