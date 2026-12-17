package dev.bluelgin.slashbladeef.combat.ability.defense;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.entity.IShootable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.function.Supplier;

/** One-shot admission tokens from the native area's actual per-target dispatch.
 * Target selection and the caller's pre-hit consumer remain outside this scope. */
public final class NativeAreaGuard {
    private record Candidate(Entity direct, ServerPlayer owner, Entity victim, DamageSource source) {}
    private static final ThreadLocal<ServerPlayer> ARC_SHOOTER = new ThreadLocal<>();
    private static final ThreadLocal<ServerPlayer> PHYSICAL_AREA = new ThreadLocal<>();
    private static final ThreadLocal<Candidate> CANDIDATE = new ThreadLocal<>();

    private NativeAreaGuard() {}

    // Only the EntitySlashEffect base tick's physical-area invoke sets this hint.
    public static <T> T arcMelee(Entity arc, Entity shooter, Entity actualShooter, Supplier<T> original) {
        var saved = ARC_SHOOTER.get();
        if (shooter == actualShooter && shooter instanceof ServerPlayer player && managed(arc, player)) {
            ARC_SHOOTER.set(player);
        } else if (saved == null) return original.get();
        else ARC_SHOOTER.remove();
        try { return original.get(); }
        finally { if (saved == null) ARC_SHOOTER.remove(); else ARC_SHOOTER.set(saved); }
    }

    private static boolean managed(Entity direct, ServerPlayer player) {
        return ESCoreMotionConfig.inheritedAreaGuard() && direct.level() == player.level()
                && player.serverLevel().getServer().isSameThread() && player.isAlive()
                && CombatOwnership.isManagedSword(player);
    }

    /** Consume the arc hint at method entry. Nested area calls from another
     * handler's pre-hit consumer may not reuse the enclosing arc hint. */
    public static <T> T physicalArea(LivingEntity actor, Supplier<T> original) {
        var hint = ARC_SHOOTER.get();
        var saved = PHYSICAL_AREA.get();
        if (hint == null && saved == null) return original.get();
        ARC_SHOOTER.remove();
        if (hint != null && actor == hint) PHYSICAL_AREA.set(hint);
        else PHYSICAL_AREA.remove();
        try { return original.get(); }
        finally { if (saved == null) PHYSICAL_AREA.remove(); else PHYSICAL_AREA.set(saved); }
    }

    public static void meleeAttempt(LivingEntity actor, Entity victim, Runnable original) {
        var hint = PHYSICAL_AREA.get();
        var candidate = hint != null && actor == hint && victim instanceof ServerPlayer && victim != actor
                && victim.level() == actor.level() && managed(actor, hint)
                ? new Candidate(actor, hint, victim, null) : null;
        withCandidate(candidate, original);
    }

    public static void indirectAttempt(Entity area, DamageSource source, Entity victim, Runnable original) {
        if (!ESCoreMotionConfig.inheritedAreaGuard() && CANDIDATE.get() == null) { original.run(); return; }
        Candidate candidate = null;
        if (area instanceof IShootable shootable && source.getDirectEntity() == area
                && source.getEntity() instanceof ServerPlayer owner && victim instanceof ServerPlayer
                && victim != owner && victim.level() == area.level() && DefenseScope.supports(source)
                && managed(area, owner) && shootable.getShooter() == owner)
            candidate = new Candidate(area, owner, victim, source);
        withCandidate(candidate, original);
    }

    private static void withCandidate(Candidate candidate, Runnable original) {
        var saved = CANDIDATE.get();
        if (candidate == null && saved == null) { original.run(); return; }
        if (candidate == null) CANDIDATE.remove(); else CANDIDATE.set(candidate);
        try { original.run(); }
        finally { if (saved == null) CANDIDATE.remove(); else CANDIDATE.set(saved); }
    }

    private static boolean claim(Entity direct, Entity owner, Entity victim, DamageSource source) {
        var candidate = CANDIDATE.get();
        if (candidate == null || candidate.source() != source || candidate.direct() != direct
                || candidate.owner() != owner || candidate.victim() != victim) return false;
        CANDIDATE.remove();
        return true;
    }

    public static boolean claimMelee(Entity attacker, Entity target) {
        return claim(attacker, attacker, target, null);
    }

    public static boolean claimIndirect(DamageSource source, Entity target) {
        return claim(source.getDirectEntity(), source.getEntity(), target, source);
    }

    public static void aroundClaimedIndirect(DamageSource source, Entity target, float amount, Runnable original) {
        if (!(amount > 0) || !Float.isFinite(amount) || !DefenseScope.supports(source)) {
            DefenseScope.withoutScope(original);
            return;
        }
        int prior = target.invulnerableTime;
        try (var scope = DefenseScope.open(source.getDirectEntity(), target, source, DefensePolicy.localIndirect(), null)) {
            original.run();
            if (scope.canceledHit()) target.invulnerableTime = Math.max(prior, target.invulnerableTime);
            DefenseDiagnostics.record(source, target, scope, "native_area_indirect");
        }
    }
}
