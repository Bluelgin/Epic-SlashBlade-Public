package dev.bluelgin.slashbladeef.combat.ability;

import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** An explicit action token; retain it on spawned entities or deferred callbacks.
 * It authorizes no extra resource debit and cannot be reused as a new root. */
public final class AbilityAction {
    private final UUID id = UUID.randomUUID();
    private final UUID parent;
    private final CastContext cast;
    private final ResourceLocation ability;
    private final int depth;
    private final long expires;
    private final ActionLedger ledger;
    private enum Phase { CREATED, EXECUTING, COMPLETED, TERMINAL }
    private Phase phase = Phase.CREATED;
    private boolean nativeHitArmed;

    AbilityAction(CastContext cast, ResourceLocation ability, AbilityAction parent,
                  long expires, ActionLedger.Authority authority) {
        this.cast = cast;
        this.ability = ability;
        this.parent = parent == null ? null : parent.id();
        this.depth = parent == null ? 0 : parent.depth() + 1;
        this.expires = expires;
        this.ledger = new ActionLedger(authority);
    }

    public UUID id() { return id; }
    public UUID parentId() { return parent; }
    public CastContext cast() { return cast; }
    public ResourceLocation ability() { return ability; }
    public int depth() { return depth; }
    public long expires() { return expires; }
    public ActionLedger.Authority authority() { return ledger.authority(); }
    ActionLedger ledger() { return ledger; }
    boolean armNativeHitOnce() {
        if (nativeHitArmed || authority() != ActionLedger.Authority.NATIVE || !usable()) return false;
        nativeHitArmed = true;
        return true;
    }
    boolean usable() { return phase == Phase.EXECUTING || phase == Phase.COMPLETED; }
    boolean begin() {
        if (phase != Phase.CREATED) return false;
        phase = Phase.EXECUTING;
        return true;
    }
    void complete() { if (phase == Phase.EXECUTING) phase = Phase.COMPLETED; }
    void terminate() { phase = Phase.TERMINAL; }
}
