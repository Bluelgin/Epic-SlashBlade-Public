package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.client.settings.KeyModifier;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/** Optional experimental branch modifier. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID,
        value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ESArtsKeys {
    /** Held modifier, not a second attack button. Rebindable in Controls. */
    public static final KeyMapping BRANCH = new KeyMapping(
            "key.sb_ef_bridge.branch_modifier",
            KeyConflictContext.IN_GAME, KeyModifier.NONE,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT,
            "key.categories.sb_ef_bridge");

    private ESArtsKeys() {}
    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
            event.register(BRANCH);
    }
}
