package dev.bluelgin.slashbladeef.combat;

/**
 * Server-thread-confined player resource ledger. Progress is represented in basis
 * points (100 == 1%). Only a committed reservation debits the actual balance.
 */
public final class SkillPointLedger {
    public static final int FULL = 10_000;

    public record Snapshot(int progress, int points, int maximum, int reservedProgress, int reservedPoints) {}

    private int maximum;
    private int progress;
    private int points;
    private int reservedProgress;
    private int reservedPoints;
    private Object generation = new Object();

    public SkillPointLedger(int maximum) {
        this.maximum = requireMaximum(maximum);
    }

    public Snapshot snapshot() {
        return new Snapshot(progress, points, maximum, reservedProgress, reservedPoints);
    }

    public void setMaximum(int maximum) {
        this.maximum = requireMaximum(maximum);
        points = Math.min(points, maximum);
        if (points == maximum) progress = 0;
        // Config changes cancel incompatible holds rather than allowing a stale handle
        // to spend another action's reservation after the clamp.
        if (points < reservedPoints || progress < reservedProgress) {
            generation = new Object();
            reservedProgress = 0;
            reservedPoints = 0;
        }
    }

    private static int requireMaximum(int maximum) {
        if (maximum < 1) throw new IllegalArgumentException("Skill point cap must be positive");
        return maximum;
    }

    /** Returns only the actually accepted gain, including progress converted into points. */
    public int gain(int offered) {
        if (offered <= 0 || points == maximum) return 0;
        long room = (long) (maximum - points) * FULL - progress;
        // A progress payment already in flight can still commit or release. Do not
        // convert that progress out from under it, or park progress past a full cap.
        if (reservedProgress > 0) room = Math.min(room, FULL - 1L - progress);
        int accepted = (int) Math.min(offered, room);
        long combined = (long) progress + accepted;
        points += (int) (combined / FULL);
        progress = (int) (combined % FULL);
        return accepted;
    }

    public void decay(int amount) {
        if (amount > 0) progress -= Math.min(amount, progress - reservedProgress);
    }

    public boolean canReserve(int progress, int points) {
        return progress >= 0 && points >= 0
                && progress <= this.progress - reservedProgress && points <= this.points - reservedPoints;
    }

    public Reservation reserve(int progress, int points) {
        if (!canReserve(progress, points)) return null;
        reservedProgress += progress;
        reservedPoints += points;
        return new Reservation(progress, points);
    }

    public final class Reservation implements AutoCloseable {
        private final int progressCost;
        private final int pointCost;
        private final Object issuedGeneration = generation;
        private boolean closed;

        private Reservation(int progressCost, int pointCost) {
            this.progressCost = progressCost;
            this.pointCost = pointCost;
        }

        /** Returns true only for the first successful settlement. */
        public boolean commit() {
            if (!release()) return false;
            progress -= progressCost;
            points -= pointCost;
            return true;
        }

        @Override
        public void close() {
            release();
        }

        private boolean release() {
            if (closed) return false;
            closed = true;
            if (issuedGeneration != generation) return false;
            reservedProgress -= progressCost;
            reservedPoints -= pointCost;
            return true;
        }
    }
}
