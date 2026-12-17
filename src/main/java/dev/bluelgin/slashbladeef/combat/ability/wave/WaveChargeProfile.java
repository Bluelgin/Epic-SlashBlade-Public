package dev.bluelgin.slashbladeef.combat.ability.wave;

/** Provisional active-art tuning, not an inferred weapon class.
 * Programmatic calls never use these multipliers. Damage ratio stays native. */
public record WaveChargeProfile(double width, double velocity, double lifetime, int minimumPierce) {
    public static WaveChargeProfile of(int stage) {
        return switch(stage) {
            case 2 -> new WaveChargeProfile(1.35,1.10,1.20,1);
            case 3 -> new WaveChargeProfile(1.70,1.20,1.50,2);
            default -> new WaveChargeProfile(1,1,1,0);
        };
    }
    /** Long-hold preview for exact active horizontal Drive only. No minimum piercing. */
    public static WaveChargeProfile extended(int stage) {
        return switch (stage) {
            case 2 -> new WaveChargeProfile(.82, 1.28, 1.0, 0);
            case 3 -> new WaveChargeProfile(1.58, .96, 1.18, 0);
            default -> new WaveChargeProfile(1, 1, 1, 0);
        };
    }

    public double size(double original) { return Math.min(WaveGeometry.MAX_HALF_WIDTH,original*width); }
    public double speed(double original) { return original*velocity; }
    public double life(double original) { return Math.max(original,Math.min(100,original*lifetime)); }
    public int pierce(int original) { return Math.max(original,minimumPierce); }
}
