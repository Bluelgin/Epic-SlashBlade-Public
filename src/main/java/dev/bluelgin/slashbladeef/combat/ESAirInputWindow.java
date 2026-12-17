package dev.bluelgin.slashbladeef.combat;

/** Client timing limits, not a new native combo clock or a network timestamp. */
public final class ESAirInputWindow {
    public static final int RETRY_TICKS = 2;
    private static final float EPSILON = .0001F;
    private static final float WINDOW = RETRY_TICKS / 20.0F;

    private ESAirInputWindow() {}

    public static boolean mayReserve(float age, float recovery) {
        return Float.isFinite(age) && age >= 0 && Float.isFinite(recovery)
                && age + EPSILON < recovery && recovery - age <= WINDOW + EPSILON;
    }

    public record Epoch(long action, int tick, float age) {
        public boolean matches(long playingAction, int currentTick, float currentAge) {
            long delta = (long) currentTick - tick;
            return action > 0 && action == playingAction && delta >= 0 && delta <= RETRY_TICKS
                    && Float.isFinite(currentAge) && currentAge + EPSILON >= age
                    && currentAge - age <= WINDOW + EPSILON;
        }
    }

    /** Deliberately identity-based: replacing the same kind of blade is still a new lease. */
    public record Reservation(Object player, Object level, Object blade, Object playback, Object key, Epoch epoch) {
        public boolean owns(Object currentKey, boolean basicSlot, boolean anotherHoldingKey) {
            return key != null && key == currentKey && basicSlot && !anotherHoldingKey;
        }

        public boolean matches(Object currentPlayer, Object currentLevel, Object currentBlade,
                Object currentPlayback, long action, int tick, float age) {
            return player == currentPlayer && level == currentLevel && blade == currentBlade
                    && playback == currentPlayback && epoch.matches(action, tick, age);
        }
    }
}
