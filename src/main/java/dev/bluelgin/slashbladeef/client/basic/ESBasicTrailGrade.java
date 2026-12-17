package dev.bluelgin.slashbladeef.client.basic;

/** Original cosmetic profile for an identified ESB ground basic animation. */
public enum ESBasicTrailGrade {
    A1(.68F, .72F, .80F, .09F),
    A2(.87F, .88F, .88F, .12F),
    A3(1.12F, 1.13F, .94F, .17F);

    private final float width, persistence, peak, fadeIn;

    ESBasicTrailGrade(float width, float persistence, float peak, float fadeIn) {
        this.width = width;
        this.persistence = persistence;
        this.peak = peak;
        this.fadeIn = fadeIn;
    }

    public static ESBasicTrailGrade forStage(int stage) {
        return switch (stage) {
            case 1 -> A1;
            case 2 -> A2;
            case 3 -> A3;
            default -> null;
        };
    }

    public float width(boolean closeView) { return width * (closeView ? .68F : 1F); }
    public float lifetime() { return 3.3F * persistence; }

    /** Edge opacity over render sample age and swing onset, not hit timing. */
    public float opacity(float visible, float swingTicks, boolean closeView) {
        if (!Float.isFinite(visible) || !Float.isFinite(swingTicks)) return 0;
        return peak * (closeView ? .80F : 1F) * smooth(clamp(visible))
                * smooth(clamp((swingTicks + .25F) / (.48F + fadeIn)));
    }

    private static float clamp(float value) { return Math.max(0, Math.min(1, value)); }
    private static float smooth(float t) { return t * t * (3F - 2F * t); }
}
