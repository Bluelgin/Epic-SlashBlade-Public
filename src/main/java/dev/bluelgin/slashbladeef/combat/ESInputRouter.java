package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.BladeMomentumConfig;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;

import java.util.EnumSet;
import java.util.Set;

/**
 * Routes Resharped's actual C2S input snapshot, rather than trying to reconstruct
 * Shift+W+R_CLICK from EF's left-click skill. InputCommandEvent is emitted only when
 * held inputs change. No extra client packet or duplicate native Item#use call.
 *
 * In fusion mode ONLY sneak+direction+right-down is a SlashBlade action.
 * Plain right-click remains available for EF guard/use.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESInputRouter {
    private ESInputRouter() {}

    private static final Set<String> TRIGGERED = Set.of(
            "rapid_slash", "upperslash", "aerial_cleave");

    private static boolean ownsBlade(ServerPlayer player, ItemStack blade) {
        return player.getMainHandItem() == blade && player.isAlive()
                && !player.isPassenger() && CombatOwnership.isManagedSword(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInput(InputCommandEvent event) {
        ServerPlayer player = event.getEntity();
        if (!CombatOwnership.isManagedSword(player)) return;
        EnumSet<InputCommand> current = event.getCurrent();
        if (event.getOld().contains(InputCommand.R_DOWN) && !current.contains(InputCommand.R_DOWN)) {
            ESComboFallbackRuntime.releaseUpperslash(player);
            ESRapidSlashRuntime.releaseRight(player);
        }
        if (!current.contains(InputCommand.SNEAK)
                || !current.contains(InputCommand.R_DOWN)
                || event.getOld().contains(InputCommand.R_DOWN)) return;

        boolean forward = current.contains(InputCommand.FORWARD);
        boolean back = current.contains(InputCommand.BACK);
        if (forward == back) return; // mutually exclusive directions only
        if (!player.onGround() && !back) return;

        ServerPlayerPatch patch = EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch server
                ? server : null;
        if (patch == null) return;
        boolean full = ESCoreMotionConfig.fullNativeActionsEnabled();
        if (full && (!player.isAlive() || player.isPassenger() || patch.getEntityState().hurt()
                || patch.getEntityState().knockDown() || CombatOwnership.isGuardActive(patch)
                || ESArtsRuntime.isNativeArtActive(player) || ESArtsRuntime.isCharging(player))) return;
        boolean repeat = full && forward && ESRapidSlashRuntime.canRepeat(player, patch);
        boolean recovering = patch.getEntityState().inaction();
        if (recovering && (!full || !patch.getEntityState().canUseSkill())) return;

        var blade = player.getMainHandItem();
        blade.getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state ->
                player.getCapability(CapabilityInputState.INPUT_STATE).ifPresent(input -> {
                    // Resharped .65 dereferences the root on a virtual lookup.
                    // Missing add-ons must not crash a right-click or spend a fee.
                    var root = full ? state.getComboRoot() : null;
                    if (full && (root == null || !ComboStateRegistry.REGISTRY.get().containsKey(root))) return;
                    if (recovering && !repeat) {
                        ResourceLocation currentCombo = state.getComboSeq();
                        if (!back || player.onGround() || currentCombo == null
                                || !currentCombo.getPath().startsWith("aerial_rave_")
                                || !ESComboFallbackRuntime.isNativeCallbackAllowed(player)
                                || !ESAirMotions.canStep(patch, currentCombo)) return;
                    }
                    boolean inserted = input.getCommands().add(InputCommand.R_CLICK);
                    ResourceLocation next;
                    try {
                        // Virtual lookup: invalid combinations must not accidentally advance A/B.
                        next = state.progressCombo(player, true);
                    } finally {
                        if (inserted) input.getCommands().remove(InputCommand.R_CLICK);
                    }
                    if (full && (!ownsBlade(player, blade) || !root.equals(state.getComboRoot()))) return;
                    if (repeat && ESRapidMotions.Beat.QUICK.id.equals(next)) {
                        ESRapidSlashRuntime.repeat(player, patch);
                        return;
                    }
                    if (next == null || !"slashblade".equals(next.getNamespace())
                            || !TRIGGERED.contains(next.getPath())
                            || (recovering && !"aerial_cleave".equals(next.getPath()))) return;
                    AnimationAccessor<? extends AttackAnimation> animation =
                            EpicSlashBladeComboMap.resolve(player, next);
                    if (animation == null || (full && !animation.isPresent())) return;
                    ESAnimationProfiles.endPreview(player);
                    boolean rapid = "rapid_slash".equals(next.getPath());
                    boolean nativeBatto = rapid && Animations.BATTOJUTSU_DASH.equals(animation);
                    if (rapid) {
                        // Rapid Slash is EF-hit-only. Native holdAction would
                        // perform areaAttack, so never start the right-use hold.
                        try (var payment = ESRapidSlashRuntime.reserveStamina(player, patch, BladeMomentumConfig.RAPID_STAMINA.get())) {
                            if (payment == null) return;
                            ESComboFallbackRuntime.clear(player);
                            var session = ESRapidSlashRuntime.beginRapid(player, nativeBatto, animation);
                            boolean confirmed = false;
                            try {
                                state.updateComboSeq(player, next);
                                confirmed = next.equals(state.getComboSeq()) && (!full ||
                                        (ownsBlade(player, blade) && ESRapidSlashRuntime.isCurrent(player, session)));
                                if (confirmed) {
                                    payment.commit();
                                    session.admitted = true;
                                }
                            } finally {
                                if (!confirmed && (!full || ESRapidSlashRuntime.isCurrent(player, session)))
                                    ESRapidSlashRuntime.clear(player);
                            }
                            if (!confirmed) return;
                        }
                    } else {
                        ESRapidSlashRuntime.clear(player);
                        MomentumScoring.begin(player, next, animation);
                        if (full) ESComboFallbackRuntime.clear(player);
                        ESComboFallbackRuntime.begin(player, next, full ? animation : null);
                        state.updateComboSeq(player, next);
                        if (!next.equals(state.getComboSeq()) || (full && !ownsBlade(player, blade))) {
                            ESComboFallbackRuntime.clear(player);
                            if (full) MomentumScoring.begin(player, null, null);
                            return;
                        }
                        if (full) ESComboFallbackRuntime.anchorAcceptedBasic(player, state);
                    }
                    boolean wereSheathed = nativeBatto && ESBladeSkills.fusionSheathed(patch);
                    if (nativeBatto || full) ESBladeSkills.onAcceptedBasic(patch);
                    patch.playAnimationSynchronized(animation, 0.0F);
                    if (nativeBatto && ESDamageAuditRuntime.isAuditing(player)) {
                        // EF's pinned CONSTANT_ONE clip modifier overrides the raw
                        // attack-speed attribute in AnimationPlayer#tick.
                        ESDamageAuditRuntime.basicMotion(player, animation.registryName(), wereSheathed, 1.0F);
                    }
                }));
    }
}
