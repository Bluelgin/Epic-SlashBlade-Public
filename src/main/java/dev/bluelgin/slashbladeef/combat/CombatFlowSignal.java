package dev.bluelgin.slashbladeef.combat;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;

/**
 * Confirmed server-side observation, not a permission to cast or pay. Consumers
 * must not mutate a cast from inside the callback; schedule decisions separately.
 * Value is contextual (points, charge stage, or 0); action identifies a cast/attack
 * where the emitting path has one. No packet accepts these observations from clients.
 */
public final class CombatFlowSignal extends Event {
    public enum Kind {
        MELEE_HIT, PERFECT_PARRY, POINT_EARNED, POINT_SPENT,
        ART_RELEASED, ART_CANCELLED, CHARGE_STAGE, ATTACK_ENDED,
        RESOURCE_DENIED, COUNTER_WINDOW
    }

    private final ServerPlayer player;
    private final Kind kind;
    private final long action;
    private final int value;

    private CombatFlowSignal(ServerPlayer player, Kind kind, long action, int value) {
        this.player = player;
        this.kind = kind;
        this.action = action;
        this.value = value;
    }

    public ServerPlayer player() { return player; }
    public Kind kind() { return kind; }
    public long action() { return action; }
    public int value() { return value; }

    static void emit(ServerPlayer player, Kind kind, long action, int value) {
        try {
            MinecraftForge.EVENT_BUS.post(new CombatFlowSignal(player, kind, action, value));
        } catch (RuntimeException badListener) {
            // An observer must not refund or replay the already settled action.
            LogUtils.getLogger().error("Combat Flow observer failed for {}", kind, badListener);
        }
    }
}
