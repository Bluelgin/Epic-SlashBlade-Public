package dev.bluelgin.slashbladeef.combat;

import yesman.epicfight.world.capabilities.item.WeaponCategory;

/**
 * Dedicated Epic Fight weapon category for SlashBlade. The enum is registered
 * before Epic Fight's extendable-enum bootstrap; activating the category on
 * actual items remains a separate, opt-in server migration.
 */
public enum ESWeaponCategories implements WeaponCategory {
    SLASHBLADE;

    private final int id;

    ESWeaponCategories() {
        this.id = WeaponCategory.ENUM_MANAGER.assign(this);
    }

    @Override
    public int universalOrdinal() {
        return id;
    }
}
