package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.client.BladeMomentumHud;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import yesman.epicfight.client.input.EpicFightKeyMappings;
import yesman.epicfight.network.server.SPSkillExecutionFeedback;
import yesman.epicfight.skill.SkillBuilder;
import yesman.epicfight.skill.SkillContainer;
import yesman.epicfight.skill.modules.ChargeableSkill;
import yesman.epicfight.skill.weaponinnate.WeaponInnateSkill;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/** The shared EF attack binding delays the basic attack until a short release. */
public final class ESSlashArtSkill extends WeaponInnateSkill implements ChargeableSkill {
    public ESSlashArtSkill(SkillBuilder<? extends WeaponInnateSkill> builder) {
        super(builder);
    }

    @Override
    public boolean canExecute(SkillContainer container) {
        PlayerPatch<?> patch = container.getExecutor();
        if (!super.canExecute(container) || !CombatOwnership.isManagedSword(patch.getOriginal())
                || (patch.isHoldingAny() && !patch.isHoldingSkill(this)) || CombatOwnership.isGuardActive(patch)) return false;
        if (patch.getOriginal() instanceof ServerPlayer player) {
            return patch.isHoldingSkill(this) || ESArtsRuntime.canStart(player, container.getServerExecutor());
        }
        return patch.isHoldingSkill(this) || BladeMomentumHud.canCharge();
    }

    @Override
    public boolean isExecutableState(PlayerPatch<?> patch) {
        return !patch.getOriginal().isSpectator() && !patch.getEntityState().hurt()
                && !CombatOwnership.isGuardActive(patch)
                && patch.getEntityState().canUseSkill();
    }

    @Override
    public void startHolding(SkillContainer container) {
        if (container.getExecutor().getOriginal() instanceof ServerPlayer player) {
            ESArtsRuntime.beginCharge(player);
        }
    }

    @Override
    public void onStopHolding(SkillContainer container, SPSkillExecutionFeedback feedback) {
        ESArtsRuntime.release(container.getServerExecutor().getOriginal());
    }

    @Override
    public void executeOnServer(SkillContainer container, FriendlyByteBuf args) {
        // EF accepts direct CAST packets too. Only an established hold may release.
        if (container.getExecutor().isHoldingSkill(this)) super.executeOnServer(container, args);
    }

    @Override
    public void cancelOnServer(SkillContainer container, FriendlyByteBuf args) {
        ESArtsRuntime.cancelCharge(container.getServerExecutor().getOriginal(), "ef_cancel");
        if (container.getExecutor().isHoldingSkill(this)) container.getExecutor().resetHolding();
        super.cancelOnServer(container, args);
    }

    @Override
    public void resetHolding(SkillContainer container) {
        if (container != null) ChargeableSkill.super.resetHolding(container);
        if (container != null && container.getExecutor().getOriginal() instanceof ServerPlayer player) {
            ESArtsRuntime.cancelCharge(player);
        }
    }

    @Override public int getMinChargingTicks() { return 0; }
    @Override public int getMaxChargingTicks() { return 30; }
    @Override public int getAllowedMaxChargingTicks() { return ESArtsRuntime.MAX_HOLD_TICKS; }

    @Override @OnlyIn(Dist.CLIENT)
    public KeyMapping getKeyMapping() { return EpicFightKeyMappings.WEAPON_INNATE_SKILL; }

    @Override @OnlyIn(Dist.CLIENT)
    public boolean shouldDraw(SkillContainer container) { return false; }
}
