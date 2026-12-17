package dev.bluelgin.slashbladeef.combat;

/** Monotone authored clocks; pose and contact boundaries use the same map. */
public final class ESAttackRhythm {
    private static final float[] FIRST_SOURCE = {0, .05F, .15F, .25F, .32F, .85F};
    private static final float[] FIRST_TIME = {0, .095F, .21F, .265F, .40F, .98F};
    private static final float[] SECOND_SOURCE = {0, .05F, .15F, .42F, .8F};
    private static final float[] SECOND_TIME = {0, .12F, .22F, .52F, .94F};
    private static final float[] FINISH_TIME = {0, .085F, .12F, .20F, .24F, .38F, .60F, .84F};
    private static final float[] FINISH_SOURCE = {.04F, .055F, .075F, .16F, .18F, .30F, .45F, .53F};

    private ESAttackRhythm() {}

    public static float openingTime(boolean second, float source) {
        return map(source, second ? SECOND_SOURCE : FIRST_SOURCE, second ? SECOND_TIME : FIRST_TIME);
    }

    public static float openingSource(boolean second, float time) {
        return map(time, second ? SECOND_TIME : FIRST_TIME, second ? SECOND_SOURCE : FIRST_SOURCE);
    }

    public static float cappedSpeed(float speed, float tierRate) {
        return Math.min(Math.max(.05F, speed), 1.30F * tierRate);
    }

    public static float mobilityEnd(float recovery) { return recovery + .12F; }

    /** Preparation and a smaller opposing recoil; zero at hit boundaries and idle. */
    public static float bodyLoad(float time, float preDelay, float contact, float end) {
        if (time < preDelay) return (float)Math.sin(Math.PI * Math.max(0, time) / preDelay);
        if (time <= contact || time >= end) return 0;
        return -.55F * (float)Math.sin(Math.PI * (time - contact) / (end - contact));
    }

    public static float finisherSource(float time) { return map(time, FINISH_TIME, FINISH_SOURCE); }

    public static float finisherTime(float source) { return map(source, FINISH_SOURCE, FINISH_TIME); }

    private static float map(float value, float[] from, float[] to) {
        if (value <= from[0]) return to[0];
        for (int i = 1; i < from.length; i++) {
            if (value <= from[i]) {
                float blend = (value - from[i - 1]) / (from[i] - from[i - 1]);
                return to[i - 1] + blend * (to[i] - to[i - 1]);
            }
        }
        return to[to.length - 1] + value - from[from.length - 1];
    }
}
