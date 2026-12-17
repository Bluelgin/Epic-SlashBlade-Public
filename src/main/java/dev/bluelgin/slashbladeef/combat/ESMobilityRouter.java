package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import io.netty.buffer.Unpooled;
import mods.flammpfeil.slashblade.ability.SlayerStyleArts;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import yesman.epicfight.skill.SkillContainer;
import yesman.epicfight.skill.SkillSlots;
import yesman.epicfight.skill.dodge.DodgeSkill;
import yesman.epicfight.skill.dodge.StepSkill;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

import java.util.EnumSet;

/**
 * V is SlashBlade's native Special Move (InputCommand.SPRINT).
 * With the optional integration enabled:
 * - ordinary ground V uses the equipped EF DODGE skill and its stamina gate;
 * - Shift+forward+V / airborne Shift+back+V preserve native Trick/AirTrick;
 * - the two paths never execute for the same V edge.
 * Old native behavior is retained when the integration is disabled.
 */
public final class ESMobilityRouter {
    private ESMobilityRouter() {}

    public static void dispatch(InputCommandEvent event) {
        ServerPlayer player = event.getEntity();
        if (!CombatOwnership.isManagedSword(player)) return;
        EnumSet<InputCommand> current = event.getCurrent();
        if (event.getOld().contains(InputCommand.SPRINT)
                || !current.contains(InputCommand.SPRINT)) return;

        ServerPlayerPatch patch = (ServerPlayerPatch)EpicFightCapabilities.getPlayerPatch(player);
        if (patch == null) return;
        boolean full = ESAirMobility.enabled(player);
        boolean forward = current.contains(InputCommand.FORWARD);
        boolean back = current.contains(InputCommand.BACK);
        boolean special = current.contains(InputCommand.SNEAK) && forward != back
                && (forward || !player.onGround());
        boolean transactional = ESCoreMotionConfig.fullNativeActionsEnabled();
        boolean dodge = ESCoreMotionConfig.vDodgeIntegration() && !special;

        boolean artReturn = dodge && transactional && ESArtsRuntime.canResumeNormal(player);
        if ((full || artReturn) && forward && back) return; // conflicting requests cannot select a move
        if (dodge && transactional && ESArtsRuntime.isRecoveryLocked(player)) return;
        if (artReturn) {
            // Only the ordinary EF ground dodge can use this early return.
            // Native Trick, aerial step, and directional right-click keep their ownership.
            if (!ESAirMobility.availableForArtReturn(event, patch)) return;
        } else if (full) {
            if (!ESAirMobility.available(event, patch)) return;
        } else if (patch.getEntityState().inaction()
                && (!ESBasicSwordMotions.isPlaying(patch) || !patch.getEntityState().canUseSkill())) return;

        if (dodge) {
            if (player.onGround()) castDodge(player, patch, current, transactional, artReturn);
            return; // Never run native Untouchable/teleport on the same V edge.
        }

        if (!full) cancelChargeForMobility(player, patch);
        // Native special mobility reuses EF lock-on for the target.
        LivingEntity target = patch.getTarget();
        boolean validTarget = target != null && target.isAlive() && target.level() == player.level()
                && target != player;
        player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            if (validTarget) {
                state.setTargetEntityId(target.getId());
            } else {
                state.setTargetEntityId(-1);
            }
        });
        if (full) ESAirMobility.nativeMove(player, patch, current, special, validTarget ? target : null);
        else SlayerStyleArts.getInstance().processInputCommands(player, player.level(), current);
    }

    private static void castDodge(ServerPlayer player, ServerPlayerPatch patch, EnumSet<InputCommand> input,
                                  boolean transactional, boolean artReturn) {
        SkillContainer equipped = patch.getSkill(SkillSlots.DODGE);
        if (equipped == null || !(equipped.getSkill() instanceof DodgeSkill dodge)) return;

        if (!transactional) cancelChargeForMobility(player, patch);
        Runnable retireBody = artReturn ? ESArtsRuntime.captureReturnBody(player) : () -> {};
        int forward = input.contains(InputCommand.FORWARD) ? 1 : 0;
        int backward = input.contains(InputCommand.BACK) ? -1 : 0;
        int left = input.contains(InputCommand.LEFT) ? -1 : 0;
        int right = input.contains(InputCommand.RIGHT) ? 1 : 0;
        int vertical = forward + backward;
        int horizontal = left + right;

        // EF's built-in Step has four clips; Roll has only front/back.
        boolean fourWay = dodge instanceof StepSkill
                || "epicfight:step".equals(dodge.getRegistryName().toString())
                || "sb_ef_bridge:blade_step".equals(dodge.getRegistryName().toString());
        int index = !fourWay ? (vertical >= 0 ? 0 : 1)
                : vertical > 0 ? 0 : vertical < 0 ? 1
                : horizontal > 0 ? 2 : horizontal < 0 ? 3 : 0;
        float turn = -(90.0F * horizontal * (1 - Math.abs(vertical))
                + 45.0F * vertical * horizontal);
        float yaw = Mth.wrapDegrees(player.getYRot() + turn);

        FriendlyByteBuf args = new FriendlyByteBuf(Unpooled.buffer(8));
        try {
            args.writeInt(index);
            args.writeFloat(yaw);
            // EF's own canUse -> SkillCastEvent -> STAMINA -> executeOnServer.
            // No unconditional animation cast, no extra invulnerability.
            if (equipped.requestCasting(patch, args) && transactional) {
                // EF may already have reset the completed hold. Also discard a
                // pending same-tick release, but leave paid effects and their fee alone.
                ESArtsRuntime.cancelCharge(player, "mobility");
                if (patch.isHoldingSkill(ESBladeSkills.SLASH_ART)) patch.resetHolding();
                retireBody.run();
            }
        } finally {
            args.release();
        }
    }

    static void cancelChargeForMobility(ServerPlayer player, ServerPlayerPatch patch) {
        dev.bluelgin.slashbladeef.combat.ability.demo.DemoBlades.interrupt(player);
        ESArtsRuntime.cancelCharge(player, "mobility");
        if (patch.isHoldingSkill(ESBladeSkills.SLASH_ART)) patch.resetHolding();
    }

    public static void tickManagedTricks(net.minecraftforge.event.TickEvent.PlayerTickEvent event) {
        SlayerStyleArts arts = SlayerStyleArts.getInstance();
        // Pending native AirTrick relocation stays intact; EF Dodge does not
        // run the old native ground-avoid counter with integration enabled.
        arts.handleTrickUpCooldown(event.player);
        arts.handleAvoidCounter(event.player);
        arts.handleAirTrickCounter(event.player);
    }
}
