package dev.bluelgin.slashbladeef;

import dev.bluelgin.slashbladeef.combat.ESWeaponPresets;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import yesman.epicfight.skill.SkillSlots;
import yesman.epicfight.skill.guard.GuardSkill;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/**
 * The only gate for the integration's combat arbitration.
 *
 * Epic Fight owns animation, hit boxes, basic-hit timing, defensive timing and
 * movement while a player holds a Resharped blade in Epic Fight battle mode.
 * SlashBlade keeps its item state, damage attributes, durability, progression,
 * and independently-keyed summoned swords. In vanilla/mining mode, leave the
 * entire native SlashBlade combat pipeline unchanged.
 *
 * Do not gate on client key presses: this method is also used on the server.
 */
public final class CombatOwnership {
    private CombatOwnership() {}

    public static boolean isManagedSword(LivingEntity living) {
        if (!(living instanceof Player player)
                || !(player.getMainHandItem().getItem() instanceof ItemSlashBlade)) {
            return false;
        }
        PlayerPatch<?> patch = EpicFightCapabilities.getPlayerPatch(player);
        return patch != null && patch.isEpicFightMode()
                && ESWeaponPresets.owns(EpicFightCapabilities.getItemStackCapability(player.getMainHandItem()));
    }

    public static boolean isGuardActive(PlayerPatch<?> patch) {
        if (patch == null) return false;
        var guard = patch.getSkill(SkillSlots.GUARD);
        return guard != null && guard.getSkill() instanceof GuardSkill && guard.isActivated();
    }

    /**
     * Includes a damage source already executing in Epic Fight even if the
     * player's mode was changed during that attack. Never initiate damage here.
     */
    public static boolean isEpicFightHit(Player player) {
        PlayerPatch<?> patch = EpicFightCapabilities.getPlayerPatch(player);
        return patch != null && patch.getEpicFightDamageSource() != null;
    }
}
