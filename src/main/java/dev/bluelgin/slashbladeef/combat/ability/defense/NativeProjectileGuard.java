package dev.bluelgin.slashbladeef.combat.ability.defense;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Capability boundary for the actual inherited Resharped hurt invocation.
 * No assumption about the caller's class, cast identity or original lifecycle. */
public final class NativeProjectileGuard {
    public enum Carrier {
        DRIVE("native_drive_base"), SUMMONED_SWORD("native_sword_base");
        private final String trace;
        Carrier(String trace) { this.trace = trace; }
    }

    private static final DefensePolicy POLICY = DefensePolicy.wave(true, 1f);
    // The pinned sword's native failed-hit branch can burst below this speed.
    // Stay outside that branch; do not retrofit standby/custom explosion rules.
    private static final double MIN_FLIGHT_SPEED_SQUARED = 1e-7;

    private NativeProjectileGuard() {}

    public static boolean hurt(Carrier carrier, Entity direct, Entity target, DamageSource source, float amount,
                               Supplier<Entity> shooter, Integer priorInvulnerability, BooleanSupplier original) {
        if (!ESCoreMotionConfig.inheritedProjectileGuard() || !(target instanceof ServerPlayer defender)
                || direct.level() != target.level() || !defender.serverLevel().getServer().isSameThread()
                || source.getDirectEntity() != direct || !(source.getEntity() instanceof ServerPlayer owner)
                || owner == defender || !owner.isAlive() || owner.level() != defender.level()
                || !Float.isFinite(amount) || amount <= 0 || !DefenseScope.supports(source)
                || shooter.get() != owner || !CombatOwnership.isManagedSword(owner))
            return original.getAsBoolean();

        Vec3 motion = direct.getDeltaMovement();
        double speedSquared = motion.lengthSqr();
        double planarSquared = motion.x * motion.x + motion.z * motion.z;
        if (!Double.isFinite(speedSquared) || speedSquared < MIN_FLIGHT_SPEED_SQUARED || planarSquared <= 1e-10)
            return original.getAsBoolean();

        try (var scope = DefenseScope.open(direct, target, source, POLICY, motion)) {
            boolean accepted = original.getAsBoolean();
            DefenseScope.hurtResult(source, target, accepted);
            DefenseDiagnostics.record(source, target, scope, carrier.trace);
            // The native base hit clears i-frames before calling hurt. Restore
            // at least the original value only when EF confirmed this block.
            if (priorInvulnerability != null && scope.canceledHit())
                target.invulnerableTime = Math.max(priorInvulnerability, target.invulnerableTime);
            // Native return path stays responsible for all projectile reactions.
            return accepted;
        }
    }
}
