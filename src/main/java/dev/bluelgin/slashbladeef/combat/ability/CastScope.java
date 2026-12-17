package dev.bluelgin.slashbladeef.combat.ability;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Supplier;

/** Synchronous, exception-safe provenance only. Deferred work must carry
 * its explicit context/action handle, never a ThreadLocal across ticks. */
public final class CastScope {
    private record Frame(CastContext cast, AbilityAction action) {}
    private static final ThreadLocal<Deque<Frame>> STACK = new ThreadLocal<>();
    private CastScope() {}

    public static <T> T with(CastContext cast, Supplier<T> callback) {
        return with(cast, null, callback);
    }

    static <T> T with(CastContext cast, AbilityAction action, Supplier<T> callback) {
        Objects.requireNonNull(cast);
        Objects.requireNonNull(callback);
        Deque<Frame> stack = STACK.get();
        if (stack == null) {
            stack = new ArrayDeque<>();
            STACK.set(stack);
        }
        stack.push(new Frame(cast, action));
        try { return callback.get(); }
        finally {
            stack.pop();
            if (stack.isEmpty()) STACK.remove();
        }
    }

    public static CastContext current() {
        Deque<Frame> stack = STACK.get();
        return stack == null ? null : stack.peek().cast();
    }

    public static AbilityAction currentAction() {
        Deque<Frame> stack = STACK.get();
        return stack == null ? null : stack.peek().action();
    }
}
