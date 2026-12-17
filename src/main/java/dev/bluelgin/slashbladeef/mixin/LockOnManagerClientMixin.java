package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import mods.flammpfeil.slashblade.ability.LockOnManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.event.TickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * CLIENT-ONLY: the old native sneak-lock marker has its own RenderTick hook.
 * Even if the server has cleared native target ID, the client copy may lag.
 * Suppress that old marker while EF renders its lock-on camera and UI.
 */
@Mixin(value = LockOnManager.class, remap = false)
public abstract class LockOnManagerClientMixin {
    @Inject(method = "onEntityUpdate", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$useEpicFightLockIndicator(TickEvent.RenderTickEvent event, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && CombatOwnership.isManagedSword(player)) {
            ci.cancel();
        }
    }
}
