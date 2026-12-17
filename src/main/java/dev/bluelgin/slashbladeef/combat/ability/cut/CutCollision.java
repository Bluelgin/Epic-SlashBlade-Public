package dev.bluelgin.slashbladeef.combat.ability.cut;

import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Only the candidate query in each audited native phase is narrowed. */
public final class CutCollision {
    private static final ThreadLocal<Query> CURRENT = new ThreadLocal<>();

    private static final class Query {
        final Entity direct;
        final CutVolume volume;
        boolean claimed;

        Query(Entity direct, CutVolume volume) {
            this.direct = direct;
            this.volume = volume;
        }
    }

    public record Child(UUID owner, UUID formation, int parentAge, Vec3 origin,
                        float yaw, float pitch, float roll, int lifetime) {
        public static Child from(EntityJudgementCut parent, EntitySlashEffect child) {
            if (variant(parent) != CutSpec.Variant.JUST) return null;
            Entity owner = parent.getShooter();
            if (parent.getClass() != EntityJudgementCut.class || child.getClass() != EntitySlashEffect.class
                    || !child.getIndirect() || child.getBaseSize() != .5f
                    || child.getXRot() != 0 || child.getRotationRoll() != 30
                    || owner == null || child.getShooter() != owner
                    || parent.tickCount < 1 || parent.tickCount > 3
                    || !child.position().equals(parent.position())) return null;
            return new Child(owner.getUUID(), parent.getUUID(), parent.tickCount, child.position(),
                    child.getYRot(), child.getXRot(), child.getRotationRoll(), child.getLifetime());
        }

        private boolean matches(EntitySlashEffect child) {
            Entity shooter = child.getShooter();
            return shooter != null && shooter.getUUID().equals(owner)
                    && origin.equals(child.position()) && child.getIndirect() && child.getBaseSize() == .5f
                    && child.getYRot() == yaw && child.getXRot() == pitch && child.getRotationRoll() == roll
                    && child.getLifetime() == lifetime;
        }
    }

    private CutCollision() {}

    private static boolean server(Entity direct) {
        return ESCoreMotionConfig.reconstructCut() && direct.level() instanceof ServerLevel level
                && level.getServer().isSameThread();
    }

    private static CutSpec.Variant variant(EntityJudgementCut cut) {
        if (!server(cut) || cut.getClass() != EntityJudgementCut.class) return null;
        var access = (CutAccess) (Object) cut;
        CutState state = access.esb$cutState();
        Entity shooter = cut.getShooter();
        if (state == null || shooter == null || !state.owner().equals(shooter.getUUID())) return null;
        if (cut.getIsCritical()) return CutSpec.Variant.JUST;
        return access.esb$isSuperCut() ? CutSpec.Variant.SUPER : CutSpec.Variant.NORMAL;
    }

    public static List<Entity> pulse(EntityJudgementCut cut, Supplier<List<Entity>> original) {
        CutSpec.Variant variant = variant(cut);
        if (variant == null) return original.get();
        return scoped(cut, CutVolume.pulse(cut.position(), cut.getUUID(), variant, cut.tickCount), original);
    }

    public static List<Entity> child(EntitySlashEffect child, Child stamp, Supplier<List<Entity>> original) {
        if (stamp == null || !server(child) || child.getClass() != EntitySlashEffect.class
                || !stamp.matches(child)) return original.get();
        return scoped(child, CutVolume.child(stamp.origin(), stamp.formation(), stamp.parentAge()), original);
    }

    public static void burst(EntityJudgementCut cut, Runnable original) {
        CutSpec.Variant variant = variant(cut);
        if (variant == null) {
            original.run();
            return;
        }
        scoped(cut, CutVolume.burst(cut.position(), cut.getUUID(), variant), () -> {
            original.run();
            return null;
        });
    }

    private static <T> T scoped(Entity direct, CutVolume volume, Supplier<T> original) {
        Query previous = CURRENT.get();
        CURRENT.set(new Query(direct, volume));
        try {
            return original.get();
        } finally {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        }
    }

    public static List<Entity> select(Entity direct, Supplier<List<Entity>> original) {
        Query query = CURRENT.get();
        if (query == null || query.direct != direct || query.claimed) return original.get();
        // Claim before entering native selection in case a callback reenters it.
        query.claimed = true;
        List<Entity> candidates = original.get();
        if (candidates.isEmpty()) return candidates;
        var selected = new ArrayList<>(candidates);
        selected.removeIf(target -> !query.volume.intersects(target.getBoundingBox()));
        return selected;
    }
}
