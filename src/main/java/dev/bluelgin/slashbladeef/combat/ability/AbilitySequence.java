package dev.bluelgin.slashbladeef.combat.ability;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * M06 internal ordered composition. It schedules existing typed abilities;
 * neither the controller nor its continuations apply damage or charge a fee.
 */
public final class AbilitySequence {
    private static final int MAX_STEPS = 6;
    private static final int MAX_GAP = 40;
    private static final int MAX_SPAN = 100;
    private static final AbilityType<Cursor> TYPE = new AbilityType<>(
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "sequence"), Cursor.class);

    /** Delay is relative to completion of the previous ability, not the first tick. */
    public record Step(int delay, AbilityRequest<?> request) {
        public Step {
            Objects.requireNonNull(request);
            if (delay < 0 || delay > MAX_GAP || request.type().id().equals(TYPE.id()))
                throw new IllegalArgumentException("invalid sequence step");
        }
    }

    public record Plan(List<Step> steps) {
        public Plan {
            steps = List.copyOf(steps);
            if (steps.isEmpty() || steps.size() > MAX_STEPS
                    || steps.get(0).delay() != 0
                    || steps.stream().mapToInt(Step::delay).sum() > MAX_SPAN)
                throw new IllegalArgumentException("invalid sequence plan");
        }
    }

    /** Branches share one cast but define their delays from a common opening.
     * This is server-tick concurrency, never a thread-per-ability executor. */
    public record Branch(int delay, Plan plan) {
        public Branch {
            Objects.requireNonNull(plan);
            if (delay < 0 || delay > MAX_GAP) throw new IllegalArgumentException("invalid branch offset");
        }
    }

    public static Plan parallel(List<Branch> branches) {
        var ordered = List.copyOf(branches);
        if (ordered.size() < 2 || ordered.size() > 3
                || ordered.stream().noneMatch(b -> b.delay() == 0))
            throw new IllegalArgumentException("invalid parallel branches");
        record Timed(int tick, AbilityRequest<?> request) {}
        var timeline = new ArrayList<Timed>(MAX_STEPS);
        for (Branch branch : ordered) {
            int tick = branch.delay();
            for (Step step : branch.plan().steps()) {
                tick += step.delay();
                if (timeline.size() == MAX_STEPS || tick > MAX_SPAN)
                    throw new IllegalArgumentException("parallel plan exceeds cast bounds");
                timeline.add(new Timed(tick, step.request()));
            }
        }
        // List.sort is stable: equal-tick steps preserve branch order, then
        // declaration order within that branch. All still share fail-fast admission.
        timeline.sort(Comparator.comparingInt(Timed::tick));
        var steps = new ArrayList<Step>(timeline.size());
        int prior = 0;
        for (Timed timed : timeline) {
            steps.add(new Step(timed.tick() - prior, timed.request()));
            prior = timed.tick();
        }
        return new Plan(steps);
    }

    public enum FirstEffect { NONE, STARTED, UNCERTAIN }

    /** The outer resource owner only refunds NONE. An exception after a native
     * executor begins can follow an observable insertion and is not reversible. */
    public record PaidStart(FirstEffect firstEffect, AbilityDispatcher.Result result) {
        public boolean settlesFee() { return firstEffect != FirstEffect.NONE; }
        public boolean visiblyStarted() { return firstEffect == FirstEffect.STARTED; }
    }

    private record Cursor(Plan plan, int index, Consumer<AbilityDispatcher.Result> firstResult, BooleanSupplier addonGate) {}
    private AbilitySequence() {}

    public static void register() {
        AbilityDispatcher.register(TYPE, new AbilityExecutor<Cursor>() {
            @Override public Decision preflight(ServerLevel level, CastContext cast, Cursor cursor) {
                // A typo or stale type must not cause an initial strike followed by
                // a broken plan. Dynamic admission is checked by each real executor.
                if (cursor.addonGate() != null && !cursor.addonGate().getAsBoolean()) return Decision.REJECT;
                return cursor.plan().steps().stream().allMatch(step -> AbilityDispatcher.isRegistered(step.request()))
                        ? Decision.ACCEPT : Decision.REJECT;
            }

            @Override public ActionLedger.Authority authority() {
                return ActionLedger.Authority.VISUAL_ONLY;
            }

            @Override public void execute(ServerLevel level, AbilityAction controller, Cursor cursor) {
                // Collapse consecutive zero-gap steps into one controller so same-tick
                // work stays in declaration order without spending extra lineage depth.
                var steps = cursor.plan().steps();
                int index = cursor.index();
                while (index < steps.size()) {
                    var result = AbilityDispatcher.execute(level, controller.cast(), controller,
                            steps.get(index).request());
                    if (index == 0 && cursor.firstResult() != null) cursor.firstResult().accept(result);
                    if (result.status() != AbilityDispatcher.Status.EXECUTED)
                        throw new IllegalStateException("sequence step " + index + " ended: " + result.status());
                    index++;
                    if (index < steps.size() && steps.get(index).delay() > 0) {
                        var next = AbilityDispatcher.submit(level, controller.cast(), controller,
                                new AbilityRequest<>(TYPE, new Cursor(cursor.plan(), index, null, cursor.addonGate())), steps.get(index).delay(),
                                AbilityDispatcher.Lifetime.MANAGED_OWNER);
                        if (next.status() != AbilityDispatcher.Status.QUEUED)
                            throw new IllegalStateException("sequence continuation ended: " + next.status());
                        return;
                    }
                }
            }
        });
    }

    private static AbilityDispatcher.Result rejected(String reason) {
        return new AbilityDispatcher.Result(AbilityDispatcher.Status.REJECTED, null, reason);
    }

    private static int span(Plan plan) { return plan.steps().stream().mapToInt(Step::delay).sum(); }

    private static boolean fitsDepth(AbilityAction parent, Plan plan) {
        int initialDepth = parent == null ? 0 : parent.depth() + 1;
        long deferredGroups = plan.steps().stream().filter(step -> step.delay() > 0).count();
        return initialDepth + deferredGroups + 1 <= AbilityDispatcher.MAX_DEPTH;
    }

    /** Unpaid/test scheduling only. A queued result is not proof an effect started. */
    public static AbilityDispatcher.Result queue(ServerLevel level, CastContext cast, Plan plan) {
        Objects.requireNonNull(plan);
        if (!AbilityDispatcher.canFitHorizon(level, cast, 1 + span(plan))) return rejected("sequence_horizon");
        return AbilityDispatcher.submit(level, cast, null,
                new AbilityRequest<>(TYPE, new Cursor(plan, 0, null, null)),
                1, AbilityDispatcher.Lifetime.MANAGED_OWNER);
    }

    static AbilityDispatcher.Result queueAddon(ServerLevel level, CastContext cast, Plan plan, BooleanSupplier gate) {
        Objects.requireNonNull(plan);
        if (!AbilityDispatcher.canFitHorizon(level, cast, 1 + span(plan))) return rejected("sequence_horizon");
        return AbilityDispatcher.queueAddon(level, cast, new AbilityRequest<>(TYPE, new Cursor(plan, 0, null, Objects.requireNonNull(gate))));
    }

    public static AbilityDispatcher.Result start(ServerLevel level, CastContext cast, AbilityAction parent, Plan plan) {
        return start(level, cast, parent, plan, null);
    }

    private static AbilityDispatcher.Result start(ServerLevel level, CastContext cast, AbilityAction parent, Plan plan,
                                                   Consumer<AbilityDispatcher.Result> firstResult) {
        Objects.requireNonNull(plan);
        if (!fitsDepth(parent, plan)) return rejected("sequence_depth");
        if (!AbilityDispatcher.canFitHorizon(level, cast, span(plan))) return rejected("sequence_horizon");
        return AbilityDispatcher.execute(level, cast, parent, new AbilityRequest<>(TYPE, new Cursor(plan, 0, firstResult, null)));
    }

    /** Paid release has already established a reversible reservation. Start the
     * first group synchronously, and report its exact disposition to that caller.
     * No queued callbacks capture the reservation or the first-result sink. */
    public static PaidStart startPaid(ServerLevel level, CastContext cast, Plan plan) {
        Objects.requireNonNull(plan);
        if (cast == null || cast.resourcePolicy() != CastContext.ResourcePolicy.CALLER_OWNS_COST)
            return new PaidStart(FirstEffect.NONE, rejected("sequence_payment_owner"));
        if (!AbilityDispatcher.canFitHorizon(level, cast, span(plan)))
            return new PaidStart(FirstEffect.NONE, rejected("sequence_horizon"));
        for (Step step : plan.steps())
            if (!AbilityDispatcher.canPreflight(level, cast, step.request()))
                return new PaidStart(FirstEffect.NONE, rejected("sequence_precheck"));
        var first = new java.util.concurrent.atomic.AtomicReference<>(FirstEffect.NONE);
        var result = start(level, cast, null, plan, child -> {
            if (child.status() == AbilityDispatcher.Status.EXECUTED) first.set(FirstEffect.STARTED);
            else if ("execution_exception_no_retry".equals(child.reason())) first.set(FirstEffect.UNCERTAIN);
        });
        return new PaidStart(first.get(), result);
    }
}
