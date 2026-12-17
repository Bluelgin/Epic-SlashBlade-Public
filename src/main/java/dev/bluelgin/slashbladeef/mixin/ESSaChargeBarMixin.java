package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.client.ESArtsChargeClient;
import dev.bluelgin.slashbladeef.combat.ESSlashArtSkill;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.client.gui.BattleModeGui;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;

@Mixin(value = BattleModeGui.class, remap = false)
public abstract class ESSaChargeBarMixin {
    @Inject(method = "renderCharingBar", at = @At("HEAD"), cancellable = true, remap = false)
    private void es$authoritativeChargeBar(ForgeGui gui, GuiGraphics graphics, float partialTicks,
                                           int width, int height, CallbackInfo ci) {
        var player = Minecraft.getInstance().player;
        if (player == null || !CombatOwnership.isManagedSword(player)) return;
        var patch = EpicFightCapabilities.getPlayerPatch(player);
        if (patch != null && patch.getHoldingSkill() instanceof ESSlashArtSkill) {
            ESArtsChargeClient.renderChargeBar(graphics, partialTicks, width, height);
            ci.cancel();
        }
    }
}
