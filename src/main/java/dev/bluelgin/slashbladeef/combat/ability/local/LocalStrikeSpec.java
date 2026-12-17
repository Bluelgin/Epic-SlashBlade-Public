package dev.bluelgin.slashbladeef.combat.ability.local;

/** Internal M05 payloads. Geometry and cadence remain native, not caller-defined. */
public sealed interface LocalStrikeSpec permits LocalStrikeSpec.Arc, LocalStrikeSpec.Area {
    record Arc(float roll, double ratio) implements LocalStrikeSpec {
        public Arc {
            if (!Float.isFinite(roll) || Math.abs(roll) > 360) throw new IllegalArgumentException("roll");
            requireRatio(ratio);
        }
    }

    record Area(float ratio) implements LocalStrikeSpec {
        public Area { requireRatio(ratio); }
    }

    private static void requireRatio(double value) {
        if (!Double.isFinite(value) || value <= 0 || value > 4) throw new IllegalArgumentException("ratio");
    }
}
