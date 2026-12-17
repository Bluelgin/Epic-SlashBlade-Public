package dev.bluelgin.slashbladeef.combat;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;

/**
 * Combo -> EF motion, now assembled from a curated cross-weapon BIPED pool.
 * Weapon category remains UCHIGATANA so rendering/collider calibration and
 * sheath do NOT change. Never derive combat permissions from motion names.
 */
public final class EpicSlashBladeComboMap {
    private EpicSlashBladeComboMap() {}

    public static AnimationAccessor<? extends AttackAnimation> resolve(ResourceLocation combo) {
        return ESAnimationProfiles.defaultMotion(combo);
    }

    public static AnimationAccessor<? extends AttackAnimation> resolve(ServerPlayer player, ResourceLocation combo) {
        return ESAnimationProfiles.resolve(player, combo);
    }
}
