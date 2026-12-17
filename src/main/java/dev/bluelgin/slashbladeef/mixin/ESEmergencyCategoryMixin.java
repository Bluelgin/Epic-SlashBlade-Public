package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ESWeaponCategories;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.skill.passive.EmergencyEscapeSkill;
import yesman.epicfight.world.capabilities.item.CapabilityItem.WeaponCategories;
import yesman.epicfight.world.capabilities.item.WeaponCategory;

import java.util.Set;

@Mixin(value = EmergencyEscapeSkill.class, remap = false)
abstract class ESEmergencyCategoryMixin {
    @Shadow @Final private Set<WeaponCategory> availableWeapons;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void es$alsoAllowSlashBlade(EmergencyEscapeSkill.Builder builder, CallbackInfo ci) {
        if (availableWeapons.contains(WeaponCategories.UCHIGATANA)) {
            availableWeapons.add(ESWeaponCategories.SLASHBLADE);
        }
    }
}
