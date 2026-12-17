package dev.bluelgin.slashbladeef.combat.ability;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** One damage authority per action, with explicit phase/target claims.
 * Native observers NEVER use this ledger to cancel native hits. Migrated
 * executors must claim before applying their one authoritative hit. */
public final class ActionLedger {
    public enum Authority { NATIVE, ESB, VISUAL_ONLY }
    private record Hit(int phase, UUID target) {}
    private static final int MAX_CLAIMS = 512;
    private final Authority authority;
    private final Set<Hit> hits = new HashSet<>();

    public ActionLedger(Authority authority) { this.authority = Objects.requireNonNull(authority); }
    public Authority authority() { return authority; }

    public boolean claim(Authority caller, int phase, UUID target) {
        if (authority == Authority.VISUAL_ONLY || caller != authority || phase < 0
                || target == null || hits.size() >= MAX_CLAIMS) return false;
        return hits.add(new Hit(phase, target));
    }

    public int claimCount() { return hits.size(); }
}
