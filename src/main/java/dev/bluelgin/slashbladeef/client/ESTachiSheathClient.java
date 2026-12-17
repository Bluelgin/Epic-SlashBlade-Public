package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.combat.ESArtsNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.LivingEntity;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Observer-visible projection of the server's sheath state; never selects attacks. */
public final class ESTachiSheathClient {
    private static final int MAX_TRACKED = 128;
    private static final Map<UUID, Long> START = new LinkedHashMap<>();
    private static ClientLevel level;

    private ESTachiSheathClient() {}

    private static ClientLevel syncLevel() {
        var current = Minecraft.getInstance().level;
        if (current != level) {
            level = current;
            START.clear();
        }
        return current;
    }

    public static void receive(ESArtsNetwork.TachiSheath state) {
        var current = syncLevel();
        if (current == null) return;
        if (!state.sheathed()) {
            START.remove(state.owner());
            return;
        }
        if (!START.containsKey(state.owner()) && START.size() >= MAX_TRACKED) {
            START.remove(START.keySet().iterator().next());
        }
        START.put(state.owner(), current.getGameTime() - (state.alreadySeated() ? 10L : 0L));
    }

    static float insertionAge(LivingEntity entity, float partialTicks) {
        var current = syncLevel();
        if (current == null || entity.level() != current) return -1;
        Long start = START.get(entity.getUUID());
        return start == null ? -1 : Math.max(0F, (current.getGameTime() - start + partialTicks) / 20F);
    }
}

