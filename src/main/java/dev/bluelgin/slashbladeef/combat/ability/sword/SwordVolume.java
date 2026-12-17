package dev.bluelgin.slashbladeef.combat.ability.sword;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A sword-local OBB made of a blade, guard and handle, swept against entity AABBs. */
final class SwordVolume {
    private static final double AXIS_EPSILON = 1.0e-12;
    private static final Vec3[] WORLD_AXES = {
            new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1)
    };
    // Stock Resharped "ss" model, in blocks about the native entity origin.
    private static final Section[] SECTIONS = {
            new Section(-0.32, 2.25, 0.080, 0.060),
            new Section(-0.43, -0.27, 0.322, 0.066),
            new Section(-1.49, -0.35, 0.090, 0.066)
    };

    private record Section(double back, double tip, double width, double thickness) {
        double center() {
            return (back + tip) * 0.5;
        }
        double halfLength() {
            return (tip - back) * 0.5;
        }
    }

    private final Vec3 origin;
    private final Vec3 delta;
    private final Vec3 forward;
    private final Vec3 width;
    private final Vec3 normal;
    private final Vec3[] axes;

    SwordVolume(Vec3 origin, Vec3 delta, double yaw, double pitch, double roll) {
        this.origin = origin;
        this.delta = delta;
        Vec3 horizontal = new Vec3(Math.sin(yaw), 0, Math.cos(yaw));
        Vec3 right = new Vec3(Math.cos(yaw), 0, -Math.sin(yaw));
        forward = horizontal.scale(Math.cos(pitch)).add(0, Math.sin(pitch), 0);
        Vec3 up = forward.cross(right);
        width = right.scale(Math.cos(roll)).add(up.scale(Math.sin(roll)));
        normal = forward.cross(width);
        Vec3[] swordAxes = {forward, width, normal};
        axes = new Vec3[15];
        System.arraycopy(WORLD_AXES, 0, axes, 0, 3);
        System.arraycopy(swordAxes, 0, axes, 3, 3);
        int index = 6;
        for (Vec3 swordAxis : swordAxes) {
            for (Vec3 worldAxis : WORLD_AXES) {
                axes[index++] = swordAxis.cross(worldAxis);
            }
        }
    }

    AABB bounds() {
        return new AABB(origin.add(forward.scale(SECTIONS[2].back())),
                origin.add(forward.scale(SECTIONS[0].tip())))
                .inflate(0.34).expandTowards(delta);
    }

    Vec3 anchor(double fraction) {
        return origin.add(delta.scale(fraction));
    }

    /** First shared time interval satisfying every separating axis of the two boxes. */
    double firstContact(AABB target) {
        Vec3 targetHalfSize = new Vec3(target.getXsize(), target.getYsize(), target.getZsize()).scale(0.5);
        Vec3 relative = target.getCenter().subtract(origin);
        double earliest = Double.POSITIVE_INFINITY;
        for (Section section : SECTIONS) {
            earliest = Math.min(earliest, firstContact(section, relative, targetHalfSize));
        }
        return earliest;
    }

    private double firstContact(Section section, Vec3 relative, Vec3 targetHalfSize) {
        Vec3 center = relative.subtract(forward.scale(section.center()));
        double entry = 0;
        double exit = 1;
        for (Vec3 axis : axes) {
            if (axis.lengthSqr() <= AXIS_EPSILON) continue;
            double reach = Math.abs(axis.dot(forward)) * section.halfLength()
                    + Math.abs(axis.dot(width)) * section.width()
                    + Math.abs(axis.dot(normal)) * section.thickness()
                    + Math.abs(axis.x) * targetHalfSize.x
                    + Math.abs(axis.y) * targetHalfSize.y
                    + Math.abs(axis.z) * targetHalfSize.z;
            double distance = center.dot(axis);
            double speed = delta.dot(axis);
            if (Math.abs(speed) <= AXIS_EPSILON) {
                if (Math.abs(distance) > reach) return Double.POSITIVE_INFINITY;
                continue;
            }
            double first = (distance - reach) / speed;
            double last = (distance + reach) / speed;
            entry = Math.max(entry, Math.min(first, last));
            exit = Math.min(exit, Math.max(first, last));
            if (entry > exit) return Double.POSITIVE_INFINITY;
        }
        return entry;
    }
}
