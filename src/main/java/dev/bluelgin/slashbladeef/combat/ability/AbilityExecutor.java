package dev.bluelgin.slashbladeef.combat.ability;

import net.minecraft.server.level.ServerLevel;

/** Register one executor for a primitive, not for a named sword. */
public interface AbilityExecutor<P> {
    enum Decision { ACCEPT, UNSUPPORTED, REJECT }

    /** Only for a known refusal before any native effect of this invocation
     * became visible. No execution, fallback or retry is allowed. */
    final class NoEffect extends RuntimeException {
        public NoEffect(String reason) { super(reason); }
    }

    /** Preflight MUST NOT spawn, charge, schedule, mutate, or damage. */
    Decision preflight(ServerLevel level, CastContext cast, P payload);

    ActionLedger.Authority authority();

    /** Runs once on the server thread. A thrown exception is terminal:
     * do not retry a native path after execution may have produced effects. */
    void execute(ServerLevel level, AbilityAction action, P payload);
}
