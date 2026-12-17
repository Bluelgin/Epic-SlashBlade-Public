package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ESWeaponCategories;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.skill.passive.SwordmasterSkill;
import yesman.epicfight.world.capabilities.item.CapabilityItem.WeaponCategories;
import yesman.epicfight.world.capabilities.item.WeaponCategory;

import java.util.HashSet;
import java.util.Set;

@Mixin(value = SwordmasterSkill.class, remap = false)
abstract class ESSwordmasterCategoryMixin {
    @Shadow private Set<WeaponCategory> availableWeaponCategories;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void es$alsoAllowSlashBlade(SwordmasterSkill.Builder builder, CallbackInfo ci) {
        if (availableWeaponCategories.contains(WeaponCategories.UCHIGATANA)) {
            var categories = new HashSet<>(availableWeaponCategories);
            categories.add(ESWeaponCategories.SLASHBLADE);
            availableWeaponCategories = Set.copyOf(categories);
        }
    }
}
