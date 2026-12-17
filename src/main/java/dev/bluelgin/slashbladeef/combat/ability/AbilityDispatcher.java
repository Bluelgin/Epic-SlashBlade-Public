package dev.bluelgin.slashbladeef.combat.ability;

import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Internal M01 contract. Server-thread only for execution, lifecycle and hit
 * claims. No damage or Momentum calls here: the initiating input owns cost. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AbilityDispatcher {
    public enum Status { EXECUTED, QUEUED, UNSUPPORTED, REJECTED, FAILED, CANCELED }
    public enum Lifetime {
        /** Pending player action; mode exit, death, swap or disconnect cancels. */
        MANAGED_OWNER,
        /** Already launched effect, independent of later weapon/mode changes. */
        DETACHED
    }
    public record Result(Status status, AbilityAction action, String reason) {
        /** Only an explicit unsupported synchronous request can fall back. */
        public boolean mayFallback() { return status == Status.UNSUPPORTED; }
    }

    private static final int MAX_ROOTS = 256;
    private static final int MAX_ACTIONS_PER_CAST = 128;
    static final int MAX_DEPTH = 8;
    private static final int MAX_AGE = 200;
    private static final int MAX_QUEUED = 256;
    private static final int MAX_PER_TICK = 32;
    private static final int MAX_DIAGNOSTICS = 128;
    private static final int MAX_HIT_FOLLOWUPS = 128;
    private static final Result NO_ATTRIBUTED_HIT = new Result(Status.REJECTED, null, "hit_unattributed");

    private record Registered<P>(AbilityType<P> type, AbilityExecutor<P> executor) {}
    private static final Map<ResourceLocation, Registered<?>> REGISTRY = new ConcurrentHashMap<>();
    private static final Map<ServerLevel, State> LEVELS = new HashMap<>();
    private record Diagnostic(UUID cast, UUID action, UUID parent, String ability, String origin,
                              ActionLedger.Authority authority, CastContext.ResourcePolicy resource,
                              Status status, String reason) {
        @Override public String toString() {
            return cast + " / " + action + " parent=" + parent + " " + ability + " " + origin
                    + " " + authority + " " + resource + " " + status + " " + reason;
        }
    }
    private static final class Root {
        final CastContext cast;
        final long expires;
        final net.minecraft.world.item.ItemStack originalBlade;
        final Map<UUID, AbilityAction> actions = new HashMap<>();
        boolean managedCanceled;
        boolean committedEffect;
        AbilityAction addonPlan;
        Root(CastContext cast, long expires, net.minecraft.world.item.ItemStack originalBlade) {
            this.cast = cast; this.expires = expires; this.originalBlade = originalBlade;
        }
    }
    /** Request-only description: no arbitrary callback, new cast or extra fee. */
    public record HitFollowUp(AbilityRequest<?> child, int delay) {
        public HitFollowUp {
            Objects.requireNonNull(child);
            if (delay < 1 || delay > 40) throw new IllegalArgumentException("hit continuation delay");
        }
    }
    private record ArmedHit(AbilityAction parent, HitFollowUp followUp) {}
    private record Pending(AbilityAction action, Lifetime lifetime, Runnable invoke) {}
    private static final class State {
        final Map<UUID, Root> roots = new HashMap<>();
        final Map<UUID, AbilityAction> nativeEntities = new HashMap<>();
        final Map<UUID, ArmedHit> hitFollowUps = new HashMap<>();
        final TickQueue<Pending> queue = new TickQueue<>(MAX_QUEUED);
        final ArrayDeque<Diagnostic> diagnostics = new ArrayDeque<>();
        long budgetTick = Long.MIN_VALUE;
        int executions;
    }

    private AbilityDispatcher() {}

    public static <P> void register(AbilityType<P> type, AbilityExecutor<P> executor) {
        Objects.requireNonNull(type); Objects.requireNonNull(executor);
        if (REGISTRY.putIfAbsent(type.id(), new Registered<>(type, executor)) != null)
            throw new IllegalStateException("Duplicate ability " + type.id());
    }

    public static boolean supportsHitFollowUp(HitFollowUp followUp) {
        return followUp != null && isRegistered(followUp.child());
    }

    static boolean isRegistered(AbilityRequest<?> request) {
        Registered<?> registered = REGISTRY.get(request.type().id());
        return registered != null && registered.type().equals(request.type());
    }

    /** Conservative compound precheck, not an admission token or a budget reservation.
     * Executors must still recheck mutable conditions immediately before execution. */
    static <P> boolean canPreflight(ServerLevel level, CastContext cast, AbilityRequest<P> request) {
        if (!serverThread(level) || cast == null || request == null || !sameLevel(level, cast)
                || !managed(level, cast)) return false;
        Registered<?> raw = REGISTRY.get(request.type().id());
        if (raw == null || !raw.type().equals(request.type())) return false;
        @SuppressWarnings("unchecked") Registered<P> registered = (Registered<P>) raw;
        try {
            return registered.executor().preflight(level, cast, request.payload()) == AbilityExecutor.Decision.ACCEPT;
        } catch (RuntimeException ex) {
            LogUtils.getLogger().warn("Compound ability preflight failed: {}", request.type().id(), ex);
            return false;
        }
    }

    static boolean canFitHorizon(ServerLevel level, CastContext cast, int span) {
        if (!serverThread(level) || cast == null || !sameLevel(level, cast) || span < 0 || span >= MAX_AGE)
            return false;
        long now = level.getGameTime();
        return now >= cast.startTick() && now - cast.startTick() < MAX_AGE - span;
    }

    private static boolean serverThread(ServerLevel level) { return level.getServer().isSameThread(); }
    private static boolean sameLevel(ServerLevel level, CastContext cast) {
        return level.dimension().location().equals(cast.dimension());
    }
    private static ServerPlayer owner(ServerLevel level, CastContext cast) {
        return level.getServer().getPlayerList().getPlayer(cast.owner());
    }
    private static boolean managed(ServerLevel level, CastContext cast) {
        ServerPlayer owner = owner(level, cast);
        return owner != null && owner.level() == level && owner.isAlive()
                && CombatOwnership.isManagedSword(owner);
    }
    private static State state(ServerLevel level) { return LEVELS.computeIfAbsent(level, ignored -> new State()); }

    private static Root root(ServerLevel level, State state, CastContext cast, AbilityAction parent) {
        long now = level.getGameTime();
        if (!sameLevel(level, cast) || now < cast.startTick() || now - cast.startTick() >= MAX_AGE) return null;
        Root existing = state.roots.get(cast.castId());
        if (existing != null) {
            if (!existing.cast.equals(cast) || now >= existing.expires) return null;
            if (parent != null && (existing.actions.get(parent.id()) != parent || !parent.usable())) return null;
            return existing;
        }
        if (parent != null || !managed(level, cast) || state.roots.size() >= MAX_ROOTS) return null;
        ServerPlayer owner = owner(level, cast);
        Root made = new Root(cast, cast.startTick() + MAX_AGE, owner.getMainHandItem());
        state.roots.put(cast.castId(), made);
        return made;
    }

    private static AbilityAction issue(Root root, ResourceLocation ability, AbilityAction parent,
                                       ActionLedger.Authority authority) {
        if (root.actions.size() >= MAX_ACTIONS_PER_CAST || (parent != null && parent.depth() >= MAX_DEPTH))
            return null;
        AbilityAction action = new AbilityAction(root.cast, ability, parent, root.expires, authority);
        root.actions.put(action.id(), action);
        return action;
    }

    /** Establish a caller-owned cast before its first callback. Failure never
     * disables the existing native path. */
    public static boolean beginCast(ServerLevel level, CastContext cast) {
        return serverThread(level) && cast != null && root(level, state(level), cast, null) != null;
    }

    /** Positive evidence only. Absence does not prove an unobserved third-party effect was absent. */
    public static boolean hasCommittedEffect(ServerLevel level, CastContext cast) {
        if (!serverThread(level) || cast == null) return false;
        State state = LEVELS.get(level);
        Root root = state == null ? null : state.roots.get(cast.castId());
        return root != null && root.cast == cast && root.committedEffect;
    }

    /** Observe an existing native entity without claiming or altering its hits. */
    public static AbilityAction observeNative(ServerLevel level, CastContext cast,
                                               AbilityAction parent, ResourceLocation ability, UUID entity) {
        if (!serverThread(level) || cast == null || ability == null || entity == null) return null;
        State state = state(level);
        AbilityAction existing = state.nativeEntities.get(entity);
        if (existing != null && level.getGameTime() < existing.expires())
            return existing.cast().owner().equals(cast.owner()) && existing.ability().equals(ability) ? existing : null;
        Root root = root(level, state, cast, parent);
        if (root == null) return null;
        AbilityAction action = issue(root, ability, parent, ActionLedger.Authority.NATIVE);
        if (action == null) return null;
        action.begin();
        action.complete();
        state.nativeEntities.put(entity, action);
        root.committedEffect = true;
        record(state, action, Status.EXECUTED, "observed_native");
        return action;
    }

    /** Retrieve explicitly recorded provenance for a live native effect. */
    public static AbilityAction nativeAction(ServerLevel level, UUID entity) {
        if (!serverThread(level) || entity == null) return null;
        State state = LEVELS.get(level);
        AbilityAction action = state == null ? null : state.nativeEntities.get(entity);
        return action != null && action.usable() && level.getGameTime() < action.expires() ? action : null;
    }

    /** Arm only an explicitly attributed native effect, never a guessed or reloaded effect. */
    public static boolean armNativeHit(ServerLevel level, UUID entity, AbilityAction parent, HitFollowUp followUp) {
        if (!serverThread(level) || parent == null || followUp == null || parent.depth() >= MAX_DEPTH
                || !isRegistered(followUp.child()) || nativeAction(level, entity) != parent) return false;
        State state = LEVELS.get(level);
        Root root = state.roots.get(parent.cast().castId());
        if (root == null || state.hitFollowUps.size() >= MAX_HIT_FOLLOWUPS
                || state.hitFollowUps.containsKey(entity) || !valid(level, root, Lifetime.MANAGED_OWNER)
                || !validLineage(root, parent) || !parent.armNativeHitOnce()) return false;
        state.hitFollowUps.put(entity, new ArmedHit(parent, followUp));
        return true;
    }

    /** Called only by a verified native hurt edge, after its single invocation. */
    public static Result nativeHit(ServerLevel level, UUID entity, UUID nativeActionId, UUID actualOwner) {
        if (!serverThread(level) || entity == null || nativeActionId == null || actualOwner == null)
            return new Result(Status.REJECTED, null, "hit_context");
        State state = LEVELS.get(level);
        ArmedHit armed = state == null ? null : state.hitFollowUps.get(entity);
        if (armed == null || !armed.parent().id().equals(nativeActionId)
                || !armed.parent().cast().owner().equals(actualOwner)
                || nativeAction(level, entity) != armed.parent())
            return NO_ATTRIBUTED_HIT;
        // Consume before scheduling. Even admission failure never retries or fans out.
        state.hitFollowUps.remove(entity);
        return submit(level, armed.parent().cast(), armed.parent(), armed.followUp().child(),
                armed.followUp().delay(), Lifetime.MANAGED_OWNER);
    }

    public static void disarmNativeHit(ServerLevel level, UUID entity, UUID nativeActionId) {
        if (!serverThread(level)) return;
        State state = LEVELS.get(level);
        ArmedHit armed = state == null ? null : state.hitFollowUps.get(entity);
        if (armed != null && armed.parent().id().equals(nativeActionId)) state.hitFollowUps.remove(entity);
    }

    /** First explicit add-on plan per paid native cast wins. Never opens
     * a root, never executes inline, and never spends a second resource fee. */
    static <P> Result queueAddon(ServerLevel level, CastContext cast, AbilityRequest<P> request) {
        if (!serverThread(level) || cast == null || CastScope.current() != cast || CastScope.currentAction() != null
                || cast.origin() != CastContext.Origin.ACTIVE_SELECTION || cast.superArt()
                || cast.resourcePolicy() != CastContext.ResourcePolicy.CALLER_OWNS_COST)
            return new Result(Status.REJECTED, null, "addon_requires_native_cast");
        State state = LEVELS.get(level);
        Root root = state == null ? null : state.roots.get(cast.castId());
        if (root == null || root.cast != cast || !valid(level, root, Lifetime.MANAGED_OWNER))
            return new Result(Status.REJECTED, null, "addon_requires_native_cast");
        if (root.addonPlan != null) return new Result(Status.REJECTED, null, "addon_already_queued");
        var result = submit(level, cast, null, request, 1, Lifetime.MANAGED_OWNER);
        if (result.status() == Status.QUEUED) root.addonPlan = result.action();
        return result;
    }

    /** Invalidate only this explicit add-on plan and its pending descendants.
     * Its native cast and already emitted effects are not canceled. Keep the
     * token recorded so cancellation never grants a second submission. */
    public static void cancelAddonPlan(ServerLevel level, CastContext cast) {
        if (!serverThread(level) || cast == null) return;
        State state = LEVELS.get(level);
        Root root = state == null ? null : state.roots.get(cast.castId());
        if (root == null || root.cast != cast || root.addonPlan == null) return;
        root.addonPlan.terminate();
        for (Pending pending : state.queue.removeIf(p -> p.action().cast() == cast
                && (p.action() == root.addonPlan || !validLineage(root, p.action()))))
            terminal(state, pending.action(), Status.CANCELED, "addon_interrupted");
    }

    /** Immediate root/child execution. Only UNSUPPORTED permits native fallback. */
    public static <P> Result execute(ServerLevel level, CastContext cast, AbilityAction parent,
                                    AbilityRequest<P> request) {
        return submit(level, cast, parent, request, 0, Lifetime.MANAGED_OWNER);
    }

    /** Explicit deferred work; delay zero executes now, including re-entrant
     * children (subject to root and tick budgets). Queued work never falls back. */
    public static <P> Result submit(ServerLevel level, CastContext cast, AbilityAction parent,
                                   AbilityRequest<P> request, int delay, Lifetime lifetime) {
        if (!serverThread(level) || cast == null || request == null || lifetime == null
                || delay < 0 || delay >= MAX_AGE || !sameLevel(level, cast))
            return new Result(Status.REJECTED, null, "invalid_context");
        if (parent != null && parent.cast() != cast && !parent.cast().equals(cast))
            return new Result(Status.REJECTED, null, "wrong_parent");
        // An executor cannot escape its current root and reset depth/cast budgets.
        AbilityAction current = CastScope.currentAction();
        if (current != null && parent != current)
            return new Result(Status.REJECTED, null, "missing_explicit_parent");
        CastContext currentCast = CastScope.current();
        if (currentCast != null && !currentCast.equals(cast))
            return new Result(Status.REJECTED, null, "wrong_scoped_cast");
        if (lifetime == Lifetime.DETACHED && parent == null)
            return new Result(Status.REJECTED, null, "detached_requires_parent");

        Registered<?> raw = REGISTRY.get(request.type().id());
        if (raw == null) return new Result(delay == 0 ? Status.UNSUPPORTED : Status.REJECTED, null, "unregistered");
        if (!raw.type().equals(request.type())) return new Result(Status.REJECTED, null, "payload_type");
        @SuppressWarnings("unchecked") Registered<P> registered = (Registered<P>) raw;
        State state = state(level);
        Root root = root(level, state, cast, parent);
        if (root == null || !valid(level, root, lifetime) || level.getGameTime() + delay >= root.expires)
            return new Result(Status.REJECTED, null, "cast_expired_or_owner");
        AbilityExecutor.Decision decision;
        try { decision = registered.executor().preflight(level, cast, request.payload()); }
        catch (RuntimeException ex) {
            LogUtils.getLogger().warn("Ability preflight failed: {}", request.type().id(), ex);
            return new Result(Status.FAILED, null, "preflight_exception");
        }
        if (decision != AbilityExecutor.Decision.ACCEPT)
            return new Result(decision == AbilityExecutor.Decision.UNSUPPORTED && delay == 0 ? Status.UNSUPPORTED : Status.REJECTED,
                    null, "preflight");
        ActionLedger.Authority authority;
        try { authority = registered.executor().authority(); }
        catch (RuntimeException ex) {
            LogUtils.getLogger().warn("Ability authority failed: {}", request.type().id(), ex);
            return new Result(Status.FAILED, null, "authority_exception");
        }
        if (authority == null) return new Result(Status.REJECTED, null, "missing_authority");
        AbilityAction action = issue(root, request.type().id(), parent, authority);
        if (action == null) return new Result(Status.REJECTED, null, "cast_budget");
        if (delay == 0) return invoke(level, state, root, action, registered.executor(), request.payload(), lifetime);
        Pending pending = new Pending(action, lifetime,
                () -> invoke(level, state, root, action, registered.executor(), request.payload(), lifetime));
        if (!state.queue.offer(level.getGameTime() + delay, pending)) {
            action.terminate();
            return record(state, action, Status.REJECTED, "queue_full");
        }
        return record(state, action, Status.QUEUED, "deferred");
    }

    private static boolean valid(ServerLevel level, Root root, Lifetime lifetime) {
        if (level.getGameTime() >= root.expires || !sameLevel(level, root.cast)) return false;
        if (lifetime == Lifetime.DETACHED) return true;
        if (root.managedCanceled) return false;
        if (!managed(level, root.cast) || owner(level, root.cast).getMainHandItem() != root.originalBlade) {
            root.managedCanceled = true;
            return false;
        }
        return true;
    }

    private static boolean takeBudget(ServerLevel level, State state) {
        long now = level.getGameTime();
        if (now != state.budgetTick) { state.budgetTick = now; state.executions = 0; }
        if (state.executions >= MAX_PER_TICK) return false;
        state.executions++;
        return true;
    }

    private static boolean validLineage(Root root, AbilityAction action) {
        UUID parent = action.parentId();
        for (int depth = 0; parent != null && depth <= MAX_DEPTH; depth++) {
            AbilityAction ancestor = root.actions.get(parent);
            if (ancestor == null || !ancestor.usable()) return false;
            parent = ancestor.parentId();
        }
        return parent == null;
    }

    private static <P> Result invoke(ServerLevel level, State state, Root root, AbilityAction action,
                                    AbilityExecutor<P> executor, P payload, Lifetime lifetime) {
        if (!valid(level, root, lifetime) || !validLineage(root, action))
            return terminal(state, action, Status.CANCELED, "lifecycle_or_parent");
        if (!takeBudget(level, state)) return terminal(state, action, Status.REJECTED, "tick_budget");
        try {
            if (executor.preflight(level, root.cast, payload) != AbilityExecutor.Decision.ACCEPT)
                return terminal(state, action, Status.CANCELED, "preflight_changed");
            if (!action.begin()) return record(state, action, Status.REJECTED, "already_executed");
            CastScope.with(root.cast, action, () -> { executor.execute(level, action, payload); return null; });
            action.complete();
            root.committedEffect = true;
            return record(state, action, Status.EXECUTED, "ok");
        } catch (AbilityExecutor.NoEffect ex) {
            return terminal(state, action, Status.REJECTED, "native_refused_before_effect");
        } catch (RuntimeException ex) {
            LogUtils.getLogger().warn("Ability execution failed: {} / {}", action.ability(), action.id(), ex);
            return terminal(state, action, Status.FAILED, "execution_exception_no_retry");
        }
    }

    /** Only for explicit migrated hit paths. No global hurt cancellation. */
    public static boolean claimHit(ServerLevel level, AbilityAction action, ActionLedger.Authority authority,
                                   int phase, UUID target) {
        if (!serverThread(level) || action == null) return false;
        State state = LEVELS.get(level);
        Root root = state == null ? null : state.roots.get(action.cast().castId());
        return root != null && level.getGameTime() < root.expires
                && root.actions.get(action.id()) == action && action.usable()
                && action.ledger().claim(authority, phase, target);
    }

    private static Result terminal(State state, AbilityAction action, Status status, String reason) {
        action.terminate();
        return record(state, action, status, reason);
    }

    private static Result record(State state, AbilityAction action, Status status, String reason) {
        if (state.diagnostics.size() == MAX_DIAGNOSTICS) state.diagnostics.removeFirst();
        state.diagnostics.addLast(new Diagnostic(action.cast().castId(), action.id(), action.parentId(),
                action.ability().toString(), action.cast().origin().name(), action.authority(),
                action.cast().resourcePolicy(), status, reason));
        return new Result(status, action, reason);
    }

    public static List<String> report(ServerLevel level, UUID cast) {
        if (!serverThread(level)) return List.of();
        State state = LEVELS.get(level);
        if (state == null) return List.of();
        var lines = new java.util.ArrayList<>(state.diagnostics.stream()
                .filter(d -> cast == null || cast.equals(d.cast())).map(Diagnostic::toString).toList());
        Root root = cast == null ? null : state.roots.get(cast);
        if (root != null) for (AbilityAction action : root.actions.values())
            lines.add("action=" + action.id() + " authority=" + action.authority()
                    + " claims=" + action.ledger().claimCount() + " usable=" + action.usable());
        return List.copyOf(lines);
    }

    public static String status(ServerLevel level) {
        if (!serverThread(level)) return "server thread required";
        State state = LEVELS.get(level);
        return "abilities=" + REGISTRY.size() + ", roots=" + (state == null ? 0 : state.roots.size())
                + ", queued=" + (state == null ? 0 : state.queue.size())
                + ", types=" + REGISTRY.keySet().stream().map(ResourceLocation::toString).sorted().toList();
    }

    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        State state = LEVELS.get(level);
        if (state == null) return;
        long now = level.getGameTime();
        // Observe owner invalidation even while a root has no pending jobs.
        for (Root root : state.roots.values()) valid(level, root, Lifetime.MANAGED_OWNER);
        for (Pending pending : state.queue.removeIf(p -> {
            Root root = state.roots.get(p.action().cast().castId());
            return root == null || !valid(level, root, p.lifetime()) || !validLineage(root, p.action());
        })) terminal(state, pending.action(), Status.CANCELED, "lifecycle");
        // Preserve due work under a saturated tick budget; never remove a batch
        // that cannot run. Queued delays are positive, so callbacks cannot insert
        // a same-tick job into this loop.
        if (state.budgetTick != now) { state.budgetTick = now; state.executions = 0; }
        while (state.executions < MAX_PER_TICK) {
            List<Pending> next = state.queue.takeDue(now, 1);
            if (next.isEmpty()) break;
            next.get(0).invoke().run();
        }
        state.hitFollowUps.values().removeIf(armed -> {
            Root root = state.roots.get(armed.parent().cast().castId());
            return root == null || !armed.parent().usable()
                    || !valid(level, root, Lifetime.MANAGED_OWNER) || !validLineage(root, armed.parent());
        });
        state.nativeEntities.values().removeIf(action -> now >= action.expires());
        state.roots.values().removeIf(root -> now >= root.expires);
    }

    /** Explicit cancellation of a pending child, not a spawned native entity. */
    public static boolean cancel(ServerLevel level, AbilityAction action) {
        if (!serverThread(level) || action == null) return false;
        State state = LEVELS.get(level);
        if (state == null) return false;
        var removed = state.queue.removeIf(p -> p.action() == action);
        for (Pending p : removed) terminal(state, p.action(), Status.CANCELED, "explicit");
        return !removed.isEmpty();
    }

    /** The root input rejected/rolled back. Cancel pending work that was
     * created during selection, but never erase already spawned native hits. */
    public static void rejectCast(ServerLevel level, CastContext cast) {
        if (!serverThread(level) || cast == null) return;
        State state = LEVELS.get(level);
        Root root = state == null ? null : state.roots.get(cast.castId());
        if (root == null) return;
        root.managedCanceled = true;
        state.hitFollowUps.values().removeIf(armed -> armed.parent().cast().castId().equals(cast.castId()));
        for (Pending pending : state.queue.removeIf(p -> p.action().cast().castId().equals(cast.castId())))
            terminal(state, pending.action(), Status.CANCELED, "root_rejected");
    }

    private static void invalidateManaged(ServerPlayer player) {
        for (State state : LEVELS.values()) for (Root root : state.roots.values())
            if (root.cast.owner().equals(player.getUUID())) root.managedCanceled = true;
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidateManaged(player);
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidateManaged(player);
    }

    @SubscribeEvent
    public static void death(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) invalidateManaged(player);
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) LEVELS.remove(level);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) { LEVELS.clear(); }
}
