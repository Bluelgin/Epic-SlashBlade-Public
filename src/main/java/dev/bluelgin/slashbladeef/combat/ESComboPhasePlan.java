package dev.bluelgin.slashbladeef.combat;

import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;

/**
 * Exact native attack-slot timing recorded from Resharped 1.9.65
 * ComboStateRegistry (offset in game ticks from the beginning of that state).
 *
 * A score for pose sampling, never a damage scheduler. The original state
 * machine may time out, branch, or cancel before some slots are reached.
 * Cleave's repeated area calls and its conditional final slash are dynamic;
 * only the separate fixed landing callback is listed here.
 */
public final class ESComboPhasePlan {
    public record Slot(int tick, int strikes) {
        public Slot {
            if (tick < 0 || strikes <= 0) throw new IllegalArgumentException("Invalid hit slot");
        }
    }

    private static final Map<String, List<Slot>> PLANS = Map.ofEntries(
            Map.entry("combo_a3", List.of(new Slot(2, 1), new Slot(6, 1))),
            Map.entry("combo_c", List.of(new Slot(2, 1), new Slot(3, 1))),
            Map.entry("combo_a4", List.of(new Slot(8, 1), new Slot(9, 1))),
            Map.entry("combo_a4_ex", List.of(new Slot(7, 1), new Slot(14, 1))),
            Map.entry("combo_a5ex", List.of(new Slot(15, 1), new Slot(17, 1), new Slot(19, 1))),
            Map.entry("combo_b1", List.of(
                    new Slot(6, 2), new Slot(7, 1), new Slot(8, 1),
                    new Slot(9, 1), new Slot(10, 1), new Slot(11, 1),
                    new Slot(12, 1), new Slot(13, 1), new Slot(14, 1))),
            Map.entry("combo_b2", sevenRapidHits()),
            Map.entry("combo_b3", sevenRapidHits()),
            Map.entry("combo_b4", sevenRapidHits()),
            Map.entry("combo_b5", sevenRapidHits()),
            Map.entry("combo_b6", sevenRapidHits()),
            Map.entry("combo_b1_end", List.of(new Slot(9, 1), new Slot(10, 1))),
            Map.entry("combo_b_end", List.of(new Slot(9, 1), new Slot(10, 1))),
            Map.entry("combo_b7", List.of(
                    new Slot(0, 1), new Slot(1, 1), new Slot(2, 1), new Slot(3, 1),
                    new Slot(4, 1), new Slot(5, 1), new Slot(6, 1), new Slot(7, 1),
                    new Slot(12, 1), new Slot(13, 1))),
            Map.entry("aerial_rave_a1", List.of(new Slot(2, 1))),
            Map.entry("aerial_rave_a2", List.of(new Slot(2, 1))),
            Map.entry("aerial_rave_a3", List.of(new Slot(2, 1), new Slot(3, 1))),
            Map.entry("aerial_rave_b3", List.of(new Slot(3, 1), new Slot(6, 1))),
            Map.entry("aerial_rave_b4", List.of(new Slot(6, 1), new Slot(7, 1))),
            Map.entry("upperslash", List.of(new Slot(4, 1))),
            Map.entry("aerial_cleave_landing", List.of(new Slot(0, 1)))
    );

    private ESComboPhasePlan() {}

    private static List<Slot> sevenRapidHits() {
        return List.of(new Slot(0, 1), new Slot(1, 1), new Slot(2, 1),
                new Slot(3, 1), new Slot(4, 1), new Slot(5, 1), new Slot(6, 1));
    }

    public static List<Slot> slots(ResourceLocation combo) {
        if (combo == null || !"slashblade".equals(combo.getNamespace())) return List.of();
        return slotsForPath(combo.getPath());
    }

    static List<Slot> slotsForPath(String path) {
        return PLANS.getOrDefault(path, List.of());
    }

    /** B1's first slash is audible and its return is muted, even if the
     * first DoSlashEvent was vetoed. Two independent sweep windows. */
    static int phaseIndex(String path, int tick, boolean muted) {
        int index = 0;
        for (Slot slot : slotsForPath(path)) {
            if (slot.tick() == tick) return index + (slot.strikes() == 2 && muted ? 1 : 0);
            index += slot.strikes();
        }
        return -1;
    }

    public static int expectedStrikes(ResourceLocation combo) {
        return slots(combo).stream().mapToInt(Slot::strikes).sum();
    }
}
