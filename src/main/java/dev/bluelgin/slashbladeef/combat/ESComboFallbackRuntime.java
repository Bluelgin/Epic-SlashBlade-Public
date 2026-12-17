package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.AdvancementHelper;
import mods.flammpfeil.slashblade.util.InputCommand;
import mods.flammpfeil.slashblade.util.TimeValueHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Explicit native-hit fallback for multi-strike, movement and hold combos
 * that the stock EF 1.20.1 attack phases cannot reproduce correctly yet.
 *
 * All other melee retains EF collider/hit authority. A fallback plays the EF
 * animation as presentation, while original Resharped tick/click callbacks
 * produce their original timed hits. EF collision is suppressed for that owner.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESComboFallbackRuntime {
    private static final Map<UUID, Active> ACTIVE = new ConcurrentHashMap<>();
    private static final ResourceLocation UPPERSLASH = new ResourceLocation("slashblade", "upperslash");
    private static final ResourceLocation UPPERSLASH_JUMP = new ResourceLocation("slashblade", "upperslash_jump");
    private static final int UPPERSLASH_HOLD_TICKS = (int) TimeValueHelper.getTicksFromFrames(9.0D);
    private static final int MAX_TICKS = 160;
    // Keep the EF visual strike harmless even if native ComboState timed out first.
    private static final int VISUAL_SAFETY_TICKS = 40;

    // A null visual is the original compatibility path, never an implicit
    // permission to start a full action after a live config change.
    private record Active(long tick, ItemStack sword, ResourceLocation motionState, boolean upperHeld,
                          AssetAccessor<? extends StaticAnimation> visual, long origin) {
        boolean full() { return visual != null; }

        boolean follows(ResourceLocation current) {
            return motionState.equals(current) || ESGroundMotions.transition(motionState, current)
                    || ESAirMotions.isTransition(motionState, current);
        }
    }
    private ESComboFallbackRuntime() {}

    public static void begin(ServerPlayer player, ResourceLocation combo) {
        begin(player, combo, null);
    }

    static void begin(ServerPlayer player, ResourceLocation combo, AssetAccessor<? extends StaticAnimation> visual) {
        if (!CombatOwnership.isManagedSword(player)
                || !ESComboCatalog.needsNativeComboCallbacks(combo)) {
            ACTIVE.remove(player.getUUID());
            return;
        }
        ACTIVE.put(player.getUUID(), new Active(player.level().getGameTime(), player.getMainHandItem(),
                combo, UPPERSLASH.equals(combo), visual, Long.MIN_VALUE));
    }

    static void anchorAcceptedBasic(ServerPlayer player, ISlashBladeState state) {
        var session = ACTIVE.get(player.getUUID());
        if (session != null && session.full() && session.sword() == player.getMainHandItem()
                && session.motionState().equals(state.getComboSeq())) {
            ACTIVE.replace(player.getUUID(), session, new Active(session.tick(), session.sword(), session.motionState(),
                    session.upperHeld(), session.visual(), state.getLastActionTime()));
        }
    }

    public static boolean isActive(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || !CombatOwnership.isManagedSword(player)) return false;
        Active session = ACTIVE.get(player.getUUID());
        if (session == null || session.sword() != player.getMainHandItem()
                || player.level().getGameTime() - session.tick() > MAX_TICKS) return false;
        long elapsed = player.level().getGameTime() - session.tick();
        return elapsed <= VISUAL_SAFETY_TICKS || isNativeCallbackAllowed(player);
    }

    /** A late guard counter or unrelated EF skill must not inherit a visual hit veto. */
    public static boolean suppressesEfHit(LivingEntity entity, AttackAnimation attack) {
        if (!(entity instanceof ServerPlayer player)) return false;
        Active session = ACTIVE.get(player.getUUID());
        if (session == null) return false;
        return session.full() ? session.visual().equals(attack.getAccessor()) : isActive(player);
    }

    private static boolean interrupted(ServerPlayer player) {
        return !player.isAlive() || !ESCoreMotionConfig.fullNativeActionsEnabled()
                || ESArtsRuntime.isNativeArtActive(player)
                || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                || patch.getEntityState().hurt() || patch.getEntityState().knockDown()
                || CombatOwnership.isGuardActive(patch);
    }

    /** Native callbacks are permitted only while the CURRENT native state belongs to a complex chain. */
    public static boolean isNativeCallbackAllowed(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || !CombatOwnership.isManagedSword(player)) return false;
        Active session = ACTIVE.get(player.getUUID());
        if (session == null || session.sword() != player.getMainHandItem()
                || player.level().getGameTime() - session.tick() > MAX_TICKS) return false;
        if (session.full() && interrupted(player)) return false;
        return player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).map(state -> {
            ResourceLocation current = state.getComboSeq();
            return ESComboCatalog.needsNativeComboCallbacks(current)
                    && (!session.full() || session.follows(current));
        }).orElse(false);
    }

    static boolean ownsGroundExit(ServerPlayer player, ServerPlayerPatch patch) {
        Active session = ACTIVE.get(player.getUUID());
        return session != null && session.full() && isNativeCallbackAllowed(player)
                && ESGroundMotions.isCurrent(patch, session.motionState());
    }

    public static void releaseUpperslash(ServerPlayer player) {
        Active session = ACTIVE.get(player.getUUID());
        if (session != null && session.upperHeld()) {
            ACTIVE.put(player.getUUID(), new Active(session.tick(), session.sword(), session.motionState(), false, session.visual(), session.origin()));
        }
    }

    public static void clear(ServerPlayer player) {
        ACTIVE.remove(player.getUUID());
        ESTetraDangakuCompat.clear(player);
        stopCleaveMotion(player);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.player.level().isClientSide() || !(event.player instanceof ServerPlayer player)) return;
        Active session = ACTIVE.get(player.getUUID());
        if (session != null && event.phase == TickEvent.Phase.START) {
            cancelUnpaidTailOnModeExit(player, session);
            return;
        }
        if (session != null) {
            if (!player.isAlive() || !isActive(player) || (session.full() && interrupted(player))) clear(player);
            else syncMotionTransition(player, session);
        }
    }

    private static void cancelUnpaidTailOnModeExit(ServerPlayer player, Active session) {
        // Vanilla inventoryTick is later in the same tick. Do not let it
        // claim the queued hits of this exact, now-cancelled EF action.
        if (!session.full() || !ESNativePlayback.owns(session.visual())
                || session.origin() == Long.MIN_VALUE || session.sword() != player.getMainHandItem()
                || CombatOwnership.isManagedSword(player) || ESArtsRuntime.hasPaidLease(player, session.sword())) return;
        session.sword().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            if (session.origin() == state.getLastActionTime() && session.motionState().equals(state.getComboSeq())
                    && ESComboCatalog.needsNativeComboCallbacks(state.getComboSeq())) {
                // No updateComboSeq: it would fire a new native click callback.
                state.setComboSeq(ComboStateRegistry.NONE.getId());
                clear(player);
            }
        });
    }

    private static void syncMotionTransition(ServerPlayer player, Active session) {
        var state = session.sword().getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state != null && (!session.full() || !session.upperHeld() || playing(player, session.visual()))) {
            advanceHeldUpperslash(player, session, state);
        }
        ResourceLocation combo = state == null ? null : state.getComboSeq();
        if (session.full()) {
            ESAirMotions.syncVelocity(player, combo);
            if (!session.motionState().equals(combo)) transitionFull(player, session, combo,
                    state == null ? Long.MIN_VALUE : state.getLastActionTime());
            return;
        }
        if (session.motionState().equals(combo)) return;
        String previous = session.motionState().getPath();
        String next = combo != null && "slashblade".equals(combo.getNamespace()) ? combo.getPath() : "";
        if (previous.equals("aerial_cleave")) {
            if (!next.equals("aerial_cleave_loop")) stopCleaveMotion(player);
            return;
        }
        if (!(previous.equals("upperslash") && next.equals("upperslash_jump"))) return;

        var motion = EpicSlashBladeComboMap.resolve(player, combo);
        if (motion != null && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch) {
            ACTIVE.put(player.getUUID(), new Active(session.tick(), session.sword(), combo, false, null, Long.MIN_VALUE));
            patch.playAnimationSynchronized(motion, 0.0F);
        }
    }

    private static boolean playing(ServerPlayer player, AssetAccessor<? extends StaticAnimation> motion) {
        if (!(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)) return false;
        var playback = patch.getAnimator().getPlayer(motion).orElse(null);
        return playback != null && motion.equals(playback.getRealAnimation());
    }

    private static void transitionFull(ServerPlayer player, Active session, ResourceLocation next, long origin) {
        if (next == null || !session.follows(next)
                || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)) {
            clear(player);
            return;
        }
        ResourceLocation previous = session.motionState();
        AssetAccessor<? extends StaticAnimation> visual = session.visual();
        // Only the actual native successor may play, never a guessed timeout.
        // Overrides own their original presentation; don't cover them with stock tails.
        if (!ESAnimationProfiles.hasOverride(player, previous) && !ESAnimationProfiles.hasOverride(player, next)) {
            if (ESGroundMotions.transition(previous, next)) {
                var motion = ESGroundMotions.transitionMotion(next);
                if (motion != null && ESGroundMotions.isCurrent(patch, previous)) {
                    visual = motion;
                    patch.playAnimationSynchronized(motion, 0.0F);
                }
            } else if (ESAirMotions.transition(player, previous, next)) {
                var body = ESAirMotions.transitionMotion(next);
                if (body != null) visual = body;
            }
        }
        // Even when an earlier pose was interrupted, never re-enter the legacy
        // upper-jump or dive path on a later tick and overwrite the new action.
        ACTIVE.replace(player.getUUID(), session, new Active(session.tick(), session.sword(), next, false, visual, origin));
    }

    private static void advanceHeldUpperslash(ServerPlayer player, Active session, ISlashBladeState state) {
        if (!session.upperHeld() || !UPPERSLASH.equals(state.getComboSeq())
                || player.level().getGameTime() - session.tick() != UPPERSLASH_HOLD_TICKS) return;
        player.getCapability(CapabilityInputState.INPUT_STATE).ifPresent(input -> {
            var commands = input.getCommands();
            if (commands.contains(InputCommand.BACK) && commands.contains(InputCommand.R_DOWN)) {
                // EF actions cancel vanilla item use. Apply Resharped's original
                // hold gate to the server's held-input snapshot instead.
                state.updateComboSeq(player, UPPERSLASH_JUMP);
                if (UPPERSLASH_JUMP.equals(state.getComboSeq())) {
                    // Resharped sets the jump velocity on this side. Send it
                    // to the controlling client along with the transition.
                    player.hurtMarked = true;
                    AdvancementHelper.grantCriterion(player, AdvancementHelper.ADVANCEMENT_UPPERSLASH_JUMP);
                }
            }
        });
    }

    private static void stopCleaveMotion(ServerPlayer player) {
        ESAirMotions.stopDive(player);
        var motion = ESBladeMotions.Motion.AERIAL_CLEAVE.animation;
        if (motion != null && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch) {
            var playback = patch.getAnimator().getPlayerFor(motion);
            if (motion.equals(playback.getRealAnimation())) patch.stopPlaying(motion);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }
}
