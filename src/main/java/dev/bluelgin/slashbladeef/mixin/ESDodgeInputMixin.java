package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.client.SlashBladeKeyMappings;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.api.client.input.InputManager;
import yesman.epicfight.client.events.engine.ControlEngine;
import yesman.epicfight.client.input.EpicFightKeyMappings;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;

/**
 * Full mode: V owns a shared physical key for ordinary dodge only.
 * EF still owns its knockdown wake-up and independently bound dodge.
 * Keep the original legacy option precedence outside full mode.
 */
@Mixin(value = ControlEngine.class, remap = false)
public abstract class ESDodgeInputMixin {
    @Shadow private LocalPlayerPatch playerPatch;

    @Inject(method = "maybeDodge", at = @At("HEAD"), cancellable = true, remap = false)
    private void es$vOwnsEquippedDodge(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !CombatOwnership.isManagedSword(mc.player)) return;
        if (ESCoreMotionConfig.fullNativeActionsEnabled()) {
            // Pinned EF resolves KNOCKDOWN_WAKEUP here as well. Native V's
            // DODGE route cannot stand in for it and denies knockdown anyway.
            if (playerPatch == null || playerPatch.getEntityState().knockDown()
                    || !InputManager.getInputMode().supportsKeyboardAndMouse()) return;
            var special = SlashBladeKeyMappings.KEY_SPECIAL_MOVE;
            var dodge = EpicFightKeyMappings.DODGE;
            if (!special.isUnbound() && !dodge.isUnbound()
                    && special.getKey().equals(dodge.getKey())
                    && special.isDown() && dodge.isDown()) ci.cancel();
            return;
        }
        if (ESCoreMotionConfig.vDodgeIntegration() || ESCoreMotionConfig.basicSwordDerivations()) ci.cancel();
    }
}
