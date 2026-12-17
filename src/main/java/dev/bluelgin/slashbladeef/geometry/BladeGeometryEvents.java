package dev.bluelgin.slashbladeef.geometry;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

/** Server data reload & on-login/on-reload client geometry synchronization. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BladeGeometryEvents {
    private BladeGeometryEvents() {}

    @SubscribeEvent
    public static void onDatapackReload(AddReloadListenerEvent event) {
        event.addListener(new BladeGeometryReloadListener());
    }

    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) {
        BladeGeometryNetwork.Sync msg = new BladeGeometryNetwork.Sync(BladeGeometryProfiles.wireSnapshot());
        if (event.getPlayer() != null) {
            BladeGeometryNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(event::getPlayer), msg);
        } else {
            BladeGeometryNetwork.CHANNEL.send(PacketDistributor.ALL.noArg(), msg);
        }
    }
}
