package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

/**
 * One native choice per EF basic request. Inspect BEFORE EF emits its consume
 * event, so a native no-op (or unaudited add-on) cannot spend a dash/air cost
 * or turn into an unrelated stock hit. Only commit after checkConsumption.
 * Native timeout events are still Resharped's; never replay a preview.
 */
final class ESNativeBasicRoute {
    private record Choice(ServerPlayer owner, ItemStack blade, ResourceLocation root,
                          ResourceLocation previous, long actionTime, ResourceLocation next,
                          AnimationAccessor<? extends AttackAnimation> motion, boolean resumesArt,
                          ESTetraDangakuCompat.Prepared addon) {
        boolean matches(ServerPlayer player) {
            if (owner != player || blade != player.getMainHandItem() || !player.isAlive()
                    || player.isPassenger() || !CombatOwnership.isManagedSword(player)
                    || !ESCoreMotionConfig.fullNativeActionsEnabled()
                    || resumesArt != ESArtsRuntime.isNativeArtActive(player)
                    || (resumesArt && !ESArtsRuntime.canResumeNormal(player))
                    || (addon != null && !ESTetraDangakuCompat.revalidate(player, addon))) return false;
            return blade.getCapability(ItemSlashBlade.BLADESTATE).map(state ->
                    Objects.equals(root, state.getComboRoot()) && Objects.equals(previous, state.getComboSeq())
                            && actionTime == state.getLastActionTime()).orElse(false);
        }
    }

    private static final ThreadLocal<Choice> PREVIEW = new ThreadLocal<>();
    // Server-thread diagnostics, not an authorization cache.
    private static final Map<ServerPlayer, ResourceLocation> UNSUPPORTED = new WeakHashMap<>();

    private ESNativeBasicRoute() {}

    static boolean managed(ServerPlayer player) {
        return !player.isPassenger() && ESCoreMotionConfig.fullNativeActionsEnabled()
                && CombatOwnership.isManagedSword(player) && !ESArtsRuntime.legacyInterrupt(player);
    }

    static void discard() { PREVIEW.remove(); }
    static boolean pending() { return PREVIEW.get() != null; }
    static ResourceLocation unsupported(ServerPlayer player) { return UNSUPPORTED.get(player); }

    static boolean prepare(ServerPlayer player) {
        if (!managed(player)) return true;
        if (!player.isAlive() || ESArtsRuntime.isRecoveryLocked(player)) return false;
        boolean resumesArt = ESArtsRuntime.isNativeArtActive(player);
        if (resumesArt && !ESArtsRuntime.canResumeNormal(player)) return false;

        ItemStack blade = player.getMainHandItem();
        var state = blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        var input = player.getCapability(CapabilityInputState.INPUT_STATE).orElse(null);
        if (state == null || input == null || state.getComboRoot() == null) return false;
        ResourceLocation root = state.getComboRoot();
        if (!ComboStateRegistry.REGISTRY.get().containsKey(root)) {
            UNSUPPORTED.put(player, root);
            return false;
        }

        ResourceLocation next;
        boolean inserted = input.getCommands().add(InputCommand.L_CLICK);
        try {
            next = state.progressCombo(player, true);
        } finally {
            if (inserted) input.getCommands().remove(InputCommand.L_CLICK);
        }
        if (next == null || ESComboCatalog.role(next) == ESComboCatalog.Role.IDLE) return false;

        // Do not classify entire swords by their namespace or item ID. A custom
        // root returning an audited normal is fine. Never admit a paid SA,
        // rapid/rising or a passive exit through the generic left-click path.
        boolean vanilla = ESComboCatalog.isVanilla(next);
        var addon = vanilla ? null : ESTetraDangakuCompat.prepare(player, blade, state, next);
        if (vanilla ? !isNormal(next.getPath()) : addon == null) {
            UNSUPPORTED.put(player, next);
            return false;
        }
        var motion = vanilla ? EpicSlashBladeComboMap.resolve(player, next) : addon.motion();
        // A drawn opener is still an actual A1, never a paid extra swing.
        if (vanilla && motion != null && "combo_a1".equals(next.getPath()) && player.onGround()
                && ComboStateRegistry.STANDBY.getId().equals(root)
                && !ESAnimationProfiles.hasOverride(player, next)
                && ESBladeSkills.confirmedFusionSheathed(EpicFightCapabilities.getPlayerPatch(player))) {
            var draw = ESGroundMotions.drawOpening();
            if (draw != null && draw.isPresent()) motion = draw;
        }
        if (motion == null || !motion.isPresent()) {
            UNSUPPORTED.put(player, next);
            return false;
        }
        Choice choice = new Choice(player, blade, root, state.getComboSeq(), state.getLastActionTime(),
                next, motion, resumesArt, addon);
        if (!choice.matches(player)) return false;
        UNSUPPORTED.remove(player);
        PREVIEW.set(choice);
        return true;
    }

    static boolean isNormal(String path) {
        return switch (path) {
            case "combo_a1", "combo_a2", "combo_a3", "combo_a4", "combo_a4_ex", "combo_a5ex",
                 "combo_c", "combo_b1", "combo_b2", "combo_b3", "combo_b4", "combo_b5", "combo_b6",
                 "combo_b7", "aerial_rave_a1", "aerial_rave_a2", "aerial_rave_a3", "aerial_rave_b3",
                 "aerial_rave_b4", "upperslash", "aerial_cleave" -> true;
            default -> false;
        };
    }

    static List<AnimationAccessor<? extends AttackAnimation>> slots(ServerPlayer player, int count) {
        Choice choice = PREVIEW.get();
        // EF treats null as a rejected selection. Never fall back to the old
        // three-hit chain or an unrelated dash when the preview lost ownership.
        if (choice == null || count < 3 || !choice.matches(player)) return null;
        return Collections.nCopies(count, choice.motion());
    }

    static boolean commit(ServerPlayer player, PlayerPatch<?> patch, AssetAccessor<?> accepted) {
        Choice choice = PREVIEW.get();
        discard();
        if (choice == null || !choice.motion().equals(accepted) || !choice.matches(player)) return false;
        var state = choice.blade().getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) return false;
        return choice.resumesArt()
                ? ESArtsRuntime.commitRecovery(player, () -> commitChoice(player, patch, choice, state))
                : commitChoice(player, patch, choice, state);
    }

    private static boolean commitChoice(ServerPlayer player, PlayerPatch<?> patch,
                                        Choice choice, ISlashBladeState state) {
        ESAnimationProfiles.endPreview(player);
        ESComboFallbackRuntime.clear(player);
        ESRapidSlashRuntime.clear(player);
        ESBranchRuntime.clear(player);
        MomentumScoring.begin(player, choice.next(), choice.motion());
        // Owner is installed before the native click (some aerial hits are immediate).
        boolean confirmed = false;
        try {
            if (choice.addon() == null) ESComboFallbackRuntime.begin(player, choice.next(), choice.motion());
            else if (!ESTetraDangakuCompat.begin(player, choice.addon())) return false;
            state.updateComboSeq(player, choice.next());
            confirmed = choice.next().equals(state.getComboSeq())
                    && choice.blade() == player.getMainHandItem() && CombatOwnership.isManagedSword(player);
            if (confirmed) {
                if (choice.addon() == null) ESComboFallbackRuntime.anchorAcceptedBasic(player, state);
                ESBladeSkills.onAcceptedBasic(patch);
            }
            return confirmed;
        } finally {
            if (choice.addon() != null) ESTetraDangakuCompat.finish(player, choice.addon(), confirmed);
            if (!confirmed) {
                // A veto/replacement is not permission to run the preselected collider.
                ESComboFallbackRuntime.clear(player);
                MomentumScoring.begin(player, null, null);
            }
        }
    }
}
