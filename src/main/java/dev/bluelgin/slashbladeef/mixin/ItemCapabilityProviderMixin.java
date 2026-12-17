package dev.bluelgin.slashbladeef.mixin;

import java.util.Map;
import java.util.function.Function;

import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.world.capabilities.item.CapabilityItem;
import dev.bluelgin.slashbladeef.combat.ESWeaponPresets;
import yesman.epicfight.world.capabilities.provider.ItemCapabilityProvider;

/**
 * EF's default item registry already walks superclasses and does not replace
 * an explicitly configured datapack capability. Register the Resharped base
 * item with the default SLASHBLADE preset, making independent add-on item IDs work
 * without generating a JSON for every named blade.
 *
 * Existing explicit EF weapon capabilities remain authoritative.
 */
@Mixin(value = ItemCapabilityProvider.class, remap = false)
public abstract class ItemCapabilityProviderMixin {
    @Shadow @Final
    private static Map<Class<? extends Item>, Function<Item, CapabilityItem.Builder>> CAPABILITY_BY_CLASS;

    @Inject(method = "registerWeaponTypesByClass", at = @At("TAIL"), remap = false)
    private static void sb_ef_bridge$registerSlashBladeDefaultClass(CallbackInfo ci) {
        CAPABILITY_BY_CLASS.put(ItemSlashBlade.class, ESWeaponPresets::create);
    }
}
