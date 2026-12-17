package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ESArtsRuntime;
import dev.bluelgin.slashbladeef.combat.ESBladeSkills;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;
import yesman.epicfight.world.capabilities.item.CapabilityItem;

/** Preserve only this physical blade's SA hold while EF refreshes its NBT snapshot. */
@Mixin(value = ServerPlayerPatch.class, remap = false)
abstract class ESSaEquipmentRefreshMixin {
    @Redirect(method = "updateHeldItem", at = @At(value = "INVOKE",
            target = "Lyesman/epicfight/world/capabilities/entitypatch/player/ServerPlayerPatch;isHoldingAny()Z"))
    private boolean es$preserveSameBladeCharge(ServerPlayerPatch patch, CapabilityItem oldCapability,
            CapabilityItem newCapability, ItemStack oldStack, ItemStack newStack, InteractionHand hand) {
        if (hand == InteractionHand.MAIN_HAND && patch.isHoldingSkill(ESBladeSkills.SLASH_ART)
                && newCapability.getInnateSkill(patch, newStack) == ESBladeSkills.SLASH_ART
                && ESArtsRuntime.keepChargeOnEquipmentRefresh(patch.getOriginal(), patch)) return false;
        return patch.isHoldingAny();
    }
}
