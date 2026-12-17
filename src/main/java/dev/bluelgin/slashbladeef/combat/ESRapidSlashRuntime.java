package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.BladeMomentumConfig;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import dev.bluelgin.slashbladeef.combat.ESRapidMotions.Beat;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.capability.concentrationrank.ConcentrationRankCapabilityProvider;
import mods.flammpfeil.slashblade.util.InputCommand;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.api.animation.AnimationPlayer;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.utils.AttackResult;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.damagesource.EpicFightDamageSource;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Rapid/Rising retain ESB's input, stamina and authoritative EF hit route.
 * The reviewed old Rapid/Rising callbacks supply movement and visual slashes.
 * For BATTOJUTSU_DASH, EF already owns root motion and presentation, so
 * do not also run the old Rapid tick or publish its detached slash overlay.
 * The native hold callback is never admitted (it performs direct area hits).
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESRapidSlashRuntime {
    private static final int MAX_SESSION_TICKS = 100;
    private static final ResourceLocation RAPID = new ResourceLocation("slashblade", "rapid_slash");
    private static final ResourceLocation RAPID_END = new ResourceLocation("slashblade", "rapid_slash_end");
    private static final ResourceLocation RISING = new ResourceLocation("slashblade", "rising_star");
    private static final ResourceLocation RISING_END = new ResourceLocation("slashblade", "rising_star_end");
    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final ThreadLocal<DashReceipt> DASH_RECEIPT = new ThreadLocal<>();

    static final class Session {
        final ItemStack blade;
        final long started;
        final boolean nativeBatto;
        final boolean paidDamageGate;
        final AnimationAccessor<? extends AttackAnimation> dash;
        boolean admitted;
        boolean releasedRight;
        // Non-null only for a confirmed ESB body, never a stock/overridden skill.
        Beat stage;
        boolean rising;
        boolean pendingRising;
        boolean rapidVisualSent;
        boolean risingVisualSent;
        ESArtsNetwork.VisualSlash pendingVisual;
        Session(ItemStack blade, long started, boolean nativeBatto, boolean paidDamageGate,
                AnimationAccessor<? extends AttackAnimation> dash) {
            this.blade = blade;
            this.started = started;
            this.nativeBatto = nativeBatto;
            this.paidDamageGate = paidDamageGate;
            this.dash = dash;
        }
    }

    private static final class DashReceipt {
        final ServerPlayer owner;
        final LivingEntity target;
        final EpicFightDamageSource source;
        LivingDamageEvent damage;

        DashReceipt(ServerPlayer owner, LivingEntity target, EpicFightDamageSource source) {
            this.owner = owner;
            this.target = target;
            this.source = source;
        }
    }

    private ESRapidSlashRuntime() {}

    /**
     * EF stores stamina in SynchedEntityData. Use the pinned STAMINA path's
     * armor-adjusted cost, synced setter and regeneration reset; these two
     * native input branches are not registered EF SkillContainers.
     */
    static StaminaPayment reserveStamina(ServerPlayer player, ServerPlayerPatch patch, float baseCost) {
        if (!player.isAlive() || !CombatOwnership.isManagedSword(player)) return null;
        float cost = player.isCreative() ? 0.0F : patch.getModifiedStaminaConsume(baseCost);
        if (!Float.isFinite(cost) || cost < 0 || !patch.hasStamina(cost)) return null;
        if (cost > 0) patch.setStamina(patch.getStamina() - cost);
        return new StaminaPayment(patch, cost);
    }

    static final class StaminaPayment implements AutoCloseable {
        private final ServerPlayerPatch patch;
        private final float cost;
        private boolean settled;

        private StaminaPayment(ServerPlayerPatch patch, float cost) {
            this.patch = patch;
            this.cost = cost;
        }

        void commit() {
            if (settled) return;
            settled = true;
            if (cost > 0) patch.resetActionTick();
        }

        @Override
        public void close() {
            if (settled) return;
            settled = true;
            if (cost > 0) patch.setStamina(patch.getStamina() + cost);
        }
    }

    public static void beginRapid(ServerPlayer player, boolean nativeBatto) {
        beginRapid(player, nativeBatto, EpicSlashBladeComboMap.resolve(player, RAPID));
    }

    static Session beginRapid(ServerPlayer player, boolean nativeBatto,
                              AnimationAccessor<? extends AttackAnimation> animation) {
        boolean full = ESCoreMotionConfig.fullNativeActionsEnabled();
        Session session = new Session(player.getMainHandItem(), player.level().getGameTime(),
                nativeBatto, full, animation);
        if (!nativeBatto && full && !ESAnimationProfiles.hasOverride(player, RAPID)) session.stage = Beat.DASH;
        SESSIONS.put(player.getUUID(), session);
        return session;
    }

    static boolean isCurrent(ServerPlayer player, Session session) {
        return SESSIONS.get(player.getUUID()) == session;
    }

    static void releaseRight(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.paidDamageGate) {
            session.releasedRight = true;
            session.pendingRising = false;
        }
    }

    static boolean canRepeat(ServerPlayer player, ServerPlayerPatch patch) {
        Session session = valid(player);
        return session != null && session.stage == Beat.DASH && !session.pendingRising && !session.rising
                && player.onGround() && RAPID.equals(combo(player)) && Beat.DASH.pastContact(patch)
                && patch.getEntityState().canUseSkill() && !ESAnimationProfiles.hasOverride(player, RAPID);
    }

    /** A second paid dash is legal only if Resharped itself selected the
     * powered quick turn on a new right-click edge. Never simulate its timeout. */
    static void repeat(ServerPlayer player, ServerPlayerPatch patch) {
        if (!canRepeat(player, patch) || Beat.QUICK.body == null || !Beat.QUICK.body.isPresent()) return;
        var blade = player.getMainHandItem();
        var state = blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) return;
        try (var payment = reserveStamina(player, patch, BladeMomentumConfig.RAPID_STAMINA.get())) {
            if (payment == null) return;
            state.updateComboSeq(player, Beat.QUICK.id);
            if (!Beat.QUICK.id.equals(state.getComboSeq()) || player.getMainHandItem() != blade
                    || !CombatOwnership.isManagedSword(player)) return;
            payment.commit();
            Session repeat = new Session(blade, player.level().getGameTime(), false, true, Beat.DASH.cut);
            repeat.admitted = true;
            repeat.stage = Beat.QUICK;
            SESSIONS.put(player.getUUID(), repeat);
            patch.playAnimationSynchronized(Beat.QUICK.body, 0F);
        }
    }

    private static boolean lostBody(ServerPlayer player, ServerPlayerPatch patch) {
        return !ESCoreMotionConfig.fullNativeActionsEnabled() || player.isPassenger()
                || patch.getEntityState().hurt() || patch.getEntityState().knockDown()
                || CombatOwnership.isGuardActive(patch) || ESArtsRuntime.isNativeArtActive(player);
    }

    /** A replaced action cannot schedule a delayed dash, launch or cosmetic tail. */
    private static boolean advanceBody(ServerPlayer player, Session session) {
        if (valid(player) != session
                || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                || lostBody(player, patch) || !session.stage.playing(patch)) return false;
        ResourceLocation observed = combo(player);
        if (session.stage.id.equals(observed)) return true;
        Beat next = switch (session.stage) {
            case QUICK -> Beat.DASH;
            case DASH -> Beat.BRAKE;
            case BRAKE -> Beat.RETURN;
            case RISE -> Beat.FLOAT;
            default -> null;
        };
        if (next == null || !next.id.equals(observed) || next.motion() == null
                || !next.motion().isPresent() || ESAnimationProfiles.hasOverride(player, next.id)) return false;
        session.stage = next;
        session.pendingRising = false;
        patch.playAnimationSynchronized(next.motion(), 0F);
        return true;
    }

    public static void clear(ServerPlayer player) {
        Session session = SESSIONS.remove(player.getUUID());
        if (session != null && session.nativeBatto && !session.rising
                && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch
                && nativeBattoPlayback(patch) != null) {
            patch.stopPlaying(Animations.BATTOJUTSU_DASH);
        }
    }

    private static AnimationPlayer nativeBattoPlayback(LivingEntityPatch<?> patch) {
        var playback = patch.getAnimator().getPlayer(Animations.BATTOJUTSU_DASH).orElse(null);
        return playback != null && Animations.BATTOJUTSU_DASH.equals(playback.getRealAnimation()) ? playback : null;
    }

    // Resharped's wind-down begins before the longer EF dash contact. Keep only
    // this known native exit on the same admitted cast; unrelated actions still cancel.
    private static boolean rapidState(Session session, ResourceLocation combo) {
        return RAPID.equals(combo) || (session.nativeBatto && RAPID_END.equals(combo));
    }

    /** Do not hit with a swapped item or a cancelled ESB-issued dash. Never gate a native EF cast. */
    public static boolean suppressCancelledBatto(LivingEntityPatch<?> patch, AttackAnimation attack) {
        if (!(patch.getOriginal() instanceof ServerPlayer player)) return false;
        var motion = attack.getAccessor();
        if (motion != null && (motion.equals(Beat.DASH.cut) || motion.equals(Beat.RISE.cut))) {
            Session action = valid(player);
            return action == null || action.stage == null || !motion.equals(action.stage.cut)
                    || !action.stage.id.equals(combo(player))
                    || !(patch instanceof ServerPlayerPatch server) || lostBody(player, server);
        }
        if (!Animations.BATTOJUTSU_DASH.equals(motion)) return false;
        Session session = SESSIONS.get(player.getUUID());
        return session != null && session.nativeBatto
                && (session.rising || valid(player) != session || !rapidState(session, combo(player))
                    || ESArtsRuntime.isNativeArtActive(player) || patch.getEntityState().hurt());
    }

    private static Session valid(LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || !player.isAlive() || !CombatOwnership.isManagedSword(player)) return null;
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || session.blade != player.getMainHandItem()
                || player.level().getGameTime() - session.started > MAX_SESSION_TICKS) return null;
        return session;
    }

    private static ResourceLocation combo(ServerPlayer player) {
        return player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getComboSeq()).orElse(null);
    }

    /** Permit only reviewed native movement/sound/camera callbacks; not holdAction. */
    public static boolean allowNativeTick(LivingEntity entity) {
        Session session = valid(entity);
        if (session == null || !(entity instanceof ServerPlayer player)) return false;
        ResourceLocation current = combo(player);
        if (session.stage != null) {
            if (!(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                    || lostBody(player, patch)) return false;
            if (session.stage == Beat.QUICK && Beat.QUICK.id.equals(current)) return true;
            if ((session.stage == Beat.BRAKE || session.stage == Beat.RETURN)
                    && Beat.RETURN.id.equals(current)) return true;
        }
        return (!session.nativeBatto && RAPID.equals(current))
                || (session.rising && (RISING.equals(current) || RISING_END.equals(current)));
    }

    /** Rapid click grants its advancement; Rising click supplies the original impulse and VFX. */
    public static boolean allowNativeClick(LivingEntity entity) {
        Session session = valid(entity);
        return session != null && entity instanceof ServerPlayer player
                && (RAPID.equals(combo(player)) || (session.rising && RISING.equals(combo(player))));
    }

    /** Only the ordinary slash entity, never an SA projectile, is converted. */
    public static boolean visualOnly(LivingEntity entity) {
        Session session = valid(entity);
        if (session == null || !(entity instanceof ServerPlayer player)) return false;
        ResourceLocation current = combo(player);
        return RAPID.equals(current) || (session.rising && RISING.equals(current));
    }


    /**
     * Preserve the native slash pose/roll/color, but hold its presentation
     * until EF reports an actual active attack window. The decorative object
     * never enters the world. The latest native slash before the window wins.
     */
    public static void captureNativeVisual(ServerPlayer player,
            mods.flammpfeil.slashblade.entity.EntitySlashEffect slash) {
        Session session = valid(player);
        if (session == null || !visualOnly(player)) return;
        session.pendingVisual = ESArtsNetwork.snapshotVisualSlash(slash, combo(player));
    }

    /** Called at the EF active strike window, not the native combo clock. */
    public static void onEfAttackWindow(LivingEntityPatch<?> patch) {
        if (!(patch.getOriginal() instanceof ServerPlayer player)) return;
        Session session = valid(player);
        if (session == null) return;
        ResourceLocation current = combo(player);
        boolean rising = session.rising && RISING.equals(current);
        if (!rising && (session.nativeBatto || !RAPID.equals(current))) return;
        if (rising ? session.risingVisualSent : session.rapidVisualSent) return;

        ESArtsNetwork.VisualSlash source = session.pendingVisual;
        session.pendingVisual = null;
        if (rising) session.risingVisualSent = true;
        else session.rapidVisualSent = true;

        var vfx = ESAnimationProfiles.tuning(player, current);
        int color = player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getColorCode()).orElse(0xFFFFFF);
        float rank = player.getCapability(ConcentrationRankCapabilityProvider.RANK_POINT)
                .map(value -> value.getRankLevel(player.level().getGameTime())).orElse(0.0F);
        // Visual follows the player's current position/facing at EF contact.
        // Use original slash roll when available; otherwise one reviewed
        // conservative fallback orientation. /es_animation tune is a visual
        // calibration tool, not a modification to collider or blade geometry.
        net.minecraft.world.phys.Vec3 forward = player.getLookAngle();
        double x = player.getX() + forward.x * 0.45;
        double y = player.getY() + player.getEyeHeight() * 0.75;
        double z = player.getZ() + forward.z * 0.45;
        // One detached overlay per strike, regardless of how many times the
        // native Rapid tick tried to create its old EntitySlashEffect.
        ESArtsNetwork.VisualSlash synced = new ESArtsNetwork.VisualSlash(
                current, x, y, z, player.getYRot() + vfx.yaw(), 0,
                (source == null ? (rising ? -57F : -30F) : source.roll()) + vfx.roll(),
                source == null ? 0 : source.offset(),
                source == null ? color : source.color(),
                source == null ? rank : source.rank(),
                source == null ? 1 : source.baseSize(),
                source == null ? 10 : source.lifetime(),
                true, false);
        ESArtsNetwork.broadcastVisualSlash(player, synced);
    }

    public static boolean observesDashDamage(LivingEntityPatch<?> patch) {
        if (DASH_RECEIPT.get() != null) return true; // even nested non-Rapid hits mask the scope
        if (!(patch instanceof ServerPlayerPatch server)) return false;
        Session session = SESSIONS.get(server.getOriginal().getUUID());
        return session != null && session.paidDamageGate;
    }

    /**
     * Observe a single EF strike without changing its result or collider.
     * EF's contact count is not a receipt for damage. A full block or a veto
     * must not launch; a partial block that still loses health can.
     */
    public static AttackResult verifyDashDamage(LivingEntityPatch<?> patch, AttackAnimation animation,
            EpicFightDamageSource source, LivingEntity target, InteractionHand hand, Supplier<AttackResult> attack) {
        DashReceipt previous = DASH_RECEIPT.get();
        // Mask nested, unrelated attack calls even if another dash surrounds them.
        DASH_RECEIPT.remove();
        try {
            if (!(patch instanceof ServerPlayerPatch server) || target == null || !target.isAlive()
                    || hand != InteractionHand.MAIN_HAND) return attack.get();
            ServerPlayer player = server.getOriginal();
            Session session = valid(player);
            if (!canConfirm(session, player, patch, animation) || source == null
                    || !session.dash.equals(source.getAnimation())) return attack.get();

            var receipt = new DashReceipt(player, target, source);
            float health = target.getHealth();
            DASH_RECEIPT.set(receipt);
            AttackResult result = attack.get();
            // Check the event object AFTER Forge finished all listeners. A
            // later same-priority cancellation or a zero-damage mitigation
            // cannot leave an accepted Rising follow-up behind.
            LivingDamageEvent damage = receipt.damage;
            if (damage != null && !damage.isCanceled() && Float.isFinite(damage.getAmount())
                    && damage.getAmount() > 0 && target.getHealth() < health && session == valid(player)
                    && canConfirm(session, player, patch, animation)) session.pendingRising = true;
            return result;
        } finally {
            if (previous == null) DASH_RECEIPT.remove(); else DASH_RECEIPT.set(previous);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onDashDamage(LivingDamageEvent event) {
        var receipt = DASH_RECEIPT.get();
        if (receipt != null && event.getEntity() == receipt.target && event.getSource() == receipt.source
                && event.getSource().getDirectEntity() == receipt.owner
                && event.getSource().getEntity() == receipt.owner) receipt.damage = event;
    }

    private static boolean canConfirm(Session session, ServerPlayer player, LivingEntityPatch<?> patch,
                                      AttackAnimation animation) {
        if (session == null || !session.paidDamageGate || !session.admitted || session.releasedRight
                || session.rising || !rapidState(session, combo(player)) || session.dash == null
                || !session.dash.equals(animation.getAccessor()) || !rightHeld(player)
                || !(patch instanceof ServerPlayerPatch server) || lostBody(player, server)) return false;
        var current = patch.getAnimator().getPlayerFor(session.dash);
        return current != null && session.dash.equals(current.getRealAnimation())
                && (session.stage == null || session.stage == Beat.DASH);
    }

    /** Preserve the old contact rule when the full-native preview was off. */
    public static void onEfConfirmedHit(LivingEntityPatch<?> patch) {
        if (!(patch.getOriginal() instanceof ServerPlayer player)) return;
        Session session = valid(player);
        if (session == null || session.paidDamageGate || session.rising || !rapidState(session, combo(player))
                || patch.getCurrentlyActuallyHitEntities().isEmpty()) return;
        if (session.nativeBatto && nativeBattoPlayback(patch) == null) return;
        if (session.stage != null && (session.stage != Beat.DASH || !Beat.DASH.playing(patch))) return;
        if (!rightHeld(player)) return;
        session.pendingRising = true;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()
                || !(event.player instanceof ServerPlayer player)) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && session.stage != null) {
            if (!advanceBody(player, session)) {
                clear(player);
                return;
            }
            if (session.stage != Beat.DASH) return;
        }
        if (session != null && session.nativeBatto && !session.rising) {
            if (!(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                    || valid(player) != session || !rapidState(session, combo(player))
                    || ESArtsRuntime.isNativeArtActive(player) || patch.getEntityState().hurt()
                    || nativeBattoPlayback(patch) == null) {
                clear(player);
                return;
            }
        }
        if (session != null && session.pendingRising && !session.rising
                && rapidState(session, combo(player)) && valid(player) == session) {
            if (!rightHeld(player) || (session.paidDamageGate && (session.releasedRight
                    || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                    || lostBody(player, patch)))) session.pendingRising = false;
            // The dash strikes over multiple EF ticks. Do not replace it before
            // its last contact sample (also leaves the EF afterimage/trail visible).
            else if (session.stage == Beat.DASH
                    ? Beat.DASH.pastContact(EpicFightCapabilities.getPlayerPatch(player))
                    : !session.nativeBatto || battoContactComplete(player)) {
                session.pendingRising = false;
                tryRising(player, session);
            }
        }
        if (session != null && (!CombatOwnership.isManagedSword(player)
                || session.blade != player.getMainHandItem()
                || player.level().getGameTime() - session.started > MAX_SESSION_TICKS
                || (!rapidState(session, combo(player))
                    && !(session.rising && (RISING.equals(combo(player)) || RISING_END.equals(combo(player))))))) {
            clear(player);
        }
    }

    private static boolean rightHeld(ServerPlayer player) {
        return player.getCapability(CapabilityInputState.INPUT_STATE)
                .map(state -> state.getCommands().contains(InputCommand.R_DOWN)).orElse(false);
    }

    private static boolean battoContactComplete(ServerPlayer player) {
        if (!(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)) return false;
        var playback = nativeBattoPlayback(patch);
        return playback != null && Animations.BATTOJUTSU_DASH.equals(playback.getAnimation())
                && playback.getElapsedTime() >= Animations.BATTOJUTSU_DASH.get().phases[0].contact;
    }

    private static void tryRising(ServerPlayer player, Session session) {
        var animation = EpicSlashBladeComboMap.resolve(player, RISING);
        if (!rightHeld(player) || animation == null
                || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)) return;
        var state = player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) return;
        try (var payment = reserveStamina(player, patch, BladeMomentumConfig.RISING_STAMINA.get())) {
            if (payment == null) return;
            session.rising = true; // native Rising Star click now creates VFX only
            try {
                state.updateComboSeq(player, RISING);
            } finally {
                if (RISING.equals(state.getComboSeq())
                        && ((!session.paidDamageGate && session.stage == null) || valid(player) == session)) payment.commit();
                else session.rising = false;
            }
            if (!session.rising) return;
            session.stage = animation.equals(Beat.RISE.cut) ? Beat.RISE : null;
            if (session.stage == Beat.RISE) player.hurtMarked = true;
            patch.playAnimationSynchronized(animation, 0.0F);
            if (session.nativeBatto && ESDamageAuditRuntime.isAuditing(player)) {
                var attack = animation.get();
                ESDamageAuditRuntime.basicMotion(player, animation.registryName(), false,
                        attack.getPlaySpeed(patch, attack));
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }
}
