package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;
import yesman.epicfight.world.capabilities.item.CapabilityItem;
import yesman.epicfight.skill.SkillDataKeys;
import yesman.epicfight.skill.SkillSlots;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Two-phase Combo routing:
 * (1) resolve a VIRTUAL SlashBlade Combo to select a stock EF animation,
 * (2) commit that Combo ONLY after EF BasicAttack checks resource consumption
 *     and is about to play its accepted animation.
 *
 * If a guard/event/insufficient stamina rejects an EF strike, native click
 * effects must NOT fire and the native ComboState must NOT advance.
 */
public final class EpicSlashBladeComboRouter {
    private static final ResourceLocation A1 = new ResourceLocation("slashblade", "combo_a1");
    private static final ResourceLocation A2 = new ResourceLocation("slashblade", "combo_a2");
    private static final ResourceLocation A3 = new ResourceLocation("slashblade", "combo_a3");
    private static final ResourceLocation A4 = new ResourceLocation("slashblade", "combo_a4");
    private static final ResourceLocation A4_EX = new ResourceLocation("slashblade", "combo_a4_ex");
    private record Pending(ServerPlayer player, ItemStack blade, ResourceLocation next, boolean endArt,
                           ESBranchMotions.Branch branch,
                           AnimationAccessor<? extends AttackAnimation> branchAnimation,
                           AnimationAccessor<? extends AttackAnimation> sheathedLocomotion) {}

    // BasicAttack#executeOnServer and its animation lookup run synchronously
    // on the logical server. There is never a client-supplied Combo ID.
    private static final ThreadLocal<Pending> PENDING = new ThreadLocal<>();

    // Server thread only. Key by player, so swapping between managed blades
    // or resetting the native combo cannot clear an accepted swing's interval.
    private static final Map<ServerPlayer, Long> NEXT_ATTACK_TICK = new WeakHashMap<>();

    public static boolean isTooEarly(ServerPlayer player) {
        if (ESNativeBasicRoute.managed(player)) return ESArtsRuntime.isRecoveryLocked(player);
        return ESCoreMotionConfig.basicSwordAChain() && CombatOwnership.isManagedSword(player)
                && attackClock(player) < NEXT_ATTACK_TICK.getOrDefault(player, Long.MIN_VALUE);
    }

    private static long attackClock(ServerPlayer player) {
        return player.server.overworld().getGameTime();
    }

    private EpicSlashBladeComboRouter() {}

    /** Called on every BasicAttack invocation, including early-return paths. */
    public static void discardPending() {
        ESNativeBasicRoute.discard();
        PENDING.remove();
    }

    public static boolean prepareNative(ServerPlayer player) {
        return ESNativeBasicRoute.prepare(player);
    }

    /** Called inside EF's existing consumption gate; false also prevents the tracking packet. */
    public static boolean confirmNative(ServerPlayer player, PlayerPatch<?> patch, AssetAccessor<?> animation) {
        if (!ESNativeBasicRoute.pending()) return !ESNativeBasicRoute.managed(player);
        return ESNativeBasicRoute.commit(player, patch, animation);
    }

    public static List<AnimationAccessor<? extends AttackAnimation>> select(
            CapabilityItem capability, PlayerPatch<?> patch) {
        PENDING.remove();
        List<AnimationAccessor<? extends AttackAnimation>> fallback = capability.getAutoAttackMotion(patch);
        if (patch.getOriginal() instanceof ServerPlayer server
                && (ESNativeBasicRoute.pending() || ESNativeBasicRoute.managed(server))) {
            return ESNativeBasicRoute.slots(server, fallback == null ? 0 : fallback.size());
        }
        if (!(patch.getOriginal() instanceof ServerPlayer player)
                || !CombatOwnership.isManagedSword(player)
                || fallback == null || fallback.size() < 3) {
            return fallback;
        }

        ItemStack blade = player.getMainHandItem();

        // Interruption must also be transactional: a rejected EF attack must
        // NOT cancel a real SA (nor advance its native Combo).
        if (ESArtsRuntime.isNativeArtActive(player)) {
            PENDING.set(new Pending(player, blade, null, true, null, null, null));
            return fallback;
        }

        return blade.getCapability(ItemSlashBlade.BLADESTATE).map(state -> {
            ResourceLocation previous = state.getComboSeq();
            ResourceLocation nativeNext = player.getCapability(CapabilityInputState.INPUT_STATE).map(input -> {
                boolean inserted = input.getCommands().add(InputCommand.L_CLICK);
                try {
                    return state.progressCombo(player, true);
                } finally {
                    if (inserted) input.getCommands().remove(InputCommand.L_CLICK);
                }
            }).orElse(null);

            // Native timeout successors run on the faster Resharped clock.
            // Keep the stock EF chain coherent while its accepted motion is active.
            boolean stockSuccessor = nativeNext != null && "slashblade".equals(nativeNext.getNamespace())
                    && (ESAnimationProfiles.isBasicA(nativeNext)
                        || "combo_c".equals(nativeNext.getPath()) || "none".equals(nativeNext.getPath())
                        || ("combo_b1".equals(nativeNext.getPath()) && previous != null
                            && previous.getPath().startsWith("combo_a3_end")));
            ResourceLocation activeBasic = ESBasicSwordMotions.currentCombo(patch);
            boolean stockPrevious = previous != null && "slashblade".equals(previous.getNamespace())
                    && (ESAnimationProfiles.isBasicA(previous) || previous.getPath().matches("combo_a[123]_end[23]?"));
            if (ESCoreMotionConfig.basicSwordAChain() && stockSuccessor
                    && stockPrevious && activeBasic != null
                    && !ESAnimationProfiles.hasOverride(player, activeBasic)
                    && !ESAnimationProfiles.hasOverride(player, previous)
                    && !ESAnimationProfiles.hasOverride(player, nativeNext)) {
                ResourceLocation successor = A1.equals(activeBasic) ? A2 : A2.equals(activeBasic) ? A3
                        : A3.equals(activeBasic) ? A1 : null;
                if (successor != null && !ESAnimationProfiles.hasOverride(player, successor)) {
                    nativeNext = successor;
                    previous = activeBasic;
                }
            }

            // The old automatic fourth hit belongs to Resharped's ground chain.
            // Restart only from the known A3 successor; addon moves still resolve normally.
            var tier = ESBladeTempo.forBlade(blade);
            boolean finish = ESCoreMotionConfig.basicSwordAChain() && A3.equals(previous)
                    && (A4.equals(nativeNext) || A4_EX.equals(nativeNext))
                    && !ESAnimationProfiles.hasOverride(player, nativeNext);
            boolean fusion = ESCoreMotionConfig.tachiSheathFusion();
            boolean afterDraw = fusion && stockSuccessor && ESBasicSwordMotions.drawTime(patch, 0) >= 0
                    && !ESAnimationProfiles.hasOverride(player, A1) && !ESAnimationProfiles.hasOverride(player, nativeNext);
            ResourceLocation next = finish || afterDraw ? A1 : nativeNext;
            AnimationAccessor<? extends AttackAnimation> mapped = EpicSlashBladeComboMap.resolve(player, next);
            if (A1.equals(next) && mapped != null && mapped == ESBasicSwordMotions.forCombo(next, tier)
                    && ESCoreMotionConfig.basicSwordAChain()
                    && (fusion ? ESBladeSkills.fusionSheathed(patch) : ESBasicSwordMotions.isSheathed(patch))) {
                mapped = ESBasicSwordMotions.drawOpening(tier);
            }
            ESBranchMotions.Branch branch = ESBranchRuntime.choose(player, previous, next);
            AnimationAccessor<? extends AttackAnimation> branchAnimation = null;
            if (branch != null && mapped == ESBasicSwordMotions.forCombo(next, tier)) {
                // Respect operator animation overrides: branch only from the stock EF Core A-chain.
                branchAnimation = ESBranchMotions.forBranch(branch, tier);
                if (branchAnimation != null) mapped = branchAnimation;
                else branch = null;
            } else {
                branch = null;
            }
            boolean tachiGround = fusion && branch == null && mapped != null
                    && mapped == ESBasicSwordMotions.forCombo(next, tier) && ESBasicSwordMotions.tachiFor(next) != null
                    && !ESAnimationProfiles.hasOverride(player, A1) && !ESAnimationProfiles.hasOverride(player, A2)
                    && !ESAnimationProfiles.hasOverride(player, A3);
            AnimationAccessor<? extends AttackAnimation> sheathedLocomotion = null;
            if (fusion && branch == null && ComboStateRegistry.STANDBY.getId().equals(state.getComboRoot())
                    && ESBladeSkills.confirmedFusionSheathed(patch)
                    && !ESAnimationProfiles.hasOverride(player, A1) && !ESAnimationProfiles.hasOverride(player, A2)
                    && !ESAnimationProfiles.hasOverride(player, A3)) {
                if (player.onGround() && A1.equals(next) && A1.equals(nativeNext)
                        && ESBasicSwordMotions.isDraw(mapped)) {
                    sheathedLocomotion = Animations.UCHIGATANA_SHEATHING_DASH;
                } else if (!player.onGround() && ComboStateRegistry.AERIAL_RAVE_A1.getId().equals(next)
                        && !ESAnimationProfiles.hasOverride(player, next)) {
                    // Stock Resharped standby selects Aerial Rave A1 for the
                    // first air click. Do not swallow its special aerial cleave
                    // or any addon's own aerial route.
                    sheathedLocomotion = Animations.UCHIGATANA_SHEATH_AIR_SLASH;
                }
            }
            PENDING.set(new Pending(player, blade, next, false, branch, branchAnimation, sheathedLocomotion));
            if (mapped == null) return withSheathedSlot(fallback, sheathedLocomotion);

            // EF indexes the first three as normal attacks, last two as dash/air.
            boolean basic = ESCoreMotionConfig.basicSwordAChain()
                    && ESAnimationProfiles.isBasicA(next);
            // Switch the ordinary EF dash and air slots only for basic A attacks.
            // No change to B/C/EX, mobility skills or native Sword Arts.
            // Hand the three real slots to EF. The native combo counter
            // now decides the accepted Tachi index, including timeout.
            if (tachiGround) return List.of(Animations.TACHI_AUTO1, Animations.TACHI_AUTO2,
                    Animations.TACHI_AUTO3, Animations.SWORD_DASH, Animations.SWORD_AIR_SLASH);
            return withSheathedSlot(List.<AnimationAccessor<? extends AttackAnimation>>of(
                    mapped, mapped, mapped,
                    basic ? Animations.SWORD_DASH : Animations.UCHIGATANA_DASH,
                    basic ? Animations.SWORD_AIR_SLASH : Animations.UCHIGATANA_AIR_SLASH), sheathedLocomotion);
        }).orElse(fallback);
    }

    private static List<AnimationAccessor<? extends AttackAnimation>> withSheathedSlot(
            List<AnimationAccessor<? extends AttackAnimation>> slots,
            AnimationAccessor<? extends AttackAnimation> opener) {
        if (opener == null) return slots;
        // EF alone decides whether to use the dash/air slot and checks its
        // stamina before commit. Never replace any of the ground combo slots.
        var selected = new ArrayList<>(slots);
        int slot = opener == Animations.UCHIGATANA_SHEATHING_DASH ? slots.size() - 2 : slots.size() - 1;
        selected.set(slot, opener);
        return selected;
    }

    /**
     * Runs at EF's Animator.playAnimation boundary, strictly AFTER
     * BasicAttack#checkConsumption. No native attack on denied EF cast.
     */
    public static void commitAccepted(ServerPlayer player, PlayerPatch<?> patch, AssetAccessor<?> animation) {
        Pending pending = PENDING.get();
        PENDING.remove();
        if (pending == null || pending.player() != player
                || !CombatOwnership.isManagedSword(player)
                || pending.blade() != player.getMainHandItem()) return;

        // Cancel old synthetic holds without accidentally invoking SA release.
        ESAnimationProfiles.endPreview(player);
        ESComboFallbackRuntime.clear(player);
        ESRapidSlashRuntime.clear(player);
        ESBranchRuntime.clear(player);

        if (ESCoreMotionConfig.tachiSheathFusion()) {
            ESBladeSkills.onAcceptedBasic(patch);
        }
        ResourceLocation tachi = ESCoreMotionConfig.tachiSheathFusion() && pending.branch() == null
                && ESBasicSwordMotions.tachiFor(pending.next()) != null
                && !ESAnimationProfiles.hasOverride(player, A1) && !ESAnimationProfiles.hasOverride(player, A2)
                && !ESAnimationProfiles.hasOverride(player, A3)
                ? ESBasicSwordMotions.tachiComboFor(animation) : null;
        ResourceLocation accepted = tachi == null ? pending.next() : tachi;
        MomentumScoring.begin(player, accepted, animation);
        player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            if (pending.endArt()) {
                ESArtsRuntime.clear(player);
                state.setComboSeq(state.getComboRoot());
                return;
            }

            ResourceLocation next = accepted;
            if (next != null) {
                // EF may choose the independent dash/air slot instead of the previewed branch.
                boolean branchAccepted = pending.branchAnimation() != null
                        && pending.branchAnimation().equals(animation);
                int interval = tachi == null ? ESBasicSwordMotions.minimumIntervalTicks(next, animation, patch) : 0;
                if (tachi != null) NEXT_ATTACK_TICK.remove(player);
                if (interval > 0) NEXT_ATTACK_TICK.put(player, attackClock(player) + interval);
                // A confirmed opener only commits if EF actually accepted that
                // slot. Its native EF clip owns the hit. Never run a parallel
                // Resharped clickAction or consume the first ground Tachi swing.
                boolean locomotionAccepted = pending.sheathedLocomotion() != null
                        && pending.sheathedLocomotion().equals(animation);
                if (locomotionAccepted
                        || (ESCoreMotionConfig.tachiSheathFusion() && ESBasicSwordMotions.isDraw(animation))) {
                    if (locomotionAccepted) NEXT_ATTACK_TICK.remove(player);
                    patch.getSkill(SkillSlots.BASIC_ATTACK).getDataManager().setData(SkillDataKeys.COMBO_COUNTER.get(), 0);
                    state.setComboSeq(state.getComboRoot());
                    return;
                }
                // Assign the hit owner BEFORE updateComboSeq calls native clickAction.
                if (branchAccepted) {
                    ESBranchRuntime.begin(player, pending.blade(), next,
                            pending.branch(), pending.branchAnimation());
                } else if (!ESBasicSwordMotions.isForCombo(next, animation)) {
                    // Stock EF dash/air can reuse the native A-chain's visuals but own their hit.
                    boolean plainDashOrAir = ESCoreMotionConfig.basicSwordAChain()
                            && ESAnimationProfiles.isBasicA(next)
                            && (Animations.SWORD_DASH.equals(animation) || Animations.SWORD_AIR_SLASH.equals(animation));
                    if (!plainDashOrAir) ESComboFallbackRuntime.begin(player, next);
                }
                state.updateComboSeq(player, next);
                // Other mods may veto/replace BladeMotionEvent; never keep an
                // EF branch hit-owner attached to a different native Combo.
                if (branchAccepted && !next.equals(state.getComboSeq())) {
                    ESBranchRuntime.clear(player);
                }
            }
        });
    }
}
