package dev.bluelgin.slashbladeef.combat;

/**
 * Single-blade silhouette notes, not game timings or source animation data.
 * DMC4SE's Vergil combat footage shows the low-to-high Upper Slash, short
 * right/left cuts and the separate, coiled Aerial Rave B rotation. The
 * Yamato Aerial Cleave in DMC5SE winds up behind the shoulder, goes through
 * one long edge-down stroke, and catches the landing on a knee.
 *
 * Each hand point is in body-relative blocks from the shoulder; forward is
 * positive here regardless of the rig's axes. Tip angles describe where the
 * blade points, separately from where the hilt goes. Hip yaw and bank make
 * the spin visible on the whole player, not just by moving a trail.
 */
final class ESAirSwordScore {
    private ESAirSwordScore() {}

    record Blade(float side, float up, float forward, int azimuth, int elevation) {}

    record Shape(float height, int yaw, int bank, int lean,
                 int thighR, int bendR, int thighL, int bendL, Blade blade) {}

    record Key(float time, Shape shape) {}

    private static Shape pose(float height, int yaw, int bank, int lean,
            int thighR, int bendR, int thighL, int bendL,
            float side, float up, float forward, int azimuth, int elevation) {
        return new Shape(height, yaw, bank, lean, thighR, bendR, thighL, bendL,
                new Blade(side, up, forward, azimuth, elevation));
    }

    private static Key k(float t, Shape shape) { return new Key(t, shape); }
    private static Key k(float t, float y, int turn, int bank, int lean, int r, int rb, int l, int lb,
            float x, float up, float front, int bladeTurn, int bladeLift) {
        return k(t, pose(y, turn, bank, lean, r, rb, l, lb, x, up, front, bladeTurn, bladeLift));
    }

    // Shared bookends keep a chained pose's hilt and knees in the next motion.
    private static final Shape SLIP_RIGHT = pose(.78F, 17, -9, -8, 42, 55, -16, 31,
            .29F, .05F, .27F, 101, 24);
    private static final Shape SLIP_LEFT = pose(.76F, -23, 11, 12, -8, 29, 43, 64,
            -.39F, -.16F, .29F, -105, -13);
    private static final Shape COILED = pose(.75F, -31, 14, 17, 21, 57, 47, 65,
            -.37F, -.14F, .25F, -96, 33);
    private static final Shape REVOLVED = pose(.78F, 365, -10, -11, 31, 49, -6, 66,
            .16F, .24F, .27F, 38, 48);
    private static final Shape UPPER_REACH = pose(.76F, 6, -7, -16, 9, 13, -12, 24,
            -.03F, .44F, .25F, -9, 78);
    private static final Shape UP_AIR = pose(.77F, 18, -9, -16, 47, 65, -21, 27,
            .09F, .38F, .22F, 13, 73);
    private static final Shape CLEAVE_EDGE = pose(.75F, 1, -5, 22, 31, 40, -16, 55,
            -.04F, -.24F, .43F, -6, -48);
    private static final Shape CATCH = pose(.506F, -6, -8, 34, 62, 99, -14, 87,
            .07F, -.43F, .20F, 17, -26);
    private static final Shape LOW_TAIL = pose(.65F, -17, 2, 12, 27, 39, -11, 34,
            -.36F, -.29F, .18F, -73, -24);
    private static final Shape HOME = pose(.755F, -26, 0, 0, 12, 18, -5, 18,
            -.35F, -.32F, .15F, -88, -15);

    private static Key[] recover(float end, Shape released) {
        return new Key[] {
                k(0, released),
                k(end * .48F, .72F,-22,4,7, 22,32,-7,31, -.28F,-.30F,.26F,-67,-24),
                k(end, HOME)};
    }

    /** null delegates unchanged non-attack moves to the original SlashBlade-inspired score. */
    static Key[] keys(ESAirCadence beat) {
        float end = beat.duration;
        return switch (beat) {
            case A1 -> new Key[] {
                    k(0, .76F,-24, 9, 9, 13,45,44,60, -.39F,-.27F,.22F,-107,12),
                    k(.055F,.77F,-22, 6, 7, 22,53,27,53, -.31F,.06F,.28F,-55,41),
                    k(beat.contact(0),.77F,-5,-4,-5, 31,51,4,39, -.08F,.08F,.49F,-2,21),
                    k(.165F, SLIP_RIGHT),
                    k(.28F,.78F,24,-10,-9, 44,62,-12,40, .31F,.07F,.19F,119,25),
                    k(end, SLIP_RIGHT)};
            case A2 -> new Key[] {
                    k(0, SLIP_RIGHT),
                    k(.045F,.77F,20,-9,-4, 37,58,-13,32, .23F,.19F,.30F,81,37),
                    k(beat.contact(0),.75F,7,3,8, 12,42,28,55, -.07F,-.13F,.49F,0,-13),
                    k(.168F, SLIP_LEFT),
                    k(end, SLIP_LEFT)};
            case A2_WAIT -> new Key[] {
                    k(0, SLIP_LEFT),
                    k(.28F,.75F,-23,11,13, 6,35,47,68, -.37F,-.17F,.26F,-106,1),
                    k(end, COILED)};
            case A3 -> new Key[] {
                    k(0, SLIP_LEFT),
                    k(.065F,.76F,-30,10,14, -10,30,44,68, -.31F,-.04F,.32F,-79,4),
                    k(beat.contact(0),.76F,-13,3,3, 12,47,31,51, -.14F,.03F,.49F,-29,10),
                    k(beat.contact(1),.77F,13,-5,-3, 34,55,9,40, .09F,.04F,.49F,21,5),
                    k(.238F,.78F,36,-12,-8, 41,65,-19,32, .38F,.03F,.24F,111,-7),
                    k(.44F,.77F,27,-10,-5, 42,50,-16,33, .30F,.04F,.18F,127,-9),
                    k(end, SLIP_RIGHT)};
            case B3 -> new Key[] {
                    k(0, COILED),
                    k(.06F,.75F,-31,16,22, 38,66,55,77, -.32F,-.07F,.26F,-111,38),
                    k(.10F,.76F,-26,-7,-2, 48,67,37,65, -.03F,.12F,.40F,-72,57),
                    k(beat.contact(0),.80F,14,-25,-16, 49,75,22,66, -.14F,.19F,.44F,-19,32),
                    // Passing poses spell a full banked turn with no root travel.
                    // Bring the hilt back across centre before the second contact.
                    k(.194F,.82F,121,-66,-19, 53,81,32,73, .27F,.23F,.30F,61,58),
                    k(.244F,.79F,233,-53,12, 39,82,46,63, .30F,-.05F,.25F,109,5),
                    k(.279F,.77F,316,-16,10, 34,68,37,62, -.23F,-.06F,.44F,-64,-7),
                    k(beat.contact(1),.76F,348,1,13, 30,61,35,58, -.23F,-.05F,.45F,-40,-11),
                    k(.378F,.77F,383,-16,-6, 22,62,17,47, .17F,.15F,.37F,53,30),
                    k(.54F, REVOLVED),
                    k(end, REVOLVED)};
            case B4 -> new Key[] {
                    k(0, REVOLVED),
                    k(.13F,.79F,344,9,-17, 53,72,-11,58, .13F,.43F,-.09F,143,39),
                    k(.237F,.78F,350,4,-19, 51,70,-17,59, .06F,.43F,.06F,109,74),
                    k(beat.contact(0),.76F,359,-5,4, 30,48,-17,44, -.06F,.18F,.46F,3,30),
                    k(beat.contact(1),.73F,365,-9,23, 26,49,-18,45, -.04F,-.25F,.43F,-11,-49),
                    k(.45F,.70F,368,-12,29, 39,55,-22,49, .13F,-.38F,.28F,-11,-59),
                    k(.67F, LOW_TAIL),
                    k(end, SLIP_LEFT)};
            case UPPER -> new Key[] {
                    k(0,.76F,-14, 1, 3, 17,31,-9,21, -.34F,-.28F,.19F,-45,-45),
                    k(.105F,.63F,-28, 6,23, 42,62,-8,34, -.35F,-.38F,.23F,-27,-49),
                    // Slice across the near front before rising, not in a narrow vertical plane.
                    k(.151F,.66F,-18, 3,17, 37,47,-11,34, -.25F,-.24F,.44F,-50,-20),
                    k(beat.contact(0),.73F,-1,-3,-2, 21,24,-12,32, -.19F,.19F,.45F,-34,54),
                    k(.30F, UPPER_REACH),
                    k(.49F,.76F,20,-10,-10, 10,17,-13,26, .24F,.30F,.29F,74,27),
                    k(.83F, LOW_TAIL),
                    k(end, SLIP_LEFT)};
            case LIFT -> new Key[] {
                    k(0, UPPER_REACH),
                    k(.108F, UP_AIR),
                    k(.25F,.79F,25,-11,-13, 49,74,-17,42, .19F,.24F,.29F,64,44),
                    k(.405F, SLIP_RIGHT),
                    k(end, SLIP_RIGHT)};
            case DIVE -> new Key[] {
                    k(0,.79F,-19,7,-22, 52,74,-16,59, .11F,.39F,-.22F,141,32),
                    k(.026F,.79F,-11,2,-11, 44,66,-16,58, .09F,.37F,.02F,39,75),
                    k(beat.contact(0), CLEAVE_EDGE),
                    k(.107F,.74F,5,-8,25, 31,49,-16,57, .09F,-.34F,.36F,7,-56),
                    k(end, CLEAVE_EDGE)};
            case DESCENT -> new Key[] {
                    k(0, CLEAVE_EDGE),
                    k(beat.contact(0), CLEAVE_EDGE),
                    k(.17F,.73F,7,-9,32, 34,55,-19,51, .06F,-.33F,.31F,14,-54),
                    k(.55F,.74F,3,-8,29, 32,45,-24,52, .01F,-.29F,.35F,1,-51),
                    k(end, CLEAVE_EDGE)};
            case LAND -> new Key[] {
                    k(0, CLEAVE_EDGE),
                    k(beat.contact(0), CATCH),
                    k(.125F,.514F,-4,-11,35, 61,100,-17,88, .12F,-.44F,.18F,26,-26),
                    k(.24F,.535F,3,-8,30, 59,96,-25,84, .22F,-.13F,-.05F,133,18),
                    k(.39F,.56F,7,-2,15, 53,93,-21,78, .15F,.12F,-.11F,159,28),
                    k(.65F,.58F,-5,-5,9, 50,85,-18,69, -.26F,-.31F,.28F,-68,-38),
                    k(1.10F, LOW_TAIL),
                    k(end, LOW_TAIL)};
            case LAND_END -> new Key[] {
                    k(0, LOW_TAIL),
                    k(end * .49F,.71F,-22,3,11, 18,34,-8,23, -.32F,-.29F,.18F,-71,-24),
                    k(end, HOME)};
            case A1_END, A3_END, LIFT_END -> recover(end, SLIP_RIGHT);
            case A2_END -> recover(end, COILED);
            case B3_END -> recover(end, REVOLVED);
            case B4_END, UPPER_END -> recover(end, SLIP_LEFT);
            default -> null;
        };
    }
}
