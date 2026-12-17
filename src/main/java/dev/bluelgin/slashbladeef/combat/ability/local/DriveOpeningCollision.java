package dev.bluelgin.slashbladeef.combat.ability.local;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveGeometry.Box;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveGeometry.V;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveMeshSweep.QueryBox;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveMeshSweep.Triangle;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Native Horizontal Drive's separate local slash, before the traveling wave. */
public final class DriveOpeningCollision {
    private static final int SEGMENTS = 8;
    private static final double HALF_ANGLE = Math.toRadians(57);
    private static final double REACH = 2.75;
    private static final double CONTACT_PADDING = .14;
    private static final V ZERO = new V(0, 0, 0);
    private static final float NATIVE_ROLL = -30;
    private static final ThreadLocal<Query> CURRENT = new ThreadLocal<>();

    private DriveOpeningCollision() {}

    public interface Access {
        void esb$setDriveOpening(Stamp stamp);
    }

    public record Stamp(Vec3 origin, float yaw, List<Triangle> sector) {}

    private static final class Query {
        final LivingEntity actor;
        final Stamp stamp;
        boolean claimed;
        Query(LivingEntity actor, Stamp stamp) { this.actor = actor; this.stamp = stamp; }
    }

    public static void admit(EntitySlashEffect effect, LivingEntity actor, double requestedRatio) {
        if (effect == null || effect.getClass() != EntitySlashEffect.class
                || !(actor instanceof ServerPlayer player) || !(actor.level() instanceof ServerLevel level)
                || !ESCoreMotionConfig.reconstructDrive() || !level.getServer().isSameThread()
                || !CombatOwnership.isManagedSword(player) || level.getEntity(effect.getUUID()) != effect
                || effect.getShooter() != actor || effect.getIndirect() || effect.getRotationRoll() != NATIVE_ROLL
                || effect.getXRot() != 0 || effect.getBaseSize() != 1f || effect.getDamage() != requestedRatio) return;
        if (!Float.isFinite(effect.getYRot()) || !v(effect.position()).finite()) return;
        ((Access)(Object)effect).esb$setDriveOpening(
                new Stamp(effect.position(), effect.getYRot(), fan(effect.getYRot())));
    }

    // Short front sector in the effect's rolled plane, independent of the
    // bigger traveling ribbon and the distant faint edges of the particle.
    static List<Triangle> fan(float yaw) {
        double a = Math.toRadians(yaw), roll = Math.toRadians(NATIVE_ROLL);
        V forward = new V(-Math.sin(a), 0, Math.cos(a));
        V side = new V(Math.cos(a) * Math.cos(roll), Math.sin(roll), Math.sin(a) * Math.cos(roll));
        var out = new ArrayList<Triangle>(SEGMENTS);
        V prev = rim(forward, side, -HALF_ANGLE);
        for (int i = 1; i <= SEGMENTS; i++) {
            V next = rim(forward, side, -HALF_ANGLE + 2 * HALF_ANGLE * i / SEGMENTS);
            out.add(new Triangle(ZERO, prev, next));
            prev = next;
        }
        return List.copyOf(out);
    }

    private static V v(Vec3 p) { return new V(p.x, p.y, p.z); }

    private static V rim(V forward, V side, double angle) {
        return forward.mul(REACH * Math.cos(angle)).add(side.mul(REACH * Math.sin(angle)));
    }

    static boolean intersects(Stamp stamp, AABB box) {
        AABB local = box.move(stamp.origin.scale(-1)).inflate(CONTACT_PADDING);
        QueryBox query = QueryBox.of(new Box(new V(local.minX, local.minY, local.minZ),
                new V(local.maxX, local.maxY, local.maxZ)));
        for (Triangle t : stamp.sector) if (Double.isFinite(t.time(ZERO, query))) return true;
        return false;
    }

    public static List<Entity> around(EntitySlashEffect effect, Stamp stamp, LivingEntity actor,
                                      Supplier<List<Entity>> original) {
        Query previous = CURRENT.get();
        boolean owned = stamp != null && effect.getShooter() == actor
                && effect.position().equals(stamp.origin) && effect.getYRot() == stamp.yaw
                && ESCoreMotionConfig.reconstructDrive() && actor instanceof ServerPlayer player
                && CombatOwnership.isManagedSword(player);
        if (!owned && previous == null) return original.get();
        if (owned) CURRENT.set(new Query(actor, stamp)); else CURRENT.remove();
        try { return original.get(); }
        finally {
            if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
        }
    }

    public static List<Entity> select(LivingEntity actor, Supplier<List<Entity>> original) {
        Query query = CURRENT.get();
        if (query == null || query.claimed || query.actor != actor) return original.get();
        query.claimed = true;
        var candidates = new ArrayList<>(original.get());
        candidates.removeIf(e -> !intersects(query.stamp, e.getBoundingBox()));
        return candidates;
    }
}
