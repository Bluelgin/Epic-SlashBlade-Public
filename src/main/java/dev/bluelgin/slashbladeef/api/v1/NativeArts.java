package dev.bluelgin.slashbladeef.api.v1;

import dev.bluelgin.slashbladeef.combat.ability.AddonArtsBridge;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Objects;

/**
 * Optional version-1 entry point for server-side add-ons. No Mixin, Epic Fight,
 * Resharped, item tag, cast token, or Java executor type is part of this API.
 * Do not reference it eagerly from classes loaded when Epic SlashBlade is absent.
 */
public final class NativeArts {
    public static final int VERSION = 1;

    private NativeArts() {}

    public sealed interface Effect permits Wave, SpatialCut, PhantomSword {}

    /** Release-facing native wave, non-piercing. Width and speed are bounded. */
    public record Wave(double ratio, float speed, float width, int lifetime, boolean critical) implements Effect {
        public Wave {
            if (!inRange(ratio, 0.1, 4) || !inRange(speed, .1, 4)
                    || !inRange(width, .2, 3) || lifetime < 1 || lifetime > 60)
                throw new IllegalArgumentException("wave bounds");
        }
    }

    /** Native current aim; no arbitrary teleport, coordinates, or Super variant. */
    public record SpatialCut(boolean just) implements Effect {}

    /** Single native phantom sword aimed along the view captured at submission. */
    public record PhantomSword(float speed, double damage) implements Effect {
        public PhantomSword {
            if (!inRange(speed, .1, 4) || !inRange(damage, .1, 12))
                throw new IllegalArgumentException("phantom sword bounds");
        }
    }

    public record Step(int delay, Effect effect) {
        public Step {
            if (delay < 0 || delay > 40) throw new IllegalArgumentException("step delay");
            Objects.requireNonNull(effect);
        }
    }

    public record Plan(List<Step> steps) {
        public Plan {
            steps = List.copyOf(steps);
            if (steps.isEmpty() || steps.size() > 6 || steps.get(0).delay() != 0
                    || steps.stream().mapToInt(Step::delay).sum() > 100)
                throw new IllegalArgumentException("plan bounds");
        }
    }

    public enum Submission { QUEUED, DISABLED, NO_NATIVE_CAST, ALREADY_QUEUED, REJECTED }

    /**
     * Submit a bounded plan in the server thread's existing paid managed native
     * SA callback. Delay is relative to the preceding step; the opening is at
     * least one tick later. QUEUED is not proof of emission or a hit.
     *
     * This never selects an SA, creates a root, charges a fee, changes a held
     * item, or removes native behavior. The add-on owns its callback and must
     * not run an extra native attack for the same effect. No auto-fallback.
     */
    public static Submission submit(ServerPlayer player, Plan plan) {
        return AddonArtsBridge.submit(player, plan);
    }

    private static boolean inRange(double n, double minimum, double maximum) {
        return Double.isFinite(n) && n >= minimum && n <= maximum;
    }
}
