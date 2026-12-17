package dev.bluelgin.slashbladeef.combat;

/**
 * Original additive acting, in rig-local degrees. Negative time is not
 * pre-roll: a zero key is the existing EF link pose. The hips settle before
 * a sweep, the upper body lags and rebounds, the gaze counter-turns. No root
 * translation, extra movement or second damage clock.
 */
record ESGroundAccent(float lean, float turn, float shoulder, float wrist, float brace) {
    private record Key(float time, ESGroundAccent pose) {}

    private static Key at(float t, float lean, float turn, float shoulder, float wrist, float brace) {
        return new Key(t, new ESGroundAccent(lean, turn, shoulder, wrist, brace));
    }

    private static final Key REST = at(0, 0, 0, 0, 0, 0);
    private static final Key[] LEAD = {REST, at(.08F, 6,-15, -9,-12, 8), at(.20F, 2,8,4,12,4),
            at(.30F, 1,12,6,16,4), at(.72F,0,0,0,0,0)};
    private static final Key[] REPLY = {REST, at(.08F, 4,14,10,12,6), at(.21F, 3,-9,-4,-8,4),
            at(.39F, 0,-12,-7,-13,6), at(.68F, 5,-7,-3,-6,8), at(1.2F,0,0,0,0,0)};
    private static final Key[] CROSS = {REST, at(.08F,5,-9,-10,-14,5),
            at(.18F,1,12,9,18,8), at(.27F,3,11,13,20,11),
            at(.38F,5,-14,-11,-18,6), at(.60F,4,-12,-6,-8,7)};
    private static final Key[] PAUSE = {at(0,4,-12,-6,-8,7), at(.21F,6,-16,-10,-14,11),
            at(.40F,3,-8,-5,-6,7)};
    private static final Key[] DRAW = {at(0,11,-21,-13,-20,16), at(.085F,10,-20,-10,-12,12),
            at(.20F,4,14,5,8,5), at(.34F,1,24,10,14,9), at(.62F,1,20,8,12,9),
            at(1.35F,0,0,0,0,0)};
    private static final Key[] SPIN = {REST, at(.24F,11,-24,-16,-18,13),
            at(.38F,9,-19,-13,-14,15), at(.50F,2,16,7,18,8), at(.59F,-3,27,13,24,10),
            at(1.12F,0,0,0,0,0)};
    private static final Key[] EX = {REST, at(.21F,7,23,21,25,11), at(.34F,5,17,16,12,8),
            at(.44F,-2,-14,-13,-19,4), at(.61F,8,-24,-22,-27,14),
            at(.76F,3,15,11,15,7), at(.90F,-3,22,15,22,7), at(1.27F,0,0,0,0,0)};
    private static final Key[] FINISH = {REST, at(.28F,8,-17,-15,-20,12),
            at(.62F,14,-28,-22,-26,19), at(.735F,12,-18,-13,-15,13),
            at(.82F,6,4,3,8,8), at(.875F,5,0,-2,-8,9),
            at(.96F,2,-6,-5,-10,9), at(1.03F,-4,16,12,17,7), at(1.18F,-5,29,21,31,6),
            at(1.70F,1,18,9,12,8), at(2.52F,0,0,0,0,0)};
    private static final Key[] RUSH_IN = {REST, at(.19F,10,-19,-16,-12,14),
            at(.315F,5,2,4,6,11), at(.55F,8,6,2,3,12), at(.75F,6,4,1,2,10)};
    private static final Key[] RUSH_OUT = {at(0,8,3,2,0,10), at(.34F,10,-8,-4,-6,13),
            at(.54F,14,-23,-19,-20,18), at(.70F,1,20,14,19,6),
            at(.94F,-2,24,13,17,4), at(1.57F,0,0,0,0,0)};
    private static final Key[] SEAT = {REST, at(.13F,4,10,6,7,8), at(.27F,6,13,9,11,12),
            at(.39F,4,6,3,6,8), at(.45F,0,0,0,0,0)};
    private static final Key[] RETURN = {at(0,3,-8,-5,-6,7), at(.45F,1,-3,-2,-2,3),
            at(.7F,0,0,0,0,0)};

    static ESGroundAccent sample(ESGroundScore score, float t) {
        if (score.shape == ESGroundScore.Shape.RUSH && score != ESGroundScore.B1) {
            float side = score == ESGroundScore.B3 || score == ESGroundScore.B5 ? -1 : 1;
            float u = Math.min(1, t / score.span);
            float accent = (float) Math.sin(u * Math.PI);
            return new ESGroundAccent(6 + 3 * accent, side * (6 - 12 * u),
                    side * 6 * accent, side * 13 * accent, 10);
        }
        Key[] curve = switch (score.shape) {
            case OPEN -> score == ESGroundScore.A1 ? LEAD : REPLY;
            case CROSS -> score == ESGroundScore.A3 ? CROSS : EX;
            case DRAW -> DRAW;
            case SPIN -> SPIN;
            case CRESCENDO -> FINISH;
            case RUSH -> RUSH_IN;
            case FINALE -> RUSH_OUT;
            case PAUSE -> PAUSE;
            case RECOVER -> RETURN;
            case SHEATHE -> SEAT;
        };
        for (int i = 1; i < curve.length; i++) {
            Key a = curve[i - 1], b = curve[i];
            if (t <= b.time) {
                float u = Math.max(0, (t - a.time) / (b.time - a.time));
                return a.pose.mix(b.pose, u * u * (3 - 2 * u));
            }
        }
        return curve[curve.length - 1].pose;
    }

    private ESGroundAccent mix(ESGroundAccent b, float u) {
        return new ESGroundAccent(lean + (b.lean - lean) * u, turn + (b.turn - turn) * u,
                shoulder + (b.shoulder - shoulder) * u, wrist + (b.wrist - wrist) * u,
                brace + (b.brace - brace) * u);
    }
}
