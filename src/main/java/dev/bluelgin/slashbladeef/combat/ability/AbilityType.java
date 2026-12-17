package dev.bluelgin.slashbladeef.combat.ability;

import net.minecraft.resources.ResourceLocation;
import java.util.Objects;

/** Runtime key and payload contract, independent of weapon identity. */
public record AbilityType<P>(ResourceLocation id, Class<P> payloadType) {
    public AbilityType {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(payloadType, "payloadType");
    }
}
