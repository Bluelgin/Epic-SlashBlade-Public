package dev.bluelgin.slashbladeef.combat;

import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Opt-in, server-only damage provenance audit. NEVER cancels or changes damage.
 *
 * LivingDamageEvent captures attacks that reached Forge's post-reduction
 * damage event. A scoped source marker distinguishes native Combo melee from
 * an EF hit, and recognizes a native SlashEffect even when that effect calls
 * AttackManager.areaAttack(shooter, ...) and its DamageSource looks like
 * ordinary player melee. Drive/JC are distinguished by direct entity.
 *
 * This is a candidate finder, NOT a double-hit blocker. Native multi-hit and
 * native special arts are recorded but are not automatically called bugs.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESDamageAuditRuntime {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_EVENTS = 128;
    private static final int DUPLICATE_WINDOW_TICKS = 2;
    private static final int MAX_WARNINGS = 6;

    public enum Origin {
        EF_MELEE, NATIVE_COMBO, NATIVE_SLASH_EFFECT,
        SA_SLASH_EFFECT, NATIVE_SA_MELEE, DRIVE, JUDGEMENT_CUT, UNKNOWN
    }
    public enum Scope { NATIVE_COMBO, NATIVE_SLASH_EFFECT }

    public record Hit(long sequence, long tick, UUID targetId, String targetName,
                      String attackerName, ResourceLocation combo, ESComboCatalog.Role role,
                      Origin origin, float damage, String damageType, String directEntity,
                      long crossOwnerMatch) {
        public boolean suspectedCrossOwner() { return crossOwnerMatch > 0; }

        public String summary() {
            return String.format(Locale.ROOT,
                    "#%d t=%d %s -> %s combo=%s role=%s via=%s damage=%.2f source=%s direct=%s%s",
                    sequence, tick, attackerName, targetName, combo, role, origin,
                    damage, damageType, directEntity,
                    crossOwnerMatch > 0 ? " POSSIBLE_EF_NATIVE_OVERLAP=#" + crossOwnerMatch : "");
        }
    }

    private static final class Session {
        boolean active = true;
        long nextSequence;
        long observed;
        long candidates;
        int warnings;
        final Deque<Hit> history = new ArrayDeque<>();
    }

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final ThreadLocal<Deque<Scope>> NATIVE_SCOPES = new ThreadLocal<>();
    private static volatile boolean anyActive;

    private ESDamageAuditRuntime() {}

    /** Called by source-only Mixins. No new entities or attack callbacks. */
    public static void enter(Scope scope) {
        if (!anyActive) return;
        Deque<Scope> stack = NATIVE_SCOPES.get();
        if (stack == null) {
            stack = new ArrayDeque<>();
            NATIVE_SCOPES.set(stack);
        }
        stack.push(scope);
    }

    public static void exit(Scope scope) {
        Deque<Scope> stack = NATIVE_SCOPES.get();
        if (stack == null) return;
        if (!stack.isEmpty() && stack.peek() == scope) stack.pop();
        else stack.removeFirstOccurrence(scope);
        if (stack.isEmpty()) NATIVE_SCOPES.remove();
    }

    private static boolean inScope(Scope scope) {
        Deque<Scope> stack = NATIVE_SCOPES.get();
        return stack != null && stack.contains(scope);
    }

    private static boolean isNativeMelee(Origin source) {
        return source == Origin.NATIVE_COMBO || source == Origin.NATIVE_SLASH_EFFECT;
    }

    private static boolean oppositeOwnership(Origin a, Origin b) {
        return (a == Origin.EF_MELEE && isNativeMelee(b))
                || (b == Origin.EF_MELEE && isNativeMelee(a));
    }

    private static Origin origin(ServerPlayer attacker, DamageSource source, ESComboCatalog.Role role) {
        Entity direct = source.getDirectEntity();
        boolean art = role == ESComboCatalog.Role.NATIVE_ART
                || ESArtsRuntime.isNativeArtActive(attacker);

        if (direct instanceof EntityDrive) return Origin.DRIVE;
        if (direct instanceof EntityJudgementCut) return Origin.JUDGEMENT_CUT;
        if (direct instanceof EntitySlashEffect || inScope(Scope.NATIVE_SLASH_EFFECT))
            return art ? Origin.SA_SLASH_EFFECT : Origin.NATIVE_SLASH_EFFECT;
        if (inScope(Scope.NATIVE_COMBO))
            return art ? Origin.NATIVE_SA_MELEE : Origin.NATIVE_COMBO;

        // EF stores a current damage source during its synchronous hit path.
        // If another mod bypasses this context, mark UNKNOWN, never guess EF.
        if (CombatOwnership.isEpicFightHit(attacker)) return Origin.EF_MELEE;
        return Origin.UNKNOWN;
    }

    @SubscribeEvent
    public static void onDamage(LivingDamageEvent event) {
        if (!anyActive || event.getEntity().level().isClientSide()
                || event.getAmount() <= 0.0F) return;

        DamageSource source = event.getSource();
        if (!(source.getEntity() instanceof ServerPlayer attacker)) return;
        Session session = SESSIONS.get(attacker.getUUID());
        if (session == null || !session.active
                || !(attacker.getMainHandItem().getItem() instanceof ItemSlashBlade)) return;

        ResourceLocation combo = attacker.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getComboSeq()).orElse(null);
        ESComboCatalog.Role role = ESComboCatalog.role(combo);
        Origin hitOrigin = origin(attacker, source, role);
        long tick = attacker.level().getGameTime();
        UUID target = event.getEntity().getUUID();
        String name = event.getEntity().getName().getString();
        Entity direct = source.getDirectEntity();
        String directName = direct == null ? "none" : direct.getType().toString();

        long opposite = 0L;
        // A same-target EF/native collision in <=2 ticks is *suspicious*.
        // Multiple native slashes and native SA phases are intentional and
        // must never be mistaken for EF/native duplicate ownership.
        if (role != ESComboCatalog.Role.NATIVE_ART) {
            for (Hit earlier : session.history) {
                if (earlier.targetId().equals(target)
                        && earlier.role() != ESComboCatalog.Role.NATIVE_ART
                        && tick >= earlier.tick()
                        && tick - earlier.tick() <= DUPLICATE_WINDOW_TICKS
                        && oppositeOwnership(earlier.origin(), hitOrigin)) {
                    opposite = earlier.sequence();
                    break;
                }
            }
        }

        Hit hit = new Hit(++session.nextSequence, tick, target, name,
                attacker.getName().getString(), combo, role, hitOrigin, event.getAmount(),
                source.getMsgId(), directName, opposite);
        session.history.addLast(hit);
        if (session.history.size() > MAX_EVENTS) session.history.removeFirst();
        session.observed++;
        if (opposite > 0) {
            session.candidates++;
            // Hard cap per opt-in session, no console spam from multi-hit chains.
            if (session.warnings++ < MAX_WARNINGS) LOGGER.warn("[ES damage audit] {}", hit.summary());
        }
    }

    public static void start(ServerPlayer player) {
        SESSIONS.put(player.getUUID(), new Session());
        anyActive = true;
    }

    public static void stop(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null) session.active = false;
        refreshActive();
    }

    public static void clear(ServerPlayer player) {
        SESSIONS.remove(player.getUUID());
        refreshActive();
    }

    private static void refreshActive() {
        anyActive = SESSIONS.values().stream().anyMatch(s -> s.active);
        if (!anyActive) NATIVE_SCOPES.remove();
    }

    public static boolean isAuditing(ServerPlayer player) {
        if (!anyActive) return false;
        Session session = SESSIONS.get(player.getUUID());
        return session != null && session.active;
    }

    public static void basicMotion(ServerPlayer player, ResourceLocation motion, boolean sheathed, float speed) {
        if (isAuditing(player))
            LOGGER.info("[ES basic motion] tick={} player={} motion={} sheathed={} speed={}",
                    player.level().getGameTime(), player.getScoreboardName(), motion, sheathed, speed);
    }

    public static String status(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return "No audit. Start with /es_damage_audit start.";
        return "ES audit=" + (session.active ? "ON" : "OFF")
                + ", observed=" + session.observed + ", stored=" + session.history.size()
                + "/" + MAX_EVENTS + ", suspected EF+native overlaps=" + session.candidates
                + " (<=2 ticks; indications, not proven duplicate damage).";
    }

    public static List<String> report(ServerPlayer player, int requested) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || session.history.isEmpty())
            return List.of("ES damage audit: no recorded damage.");
        List<Hit> hits = new ArrayList<>(session.history);
        int from = Math.max(0, hits.size() - Math.min(40, Math.max(1, requested)));
        List<String> lines = new ArrayList<>();
        for (int i = hits.size() - 1; i >= from; i--) lines.add(hits.get(i).summary());
        return lines;
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }
}

