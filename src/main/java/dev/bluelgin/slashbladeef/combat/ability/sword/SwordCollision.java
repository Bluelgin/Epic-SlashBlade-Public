package dev.bluelgin.slashbladeef.combat.ability.sword;

import java.util.function.Predicate;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Server selection at Resharped's native projectile query. The native caller owns impact. */
public final class SwordCollision {
    private static final double MOTION_EPSILON = 1.0e-10;

    public record Contact(EntityHitResult result, Vec3 anchor) {}

    private SwordCollision() {}

    public static Contact find(EntityAbstractSummonedSword sword, SwordKind kind, Vec3 start, Vec3 end,
                                       Predicate<Entity> nativeTarget) {
        if (!sword.isAlive() || sword.getHitEntity() != null) return null;
        boolean mounted = sword.isPassenger();
        if (mounted && kind != SwordKind.SPIRAL && kind != SwordKind.STORM) return null;
        if (!mounted && SwordKind.phase(sword) != SwordKind.Phase.FLIGHT) return null;

        Vec3 motion = sword.getDeltaMovement();
        // Spiral/Storm's explicit mounted hitCheck passes a look vector as its "endpoint".
        // Use the current world-space blade with no sweep at those checks.
        Vec3 delta = mounted ? Vec3.ZERO : end.subtract(start);
        if (!Double.isFinite(start.lengthSqr()) || !Double.isFinite(delta.lengthSqr())
                || !Double.isFinite(motion.lengthSqr()) || !Float.isFinite(sword.getRoll())
                || (!mounted && motion.lengthSqr() <= MOTION_EPSILON)) return null;
        double horizontal = Math.hypot(motion.x, motion.z);
        double yaw = mounted || horizontal <= MOTION_EPSILON
                ? Math.toRadians(sword.getYRot()) : Math.atan2(motion.x, motion.z);
        double pitch = mounted ? Math.toRadians(sword.getXRot()) : Math.atan2(motion.y, horizontal);
        if (!Double.isFinite(yaw) || !Double.isFinite(pitch)) return null;
        SwordVolume volume = new SwordVolume(start, delta, yaw, pitch, Math.toRadians(sword.getRoll()));

        Entity shooter = sword.getShooter();
        Contact nearest = null;
        double first = Double.POSITIVE_INFINITY;
        double distance = Double.POSITIVE_INFINITY;
        boolean clippedByBlock = !mounted && delta.lengthSqr() + MOTION_EPSILON < motion.lengthSqr();
        for (Entity target : sword.level().getEntities(sword, volume.bounds(), nativeTarget)) {
            // The native flight target check also rejects self. Keep a current owner out of
            // selection after reflection so it cannot mask other hits in that same segment.
            if (target == shooter) continue;
            AABB targetBox = target.getBoundingBox();
            double fraction = volume.firstContact(targetBox);
            if (!Double.isFinite(fraction) || fraction > first || (clippedByBlock && fraction >= 1.0)) continue;
            Vec3 anchor = volume.anchor(fraction);
            Vec3 closest = new Vec3(Mth.clamp(anchor.x, targetBox.minX, targetBox.maxX),
                    Mth.clamp(anchor.y, targetBox.minY, targetBox.maxY),
                    Mth.clamp(anchor.z, targetBox.minZ, targetBox.maxZ));
            double near = anchor.distanceToSqr(closest);
            if (fraction == first && near >= distance) continue;
            // A forward tip can reach beyond the clipped centerline. Keep the native wall
            // ahead of that candidate even when its box overlaps the leading sword section.
            if ((!sword.isNoClip() || clippedByBlock) && near > MOTION_EPSILON
                    && sword.level().clip(new ClipContext(anchor, closest, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, sword)).getType() != HitResult.Type.MISS) continue;
            // Preserve Resharped's native ProjectileUtil result and its event location.
            nearest = new Contact(new EntityHitResult(target), anchor);
            first = fraction;
            distance = near;
        }
        return nearest;
    }
}
