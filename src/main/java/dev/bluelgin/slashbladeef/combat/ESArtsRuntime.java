package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import dev.bluelgin.slashbladeef.config.BladeMomentumConfig;
import dev.bluelgin.slashbladeef.combat.ability.CastContext;
import dev.bluelgin.slashbladeef.combat.ability.CastScope;
import dev.bluelgin.slashbladeef.combat.ability.AbilityDispatcher;
import dev.bluelgin.slashbladeef.combat.ability.demo.DemoBlades;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.function.BooleanSupplier;
import dev.bluelgin.slashbladeef.combat.ability.DriveAbility;
import mods.flammpfeil.slashblade.ability.SuperSlashArts;
import mods.flammpfeil.slashblade.event.BladeMotionEvent;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.util.InputCommand;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.item.SwordType;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.SlashArtsRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.api.animation.AnimationVariables;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.gameasset.Animations;

import com.mojang.logging.LogUtils;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Runs the registered Resharped SA while EF owns the input and presentation. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESArtsRuntime {
    private static final Map<UUID, Press> PRESSES = new ConcurrentHashMap<>();
    private static final Map<UUID, PendingRelease> RELEASES = new ConcurrentHashMap<>();
    private record PendingRelease(Press press, long tick) {}
    private static final Map<UUID, Active> ACTIVE = new ConcurrentHashMap<>();
    private record InputTrace(int begins,int rejected,int releases,int emptyReleases,String last) {}
    private static final Map<UUID,InputTrace> INPUT_TRACE=new ConcurrentHashMap<>();
    private record ReleaseTrace(long pressId, ResourceLocation art, String intent, ResourceLocation combo,
                                int requestedFee, boolean settled, String outcome) {}
    private static final Map<UUID, ReleaseTrace> LAST_RELEASE = new ConcurrentHashMap<>();
    private static final ThreadLocal<UUID> REQUEST = new ThreadLocal<>();
    private static final AnimationVariables.IndependentAnimationVariableKey<AssetAccessor<? extends StaticAnimation>>
            VISUAL_ONLY = AnimationVariables.independent(animator -> null, false);
    public static final int MAX_HOLD_TICKS = Integer.MAX_VALUE;
    private static final int MAX_ART_TICKS = 200;

    public enum ChargePhase { CHARGING, HOLDING, RELEASED, CANCELED }
    private static long nextChargeId;
    private static final class Press {
        final long id = ++nextChargeId;
        final long tick;
        final ItemStack blade;
        final int fullChargeTicks;
        final int justTicks;
        final int nativeFullChargeTicks;
        final ResourceLocation art;
        final boolean drive;
        final boolean extendedDrive;
        int stage;
        boolean finished;
        Press(long tick, ItemStack blade, int nativeFullChargeTicks, int justTicks, ResourceLocation art, boolean drive, boolean extendedDrive) {
            this.tick = tick;
            this.blade = blade;
            this.nativeFullChargeTicks = nativeFullChargeTicks;
            this.fullChargeTicks = drive && !extendedDrive ? Math.max(30, nativeFullChargeTicks) : nativeFullChargeTicks;
            this.extendedDrive = extendedDrive;
            this.justTicks = justTicks;
            this.art = art;
            this.drive = drive;
        }
        long tick() { return tick; }
        ItemStack blade() { return blade; }
        int fullChargeTicks() { return fullChargeTicks; }
    }

    public static boolean isCharging(ServerPlayer player) {
        return PRESSES.containsKey(player.getUUID());
    }

    /** Equipment snapshots also change for SlashBlade's frequently updated capability NBT. */
    public static boolean keepChargeOnEquipmentRefresh(ServerPlayer player, ServerPlayerPatch patch) {
        Press press = PRESSES.get(player.getUUID());
        return press != null && press.blade == player.getMainHandItem() && canMaintain(player, patch)
                && canCast(press.blade, press.blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null));
    }

    public static ESArtsNetwork.ChargeState chargeSnapshot(ServerPlayer player) {
        Press press = PRESSES.get(player.getUUID());
        return press == null ? null : snapshot(player, press,
                press.stage == 3 ? ChargePhase.HOLDING : ChargePhase.CHARGING);
    }

    private static ESArtsNetwork.ChargeState snapshot(ServerPlayer player, Press press, ChargePhase phase) {
        int age = (int)Math.min(Integer.MAX_VALUE, Math.max(0, player.level().getGameTime() - press.tick));
        return new ESArtsNetwork.ChargeState(player.getId(), press.id, age, press.fullChargeTicks,
                press.justTicks, press.stage, phase, press.drive, press.extendedDrive);
    }

    private static boolean advanceStage(ServerPlayer player, Press press, int stage) {
        if (press.finished || stage <= press.stage) return false;
        press.stage = stage;
        CombatFlowSignal.emit(player, CombatFlowSignal.Kind.CHARGE_STAGE, press.id, stage);
        return true;
    }

    private static void finishCharge(ServerPlayer player, Press press, ChargePhase phase, String reason) {
        if (press.finished) return;
        press.finished = true;
        CombatFlowSignal.emit(player, phase == ChargePhase.RELEASED
                ? CombatFlowSignal.Kind.ART_RELEASED : CombatFlowSignal.Kind.ART_CANCELLED, press.id, press.stage);
        LogUtils.getLogger().info("SA charge {} ended: player={}, phase={}, reason={}, age={}", press.id,
                player.getUUID(), phase, reason, player.level().getGameTime() - press.tick);
        ESArtsNetwork.broadcastCharge(player, snapshot(player, press, phase));
    }
    private record Active(long tick, ItemStack blade, CastContext context,
                          ResourceLocation combo, long lastAction, long neutralAt, ESNativeArtStage stage) {
        Active anchor(ISlashBladeState state, ESNativeArtStage next) {
            return new Active(tick, blade, context, state.getComboSeq(), state.getLastActionTime(), -1, next);
        }

        Active withoutAnchor(long neutralAt) {
            // Preserve the non-attacking nature of the original EF clip, not
            // permission to project another pose onto an unscoped successor.
            return new Active(tick, blade, context, null, -1, neutralAt, stage);
        }

        boolean matches(ServerPlayer player, ISlashBladeState state) {
            return combo != null && state != null && blade == player.getMainHandItem()
                    && combo.equals(state.getComboSeq()) && lastAction == state.getLastActionTime()
                    && Objects.equals(context.art(), state.getSlashArtsKey())
                    && context.dimension().equals(player.level().dimension().location());
        }
    }

    private static String stockPath(ResourceLocation id) {
        return id != null && "slashblade".equals(id.getNamespace()) ? id.getPath() : null;
    }

    private static ESNativeArtStage acceptedStage(CastContext context, ISlashBladeState state) {
        if (!ESCoreMotionConfig.fullNativeActionsEnabled()
                || !Objects.equals(context.art(), state.getSlashArtsKey())) return null;
        // Default .65 stacks can have a null key. Only follow the real native
        // judgement_cut object in that case; never mutate the key or paid context.
        ResourceLocation art = context.art() == null ? SlashArtsRegistry.JUDGEMENT_CUT.getId() : context.art();
        if (stockPath(art) == null) return null;
        var resolved = SlashArtsRegistry.REGISTRY.get().getValue(art);
        var actual = state.getSlashArts();
        // .65 may resolve NONE through its stock judgement_cut fallback.
        // Admit only its actual Super; a normal NONE is never promoted.
        boolean stockNoneSuper = context.superArt() && SlashArtsRegistry.NONE.getId().equals(art)
                && actual == SlashArtsRegistry.JUDGEMENT_CUT.get();
        if (resolved == null || (!stockNoneSuper && actual != resolved)) return null;
        var stage = ESNativeArtStage.accepted(stockPath(art), stockPath(state.getComboSeq()), context.superArt());
        return ESNativeArtMotions.registered(stage) ? stage : null;
    }

    /** Only the legacy SA visuals are attacks requiring EF collision suppression.
     * The new non-attacking pose must never mask an independent guard counter. */
    public static boolean suppressLegacyArtHit(LivingEntity user) {
        Active active = ACTIVE.get(user.getUUID());
        return active != null && active.stage() == null;
    }

    /** Damage veto belongs to the running EF asset, not to the player's cast timer. */
    public static boolean suppressesEfHit(LivingEntityPatch<?> patch, AssetAccessor<? extends StaticAnimation> asset) {
        if (asset != null && patch instanceof ServerPlayerPatch
                && patch.getAnimator().getPlayerFor(null).getRealAnimation() == asset
                && patch.getAnimator().getVariables().get(VISUAL_ONLY, asset).orElse(null) == asset) return true;
        var user = patch.getOriginal();
        return !ESCoreMotionConfig.fullNativeActionsEnabled() && isNativeArtActive(user) && suppressLegacyArtHit(user);
    }

    static void playLegacyVisual(ServerPlayerPatch patch, AnimationAccessor<? extends AttackAnimation> motion) {
        patch.playAnimationSynchronized(motion, 0F);
        if (ESCoreMotionConfig.fullNativeActionsEnabled()
                && patch.getAnimator().getPlayerFor(null).getRealAnimation() == motion) {
            // Pinned EF StaticAnimation.end drops independent variables. A
            // Link also drops them if interrupted, but retains them on link
            // completion. Replaying the same asset gets no old visual veto.
            // This survives a blade switch only as long as this visual plays.
            patch.getAnimator().getVariables().put(VISUAL_ONLY, motion, motion);
        }
    }

    private enum Return { LEGACY, LOCKED, READY }

    private static Return normalReturn(ServerPlayer player) {
        Active active = ACTIVE.get(player.getUUID());
        if (active == null || active.stage() == null || !ESCoreMotionConfig.fullNativeActionsEnabled()
                || !isNativeArtActive(player)) return Return.LEGACY;
        var state = active.blade().getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state != null && ComboStateRegistry.NONE.getId().equals(state.getComboSeq())) return Return.READY;
        if (!active.matches(player, state)) return Return.LEGACY;
        return active.stage().canResume(state.getElapsedTime(player)) ? Return.READY : Return.LOCKED;
    }

    /** BasicAttack only. Do not block a guard, dodge or the native release selector. */
    public static boolean isRecoveryLocked(ServerPlayer player) {
        return normalReturn(player) == Return.LOCKED;
    }

    public static boolean canResumeNormal(ServerPlayer player) {
        return normalReturn(player) == Return.READY;
    }

    /** Capture only the ready pose, not permission to remove a native cast or its entities. */
    static Runnable captureReturnBody(ServerPlayer player) {
        var id = player.getUUID();
        var active = ACTIVE.get(id);
        return () -> {
            if (active != null && active.stage() != null && ACTIVE.get(id) == active) stopBody(player, active);
        };
    }

    /** Uninspected art callbacks keep the original transactional interrupt route. */
    static boolean legacyInterrupt(ServerPlayer player) {
        return isNativeArtActive(player) && normalReturn(player) == Return.LEGACY;
    }

    /**
     * Suspend the old owner only while an EF-accepted basic commits its native click.
     * A cancelled BladeMotionEvent leaves the old art intact. A replacement or new
     * cast must never inherit the suspended context or be overwritten on rollback.
     */
    static boolean commitRecovery(ServerPlayer player, BooleanSupplier operation) {
        var id = player.getUUID();
        Active active = ACTIVE.get(id);
        if (active == null || !canResumeNormal(player) || !ACTIVE.remove(id, active)) return false;
        boolean accepted = false;
        try {
            accepted = operation.getAsBoolean();
            return accepted;
        } finally {
            boolean restore = !accepted && player.isAlive() && CombatOwnership.isManagedSword(player)
                    && active.matches(player, active.blade().getCapability(ItemSlashBlade.BLADESTATE).orElse(null))
                    && ACTIVE.putIfAbsent(id, active) == null;
            if (!restore) {
                if (!ACTIVE.containsKey(id)) stopBody(player, active);
                cancelAddon(player, active);
            }
        }
    }

    private static void stopBody(ServerPlayer player, Active active) {
        if (active != null && active.stage() != null
                && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
            ESNativeArtMotions.stop(patch, active.stage());
    }

    private static boolean canPresent(ServerPlayer player, ServerPlayerPatch patch) {
        return ESCoreMotionConfig.fullNativeActionsEnabled() && player.isAlive() && !player.isSpectator()
                && CombatOwnership.isManagedSword(player) && !CombatOwnership.isGuardActive(patch)
                && !patch.getEntityState().hurt() && !patch.isHoldingAny();
    }

    /** Only the audited main-hand inventory combo resolver/tick call sites may
     * restore an accepted native cast across ticks. The raw combo and lastAction
     * anchor must match; another attack or blade change cannot borrow it. */
    public static <T> T withNativeInventoryContext(LivingEntity user, ItemStack blade,
                                                   ISlashBladeState state, Supplier<T> operation) {
        if (!(user instanceof ServerPlayer player) || state == null || blade != player.getMainHandItem()
                || !isNativeArtActive(player) || CastScope.current() != null) return operation.get();
        UUID id = player.getUUID();
        Active active = ACTIVE.get(id);
        if (active == null || !active.matches(player, state)) return operation.get();
        var role = ESComboCatalog.role(active.combo());
        if (role != ESComboCatalog.Role.NATIVE_ART && role != ESComboCatalog.Role.UNKNOWN)
            return operation.get();
        T result = CastScope.with(active.context(), operation);
        // Native timeout resolution may updateComboSeq and call clickAction.
        // Capture only transitions made inside this verified operation.
        var next = ESComboCatalog.role(state.getComboSeq());
        if (next == ESComboCatalog.Role.NATIVE_ART || next == ESComboCatalog.Role.UNKNOWN) {
            if (!active.matches(player, state)) {
                // Run AFTER the cancellable event and native callbacks. Neither a
                // repeated inventory tick nor an addon replacement starts a pose.
                var stage = active.stage() == null ? null : active.stage().observed(stockPath(state.getComboSeq()));
                var anchored = active.anchor(state, stage);
                if (ACTIVE.replace(id, active, anchored) && active.stage() != null) {
                    if (ESNativeArtMotions.registered(stage) && anchored.matches(player, state)
                            && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch
                            && canPresent(player, patch) && ESNativeArtMotions.owns(patch, active.stage())) {
                        ESNativeArtMotions.play(patch, stage);
                    } else stopBody(player, active);
                }
            }
        } else if (active.stage() != null && ACTIVE.get(id) == active) {
            stopBody(player, active);
        }
        return result;
    }

    /** Only synchronous, proven selection is attributed. Delayed/add-on calls
     * are not guessed from the player's current combo or most recent art. */
    public static CastContext selectingContext(ServerPlayer player) {
        Active active = ACTIVE.get(player.getUUID());
        if (!isSelecting(player) || active == null || active.blade() != player.getMainHandItem()) return null;
        return active.context();
    }

    private ESArtsRuntime() {}

    public static boolean isSelecting(LivingEntity entity) {
        return entity != null && entity.getUUID().equals(REQUEST.get());
    }

    /** Internal ownership check even after the owner switches to mining mode. */
    static boolean hasPaidLease(ServerPlayer player, ItemStack stack) {
        Active art = ACTIVE.get(player.getUUID());
        return art != null && art.blade() == stack
                && player.level().getGameTime() - art.tick() <= MAX_ART_TICKS;
    }

    public static boolean isNativeArtActive(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || !CombatOwnership.isManagedSword(player)) return false;
        Active art = ACTIVE.get(player.getUUID());
        return art != null && art.blade() == player.getMainHandItem()
                && player.level().getGameTime() - art.tick() <= MAX_ART_TICKS;
    }

    /** Keep visual-hit suppression for its full windup, but do not run standby callbacks. */
    public static boolean mayRunNativeCallback(LivingEntity entity) {
        if (!isNativeArtActive(entity) || !(entity instanceof ServerPlayer player)) return false;
        return player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).map(state -> {
            ResourceLocation combo = state.getComboSeq();
            if (combo == null || ComboStateRegistry.NONE.getId().equals(combo)) return false;
            ESComboCatalog.Role role = ESComboCatalog.role(combo);
            return role == ESComboCatalog.Role.NATIVE_ART || role == ESComboCatalog.Role.UNKNOWN;
        }).orElse(false);
    }

    public static void clear(ServerPlayer player) {
        DemoBlades.interrupt(player);
        cancelCharge(player, "clear");
        var active = ACTIVE.remove(player.getUUID());
        stopBody(player, active);
        cancelAddon(player, active);
    }

    private static void cancelAddon(ServerPlayer player, Active active) {
        if (active != null) AbilityDispatcher.cancelAddonPlan(player.serverLevel(), active.context());
    }

    public static void cancelCharge(ServerPlayer player) {
        Press removed = PRESSES.remove(player.getUUID());
        if (removed != null) finishCharge(player, removed, ChargePhase.CANCELED, "reset");
    }

    public static void cancelCharge(ServerPlayer player, String reason) {
        Press removed = PRESSES.remove(player.getUUID());
        PendingRelease pending = RELEASES.remove(player.getUUID());
        if (removed != null) finishCharge(player, removed, ChargePhase.CANCELED, reason);
        if (pending != null) finishCharge(player, pending.press(), ChargePhase.CANCELED, reason);
    }


    public static int minimumCost(ItemStack blade) {
        var art = blade.getCapability(ItemSlashBlade.BLADESTATE)
                .resolve().map(ISlashBladeState::getSlashArtsKey).orElse(null);
        return Math.min(BladeMomentumConfig.pointArtCost(art, false, false, 1),
                BladeMomentumConfig.pointArtCost(art, false, true, 1));
    }

    record PointPreview(int stage, int cost, int nextStageCost) {
        // nextStageCost = -1 when this SA has no later audited enhancement.
    }
    private record ReleaseChoice(boolean superArt, boolean just, int chargeStage, int cost) {}

    private static ReleaseChoice releaseChoice(ServerPlayer player, Press press, ISlashBladeState state, long elapsed) {
        boolean superArt = player.isShiftKeyDown() && elapsed >= 20 && elapsed >= press.fullChargeTicks()
                && player.onGround() && state.getDamage() <= 0
                && SwordType.from(press.blade()).contains(SwordType.BEWITCHED)
                && SwordType.from(press.blade()).contains(SwordType.FIERCEREDGE);
        boolean just = ESChargeStages.isJust(elapsed, press.fullChargeTicks(), press.justTicks);
        int stage = ESChargeStages.stage(elapsed, press.fullChargeTicks(), press.drive, press.extendedDrive);
        // Non-audited arts still use their own Normal/Just/Super semantics,
        // even when the universal charge presentation reaches a later stage.
        int cost = BladeMomentumConfig.pointArtCost(press.art, superArt, just,
                hasExtendedDrive(press, state) ? Math.max(1, stage) : 1);
        return new ReleaseChoice(superArt, just, stage, cost);
    }

    private static boolean hasNativeHorizontalDrive(ISlashBladeState state) {
        return DriveAbility.isHorizontal(state.getSlashArtsKey())
                && SlashArtsRegistry.DRIVE_HORIZONTAL.isPresent()
                && state.getSlashArts() == SlashArtsRegistry.DRIVE_HORIZONTAL.get();
    }

    private static boolean hasExtendedDrive(Press press, ISlashBladeState state) {
        return press.extendedDrive && hasNativeHorizontalDrive(state);
    }

    /** A quote, not a reservation. The actual spend is rechecked on release. */
    static PointPreview previewPoints(ServerPlayer player) {
        var blade = player.getMainHandItem();
        if (!CombatOwnership.isManagedSword(player)) return new PointPreview(0, 0, -1);
        Press press = PRESSES.get(player.getUUID());
        PendingRelease pending = RELEASES.get(player.getUUID());
        long tick = player.level().getGameTime();
        if (press == null && pending != null) {
            press = pending.press();
            tick = pending.tick();
        }
        if (press == null || press.blade() != blade) return new PointPreview(0, minimumCost(blade), -1);
        var state = blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (!canCast(blade, state) || !Objects.equals(press.art, state.getSlashArtsKey()))
            return new PointPreview(0, minimumCost(blade), -1);
        var choice = releaseChoice(player, press, state, tick - press.tick());
        int currentStage = Math.max(1, choice.chargeStage());
        int nextStageCost = !choice.superArt() && hasExtendedDrive(press, state) && currentStage < 3
                ? BladeMomentumConfig.pointArtCost(press.art, false, false, currentStage + 1) : -1;
        return new PointPreview(choice.superArt() ? 4 : currentStage, choice.cost(), nextStageCost);
    }

    static int previewPointCost(ServerPlayer player) { return previewPoints(player).cost(); }

    static int previewPointStage(ServerPlayer player) { return previewPoints(player).stage(); }

    private static boolean canPrepare(ServerPlayer player, ServerPlayerPatch patch, ItemStack blade) {
        return canMaintain(player, patch) && patch.getEntityState().canUseSkill()
                && canCast(blade, blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null));
    }

    public static boolean canStart(ServerPlayer player, ServerPlayerPatch patch) {
        var blade = player.getMainHandItem();
        return canPrepare(player, patch, blade) && BladeMomentum.canSpendPoints(player, minimumCost(blade));
    }

    private static void trace(ServerPlayer player,int begin,int reject,int release,int empty,String last){
        INPUT_TRACE.compute(player.getUUID(),(id,old)->{
            if(old==null)old=new InputTrace(0,0,0,0,"none");
            return new InputTrace(old.begins()+begin,old.rejected()+reject,old.releases()+release,
                    old.emptyReleases()+empty,last);
        });
    }

    /** Read-only diagnosis, intentionally not an alternate admission gate. */
    public static String chargeAdmission(ServerPlayer player) {
        var raw=EpicFightCapabilities.getPlayerPatch(player);
        ServerPlayerPatch patch=raw instanceof ServerPlayerPatch server?server:null;
        var blade=player.getMainHandItem();
        var state=blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        boolean maintain=canMaintain(player,patch);
        boolean use=patch!=null&&patch.getEntityState().canUseSkill();
        boolean bladeValid=canCast(blade,state);
        int cost=minimumCost(blade);
        boolean affordable=BladeMomentum.canSpendPoints(player,cost);
        var press=PRESSES.get(player.getUUID());
        var active=ACTIVE.get(player.getUUID());
        return "charge managed="+CombatOwnership.isManagedSword(player)+" maintain="+maintain+" skill_use="+use
                +" blade_valid="+bladeValid+" affordable="+affordable+" balance="+BladeMomentum.currentPoints(player)+"/"+cost+" progress="+BladeMomentum.current(player)
                +" art="+(state==null?"none":state.getSlashArtsKey())
                +" holding="+(patch!=null&&patch.isHoldingSkill(ESBladeSkills.SLASH_ART))
                +" press="+(press==null?"none":press.id+":"+press.stage+":"+(player.level().getGameTime()-press.tick()))
                +" release_pending="+RELEASES.containsKey(player.getUUID())
                +" cast="+(active==null?"none":active.context().castId())
                +" sa_stage="+(active==null?"none":active.stage()==null?"legacy":active.stage().path)
                +" sa_body="+(active!=null&&ESNativeArtMotions.owns(patch,active.stage()))
                +" sa_return="+normalReturn(player)
                +" input="+INPUT_TRACE.getOrDefault(player.getUUID(),new InputTrace(0,0,0,0,"none"))
                +" last_release="+LAST_RELEASE.get(player.getUUID());
    }

    public static void beginCharge(ServerPlayer player) {
        ItemStack blade = player.getMainHandItem();
        var raw = EpicFightCapabilities.getPlayerPatch(player);
        var patch = raw instanceof ServerPlayerPatch server ? server : null;
        boolean eligible = !RELEASES.containsKey(player.getUUID()) && canPrepare(player, patch, blade);
        if (!eligible || !BladeMomentum.canSpendPoints(player, minimumCost(blade))) {
            if (eligible) BladeMomentum.resourceDenied(player);
            trace(player,1,1,0,0,"begin_rejected");
            if(LogUtils.getLogger().isDebugEnabled())LogUtils.getLogger().debug("SA begin rejected for {}: {}",player.getUUID(),chargeAdmission(player));
            return;
        }
        var state = blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) return;
        trace(player,1,0,0,0,"begin_admitted");
        long tick = player.level().getGameTime();
        long inputLead = player.getCapability(CapabilityInputState.INPUT_STATE)
                .filter(input -> input.getCommands().contains(InputCommand.L_DOWN))
                .map(input -> Math.max(0L, Math.min(8L, tick - input.getLastPressTime(InputCommand.L_DOWN))))
                .orElse(0L);
        int fullChargeTicks = Math.max(3, state.getFullChargeTicks(player));
        if (PRESSES.putIfAbsent(player.getUUID(), new Press(tick - inputLead, blade, fullChargeTicks, ESChargeStages.justWindow(
                mods.flammpfeil.slashblade.slasharts.SlashArts.getJustReceptionSpan(player)), state.getSlashArtsKey(),
                ESCoreMotionConfig.reconstructDrive() && DriveAbility.isNativeArt(state.getSlashArtsKey()),
                ESCoreMotionConfig.reconstructDrive() && ESCoreMotionConfig.extendedDriveCharge()
                        && hasNativeHorizontalDrive(state))) == null) {
            LogUtils.getLogger().info("SA charge started for {} at {}", player.getUUID(), tick - inputLead);
            Press press = PRESSES.get(player.getUUID());
            advanceStage(player, press, ESChargeStages.stage(inputLead, press.fullChargeTicks, press.drive, press.extendedDrive));
            ESArtsNetwork.broadcastCharge(player, snapshot(player, press, ChargePhase.CHARGING));
        }
    }

    public static void release(ServerPlayer player) {
        UUID id = player.getUUID();
        Press press = PRESSES.remove(id);
        trace(player,0,0,1,press==null?1:0,press==null?"release_without_press":"release_queued");
        if (press == null) return;
        // Defer acceptance to the next tick so damage in the release tick wins.
        RELEASES.put(id, new PendingRelease(press, player.level().getGameTime()));
    }

    private static void completeRelease(ServerPlayer player, Press press, long releaseTick) {
        UUID id = player.getUUID();
        String failure = "release_rejected";
        String intent = "UNSELECTED";
        ResourceLocation selectedCombo = null;
        int requestedFee = -1;
        boolean released = false, settled = false;
        try {
            if (press.blade() != player.getMainHandItem()) { failure = "changed_blade"; return; }
            if (!(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                    || !canMaintain(player, patch)) { failure = "incompatible_action"; return; }
            long tick = player.level().getGameTime();
            long elapsed = releaseTick - press.tick();
            if (elapsed < press.fullChargeTicks()) { failure = "undercharged"; return; }

            ItemStack blade = press.blade();
            var state = blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
            if (!canCast(blade, state)) { failure = "invalid_blade"; return; }
            if (!Objects.equals(press.art, state.getSlashArtsKey()) || (press.extendedDrive && !hasNativeHorizontalDrive(state))) {
                failure = "changed_art"; return;
            }
            var choice = releaseChoice(player, press, state, elapsed);
            // The release packet can arrive before the last PlayerTick.END.
            advanceStage(player, press, choice.chargeStage());
            boolean superArt = choice.superArt();
            boolean just = choice.just();
            intent = superArt ? "SUPER" : just ? "JUST" : "NORMAL";
            var demo = superArt ? null : DemoBlades.configuredProfile(player, blade);
            // Old experimental samples sent without the native share tag can
            // carry the Dev marker but the wrong art. Do not spend or replay.
            if (demo != null && !demo.matchesArt(state.getSlashArtsKey())) { failure = "demo_art_mismatch"; return; }
            requestedFee = choice.cost();
            try (var payment = BladeMomentum.reservePoints(player, requestedFee, press.id)) {
                if (payment == null) { failure = "insufficient_skill_points"; return; }

                ESComboFallbackRuntime.clear(player);
                ESRapidSlashRuntime.clear(player);
                ResourceLocation before = state.getComboSeq();
                long lastAction = state.getLastActionTime();
                CastContext context = CastContext.active(player, press.id, state.getSlashArtsKey(),
                        choice.chargeStage(), superArt, press.extendedDrive);
                if (demo != null) {
                    var started = DemoBlades.startPaid(player, context, demo, just);
                    if (started.settlesFee()) {
                        payment.commit();
                        settled = true;
                    }
                    if (!started.visiblyStarted()) {
                        failure = started.settlesFee() ? "demo_effect_uncertain" : "demo_rejected_before_effect";
                        return;
                    }
                    cancelAddon(player, ACTIVE.remove(id));
                    patch.playAnimationSynchronized(selectVisual(state.getSlashArtsKey()), 0.0F);
                    player.swing(InteractionHand.MAIN_HAND);
                    released = true;
                    return;
                }
                DemoBlades.interrupt(player);
                AbilityDispatcher.beginCast(player.serverLevel(), context);
                Active started = new Active(tick, blade, context, null, -1, -1, null);
                Active previous = ACTIVE.put(id, started);
                REQUEST.set(id);
                boolean success = false;
                try {
                    ResourceLocation performed;
                    if (superArt) {
                        performed = CastScope.with(context, () -> {
                            SuperSlashArts.releaseSSA(player);
                            return state.getComboSeq();
                        });
                    } else {
                        int nativeWindow = mods.flammpfeil.slashblade.slasharts.SlashArts.getJustReceptionSpan(player);
                        int releaseTime = ESChargeStages.nativeReleaseTicks(press.nativeFullChargeTicks, nativeWindow, just);
                        performed = CastScope.with(context, () -> state.doChargeAction(player, releaseTime));
                    }
                    success = performed != null && !ComboStateRegistry.NONE.getId().equals(performed)
                            && performed.equals(state.getComboSeq())
                            && (!performed.equals(before) || lastAction != state.getLastActionTime());
                } catch (RuntimeException ex) {
                    failure = "native_art_exception";
                    LogUtils.getLogger().warn("SA execution failed: player={}, cast={}", id, context.castId(), ex);
                } finally {
                    REQUEST.remove();
                    if (!success) {
                        if (AbilityDispatcher.hasCommittedEffect(player.serverLevel(), context)) {
                            payment.commit();
                            settled = true;
                            failure = "native_art_failed_after_effect";
                        }
                        AbilityDispatcher.rejectCast(player.serverLevel(), context);
                        if (previous == null) ACTIVE.remove(id);
                        else ACTIVE.put(id, previous);
                    }
                }
                if (!success) {
                    if ("release_rejected".equals(failure)) failure = "native_art_rejected";
                    return;
                }
                payment.commit();
                settled = true;
                released = true;
                selectedCombo = state.getComboSeq();
                var stage = acceptedStage(context, state);
                var anchored = started.anchor(state, stage);
                boolean ownsCast = ACTIVE.replace(id, started, anchored);
                cancelAddon(player, previous);
                if (superArt) blade.hurtAndBreak(blade.getMaxDamage() / 2, player, ItemSlashBlade.getOnBroken(blade));
                if (stage == null) {
                    if (!ESCoreMotionConfig.fullNativeActionsEnabled()
                            || (ownsCast && ACTIVE.get(id) == anchored && anchored.matches(player, state)
                                && canPresent(player, patch))) {
                        playLegacyVisual(patch, selectVisual(state.getSlashArtsKey()));
                    }
                } else if (ownsCast && ACTIVE.get(id) == anchored && anchored.matches(player, state)
                        && CombatOwnership.isManagedSword(player)) {
                    ESBladeSkills.onAcceptedBasic(patch);
                    ESNativeArtMotions.play(patch, stage);
                }
                if(press.drive&&!superArt)dev.bluelgin.slashbladeef.combat.ability.wave.WaveNetwork.swing(player,context);
                dev.bluelgin.slashbladeef.combat.ability.cut.CutNetwork.swing(player,context,state.getComboSeq());
                player.swing(InteractionHand.MAIN_HAND);
                if (press.extendedDrive) LogUtils.getLogger().info(
                        "ESB horizontal Drive release: session={} stage={} intent={} fee={}",
                        press.id, context.chargeStage(), intent, requestedFee);
            }
        } finally {
            String outcome = released ? "cast" : failure;
            LAST_RELEASE.put(id, new ReleaseTrace(press.id, press.art, intent, selectedCombo, requestedFee, settled, outcome));
            finishCharge(player, press, released ? ChargePhase.RELEASED : ChargePhase.CANCELED, outcome);
        }
    }

    private static boolean canMaintain(ServerPlayer player, ServerPlayerPatch patch) {
        return player.isAlive() && patch != null && !CombatOwnership.isGuardActive(patch)
                && !player.isSpectator() && CombatOwnership.isManagedSword(player)
                && !patch.getEntityState().hurt()
                && (patch.isHoldingSkill(ESBladeSkills.SLASH_ART)
                    ? patch.getEntityState().canUseSkill()
                    : !patch.getEntityState().inaction() || patch.getEntityState().canBasicAttack());
    }

    private static boolean canCast(ItemStack blade, ISlashBladeState state) {
        return state != null && !state.isBroken() && !state.isSealed()
                && SwordType.from(blade).contains(SwordType.ENCHANTED);
    }

    public static AnimationAccessor<? extends AttackAnimation> selectVisual(ResourceLocation art) {
        // This switch affects presentation ONLY. Original SlashBlade owns every SA hit.
        if (ESCoreMotionConfig.compositeSaVisuals()) {
            AnimationAccessor<? extends AttackAnimation> composed = ESCoreArtMotions.forArt(art);
            if (composed != null) return composed;
        }
        if (art == null) return Animations.BATTOJUTSU;
        return switch (art.getPath()) {
            case "sakura_end" -> Animations.UCHIGATANA_SHEATHING_AUTO;
            case "circle_slash" -> Animations.UCHIGATANA_AUTO3;
            case "drive_horizontal" -> Animations.UCHIGATANA_AUTO2;
            case "drive_vertical", "wave_edge" -> Animations.UCHIGATANA_AUTO3;
            case "piercing" -> Animations.UCHIGATANA_SHEATHING_DASH;
            default -> Animations.BATTOJUTSU;
        };
    }

    /** A motion change outside the accepted cast scope invalidates only
     * provenance, never the existing native/EF damage ownership. */
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onUnscopedNativeMotion(BladeMotionEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) return;
        UUID id = player.getUUID();
        Active active = ACTIVE.get(id);
        if (active != null && !Objects.equals(CastScope.current(), active.context())) {
            if (ACTIVE.replace(id, active, active.withoutAnchor(active.neutralAt()))) {
                stopBody(player, active);
                cancelAddon(player, active);
            }
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()
                || !(event.player instanceof ServerPlayer player)) return;
        UUID id = player.getUUID();
        long now = player.level().getGameTime();
        DemoBlades.cleanup(player);
        Press press = PRESSES.get(id);
        if (press != null) {
            var patch = (ServerPlayerPatch) EpicFightCapabilities.getPlayerPatch(player);
            if (press.blade() != player.getMainHandItem()
                    || !CombatOwnership.isManagedSword(player) || !canMaintain(player, patch)) {
                LogUtils.getLogger().info("SA charge canceled for {} at age {}: changedBlade={}, managed={}, hurt={}, inaction={}",
                        player.getUUID(), now - press.tick(), press.blade() != player.getMainHandItem(),
                        CombatOwnership.isManagedSword(player), patch != null && patch.getEntityState().hurt(),
                        patch != null && patch.getEntityState().inaction());
                String reason = press.blade() != player.getMainHandItem() ? "changed_blade"
                        : patch == null ? "missing_patch"
                        : patch.getEntityState().hurt() ? "hurt"
                        : CombatOwnership.isGuardActive(patch) ? "guard"
                        : !CombatOwnership.isManagedSword(player) ? "left_managed_mode" : "incompatible_action";
                cancelCharge(player, reason);
                if (patch != null && patch.isHoldingSkill(ESBladeSkills.SLASH_ART)) patch.resetHolding();
            } else {
                int age = (int)Math.min(Integer.MAX_VALUE, now - press.tick);
                int stage = ESChargeStages.stage(age, press.fullChargeTicks, press.drive, press.extendedDrive);
                boolean changed = advanceStage(player, press, stage);
                if (changed) {
                    LogUtils.getLogger().info("SA charge {} unlocked stage {} at {}", press.id, stage, age);
                }
                if (changed || age % 20 == 0) {
                    ESArtsNetwork.broadcastCharge(player, snapshot(player, press,
                            stage == 3 ? ChargePhase.HOLDING : ChargePhase.CHARGING));
                }
                if (!player.isPassenger()) player.setSprinting(false);
            }
        }
        PendingRelease pending = RELEASES.get(id);
        if (pending != null && now > pending.tick() && RELEASES.remove(id, pending)) {
            completeRelease(player, pending.press(), pending.tick());
        }
        Active active = ACTIVE.get(id);
        if (active == null) return;
        if (now - active.tick() > MAX_ART_TICKS || active.blade() != player.getMainHandItem()
                || !CombatOwnership.isManagedSword(player)) {
            if (ACTIVE.remove(id, active)) {
                stopBody(player, active);
                cancelAddon(player, active);
            }
            return;
        }
        if (active.stage() != null && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch
                && ESNativeArtMotions.owns(patch, active.stage())
                && (!canPresent(player, patch) || !active.matches(player,
                        active.blade().getCapability(ItemSlashBlade.BLADESTATE).orElse(null)))) {
            // A hurt, guard or other action interrupts only this display lane.
            // Native entities and already accepted addon effects keep their own lifetimes.
            ESNativeArtMotions.stop(patch, active.stage());
        }
        // Only the legacy attack clips need the 40-tick no-double-hit guard.
        // A completed body score can return to idle after the scheduler grace tick.
        if (active.stage() == null && now - active.tick() <= 40) return;
        var state = active.blade().getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null || !Objects.equals(active.context().art(), state.getSlashArtsKey())) {
            if (ACTIVE.remove(id, active)) cancelAddon(player, active);
            return;
        }
        if (ComboStateRegistry.NONE.getId().equals(state.getComboSeq())) {
            if (active.neutralAt() < 0) {
                // A native scheduler can commit a follow-up at ServerTick.END,
                // after this PlayerTick.END observed NONE. Preserve only the
                // callback window, not paid provenance or an explicit plan.
                if (ACTIVE.replace(id, active, active.withoutAnchor(now))) cancelAddon(player, active);
            } else if (now > active.neutralAt()) {
                if (ACTIVE.remove(id, active)) cancelAddon(player, active);
            }
        } else if (active.neutralAt() >= 0) {
            // Do not attach the prior paid CastContext to this unscoped phase.
            ACTIVE.replace(id, active, active.withoutAnchor(-1));
        }
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void onHurt(net.minecraftforge.event.entity.living.LivingHurtEvent event) {
        if (event.getAmount() > 0 && event.getEntity() instanceof ServerPlayer player) {
            DemoBlades.interrupt(player);
            stopBody(player, ACTIVE.get(player.getUUID()));
            cancelAddon(player, ACTIVE.get(player.getUUID()));
            cancelCharge(player, "hurt");
            var patch = EpicFightCapabilities.getPlayerPatch(player);
            if (patch != null && patch.isHoldingSkill(ESBladeSkills.SLASH_ART)) patch.resetHolding();
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        if (event.getEntity() instanceof ServerPlayer player) {
            DemoBlades.interrupt(player);
            cancelCharge(player, "logout");
        }
        ACTIVE.remove(id);
        INPUT_TRACE.remove(id);
        LAST_RELEASE.remove(id);
    }

    @SubscribeEvent
    public static void onTrack(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)
                || !(event.getTarget() instanceof ServerPlayer owner)) return;
        Press press = PRESSES.get(owner.getUUID());
        if (press != null) {
            int age = (int) (owner.level().getGameTime() - press.tick());
            if (age >= 0 && age <= MAX_HOLD_TICKS) {
                ESArtsNetwork.sendCharge(viewer, snapshot(owner, press,
                        press.stage == 3 ? ChargePhase.HOLDING : ChargePhase.CHARGING));
            }
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }
}
