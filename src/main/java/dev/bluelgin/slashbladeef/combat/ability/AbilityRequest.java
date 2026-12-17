package dev.bluelgin.slashbladeef.combat.ability;

import java.util.Objects;

/** Immutable-by-contract payload. Adapters must copy mutable native inputs. */
public record AbilityRequest<P>(AbilityType<P> type, P payload) {
    public AbilityRequest {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(payload, "payload");
        if (!type.payloadType().isInstance(payload)) throw new IllegalArgumentException("Wrong ability payload");
    }
}
