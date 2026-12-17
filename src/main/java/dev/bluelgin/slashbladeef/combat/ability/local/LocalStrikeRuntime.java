package dev.bluelgin.slashbladeef.combat.ability.local;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.AbilityDispatcher;
import dev.bluelgin.slashbladeef.combat.ability.CastScope;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.Map;

/** Bounded observations from native factory admission, area phases and Forge damage events. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class LocalStrikeRuntime {
    public enum Family { SAKURA, CIRCLE, VOID, DRIVE_CONTACT, PIERCING, TYPED_AREA }
    private static final int CAPACITY = 32;
    private static final Map<ServerLevel, ArrayDeque<String>> RECENT = new HashMap<>();
    private record Origin(EntitySlashEffect effect, Family family, UUID owner, UUID action) {}
    private record Phase(ServerLevel level, Family family, UUID owner, Entity direct, String phase) {}
    private static final Phase UNTRACKED = new Phase(null, null, null, null, "");
    private static final int MAX_EFFECTS = 128;
    private static final Map<ServerLevel, LinkedHashMap<UUID, Origin>> EFFECTS = new HashMap<>();
    private static final ThreadLocal<ArrayDeque<Phase>> PHASES = new ThreadLocal<>();
    private LocalStrikeRuntime() {}

    public static boolean insert(Level world, Entity entity, Family family) {
        boolean accepted = world.addFreshEntity(entity);
        if (accepted && world instanceof ServerLevel level && entity instanceof EntitySlashEffect effect)
            remember(level, effect, family);
        return accepted;
    }

    public static EntitySlashEffect trackDriveContact(EntitySlashEffect effect) {
        // Native factory returns the object even when addFreshEntity was rejected.
        if (effect != null && effect.level() instanceof ServerLevel level
                && level.getServer().isSameThread() && ESCoreMotionConfig.reconstructLocalDefense()
                && level.getEntity(effect.getUUID()) == effect) remember(level, effect, Family.DRIVE_CONTACT);
        return effect;
    }

    private static void remember(ServerLevel level, EntitySlashEffect effect, Family family) {
        if (!level.getServer().isSameThread() || !ESCoreMotionConfig.reconstructLocalStrike()
                || !(effect.getShooter() instanceof ServerPlayer player) || !managed(level, player)) return;
        var cast = CastScope.current();
        UUID action = null;
        if (cast != null && cast.owner().equals(player.getUUID()) && cast.dimension().equals(level.dimension().location())) {
            var key = new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID,
                    switch (family) {
                        case SAKURA -> "native_sakura_arc";
                        case CIRCLE -> "native_circle_arc";
                        case VOID -> "native_void_arc";
                        case DRIVE_CONTACT -> "native_drive_contact";
                        default -> throw new IllegalArgumentException("not an entity family");
                    });
            var identity = AbilityDispatcher.observeNative(level, cast, CastScope.currentAction(), key, effect.getUUID());
            if (identity != null) action = identity.id();
        }
        var effects = EFFECTS.computeIfAbsent(level, ignored -> new LinkedHashMap<>());
        if (effects.size() >= MAX_EFFECTS) effects.remove(effects.keySet().iterator().next());
        effects.put(effect.getUUID(), new Origin(effect, family, player.getUUID(), action));
        record(level, family + " inserted entity=" + effect.getUUID() + " action=" + (action == null ? "unscoped" : action));
    }

    /** Observe the impulse at the native call site; this never teleports or writes a second velocity. */
    public static void afterPiercingMotion(LivingEntity source, net.minecraft.world.phys.Vec3 before) {
        if (!(source instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || !ESCoreMotionConfig.reconstructLocalStrike()
                || !managed(level, player)) return;
        var delta = source.getDeltaMovement().subtract(before);
        record(level, "PIERCING impulse=" + delta + " grounded=" + source.onGround());
    }

    public static List<Entity> aroundDirect(LivingEntity source, Family family, Supplier<List<Entity>> nativeArea) {
        if (!(source instanceof ServerPlayer player) || !(player.level() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || !ESCoreMotionConfig.reconstructLocalStrike()
                || !managed(level, player))
            return around(null, nativeArea);
        var cast = CastScope.current();
        String id = cast != null && cast.owner().equals(player.getUUID()) && cast.dimension().equals(level.dimension().location())
                ? cast.castId().toString() : "unscoped";
        return around(new Phase(level, family, player.getUUID(), player, "cast=" + id), nativeArea);
    }

    public static List<Entity> aroundEffect(EntitySlashEffect effect, Entity direct, Supplier<List<Entity>> nativeArea) {
        return aroundEffect(effect, direct, "", nativeArea);
    }

    private static List<Entity> aroundEffect(EntitySlashEffect effect, Entity direct, String stage,
                                             Supplier<List<Entity>> nativeArea) {
        if (!(effect.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !ESCoreMotionConfig.reconstructLocalStrike()) return around(null, nativeArea);
        var effects = EFFECTS.get(level);
        Origin origin = effects == null ? null : effects.get(effect.getUUID());
        if (origin == null || origin.effect() != effect || effect.getShooter() == null
                || !origin.owner().equals(effect.getShooter().getUUID())
                || (!stage.isEmpty() && origin.family() != Family.VOID)) return around(null, nativeArea);
        return around(new Phase(level, origin.family(), origin.owner(), direct,
                stage + "entity=" + effect.getUUID() + " age=" + effect.tickCount + " action=" + origin.action()), nativeArea);
    }

    static Family defenseFamily(Entity direct, Entity owner) {
        var stack = PHASES.get();
        var phase = stack == null ? null : stack.peek();
        if (phase == null || phase.level() == null || owner == null || direct != phase.direct()
                || owner.level() != phase.level() || direct.level() != phase.level()
                || !phase.owner().equals(owner.getUUID())) return null;
        return phase.family();
    }

    public static void aroundVoidFinish(EntitySlashEffect effect, Runnable original) {
        aroundEffect(effect, effect, "expiry ", () -> { original.run(); return null; });
    }

    private static List<Entity> around(Phase phase, Supplier<List<Entity>> nativeArea) {
        var stack = PHASES.get();
        if (phase == null && stack == null) return nativeArea.get();
        if (stack == null) { stack = new ArrayDeque<>(); PHASES.set(stack); }
        // Unknown nested area suppresses the enclosing measurement rather than inheriting it.
        stack.push(phase == null ? UNTRACKED : phase);
        try {
            var result = nativeArea.get();
            if (phase != null && result != null)
                record(phase.level(), phase.family() + " " + phase.phase() + " returned_targets=" + result.size());
            return result;
        } finally {
            stack.pop();
            if (stack.isEmpty()) PHASES.remove();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void damage(LivingDamageEvent event) {
        var stack = PHASES.get();
        if (stack == null || event.isCanceled() || !Float.isFinite(event.getAmount()) || event.getAmount() <= 0) return;
        var phase = stack.peek();
        var source = event.getSource();
        if (phase.level() == null || event.getEntity().level() != phase.level()
                || source.getDirectEntity() != phase.direct() || source.getEntity() == null
                || !phase.owner().equals(source.getEntity().getUUID())) return;
        record(phase.level(), phase.family() + " " + phase.phase() + " damage_event="
                + event.getAmount() + " target=" + event.getEntity().getUUID());
    }

    static boolean managed(ServerLevel level, ServerPlayer owner) {
        return owner != null && owner.level() == level && owner.isAlive() && CombatOwnership.isManagedSword(owner);
    }

    private static void record(ServerLevel level, String value) {
        var entries = RECENT.computeIfAbsent(level, ignored -> new ArrayDeque<>());
        if (entries.size() == CAPACITY) entries.removeFirst();
        entries.addLast(level.getGameTime() + " " + value);
    }

    public static List<String> recent(ServerLevel level) {
        if (!level.getServer().isSameThread()) return List.of();
        var entries = RECENT.get(level);
        return entries == null ? List.of() : List.copyOf(entries);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        RECENT.clear();
        EFFECTS.clear();
        PHASES.remove();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            RECENT.remove(level);
            EFFECTS.remove(level);
        }
    }
}
