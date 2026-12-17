package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.world.entity.player.Player;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationBuilder;
import yesman.epicfight.api.animation.AnimationPlayer;
import yesman.epicfight.api.animation.property.AnimationProperty.ActionAnimationProperty;
import yesman.epicfight.api.animation.types.ActionAnimation;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.DynamicAnimation;
import yesman.epicfight.api.animation.types.EntityState;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * EF timing and body, native ComboState progression and movement. The only hit
 * stream is the existing native-callback -> ESComboPhaseRuntime bridge. Nothing
 * here calls an attack, grants immunity, or applies an additional impulse.
 */
public final class ESAirMotions {
    private static final String PREFIX = "es_air_";
    private static final Map<ESAirCadence, AnimationAccessor<AttackAnimation>> CONTACT =
            new EnumMap<>(ESAirCadence.class);
    private static final Map<ESAirCadence, AnimationAccessor<ActionAnimation>> BODY =
            new EnumMap<>(ESAirCadence.class);
    private static final Map<ESAirCadence, AnimationAccessor<AttackAnimation>> SOURCE_CONTACT =
            new EnumMap<>(ESAirCadence.class);
    private static final Map<ESAirCadence, AnimationAccessor<ActionAnimation>> SOURCE_BODY =
            new EnumMap<>(ESAirCadence.class);
    // Client-thread only. A layer reuses its AnimationPlayer, so the
    // accessor/player identities alone cannot distinguish two A2 plays.
    private static final Map<PlayerPatch<?>, Long> A2_EPOCH = new WeakHashMap<>();

    private ESAirMotions() {}

    static void registerInto(AnimationBuilder builder) {
        // Always register the same IDs on both sides; only server selection is gated.
        for (var beat : ESAirCadence.values()) {
            String path = "biped/es_air/" + beat.name().toLowerCase(Locale.ROOT);
            if (beat.phases() > 0) {
                CONTACT.put(beat, builder.<AttackAnimation>nextAccessor(path, a -> new AerialStrike(beat, a, false)));
                if (beat.id != null) SOURCE_CONTACT.put(beat, builder.<AttackAnimation>nextAccessor(
                        "biped/source/air/" + beat.id, a -> new AerialStrike(beat, a, true)));
            } else {
                BODY.put(beat, builder.<ActionAnimation>nextAccessor(path, a -> new Movement(beat, a, false)));
                if (beat.id != null) SOURCE_BODY.put(beat, builder.<ActionAnimation>nextAccessor(
                        "biped/source/air/" + beat.id, a -> new Movement(beat, a, true)));
            }
        }
    }

    private static ESAirCadence lookup(ResourceLocation combo) {
        return combo == null ? null : ESAirCadence.of(combo.getNamespace(), combo.getPath());
    }

    static String motionName(ResourceLocation combo) {
        var beat = lookup(combo);
        return beat == null || beat.phases() == 0 || !ESCoreMotionConfig.fullNativeActionsEnabled()
                ? null : PREFIX + beat.id;
    }

    static AnimationAccessor<? extends AttackAnimation> asset(String name) {
        if (name == null || !name.startsWith(PREFIX)) return null;
        var beat = ESAirCadence.of("slashblade", name.substring(PREFIX.length()));
        return beat == null ? null : contact(beat);
    }

    static AnimationAccessor<? extends AttackAnimation> hitMotion(ServerPlayer player, ResourceLocation combo) {
        if (motionName(combo) == null || ESAnimationProfiles.hasOverride(player, combo)) return null;
        var beat = lookup(combo);
        if ((beat == ESAirCadence.DESCENT || beat == ESAirCadence.LAND)
                && ESAnimationProfiles.hasOverride(player, new ResourceLocation("slashblade", "aerial_cleave")))
            return null;
        return contact(beat);
    }

    static boolean isTimed(AttackAnimation animation) {
        return animation instanceof AerialStrike;
    }

    /** Sample exactly the phase belonging to the source callback, even on the first link tick. */
    static float sampleTime(ServerPlayer player, ResourceLocation combo,
            AnimationAccessor<? extends AttackAnimation> animation, float fallback) {
        var beat = lookup(combo);
        if (beat == null || animation == null || !animation.equals(contact(beat))) return fallback;
        long offset = ESComboPhaseRuntime.nativeTick(player, combo);
        return beat.contact(beat.phase(offset < 0 ? ComboState.getElapsed(player) : offset));
    }

    static boolean isTransition(ResourceLocation previous, ResourceLocation next) {
        var from = lookup(previous);
        return from != null && from.continuesTo(lookup(next));
    }

    /** A presentation follow-up only after Resharped actually changed the combo. */
    static boolean transition(ServerPlayer player, ResourceLocation previous, ResourceLocation next) {
        if (!isTransition(previous, next) || !ESCoreMotionConfig.fullNativeActionsEnabled()
                || !CombatOwnership.isManagedSword(player) || ESArtsRuntime.isNativeArtActive(player)
                || ESAnimationProfiles.hasOverride(player, previous) || ESAnimationProfiles.hasOverride(player, next)
                || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                || patch.getEntityState().hurt() || patch.getEntityState().knockDown()
                || CombatOwnership.isGuardActive(patch) || !playing(patch, lookup(previous))) return false;
        var beat = lookup(next);
        if (beat == ESAirCadence.LAND && !player.onGround()) return false;
        var motion = motion(beat);
        if (motion == null) return false;
        patch.playAnimationSynchronized(motion, 0.0F);
        return true;
    }

    /** Relay the velocity actually written by the native click/tick, never synthesize one. */
    static void syncVelocity(ServerPlayer player, ResourceLocation combo) {
        var beat = lookup(combo);
        if (beat == null || !ESCoreMotionConfig.fullNativeActionsEnabled() || player.onGround()
                || !CombatOwnership.isManagedSword(player) || !ESComboFallbackRuntime.isNativeCallbackAllowed(player)
                || ESArtsRuntime.isNativeArtActive(player)
                || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                || patch.getEntityState().hurt() || !playing(patch, beat)) return;
        double y = player.getDeltaMovement().y;
        if ((beat == ESAirCadence.B3 && ComboState.getElapsed(player) <= 1 && y > 0)
                || (beat == ESAirCadence.DESCENT && y < -0.5)) player.hurtMarked = true;
    }

    static void stopDive(ServerPlayer player) {
        if (!(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)) return;
        for (var beat : new ESAirCadence[] {ESAirCadence.DIVE, ESAirCadence.DESCENT}) {
            if (playing(patch, beat)) patch.stopPlaying(contact(beat));
        }
    }

    static void playMobility(ServerPlayerPatch patch, ESAirCadence beat) {
        if (beat.id == null && BODY.containsKey(beat)) patch.playAnimationSynchronized(BODY.get(beat), 0.0F);
    }

    static AnimationAccessor<? extends ActionAnimation> transitionMotion(ResourceLocation next) {
        var beat = lookup(next);
        return beat == null ? null : motion(beat);
    }

    /** Only the eight native quick-sheath callbacks seat the blade. The B3 wait does not. */
    public static float sheathAge(PlayerPatch<?> patch, float partialTicks) {
        for (var entry : BODY.entrySet()) {
            var beat = entry.getKey();
            if (!beat.seatsBlade()) continue;
            var animation = motion(beat);
            var playback = patch.getAnimator().getPlayer(animation).orElse(null);
            if (playback == null || !animation.equals(playback.getRealAnimation())) continue;
            if (!animation.equals(playback.getAnimation())) return 0;
            float time = Mth.lerp(partialTicks, playback.getPrevElapsedTime(), playback.getElapsedTime());
            return 0.45F * Mth.clamp(time / Math.min(.45F, beat.duration), 0, 1);
        }
        return -1;
    }

    private static AnimationAccessor<? extends ActionAnimation> motion(ESAirCadence beat) {
        if (beat == null) return null;
        var source = SOURCE_BODY.get(beat);
        return beat.phases() == 0 ? ESCoreMotionConfig.nativeSourceMotion() && ESNativePlayback.prepare(source)
                ? source : BODY.get(beat) : contact(beat);
    }

    private static AnimationAccessor<AttackAnimation> contact(ESAirCadence beat) {
        if (beat == null) return null;
        var source = SOURCE_CONTACT.get(beat);
        return ESCoreMotionConfig.nativeSourceMotion() && ESNativePlayback.prepare(source) ? source : CONTACT.get(beat);
    }

    private static yesman.epicfight.api.animation.AnimationClip airClip(
            ESAirCadence beat, AnimationAccessor<?> accessor, boolean source) {
        if (source) {
            var contacts = new float[3 * beat.phases()];
            for (int i = 0; i < beat.phases(); i++) {
                contacts[3 * i] = beat.preDelay(i);
                contacts[3 * i + 1] = beat.contact(i);
                contacts[3 * i + 2] = beat.end(i);
            }
            var clip = ESNativeClipSource.bake(accessor, beat.id, beat.duration, false, contacts);
            if (clip != null) return clip;
        }
        return ESAirRig.bake(beat);
    }

    private static boolean playing(LivingEntityPatch<?> patch, ESAirCadence beat) {
        var animation = motion(beat);
        if (animation == null) return false;
        var playback = patch.getAnimator().getPlayer(animation).orElse(null);
        return playback != null && animation.equals(playback.getRealAnimation());
    }

    public static boolean isPlaying(LivingEntityPatch<?> patch) {
        if (patch != null) for (var beat : ESAirCadence.values()) if (playing(patch, beat)) return true;
        return false;
    }

    public record A2InputFrame(AnimationPlayer playback, long epoch, float age, float recovery) {}

    /** Observe EF's installed A2 playback; never virtually evaluate the native graph on the client. */
    public static A2InputFrame a2InputFrame(PlayerPatch<?> patch) {
        if (patch == null || !patch.getOriginal().level().isClientSide()) return null;
        var accessor = contact(ESAirCadence.A2);
        if (accessor == null) return null;
        var playback = patch.getAnimator().getPlayer(accessor).orElse(null);
        if (playback == null || playback.isEnd() || !accessor.equals(playback.getRealAnimation())) return null;
        // Don't queue through a link whose clock isn't the A2 clip clock yet.
        float age = accessor.equals(playback.getAnimation()) ? playback.getElapsedTime() : Float.NaN;
        return new A2InputFrame(playback, A2_EPOCH.getOrDefault(patch, 0L), age, ESAirCadence.A2.recovery);
    }

    static boolean canStep(ServerPlayerPatch patch, ResourceLocation combo) {
        var beat = lookup(combo);
        return beat != null && !beat.isDive() && beat != ESAirCadence.LAND
                && playing(patch, beat) && patch.getEntityState().canBasicAttack();
    }

    /** Keep EF living motion out of the falling layer only during the real A2 re-input window. */
    private static int a2LivingMotion(LivingEntityPatch<?> patch, AnimationAccessor<AttackAnimation> id) {
        if (patch == null || !(patch.getOriginal() instanceof Player player)
                || !CombatOwnership.isManagedSword(player) || player.onGround() || !player.isAlive()
                || player.isPassenger() || player.isInWaterOrBubble() || player.onClimbable()
                || player.isFallFlying() || player.getAbilities().flying
                || patch.getEntityState().hurt() || patch.getEntityState().knockDown()
                || !(patch instanceof PlayerPatch<?> pp) || CombatOwnership.isGuardActive(pp)) return 0;
        var current = patch.getAnimator().getPlayer(id).orElse(null);
        if (current == null || !id.equals(current.getRealAnimation())) return 0;
        int timeout = ComboStateRegistry.AERIAL_RAVE_A2.get().getTimeoutMS();
        if (player instanceof ServerPlayer server) {
            if (!ESComboFallbackRuntime.isNativeCallbackAllowed(server) || ESArtsRuntime.isNativeArtActive(server)) return 0;
            return player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).map(blade -> {
                long age = player.level().getGameTime() - blade.getLastActionTime();
                return ComboStateRegistry.AERIAL_RAVE_A2.getId().equals(blade.getComboSeq())
                        && age >= 0 && age * 50 <= timeout ? 1 : 0;
            }).orElse(0);
        }
        // The tracking client has the synchronized EF animation before its
        // item NBT update; do not wait for a second, locally guessed combo.
        return current.getElapsedTime() * 1000F <= timeout ? 1 : 0;
    }

    private static final class AerialStrike extends AttackAnimation {
        private final ESAirCadence beat;
        private final boolean source;

        AerialStrike(ESAirCadence beat, AnimationAccessor<AttackAnimation> accessor, boolean source) {
            super(0.035F, accessor, Armatures.BIPED, phases(beat));
            this.beat = beat;
            this.source = source;
            // AttackAnimation defaults STOP_MOVEMENT to true even when shouldMove is false.
            addProperty(ActionAnimationProperty.STOP_MOVEMENT, false);
            addProperty(ActionAnimationProperty.MOVE_ON_LINK, false);
            if (source && beat == ESAirCadence.A2) {
                stateSpectrumBlueprint.newConditionalTimePair(patch -> a2LivingMotion(patch, accessor),
                                beat.recovery, beat.duration)
                        .addConditionalState(0, EntityState.UPDATE_LIVING_MOTION, true)
                        .addConditionalState(1, EntityState.UPDATE_LIVING_MOTION, false);
            }
        }

        private static Phase[] phases(ESAirCadence beat) {
            Phase[] phases = new Phase[beat.phases()];
            for (int i = 0; i < phases.length; i++) {
                phases[i] = new Phase(beat.start(i), beat.preDelay(i), beat.contact(i),
                        Math.min(beat.end(i), beat.recovery), beat.end(i), Armatures.BIPED.get().toolR, null);
            }
            return phases;
        }

        @Override public void loadAnimation() { animationClip = airClip(beat, getAccessor(), source); }
        @Override public void begin(LivingEntityPatch<?> patch) {
            super.begin(patch);
            if (beat == ESAirCadence.A2 && patch instanceof PlayerPatch<?> player
                    && patch.getOriginal().level().isClientSide()) A2_EPOCH.merge(player, 1L, Long::sum);
        }
        @Override public float getPlaySpeed(LivingEntityPatch<?> patch, DynamicAnimation animation) { return 1.0F; }
        @Override protected boolean shouldMove(float elapsed) { return false; }
        @Override protected void attackTick(LivingEntityPatch<?> patch, AssetAccessor<? extends DynamicAnimation> animation) {
            // No autonomous AttackAnimation sweep: the actual native callback is the single clock.
        }
    }

    /** Zero AttackAnimation phases for waiting, sheathing, jumps and tricks. */
    private static final class Movement extends ActionAnimation {
        private final ESAirCadence beat;
        private final boolean source;

        Movement(ESAirCadence beat, AnimationAccessor<ActionAnimation> accessor, boolean source) {
            super(0.045F, accessor, Armatures.BIPED);
            this.beat = beat;
            this.source = source;
            addProperty(ActionAnimationProperty.STOP_MOVEMENT, false);
            addProperty(ActionAnimationProperty.MOVE_ON_LINK, false);
            stateSpectrumBlueprint.clear();
            // The A2 wait must never block its native delayed B3 input. The
            // short take-off lock is not an evasion/iframe or a movement owner.
            float lock = beat == ESAirCadence.LIFT ? 0.17F : beat.id == null ? 0.10F : 0;
            if (lock > 0) newTimePair(0.0F, lock)
                    .addState(EntityState.CAN_BASIC_ATTACK, false)
                    .addState(EntityState.CAN_SKILL_EXECUTION, false)
                    .addState(EntityState.INACTION, true);
            newTimePair(0.0F, beat.duration).addState(EntityState.UPDATE_LIVING_MOTION, false);
        }

        @Override public void loadAnimation() { animationClip = airClip(beat, getAccessor(), source); }
        @Override protected boolean shouldMove(float elapsed) { return false; }
    }
}
