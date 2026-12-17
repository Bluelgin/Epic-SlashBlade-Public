package dev.bluelgin.slashbladeef.combat.ability.defense;

import yesman.epicfight.world.entity.eventlistener.TakeDamageEvent;

/** One synchronous Epic Fight parry invocation, not a persistent player flag. */
public final class ParryStaminaReceipt {
    private final TakeDamageEvent.Attack attempt;
    private boolean authorized;

    public ParryStaminaReceipt(TakeDamageEvent.Attack attempt) {
        this.attempt = attempt;
    }

    public void record(TakeDamageEvent.Attack event, boolean accepted) {
        if (attempt == event) authorized = accepted;
    }

    public boolean isAuthorized() {
        return authorized;
    }
}
