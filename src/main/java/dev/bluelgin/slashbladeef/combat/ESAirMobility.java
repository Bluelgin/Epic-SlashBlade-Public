package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.ability.KickJump;
import mods.flammpfeil.slashblade.ability.SlayerStyleArts;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

import java.util.EnumSet;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Server input arbitration only. A block or nearby entity must satisfy the
 * original event handler; ESB supplies neither a fake jump nor a second dodge.
 */
public final class ESAirMobility {
    private static final Map<ServerPlayer, Long> LAST_MOVE = new WeakHashMap<>();
    // Match .65 EnemyStep's non-combat, LOS-independent target filter. This
    // prevents the wall listener winning just because it was registered first.
    private static final TargetingConditions STEP_TARGET = TargetingConditions.forNonCombat()
            .ignoreLineOfSight().ignoreInvisibilityTesting();

    private ESAirMobility() {}

    static boolean enabled(ServerPlayer player) {
        if (!ESCoreMotionConfig.fullNativeActionsEnabled() || !CombatOwnership.isManagedSword(player)) return false;
        return player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).map(state ->
                ComboStateRegistry.STANDBY.getId().equals(state.getComboRoot())
                        && ESComboCatalog.isVanilla(state.getComboSeq())).orElse(false);
    }

    private static boolean edge(InputCommandEvent event, InputCommand command) {
        return !event.getOld().contains(command) && event.getCurrent().contains(command);
    }

    private static boolean conflictingRight(InputCommandEvent event) {
        var commands = event.getCurrent();
        return edge(event, InputCommand.R_DOWN) && commands.contains(InputCommand.SNEAK)
                && (commands.contains(InputCommand.FORWARD) != commands.contains(InputCommand.BACK));
    }

    static boolean available(InputCommandEvent event, ServerPlayerPatch patch) {
        return available(event, patch, false);
    }

    static boolean availableForArtReturn(InputCommandEvent event, ServerPlayerPatch patch) {
        var player = event.getEntity();
        return player.onGround() && ESArtsRuntime.canResumeNormal(player) && available(event, patch, true);
    }

    private static boolean available(InputCommandEvent event, ServerPlayerPatch patch, boolean artReturn) {
        var player = event.getEntity();
        var state = patch.getEntityState();
        if (!player.isAlive() || player.isSpectator() || player.isPassenger() || player.isSleeping()
                || player.isFallFlying() || player.getAbilities().flying || state.hurt() || state.knockDown()
                || CombatOwnership.isGuardActive(patch) || (!artReturn && ESArtsRuntime.isNativeArtActive(player))
                || ESRapidSlashRuntime.visualOnly(player) || conflictingRight(event)
                || LAST_MOVE.getOrDefault(player, Long.MIN_VALUE) == player.level().getGameTime()
                || player.getPersistentData().getInt(SlayerStyleArts.AVOID_COUNTER_PATH) > 0
                || player.getPersistentData().getInt(SlayerStyleArts.AIRTRICK_COUNTER_PATH) > 0) return false;
        if (!state.inaction()) return true;
        if (!state.canUseSkill()) return false;
        if (artReturn || ESBasicSwordMotions.isPlaying(patch)) return true;
        if (!ESComboFallbackRuntime.isNativeCallbackAllowed(player)) return false;
        return player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(blade -> ESAirMotions.canStep(patch, blade.getComboSeq())).orElse(false);
    }

    /** Called before the original jump listener. False leaves its managed-mode suppression intact. */
    public static boolean allowJump(InputCommandEvent event, boolean wall) {
        ServerPlayer player = event.getEntity();
        if (player.onGround() || !edge(event, InputCommand.JUMP) || edge(event, InputCommand.SPRINT)
                || !enabled(player) || ESArtsRuntime.isCharging(player)
                || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                || !available(event, patch)) return false;
        if (wall && (player.getPersistentData().getInt(KickJump.KEY_KICKJUMP) != 0
                || !player.level().getNearbyEntities(LivingEntity.class, STEP_TARGET, player,
                        player.getBoundingBox().inflate(1)).isEmpty())) return false;
        // Don't claim a successful launch if a low ceiling already occupies the rise.
        return !player.level().getBlockCollisions(player, player.getBoundingBox()
                .move(0, wall ? 0.8 : 0.5, 0)).iterator().hasNext();
    }

    /** At the native success point, replace only its invincibility grant. The
     * original move, sprint adjustment, cooldown, combo reset and advancement run once. */
    public static boolean jumpConfirmed(LivingEntity entity, boolean wall) {
        if (!(entity instanceof ServerPlayer player) || !enabled(player)
                || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)) return false;
        commit(player, patch, wall ? ESAirCadence.KICK_JUMP : ESAirCadence.ENEMY_STEP);
        return true;
    }

    private static void commit(ServerPlayer player, ServerPlayerPatch patch, ESAirCadence beat) {
        LAST_MOVE.put(player, player.level().getGameTime());
        ESMobilityRouter.cancelChargeForMobility(player, patch);
        ESComboFallbackRuntime.clear(player);
        ESAirMotions.playMobility(patch, beat);
    }

    /** Directional V. Only the refreshed native counter or an accepted targeted
     * cast can start its EF body clip; a failed Trick Down is not a landing. */
    static void nativeMove(ServerPlayer player, ServerPlayerPatch patch, EnumSet<InputCommand> current,
                           boolean special, LivingEntity target) {
        var arts = SlayerStyleArts.getInstance();
        boolean airborne = !player.onGround();
        if (special && current.contains(InputCommand.FORWARD)) {
            if (target != null && !clearDestination(player, target)) return;
            boolean cast = arts.handleForwardSprintSneak(player, player.level());
            if (cast) commit(player, patch, target == null ? ESAirCadence.TRICK_UP : ESAirCadence.AIR_TRICK);
            return;
        }
        if (special && airborne) {
            // A failed native down probe calls move(-5) then restores only the
            // position. Don't even attempt it above a void or an unloaded area.
            var sweep = player.getBoundingBox().expandTowards(SlayerStyleArts.BACK_MOTION);
            if (player.level().getBlockCollisions(player, sweep).iterator().hasNext()
                    && arts.handleBackSprintSneak(player)) commit(player, patch, ESAirCadence.TRICK_DOWN);
            return;
        }
        if (airborne || SlayerStyleArts.getInput(current).lengthSqr() == 0) return;
        // Native SprintMoveEvent veto, doAvoid cooldown and ledge clipping
        // remain in processInputCommands. A denied dodge often returns true.
        arts.processInputCommands(player, player.level(), current);
        if (player.getPersistentData().getInt(SlayerStyleArts.AVOID_COUNTER_PATH) <= 0) return;
        var vector = SlayerStyleArts.getInput(current);
        var beat = vector.z > 0 ? ESAirCadence.STEP_FRONT : vector.z < 0 ? ESAirCadence.STEP_BACK
                : vector.x > 0 ? ESAirCadence.STEP_LEFT : ESAirCadence.STEP_RIGHT;
        commit(player, patch, beat);
    }

    public static boolean skipNativeImmunity(LivingEntity entity) {
        return entity instanceof ServerPlayer player && enabled(player);
    }

    /** Native execution occurs several ticks after casting. Validate the new
     * location again before the teleport; .65 checks world bounds alone. */
    public static boolean cancelBlockedArrival(Player entity) {
        if (!(entity instanceof ServerPlayer player) || !enabled(player)) return false;
        var data = player.getPersistentData();
        var target = player.level().getEntity(data.getInt(SlayerStyleArts.AIRTRICK_TARGET_PATH));
        return !(target instanceof LivingEntity living) || !clearDestination(player, living);
    }

    private static boolean clearDestination(ServerPlayer player, LivingEntity target) {
        if (target == player || !target.isAlive() || target.level() != player.level()) return false;
        var point = SlayerStyleArts.calculateTeleportPosition(player, target);
        var box = player.getBoundingBox().move(point.subtract(player.position()));
        return SlayerStyleArts.isValidTeleportPosition(point)
                && player.level().hasChunkAt(BlockPos.containing(point))
                && player.level().getWorldBorder().isWithinBounds(box)
                && player.level().noCollision(player, box);
    }
}
