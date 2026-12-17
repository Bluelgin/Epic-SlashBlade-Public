package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Prevent Rapid Slash's decorative EntitySlashEffect from ever entering the
 * level. Simply setting damage=0 would still leave its target scan, knockback
 * side effects, collision debug box and extra entity bookkeeping.
 *
 * This is intentionally scoped to the ES-managed rapid/rising state. Native
 * mode and special arts (Judgement Cut, Wave Edge, etc.) remain unchanged.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESVisualSlashEvents {
    private ESVisualSlashEvents() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSlashSpawn(EntityJoinLevelEvent event) {
        // Only Rapid/Rising captures its exact native sword-light entity.
        // Normal complex melee is intercepted at the source doSlash factory.
        // NEVER globally remove effects based on the player's *current*
        // Combo: a prior SA may emit new damaging slash entities after the
        // player switches to ordinary melee.
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof EntitySlashEffect slash)
                || !(slash.getShooter() instanceof ServerPlayer owner)
                || !ESRapidSlashRuntime.visualOnly(owner)) return;
        event.setCanceled(true);
        ESRapidSlashRuntime.captureNativeVisual(owner, slash);
    }
}
