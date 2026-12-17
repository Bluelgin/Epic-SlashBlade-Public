package dev.bluelgin.slashbladeef.combat.ability.cut;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Local-space volumes for a stationary, server-timed incision. */
final class CutVolume {
    private static final Vec3[] WORLD_AXES = {
        new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)
    };
    private static final double[] ANGLES = {0, 1.08, -1.03, .48, -.53};
    private static final double[] ROLLS = {0, .60, -.66, 1.04, -1.13};
    private static final int SEGMENTS = 12;
    private static final double JOIN = .015;
    private static final List<Box> EMPTY = List.of();

    private final Vec3 origin;
    private final List<Box> boxes;

    private CutVolume(Vec3 origin, List<Box> boxes) {
        this.origin = origin;
        this.boxes = boxes;
    }

    static CutVolume pulse(Vec3 origin, UUID formation, CutSpec.Variant variant, int nativeAge) {
        return stroke(origin, formation, variant, Math.max(0, (nativeAge - 2) / 2), 1);
    }

    static CutVolume child(Vec3 origin, UUID formation, int parentAge) {
        return stroke(origin, formation, CutSpec.Variant.JUST, parentAge + 1, .72);
    }

    private static CutVolume stroke(Vec3 origin, UUID formation, CutSpec.Variant variant,
                                    int axis, double size) {
        if (!finite(origin)) return new CutVolume(origin, EMPTY);
        var boxes = new ArrayList<Box>(SEGMENTS);
        addIncision(boxes, formation, variant, axis, size, 0, 1);
        return new CutVolume(origin, boxes);
    }

    static CutVolume burst(Vec3 origin, UUID formation, CutSpec.Variant variant) {
        if (!finite(origin)) return new CutVolume(origin, EMPTY);
        int axes = variant == CutSpec.Variant.SUPER ? 4 : 2;
        var boxes = new ArrayList<Box>(axes * SEGMENTS);
        for (int i = 0; i < axes; i++) addIncision(boxes, formation, variant, i * 2, 1, .24, .76);
        return new CutVolume(origin, boxes);
    }

    private static void addIncision(List<Box> boxes, UUID formation, CutSpec.Variant variant,
                                    int axis, double size, double start, double end) {
        int seed = Math.floorMod(formation.hashCode(), 8);
        int plane = Math.floorMod(axis, ANGLES.length);
        double yaw = seed * 2.399963;
        Vec3 primary = new Vec3(Math.cos(yaw), .18 * Math.sin(seed * .9), Math.sin(yaw)).normalize();
        Vec3 heading = primary.scale(Math.cos(ANGLES[plane]))
                .add(WORLD_AXES[1].scale(Math.sin(ANGLES[plane]))).normalize();
        Vec3 side = heading.cross(Math.abs(heading.y) > .85 ? WORLD_AXES[0] : WORLD_AXES[1]).normalize();
        Vec3 normal = heading.cross(side);
        side = side.scale(Math.cos(ROLLS[plane])).add(normal.scale(Math.sin(ROLLS[plane])));
        normal = heading.cross(side);
        double radius = size * switch (variant) {
            case NORMAL -> 1.13;
            case JUST -> 1.02;
            case SUPER -> 1.48;
        };
        double halfWidth = switch (variant) {
            case NORMAL -> .090;
            case JUST -> .065;
            case SUPER -> .105;
        };
        Vec3 a = point(heading, side, normal, radius, seed, plane, start);
        for (int i = 0; i < SEGMENTS; i++) {
            double t = start + (end - start) * (i + 1) / SEGMENTS;
            Vec3 b = point(heading, side, normal, radius, seed, plane, t);
            Vec3 delta = b.subtract(a);
            Vec3 tangent = delta.normalize();
            Vec3 vertical = tangent.cross(side).normalize();
            Vec3 lateral = vertical.cross(tangent);
            double mid = t - (end - start) / (2 * SEGMENTS);
            double taper = .35 + .65 * Math.sin(Math.PI * mid);
            boxes.add(new Box(a.add(b).scale(.5), tangent, lateral, vertical,
                    delta.length() * .5 + JOIN, halfWidth * taper * size, .055 * taper * size));
            a = b;
        }
    }

    private static Vec3 point(Vec3 heading, Vec3 side, Vec3 normal,
                              double radius, int seed, int plane, double t) {
        double s = t * 2 - 1;
        double envelope = Math.sin(Math.PI * t);
        return heading.scale(1.24 * s)
                .add(side.scale((.16 + plane * .012) * s * (1 - s * s)
                        + .024 * Math.sin(t * Math.PI * 6 + seed + plane) * envelope))
                .add(normal.scale(.09 * envelope * s)).scale(radius);
    }

    boolean intersects(AABB target) {
        if (boxes.isEmpty() || !finite(target.getCenter())
                || !Double.isFinite(target.getXsize()) || !Double.isFinite(target.getYsize())
                || !Double.isFinite(target.getZsize())) return false;
        Vec3 center = target.getCenter().subtract(origin);
        Vec3 halfSize = new Vec3(target.getXsize(), target.getYsize(), target.getZsize()).scale(.5);
        for (Box box : boxes) if (box.intersects(center, halfSize)) return true;
        return false;
    }

    private static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }

    record Box(Vec3 center, Vec3 forward, Vec3 lateral, Vec3 vertical,
               double halfLength, double halfWidth, double halfDepth) {
        boolean intersects(Vec3 targetCenter, Vec3 targetHalfSize) {
            Vec3 separation = targetCenter.subtract(center);
            if (separated(forward, separation, targetHalfSize)
                    || separated(lateral, separation, targetHalfSize)
                    || separated(vertical, separation, targetHalfSize)) return false;
            // Test the world faces and the nine edge pairs. Face normals alone
            // cannot separate some skew OBBs from the corners of entity AABBs.
            for (Vec3 axis : WORLD_AXES) {
                if (separated(axis, separation, targetHalfSize)
                        || separated(axis.cross(forward), separation, targetHalfSize)
                        || separated(axis.cross(lateral), separation, targetHalfSize)
                        || separated(axis.cross(vertical), separation, targetHalfSize)) return false;
            }
            return true;
        }

        private boolean separated(Vec3 axis, Vec3 delta, Vec3 halfSize) {
            double own = halfLength * Math.abs(axis.dot(forward))
                    + halfWidth * Math.abs(axis.dot(lateral)) + halfDepth * Math.abs(axis.dot(vertical));
            double other = halfSize.x * Math.abs(axis.x) + halfSize.y * Math.abs(axis.y)
                    + halfSize.z * Math.abs(axis.z);
            return Math.abs(delta.dot(axis)) > own + other + 1e-9;
        }
    }
}
