package dev.bluelgin.slashbladeef.combat.ability;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import java.util.UUID;
import java.util.Objects;
import net.minecraft.world.item.ItemStack;

/** Immutable provenance. Not an authorization to charge or deal damage. */
public record CastContext(UUID castId, UUID owner, ResourceLocation dimension,
                          ResourceLocation art, long chargeSession, int chargeStage,
                          long startTick, Origin origin, boolean superArt, boolean extendedDrive, ItemStack bladeSnapshot, ResourcePolicy resourcePolicy) {
    public enum ResourcePolicy { CALLER_OWNS_COST, NO_ADDITIONAL_COST }
    public CastContext {
        Objects.requireNonNull(castId); Objects.requireNonNull(owner); Objects.requireNonNull(dimension);
        Objects.requireNonNull(origin); Objects.requireNonNull(resourcePolicy);
        bladeSnapshot = Objects.requireNonNull(bladeSnapshot).copy();
    }
    public CastContext(UUID castId, UUID owner, ResourceLocation dimension, ResourceLocation art,
                       long chargeSession, int chargeStage, long startTick, Origin origin,
                       boolean superArt, ItemStack bladeSnapshot, ResourcePolicy resourcePolicy) {
        this(castId, owner, dimension, art, chargeSession, chargeStage, startTick, origin,
                superArt, false, bladeSnapshot, resourcePolicy);
    }
    @Override public ItemStack bladeSnapshot() { return bladeSnapshot.copy(); }
    public enum Origin { ACTIVE_SELECTION, PROGRAMMATIC }

    public static CastContext active(ServerPlayer player, long session, ResourceLocation art,
                                     int stage, boolean superArt) {
        return active(player, session, art, stage, superArt, false);
    }

    public static CastContext active(ServerPlayer player, long session, ResourceLocation art,
                                     int stage, boolean superArt, boolean extendedDrive) {
        return new CastContext(UUID.randomUUID(), player.getUUID(), player.level().dimension().location(),
                art, session, stage, player.level().getGameTime(), Origin.ACTIVE_SELECTION, superArt, extendedDrive, player.getMainHandItem(), ResourcePolicy.CALLER_OWNS_COST);
    }

    public static CastContext programmatic(ServerPlayer player) {
        return new CastContext(UUID.randomUUID(), player.getUUID(), player.level().dimension().location(),
                null, 0, 0, player.level().getGameTime(), Origin.PROGRAMMATIC, false, false, player.getMainHandItem(), ResourcePolicy.NO_ADDITIONAL_COST);
    }
}
