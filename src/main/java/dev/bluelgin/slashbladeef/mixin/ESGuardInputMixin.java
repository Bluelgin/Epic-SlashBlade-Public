package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import net.minecraft.client.Minecraft;
import dev.bluelgin.slashbladeef.combat.ESBladeSkills;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.Shadow;
import yesman.epicfight.client.input.EpicFightKeyMappings;
import yesman.epicfight.skill.SkillSlots;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.client.events.engine.ControlEngine;

/**
 * Fusion-mode priority: native Shift+W/S+right sword moves outrank EF guard.
 * Plain right-click remains EF guard. This only intercepts EF's CLIENT guard
 * request and never forces a server skill cast or touches the normal keybind.
 */
@Mixin(value = ControlEngine.class, remap = false)
public abstract class ESGuardInputMixin {
    @Shadow public abstract void releaseAllServedKeys();
    @Inject(method = "maybeGuard", at = @At("HEAD"), cancellable = true, remap = false)
    private void es$nativeDirectionalRightOutranksGuard(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !CombatOwnership.isManagedSword(mc.player)) return;
        if (mc.options.keyUse.isDown() && mc.player.input.shiftKeyDown
                && mc.player.input.up != mc.player.input.down) { ci.cancel(); return; }
        if (ESCoreMotionConfig.fullNativeActionsEnabled()) return;
        var patch = (LocalPlayerPatch) EpicFightCapabilities.getPlayerPatch(mc.player);
        if (patch == null || !patch.isHoldingSkill(ESBladeSkills.SLASH_ART)
                || !(mc.options.keyUse.isDown() || EpicFightKeyMappings.GUARD.isDown())) return;
        var guard = patch.getSkill(SkillSlots.GUARD);
        if (guard == null || !guard.hasSkill() || !guard.getSkill().isExecutableState(patch)
                || !guard.getSkill().canExecute(guard)) return;
        var engine = (ControlEngine)(Object)this;
        patch.getSkill(SkillSlots.WEAPON_INNATE).sendCancelRequest(patch, engine);
        patch.resetHolding();
        releaseAllServedKeys();
        // The original method now submits EF's normal, fully validated guard request.
    }

    // Let EF send its ordinary Guard request over our displayed hold. No
    // client pre-cancel packet and no reset before the server's guard accepts.
    // If an unpinned EF build moves this instruction, leave its own input
    // gate in place rather than failing to launch a client with the mode off.
    @Redirect(method = "maybeGuard", at = @At(value = "INVOKE",
            target = "Lyesman/epicfight/client/world/capabilites/entitypatch/player/LocalPlayerPatch;isHoldingAny()Z"),
            require = 0, allow = 1, remap = false)
    private boolean es$guardCanRequestOverOwnCharge(LocalPlayerPatch patch) {
        return patch.isHoldingAny() && !(ESCoreMotionConfig.fullNativeActionsEnabled()
                && CombatOwnership.isManagedSword(patch.getOriginal()) && patch.isHoldingSkill(ESBladeSkills.SLASH_ART));
    }
}
