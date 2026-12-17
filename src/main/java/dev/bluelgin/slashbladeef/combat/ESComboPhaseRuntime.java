package dev.bluelgin.slashbladeef.combat;

import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESComboHitConfig;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.event.handler.KnockBackHandler;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Mth;
import net.minecraftforge.event.entity.living.LivingKnockBackEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import org.slf4j.Logger;
import yesman.epicfight.api.animation.AnimationPlayer;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.property.AnimationProperty.AttackPhaseProperty;
import yesman.epicfight.api.utils.AttackResult;
import yesman.epicfight.api.utils.HitEntityList;
import yesman.epicfight.api.utils.math.MathUtils;
import yesman.epicfight.api.utils.math.ValueModifier;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Converts reviewed native melee ATTACK SLOTS into EF-owned collider hits.
 *
 * Clock = original Resharped ComboState callbacks (preserves B/C slot cadence,
 * including two slashes in one tick). Hit authority = EF's calibrated weapon
 * collider + PlayerPatch.attack + EF damage source. The original native
 * EntitySlashEffect is not spawned, so there is no parallel server hit scan.
 *
 * Non-eligible Combos and native SA (Drive, Judgement Cut, etc.) are untouched.
 * An owned strike always stays on the EF path, including misses and failures.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESComboPhaseRuntime {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<UUID> REPORTED_FAILURES = ConcurrentHashMap.newKeySet();
    // Resharped's KnockBackHandler consumes this marker during LivingKnockBackEvent.
    private static final String NATIVE_KNOCKBACK = "knockback_factor";
    // A lingering native SA SlashEffect may hit while the player has moved
    // into a normal EF Combo. Do not reroute THAT projectile's areaAttack.
    private static final ThreadLocal<Integer> IN_NATIVE_EFFECT = new ThreadLocal<>();

    public static void enterNativeEffect() {
        Integer depth = IN_NATIVE_EFFECT.get();
        IN_NATIVE_EFFECT.set(depth == null ? 1 : depth + 1);
    }

    public static void exitNativeEffect() {
        Integer depth = IN_NATIVE_EFFECT.get();
        if (depth == null || depth <= 1) IN_NATIVE_EFFECT.remove();
        else IN_NATIVE_EFFECT.set(depth - 1);
    }

    private static boolean insideNativeEffect() {
        Integer depth = IN_NATIVE_EFFECT.get();
        return depth != null && depth > 0;
    }

    private record Timeline(ServerPlayer player, ResourceLocation combo, int tick) {}
    private static final ThreadLocal<Timeline> CURRENT = new ThreadLocal<>();

    /** Wrap one selected native callback, including restoration on nested events
     * and exceptions. No callback is run here or synthesized from a plan. */
    public static Consumer<LivingEntity> withTimeline(ServerPlayer player, int tick,
                                                       Consumer<LivingEntity> callback) {
        ResourceLocation id = combo(player);
        if (ESComboPhasePlan.slots(id).isEmpty() || !ESComboFallbackRuntime.isNativeCallbackAllowed(player))
            return callback;
        return entity -> {
            if (entity != player) {
                callback.accept(entity);
                return;
            }
            Timeline previous = CURRENT.get();
            CURRENT.set(new Timeline(player, id, tick));
            try {
                callback.accept(entity);
            } finally {
                if (previous == null) CURRENT.remove();
                else CURRENT.set(previous);
            }
        };
    }

    static int nativeTick(ServerPlayer player, ResourceLocation combo) {
        Timeline active = CURRENT.get();
        return active != null && player == active.player() && active.combo().equals(combo)
                ? active.tick() : -1;
    }

    // Exact original melee paths whose old slash entities are cosmetic in ES.
    // Aerial cleave also calls AttackManager.areaAttack directly each 2 ticks;
    // that path is handled in ESComboPhaseHitMixin via this same EF collider.
    // Do NOT add arbitrary SA IDs or unknown addon Combo IDs here.
    private static final Set<String> CONVERTED = Set.of(
            "combo_c", "combo_a3", "combo_a4", "combo_a4_ex", "combo_a5ex",
            "combo_b1", "combo_b1_end", "combo_b_end", "combo_b2", "combo_b3",
            "combo_b4", "combo_b5", "combo_b6", "combo_b7",
            "aerial_rave_a1", "aerial_rave_a2", "aerial_rave_a3",
            "aerial_rave_b3", "aerial_rave_b4",
            "upperslash", "aerial_cleave", "aerial_cleave_loop",
            "aerial_cleave_landing"
    );

    private ESComboPhaseRuntime() {}

    public static boolean canRoute(LivingEntity user) {
        if (!(user instanceof ServerPlayer player) || !ESComboHitConfig.enabled()
                || insideNativeEffect() || !CombatOwnership.isManagedSword(player)
                || ESArtsRuntime.isNativeArtActive(player)
                || ESRapidSlashRuntime.visualOnly(player)
                || !ESComboFallbackRuntime.isNativeCallbackAllowed(player)) return false;

        ResourceLocation combo = combo(player);
        return combo != null && "slashblade".equals(combo.getNamespace())
                && CONVERTED.contains(combo.getPath())
                && ESComboCatalog.role(combo) == ESComboCatalog.Role.NATIVE_COMPLEX
                && hitMotion(player, combo) != null
                && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch;
    }

    public static boolean isAerialCleave(LivingEntity user) {
        if (!canRoute(user) || !(user instanceof ServerPlayer player)) return false;
        ResourceLocation combo = combo(player);
        return combo != null && (combo.getPath().equals("aerial_cleave")
                || combo.getPath().equals("aerial_cleave_loop")
                || combo.getPath().equals("aerial_cleave_landing"));
    }

    private static ResourceLocation combo(ServerPlayer player) {
        return player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getComboSeq()).orElse(null);
    }

    private static AnimationAccessor<? extends AttackAnimation> hitMotion(ServerPlayer player, ResourceLocation combo) {
        if (combo == null) return null;
        var air = ESAirMotions.hitMotion(player, combo);
        if (air != null) return air;
        // These native states keep their meteor hit slots after the sole visible downstroke.
        return switch (combo.getPath()) {
            case "aerial_cleave_loop", "aerial_cleave_landing" -> ESBladeMotions.Motion.AERIAL_CLEAVE_HIT_POSE.animation;
            default -> EpicSlashBladeComboMap.resolve(player, combo);
        };
    }

    public static boolean routeSlash(EntitySlashEffect slash) {
        if (!(slash.getShooter() instanceof ServerPlayer player)) return false;
        ResourceLocation combo = combo(player);
        if (routeStrike(player, (float) slash.getDamage(), slash.getKnockBack().action, null, slash) == null)
            return false;
        ESArtsNetwork.broadcastVisualSlash(player, ESArtsNetwork.snapshotVisualSlash(slash, combo));
        return true;
    }

    /** Null delegates an unowned strike to Resharped. An empty result is an EF miss. */
    public static List<Entity> routeStrike(LivingEntity attacker, float damageMultiplier,
            Consumer<LivingEntity> beforeHit, List<Entity> excluded) {
        return routeStrike(attacker, damageMultiplier, beforeHit, excluded, null);
    }

    private static List<Entity> routeStrike(LivingEntity attacker, float damageMultiplier,
            Consumer<LivingEntity> beforeHit, List<Entity> excluded, EntitySlashEffect slash) {
        if (!canRoute(attacker) || !(attacker instanceof ServerPlayer player)) return null;
        try {
            return hitWithEfCollider(player, damageMultiplier, beforeHit, excluded, slash);
        } catch (RuntimeException exception) {
            if (REPORTED_FAILURES.add(player.getUUID())) {
                LOGGER.error("ES EF phased hit failed for player {} Combo {}",
                        player.getGameProfile().getName(), combo(player), exception);
            }
            // The EF attempt may already have hit a target. Consuming the
            // slot prevents replaying any of its damage through Resharped.
            return List.of();
        }
    }

    private static List<Entity> hitWithEfCollider(ServerPlayer player, float damageMultiplier,
            Consumer<LivingEntity> beforeHit, List<Entity> excluded, EntitySlashEffect slash) {
        if (!(damageMultiplier > 0.0F) || damageMultiplier > 16.0F) return List.of();
        ResourceLocation combo = combo(player);
        var accessor = hitMotion(player, combo);
        ServerPlayerPatch patch = (ServerPlayerPatch) EpicFightCapabilities.getPlayerPatch(player);
        if (accessor == null || patch == null) return List.of();

        AttackAnimation animation = accessor.get();
        AnimationPlayer playback = patch.getAnimator().getPlayerFor(accessor);

        // The native Combo clock and selected EF animation may have different
        // lengths. Pick the EF animation's REAL contact phase, rather than
        // treating the native tick index as EF animation seconds.
        float clipEnd = animation.getAnimationClip().getClipTime();
        if (!Float.isFinite(clipEnd) || clipEnd <= 0.0F) return List.of();
        float elapsed = playback != null && accessor.equals(playback.getRealAnimation())
                ? playback.getElapsedTime() : 0.0F;
        if (!Float.isFinite(elapsed)) elapsed = 0.0F;
        elapsed = ESAirMotions.sampleTime(player, combo, accessor, elapsed);
        int exact = -1;
        if (slash != null && ESGroundMotions.isTimed(animation)) {
            exact = ESComboPhasePlan.phaseIndex(combo.getPath(), nativeTick(player, combo), slash.getMute());
            // A callback outside this clock must not be silently mapped to
            // another native strike or replayed in a later contact window.
            if (exact < 0) return null; // unrelated/add-on emission; no EF attempt was made
            if (exact >= animation.phases.length) return List.of();
        }
        // .65 EntitySlashEffect applies its native critical multiplier before
        // areaAttack. Preserve the event-adjusted flag once, not on direct areas.
        if (slash != null && (ESGroundMotions.isTimed(animation) || ESAirMotions.isTimed(animation))
                && slash.getIsCritical()) damageMultiplier *= 1.1F;
        AttackAnimation.Phase phase = exact >= 0 ? animation.phases[exact] : animation.getPhaseByTime(elapsed);
        if (exact >= 0) {
            if (!hasContactWindow(phase, clipEnd)) return List.of();
            elapsed = phase.contact;
        }
        if (!hasContactWindow(phase, clipEnd)) {
            // Late native slots can outlast the action or land in a recovery-only EF phase.
            for (AttackAnimation.Phase candidate : animation.phases) {
                if (hasContactWindow(candidate, clipEnd)) phase = candidate;
            }
            if (!hasContactWindow(phase, clipEnd)) return List.of();
        }

        // Keep samples inside the baked clip, even after playback has ended.
        float from = Math.max(0.0F, phase.preDelay);
        float to = Math.min(clipEnd, phase.contact);
        float sampled = Mth.clamp(elapsed, Math.min(to, from + 0.01F), to);
        float previous = Math.max(from, sampled - 0.075F);
        if (sampled - previous < 0.001F) {
            sampled = Math.min(to, from + 0.06F);
            previous = from;
        }
        if (sampled <= previous) return List.of();

        // EF's own pose-driven hitbox, with the same model-specific collider
        // matching used by AttackAnimation. No native areaAttack geometry.
        float speed = animation.getPlaySpeed(patch, animation);
        if (!Float.isFinite(speed) || speed <= 0.0F) speed = 1.0F;
        List<Entity> candidates = phase.getCollidingEntities(
                patch, animation, previous, sampled, speed);
        HitEntityList sorted = new HitEntityList(patch, candidates,
                phase.getProperty(AttackPhaseProperty.HIT_PRIORITY)
                        .orElse(HitEntityList.Priority.DISTANCE));
        List<Entity> successful = new ArrayList<>();
        int maxTargets = Math.max(1, patch.getMaxStrikes(phase.hand));
        while (successful.size() < maxTargets && sorted.next()) {
            Entity target = sorted.getEntity();
            LivingEntity actual = animation.getTrueEntity(target);
            if (actual == null || !actual.isAlive() || patch.isTargetInvulnerable(target)
                    || !target.isPickable() || (excluded != null
                    && (excluded.contains(target) || excluded.contains(actual)))) continue;

            AABB bounds = target.getBoundingBox();
            double viewDistance = target.position().distanceTo(player.getEyePosition())
                    + bounds.getCenter().distanceTo(new net.minecraft.world.phys.Vec3(
                            bounds.maxX, bounds.maxY, bounds.maxZ));
            if (!MathUtils.canBeSeen(target, player, viewDistance)) continue;

            // Preserve EF damage/attribute/magic-enchantment context. Native
            // per-slash comboRatio keeps B rapid slots proportional to source.
            var damage = animation.getEpicFightDamageSource(patch, target, phase)
                    .attachDamageModifier(ValueModifier.multiplier(damageMultiplier));

            int priorIFrames = target.invulnerableTime;
            var persistentData = actual.getPersistentData();
            Tag priorKnockback = persistentData.get(NATIVE_KNOCKBACK);
            Vec3 priorVelocity = actual.getDeltaMovement();
            AttackResult result;
            try {
                // Toss, meteor and smash are consumed by Resharped's normal knockback event.
                beforeHit.accept(actual);
                Tag strikeKnockback = persistentData.get(NATIVE_KNOCKBACK);
                target.invulnerableTime = 0;
                var strikeHand = phase.hand;
                result = MomentumScoring.melee(player, actual, false, () -> patch.attack(damage, target, strikeHand));
                if (result.resultType.dealtDamage() && actual.isAlive() && strikeKnockback != null
                        && strikeKnockback != priorKnockback
                        && persistentData.get(NATIVE_KNOCKBACK) == strikeKnockback) {
                    applyPendingKnockback(actual, priorVelocity);
                }
            } finally {
                target.invulnerableTime = priorIFrames;
                // A blocked or immune target may never fire a knockback event.
                if (priorKnockback == null) persistentData.remove(NATIVE_KNOCKBACK);
                else persistentData.put(NATIVE_KNOCKBACK, priorKnockback);
            }
            if (result.resultType.shouldCount()) successful.add(target);
        }
        return successful;
    }

    private static boolean hasContactWindow(AttackAnimation.Phase phase, float clipEnd) {
        return phase != null && phase.colliders.length > 0
                && Math.min(clipEnd, phase.contact) > Math.max(0.0F, phase.preDelay);
    }

    private static void applyPendingKnockback(LivingEntity target, Vec3 priorVelocity) {
        // EF can cancel the vanilla knockback event before Resharped sees it.
        // Consume the pending effect once after a successful hit, preserving native resistance.
        var response = new LivingKnockBackEvent(target, 1.0F, 0.0D, 0.0D);
        KnockBackHandler.onLivingKnockBack(response);
        if (!response.isCanceled() && response.getStrength() != 1.0F) {
            Vec3 velocity = target.getDeltaMovement();
            Vec3 impulse = velocity.subtract(priorVelocity).scale(response.getStrength());
            target.setDeltaMovement(priorVelocity.x + impulse.x, velocity.y, priorVelocity.z + impulse.z);
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) REPORTED_FAILURES.remove(player.getUUID());
    }
}
