package dev.bluelgin.slashbladeef.combat.ability.local;

import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseDiagnostics;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefensePolicy;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope;
import dev.bluelgin.slashbladeef.combat.ability.defense.NativeAreaGuard;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.function.BooleanSupplier;

/** Exact local native hit adapters. No new attacks, target changes or global event interception. */
public final class LocalStrikeDefense {
    private record Melee(LivingEntity attacker, Entity victim, String family) {}
    private static final ThreadLocal<Melee> MELEE = new ThreadLocal<>();

    private LocalStrikeDefense() {}

    public static void aroundMelee(LivingEntity attacker, Entity target, Runnable original) {
        var previous = MELEE.get();
        var family = target instanceof ServerPlayer && attacker != target
                && ESCoreMotionConfig.reconstructLocalDefense()
                ? LocalStrikeRuntime.defenseFamily(attacker, attacker) : null;
        boolean inherited = NativeAreaGuard.claimMelee(attacker, target);
        boolean eligible = family != null || inherited;
        if (!eligible && previous == null) {
            original.run();
            return;
        }
        if (eligible) MELEE.set(new Melee(attacker, target, family == null ? "native_arc_melee" : family.name()));
        else MELEE.remove();
        try {
            original.run();
        } finally {
            if (previous == null) MELEE.remove();
            else MELEE.set(previous);
        }
    }

    public static boolean meleeHurt(LivingEntity attacker, Entity target, DamageSource source, float amount,
                                     BooleanSupplier original) {
        var attempt = MELEE.get();
        if (attempt == null || attempt.attacker() != attacker || attempt.victim() != target)
            return original.getAsBoolean();
        // Bind at most one hurt invocation to this exact native AttackHelper call.
        MELEE.remove();
        if (!(amount > 0) || !Float.isFinite(amount)
                || source.getEntity() != attacker || source.getDirectEntity() != attacker
                || !source.is(DamageTypes.PLAYER_ATTACK)) return original.getAsBoolean();
        // No isBlockable override for physical strikes; Epic Fight owns its native melee verdict.
        try (var scope = DefenseScope.open(attacker, target, source, DefensePolicy.localMelee(), null)) {
            boolean result = original.getAsBoolean();
            DefenseScope.hurtResult(source, target, result);
            DefenseDiagnostics.record(source, target, scope, attempt.family());
            return result;
        }
    }

    /** Returns whether this invocation was owned by an exact tracked local effect. */
    public static boolean aroundIndirect(DamageSource source, Entity target, float amount, Runnable original) {
        Entity direct = source.getDirectEntity(), owner = source.getEntity();
        if (!(target instanceof ServerPlayer) || target == owner || direct == null || direct == owner
                || !(amount > 0) || !Float.isFinite(amount) || !ESCoreMotionConfig.reconstructLocalDefense()
                || !DefenseScope.supports(source)) return false;
        var family = LocalStrikeRuntime.defenseFamily(direct, owner);
        if (family == null) return false;
        try (var scope = DefenseScope.open(direct, target, source, DefensePolicy.localIndirect(), null)) {
            original.run();
            DefenseDiagnostics.record(source, target, scope, family.name());
        }
        return true;
    }
}
