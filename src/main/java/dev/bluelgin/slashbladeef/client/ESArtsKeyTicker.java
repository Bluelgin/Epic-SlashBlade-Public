package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ESArtsNetwork;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import org.lwjgl.glfw.GLFW;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID,
        value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESArtsKeyTicker {
    private static boolean branchHeld;

    private ESArtsKeyTicker() {}

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        syncBranchModifier();
    }

    public static boolean isBranchKeyDown() {
        var mc = Minecraft.getInstance();
        boolean defaultAlt = ESArtsKeys.BRANCH.getKey().getValue() == GLFW.GLFW_KEY_LEFT_ALT
                && ESArtsKeys.BRANCH.getKey().getType() == InputConstants.Type.KEYSYM;
        return ESCoreMotionConfig.basicSwordDerivations() && (ESArtsKeys.BRANCH.isDown()
                || (defaultAlt && InputConstants.isKeyDown(mc.getWindow().getWindow(), GLFW.GLFW_KEY_LEFT_ALT)));
    }

    public static void syncBranchModifier() {
        var mc = Minecraft.getInstance();
        boolean branchNext = mc.player != null && mc.screen == null
                && CombatOwnership.isManagedSword(mc.player) && isBranchKeyDown();
        if (branchHeld != branchNext) {
            branchHeld = branchNext;
            if (mc.getConnection() != null) ESArtsNetwork.sendBranchModifier(branchNext);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        branchHeld = false;
    }
}
