package dev.bluelgin.slashbladeef.client.basic;

/** Presentation-only timing and density for already confirmed ground hits. */
public final class ESBasicImpactProfile {
    private ESBasicImpactProfile() {}

    public static boolean validStage(int stage) { return stage >= 1 && stage <= 3; }
    public static boolean finisher(int stage) { return stage == 3; }
    public static int holdMillis(int stage, boolean extendedFinisher) {
        return finisher(stage) ? (extendedFinisher ? 60 : 45) : 25;
    }
    public static int count(int stage) { return finisher(stage) ? 4 : validStage(stage) ? 2 : 0; }
    public static float lifeTicks(int stage) { return finisher(stage) ? 3.4F : 2.3F; }
    public static float alpha(float fraction, boolean finisher) {
        if (!Float.isFinite(fraction) || fraction < 0 || fraction >= 1) return 0;
        float remaining = 1 - fraction;
        return (finisher ? .93F : .74F) * remaining * remaining;
    }
}
