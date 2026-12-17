package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.BladeMomentumConfig;
import dev.bluelgin.slashbladeef.combat.ability.CastScope;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.world.damagesource.EpicFightDamageSource;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MomentumScoring {
    private static final Map<ServerPlayer, Combat> COMBAT = new WeakHashMap<>();
    private static final int MAX_MELEE_PROVENANCE_TICKS = 160;
    private static final int BASIS_POINTS_PER_PERCENT = 100;
    private static long actionSequence;
    private static final ThreadLocal<Melee> MELEE = new ThreadLocal<>();

    private record Melee(LivingEntity attacker, Entity target, boolean nativeFallback) {}
    private record Hit(long tick, DamageSource source) {}

    private static final class Combat {
        final Map<LivingEntity, Hit> targets = new HashMap<>();
        final Map<LivingEntity, Hit> lethalCandidates = new HashMap<>();
        final Map<LivingEntity, Hit> parries = new HashMap<>();
        ItemStack blade;
        AssetAccessor<?> animation;
        long began;
        int actionGainBasisPoints;
        long action;
        boolean feedbackSent;
        boolean finisher;
        ResourceLocation combo;
    }

    private MomentumScoring() {}

    static void clear(ServerPlayer player) {
        endMelee(player, COMBAT.remove(player));
    }

    /**
     * Ends the bridge's confirmed melee provenance window. This is a
     * conservative lifecycle boundary, not the animation's exact cancel frame.
     */
    private static void endMelee(ServerPlayer player, Combat combat) {
        if (combat == null || combat.blade == null) return;
        long action = combat.action;
        combat.blade = null;
        combat.animation = null;
        combat.lethalCandidates.clear();
        CombatFlowSignal.emit(player, CombatFlowSignal.Kind.ATTACK_ENDED, action, 0);
    }

    static void begin(ServerPlayer player, ResourceLocation combo, AssetAccessor<?> animation) {
        Combat combat = COMBAT.computeIfAbsent(player, ignored -> new Combat());
        endMelee(player, combat);
        var role = ESComboCatalog.role(combo);
        if (animation == null || role == ESComboCatalog.Role.NATIVE_ART) return;
        if (combo != null && (combo.getPath().startsWith("rapid_slash")
                || combo.getPath().startsWith("rising_star"))) return;
        combat.blade = player.getMainHandItem();
        combat.animation = animation;
        combat.combo = combo;
        combat.began = BladeMomentum.clock(player);
        combat.actionGainBasisPoints = 0;
        combat.action = ++actionSequence;
        combat.feedbackSent = false;
        combat.finisher = combo != null && "combo_a3".equals(combo.getPath());
    }

    /** The server accepted this exact blade and opening clip. The native
     * graph may already be in its passive tail, so use the committed combo. */
    static boolean ownsOpening(ServerPlayer player, AssetAccessor<?> motion, ESGroundScore opening) {
        Combat combat = COMBAT.get(player);
        return opening.opens() && combat != null && combat.blade == player.getMainHandItem()
                && motion != null && motion.equals(combat.animation) && combat.combo != null
                && "slashblade".equals(combat.combo.getNamespace()) && opening.path.equals(combat.combo.getPath())
                && player.isAlive() && !player.isPassenger() && CombatOwnership.isManagedSword(player);
    }

    public static <T> T melee(LivingEntity attacker, Entity target, boolean nativeFallback, Supplier<T> attack) {
        Melee prior = MELEE.get();
        MELEE.set(new Melee(attacker, target, nativeFallback));
        try {
            return attack.get();
        } finally {
            if (prior == null) MELEE.remove();
            else MELEE.set(prior);
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        Combat combat = COMBAT.get(player);
        if (combat != null && combat.blade != null
                && (!player.isAlive() || combat.blade != player.getMainHandItem()
                || !CombatOwnership.isManagedSword(player)
                || BladeMomentum.clock(player) - combat.began > MAX_MELEE_PROVENANCE_TICKS)) {
            endMelee(player, combat);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDamage(LivingDamageEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)
                || event.getSource().getDirectEntity() != player || !(event.getAmount() > 0)
                || !validTarget(player, event.getEntity()) || !CombatOwnership.isManagedSword(player)
                || CastScope.current() != null || ESArtsRuntime.isNativeArtActive(player)
                || ESRapidSlashRuntime.visualOnly(player)) return;
        Combat combat = COMBAT.get(player);
        long now = BladeMomentum.clock(player);
        if (combat == null || combat.blade != player.getMainHandItem() || now - combat.began > MAX_MELEE_PROVENANCE_TICKS) return;
        Melee strike = MELEE.get();
        // Timed B/C and Aerial Cleave phases can sample a different EF motion
        // than the initial attack. Their existing collider provides explicit provenance.
        boolean scopedHit = strike != null && strike.attacker() == player && strike.target() == event.getEntity()
                && (!strike.nativeFallback() || ESComboFallbackRuntime.isNativeCallbackAllowed(player));
        if (!scopedHit && (!(event.getSource() instanceof EpicFightDamageSource source)
                || !source.getAnimation().equals(combat.animation))) return;

        if (!combat.feedbackSent && combat.animation instanceof yesman.epicfight.api.animation.AnimationManager.AnimationAccessor<?> accessor
                && ESBasicSwordMotions.isCurrent(yesman.epicfight.world.capabilities.EpicFightCapabilities.getPlayerPatch(player), accessor.id())) {
            combat.feedbackSent = true;
            var target = event.getEntity();
            var patch = yesman.epicfight.world.capabilities.EpicFightCapabilities.getPlayerPatch(player);
            int stage = ESBasicSwordMotions.presentationStage(patch);
            boolean forged = dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.forgedContactServer()
                    && stage > 0 && stage <= 3 && combat.combo != null
                    && ("combo_a" + stage).equals(combat.combo.getPath());
            long tick = player.level().getGameTime();
            ESArtsNetwork.sendImpact(player, new ESArtsNetwork.Impact(combat.action, tick, accessor.id(),
                    combat.finisher, forged, target.getX(), target.getY() + target.getBbHeight() * .55, target.getZ()));
            if (forged) {
                var box = target.getBoundingBox();
                var center = box.getCenter();
                var toward = new net.minecraft.world.phys.Vec3(player.getX() - center.x, 0,
                        player.getZ() - center.z).normalize();
                if (toward.lengthSqr() < 1e-6) toward = net.minecraft.world.phys.Vec3.directionFromRotation(0, player.getYRot()).reverse();
                double radius = 1.0 / Math.max(Math.abs(toward.x) / Math.max(.01, box.getXsize() * .5),
                        Math.abs(toward.z) / Math.max(.01, box.getZsize() * .5));
                var at = center.add(toward.scale(radius + .025)).add(0, box.getYsize() * .06, 0);
                ESArtsNetwork.broadcastForgedContact(player, new ESArtsNetwork.ForgedContact(combat.action, tick,
                        stage, at.x, at.y, at.z, (float)toward.x, (float)toward.z));
            }
        }

        combat.lethalCandidates.values().removeIf(hit -> now > hit.tick());
        if (event.getAmount() >= event.getEntity().getHealth()) {
            combat.lethalCandidates.put(event.getEntity(), new Hit(now, event.getSource()));
        }
        int cooldown = Math.max(1, BladeMomentumConfig.POINT_TARGET_TICKS.get());
        combat.targets.values().removeIf(hit -> now - hit.tick() >= cooldown);
        Hit prior = combat.targets.get(event.getEntity());
        if (prior != null) return;
        combat.targets.put(event.getEntity(), new Hit(now, event.getSource()));
        awardMelee(player, combat, BladeMomentumConfig.rankHit(BladeMomentum.rank(player)));
        CombatFlowSignal.emit(player, CombatFlowSignal.Kind.MELEE_HIT, combat.action, 0);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onKill(LivingDeathEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)
                || !validTarget(player, event.getEntity())) return;
        Combat combat = COMBAT.get(player);
        if (combat == null) return;
        Hit hit = combat.lethalCandidates.remove(event.getEntity());
        if (hit != null && hit.tick() == BladeMomentum.clock(player) && hit.source() == event.getSource()) {
            awardMelee(player, combat, BladeMomentumConfig.POINT_KILL.get());
        }
    }

    private static void awardMelee(ServerPlayer player, Combat combat, int percent) {
        int unused = Math.max(0, BladeMomentumConfig.POINT_ACTION_LIMIT.get() * BASIS_POINTS_PER_PERCENT
                - combat.actionGainBasisPoints);
        int offered = Math.min(percent * BASIS_POINTS_PER_PERCENT, unused);
        double admitted = BladeMomentum.gain(player, offered / (double) BASIS_POINTS_PER_PERCENT);
        combat.actionGainBasisPoints += (int) Math.round(admitted * BASIS_POINTS_PER_PERCENT);
    }

    public static void parry(ServerPlayer player, DamageSource source) {
        if (!CombatOwnership.isManagedSword(player)
                || !(source.getEntity() instanceof LivingEntity attacker) || !validTarget(player, attacker)) return;
        Combat combat = COMBAT.computeIfAbsent(player, ignored -> new Combat());
        long now = BladeMomentum.clock(player);
        combat.parries.values().removeIf(hit -> now - hit.tick() >= Math.max(1, BladeMomentumConfig.POINT_TARGET_TICKS.get()));
        if (combat.parries.putIfAbsent(attacker, new Hit(now, source)) == null) {
            BladeMomentum.gain(player, BladeMomentumConfig.POINT_PARRY.get());
            long parry = ++actionSequence;
            CombatFlowSignal.emit(player, CombatFlowSignal.Kind.PERFECT_PARRY, parry, 0);
            // Eligibility only: not a granted counter, timing promise or cast.
            CombatFlowSignal.emit(player, CombatFlowSignal.Kind.COUNTER_WINDOW, parry, 0);
        }
    }

    private static boolean validTarget(ServerPlayer player, LivingEntity target) {
        return target != player && !target.isAlliedTo(player)
                && !(target instanceof net.minecraft.world.entity.decoration.ArmorStand)
                && !target.isSpectator() && !target.isInvulnerable();
    }
}
