package dev.bluelgin.slashbladeef.combat;

/** Shared authored ground-basic preview; animation, hit windows and recovery use one playback clock. */
public final class ESGroundSequencePace {
    private ESGroundSequencePace() {}

    public static float rate(float nativeRate, int stage, boolean enabled) {
        if (!enabled) return nativeRate;
        return switch (stage) {
            case 2 -> nativeRate * .91F;
            case 3 -> nativeRate * .84F;
            default -> nativeRate;
        };
    }

    /** A bounded visual window around the real swing, not permission to deal damage. */
    public static boolean ribbonWindow(float elapsed, float preDelay, float contact, float recovery) {
        if (!Float.isFinite(elapsed) || !Float.isFinite(preDelay) || !Float.isFinite(contact)
                || !Float.isFinite(recovery) || preDelay < 0 || contact < preDelay || recovery < contact) return false;
        return elapsed >= Math.max(0, preDelay - .065F)
                && elapsed <= Math.min(recovery, contact + .09F);
    }
}
