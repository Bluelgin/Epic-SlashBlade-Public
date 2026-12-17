package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.api.client.forgeevent.PatchedRenderersEvent;

@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,
        bus=Mod.EventBusSubscriber.Bus.MOD, value=Dist.CLIENT)
public final class ClientBridgeEvents {
    private ClientBridgeEvents() {}
    @SubscribeEvent
    public static void registerRenderer(PatchedRenderersEvent.RegisterItemRenderer event) {
        event.addItemRenderer(new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "slashblade"),
                SlashBladeBridgeItemRenderer::new);
    }
}
