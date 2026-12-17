package dev.bluelgin.slashbladeef.combat;

/** Shared charge thresholds in server ticks. Stage unlocks persist until release. */
public final class ESChargeStages {
    private ESChargeStages() {}

    public static int threshold(int base, int stage) {
        return switch (stage) {
            case 1 -> base;
            case 2 -> Math.max(base + 1, 18);
            default -> Math.max(base + 2, 30);
        };
    }

    public static int threshold(int base, int stage, boolean drive) {
        if (!drive) return threshold(base, stage);
        return switch (stage) {
            case 1 -> base;
            case 2 -> Math.max(base + 1, 40);
            default -> Math.max(base + 2, 50);
        };
    }

    public static int threshold(int base, int stage, boolean drive, boolean extended) {
        if (!extended) return threshold(base, stage, drive);
        return switch (stage) {
            case 1 -> base;
            case 2 -> Math.max(base + 8, 24);
            default -> Math.max(base + 16, 58);
        };
    }

    public static int stage(float age, int base, boolean drive, boolean extended) {
        if (age >= threshold(base, 3, drive, extended)) return 3;
        if (age >= threshold(base, 2, drive, extended)) return 2;
        return age >= base ? 1 : 0;
    }

    public static int stage(float age, int base, boolean drive) {
        if (age >= threshold(base, 3, drive)) return 3;
        if (age >= threshold(base, 2, drive)) return 2;
        return age >= base ? 1 : 0;
    }

    public static int stage(float age, int base) {
        if (age >= threshold(base, 3)) return 3;
        if (age >= threshold(base, 2)) return 2;
        return age >= base ? 1 : 0;
    }

    /** The ESB display clock (including the Drive floor) is not the native input clock. */
    public static boolean isJust(long elapsed, int armedAt, int window) {
        return elapsed >= armedAt && elapsed - armedAt < window;
    }

    /** Pinned Resharped's Jackpot range is closed-open. Passing its exclusive
     * upper end opts into ordinary selection while still allowing native combo overrides. */
    public static int nativeReleaseTicks(int nativeFull, int nativeWindow, boolean just) {
        if (just) return nativeFull;
        return (int) Math.min(Integer.MAX_VALUE, (long) nativeFull + nativeWindow);
    }

    public static int justWindow(int nativeWindow) {
        return Math.max(6, nativeWindow);
    }
}
