package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.BladeMomentumConfig;
import mods.flammpfeil.slashblade.capability.concentrationrank.CapabilityConcentrationRank;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** Transient, server-thread player resources. Skill points never decay. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BladeMomentum {
    private static final Map<ServerPlayer, State> PLAYERS = new HashMap<>();
    private static long snapshotRevision;
    private static long sessionSequence;
    private record Gain(long tick, int amount) {}

    public enum Source { UNCONVERTED_MOMENTUM, SKILL_POINTS }

    private static final class State {
        final long session = ++sessionSequence;
        final SkillPointLedger ledger = new SkillPointLedger(capacity());
        final Deque<Gain> gains = new ArrayDeque<>();
        int rollingGain;
        long decayAt, earned, spent, denied;
        long lastDenial = Long.MIN_VALUE / 2;
        ESArtsNetwork.MomentumState lastSent;
    }

    /** Holds a cost until the caller knows that the game action was admitted. */
    public static final class Payment implements AutoCloseable {
        private final ServerPlayer player;
        private final State state;
        private final SkillPointLedger.Reservation reservation;
        private final Source source;
        private final int units, points;
        private final long action;

        private Payment(ServerPlayer player, State state, SkillPointLedger.Reservation reservation,
                        int units, int points, Source source, long action) {
            this.player = player;
            this.state = state;
            this.reservation = reservation;
            this.source = source;
            this.units = units;
            this.points = points;
            this.action = action;
        }

        public Source source() { return source; }
        public int progressBasisPoints() { return units; }
        public int skillPoints() { return points; }

        public boolean commit() {
            if (PLAYERS.get(player) != state) {
                close();
                return false;
            }
            if (!reservation.commit()) return false;
            state.decayAt = clock(player) + BladeMomentumConfig.IDLE_TICKS.get();
            if (points > 0) {
                state.spent += points;
                CombatFlowSignal.emit(player, CombatFlowSignal.Kind.POINT_SPENT, action, points);
            }
            return true;
        }

        @Override
        public void close() { reservation.close(); }
    }

    private BladeMomentum() {}

    public static long clock(ServerPlayer player) {
        return player.server.overworld().getGameTime();
    }

    public static int capacity() { return BladeMomentumConfig.POINT_CAPACITY.get(); }

    private static int basis(double percent) {
        return Double.isFinite(percent) && percent >= 0 && percent <= 10_000 ? (int) Math.round(percent * 100) : -1;
    }

    private static State state(ServerPlayer player) {
        var state = PLAYERS.computeIfAbsent(player, ignored -> new State());
        state.ledger.setMaximum(capacity());
        return state;
    }

    public static SkillPointLedger.Snapshot snapshot(ServerPlayer player) {
        var state = PLAYERS.get(player);
        if (state == null) return new SkillPointLedger.Snapshot(0, 0, capacity(), 0, 0);
        state.ledger.setMaximum(capacity());
        return state.ledger.snapshot();
    }

    public static double current(ServerPlayer player) {
        var value = snapshot(player);
        return (value.progress() - value.reservedProgress()) / 100.0;
    }

    public static int currentPoints(ServerPlayer player) {
        var value = snapshot(player);
        return value.points() - value.reservedPoints();
    }

    private static boolean enabled(ServerPlayer player) {
        return player.isAlive() && CombatOwnership.isManagedSword(player);
    }

    public static boolean canSpend(ServerPlayer player, double cost) {
        int amount = basis(cost);
        var value = snapshot(player);
        return amount >= 0 && enabled(player) && value.progress() - value.reservedProgress() >= amount;
    }

    public static boolean canSpendPoints(ServerPlayer player, int cost) {
        return cost >= 0 && enabled(player) && currentPoints(player) >= cost;
    }

    public static Payment reserve(ServerPlayer player, double percent) {
        return reserve(player, basis(percent), 0, Source.UNCONVERTED_MOMENTUM, 0);
    }

    public static Payment reservePoints(ServerPlayer player, int points) {
        return reservePoints(player, points, 0);
    }

    public static Payment reservePoints(ServerPlayer player, int points, long action) {
        return reserve(player, 0, points, Source.SKILL_POINTS, action);
    }

    private static Payment reserve(ServerPlayer player, int progress, int points, Source source, long action) {
        if (progress < 0 || points < 0 || !enabled(player)) return null;
        var state = state(player);
        var hold = state.ledger.reserve(progress, points);
        if (hold != null) return new Payment(player, state, hold, progress, points, source, action);
        resourceDenied(player);
        return null;
    }

    public static boolean spend(ServerPlayer player, double amount) {
        try (Payment payment = reserve(player, amount)) {
            return payment != null && payment.commit();
        }
    }

    /** Maintenance does not wake the combat decay clock or make a new cast. */
    static boolean upkeep(ServerPlayer player, double amount) {
        int units = basis(amount);
        if (units < 0 || !enabled(player)) return false;
        try (var hold = state(player).ledger.reserve(units, 0)) {
            return hold != null && hold.commit();
        }
    }

    static void resourceDenied(ServerPlayer player) {
        if (!enabled(player)) return;
        var state = state(player);
        long tick = clock(player);
        if (tick - state.lastDenial < 8) return;
        state.lastDenial = tick;
        state.denied++;
        CombatFlowSignal.emit(player, CombatFlowSignal.Kind.RESOURCE_DENIED, 0, 0);
    }

    static double gain(ServerPlayer player, double offeredPercent) {
        int offered = basis(offeredPercent);
        if (!enabled(player) || offered <= 0) return 0;
        var state = state(player);
        long now = clock(player);
        state.decayAt = now + BladeMomentumConfig.IDLE_TICKS.get();
        while (!state.gains.isEmpty() && state.gains.peekFirst().tick() + 20 <= now) {
            state.rollingGain -= state.gains.removeFirst().amount();
        }
        int previous = state.ledger.snapshot().points();
        int accepted = state.ledger.gain(Math.min(offered,
                Math.max(0, BladeMomentumConfig.POINT_SECOND_LIMIT.get() * 100 - state.rollingGain)));
        if (accepted > 0) {
            state.rollingGain += accepted;
            state.gains.addLast(new Gain(now, accepted));
        }
        int earned = state.ledger.snapshot().points() - previous;
        if (earned > 0) {
            state.earned += earned;
            CombatFlowSignal.emit(player, CombatFlowSignal.Kind.POINT_EARNED, 0, earned);
        }
        return accepted / 100.0;
    }

    static int rank(ServerPlayer player) {
        return player.getCapability(CapabilityConcentrationRank.RANK_POINT)
                .map(r -> r.getRank(player.level().getGameTime()).level).orElse(0);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        boolean enabled = enabled(player);
        State state = enabled ? state(player) : PLAYERS.get(player);
        if (state == null) return;
        var current = snapshot(player);
        long now = clock(player);
        if (current.progress() > 0 && now >= state.decayAt) {
            state.ledger.decay(BladeMomentumConfig.DECAY.get() * 100);
            state.decayAt = now + 20;
            current = state.ledger.snapshot();
        }
        var quote = enabled ? ESArtsRuntime.previewPoints(player) : new ESArtsRuntime.PointPreview(0, 0, -1);
        var next = new ESArtsNetwork.MomentumState(state.session, 0, current.progress(), current.points(), current.maximum(),
                current.reservedProgress(), current.reservedPoints(), enabled, enabled && rank(player) >= 7,
                quote.cost(), quote.stage(), quote.nextStageCost(),
                state.earned, state.spent, state.denied);
        if (!next.equals(state.lastSent)) {
            ESArtsNetwork.sendMomentum(player, next.withRevision(++snapshotRevision));
            state.lastSent = next;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player, true);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) clear(player, false);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player, false);
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MomentumScoring.clear(player);
            MomentumSummonedSwords.onDimensionChange(player);
            ESArtsRuntime.clear(player);
            ESRapidSlashRuntime.clear(player);
            ESComboFallbackRuntime.clear(player);
            State state = PLAYERS.get(player);
            if (state != null) state.lastSent = null;
        }
    }

    private static void clear(ServerPlayer player, boolean sync) {
        State state = PLAYERS.remove(player);
        MomentumScoring.clear(player);
        MomentumSummonedSwords.clear(player);
        ESArtsRuntime.clear(player);
        ESRapidSlashRuntime.clear(player);
        if (sync && state != null) {
            ESArtsNetwork.sendMomentum(player, new ESArtsNetwork.MomentumState(state.session, ++snapshotRevision,
                    0, 0, capacity(), 0, 0, false, false, 0, 0, -1, state.earned, state.spent, state.denied));
        }
    }
}
