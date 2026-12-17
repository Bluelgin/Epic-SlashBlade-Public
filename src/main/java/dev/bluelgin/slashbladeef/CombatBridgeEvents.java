package dev.bluelgin.slashbladeef;

import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Safe public Forge-event boundaries, shared by client and dedicated server.
 * Avoid cancelling all PlayerTick/inventoryTick: Resharped's passive item data,
 * self-repair, and input scheduler must keep functioning.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class CombatBridgeEvents {
    private CombatBridgeEvents() {}

    // Clear stale native combos only on entering ES battle mode, never each tick.
    private static final Set<UUID> EF_ACTIVE = ConcurrentHashMap.newKeySet();

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        EF_ACTIVE.remove(event.getEntity().getUUID());
    }

    /**
     * Right click is Epic Fight's block/use/guard domain in battle mode.
     * Do not feed the same press to Resharped's native right-click combo or
     * charge path. PASS lets normal block interactions remain possible.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND
                || !(event.getItemStack().getItem() instanceof ItemSlashBlade)
                || !CombatOwnership.isManagedSword(event.getEntity())) {
            return;
        }
        event.setCancellationResult(InteractionResult.PASS);
        event.setCanceled(true);
    }

    /**
     * A new ES-mode session drops stale/half-finished native combos once, not each tick.
     * Subsequent EF basic attacks advance the real SlashBlade ComboState via ES router (which would execute a SlashBlade click action). Do not touch the item's model,
     * stats, enchantments, SA key, SE, Rank, soul count, kills or refine count.
     *
     * The authoritative inventory state is only mutated server-side.
     */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        boolean managed = CombatOwnership.isManagedSword(event.player);
        if (managed && event.player.getUseItem().getItem() instanceof ItemSlashBlade) {
            event.player.stopUsingItem();
        }
        if (event.player.level().isClientSide()) return;
        UUID id = event.player.getUUID();
        if (!managed) {
            EF_ACTIVE.remove(id);
            return;
        }
        if (EF_ACTIVE.add(id)) {
            event.player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
                if (!Objects.equals(state.getComboSeq(), ComboStateRegistry.NONE.getId())) {
                    state.setComboSeq(ComboStateRegistry.NONE.getId());
                }
                if (state.getTargetEntityId() != -1) state.setTargetEntityId(-1);
            });
        }
    }
}
