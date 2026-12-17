package dev.bluelgin.slashbladeef.combat;

import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import yesman.epicfight.api.animation.AnimationClip;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationBuilder;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.JointTransform;
import yesman.epicfight.api.animation.Keyframe;
import yesman.epicfight.api.animation.TransformSheet;
import yesman.epicfight.api.animation.property.AnimationProperty.ActionAnimationProperty;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.DynamicAnimation;
import yesman.epicfight.api.animation.types.EntityState;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * A closed, versioned compatibility lease for the ordinary Dangaku ground/air
 * chain. The addon decides its own branch and supplies every attack callback;
 * this contributes a non-root-moving, non-hitting EF body. No weapon IDs,
 * replacement damage, addon linkage or generic fallback.
 *
 * A registry namespace/key is not alone a grant. Only the exact reviewed
 * Resharped and Blade Tetra binaries can acquire a lease. An unrelated
 * callback cannot borrow the permission from the current blade's state:
 * callers pass the actual ComboState receiver, including native delegates.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESTetraDangakuCompat {
    private static final String ADDON_ID = "blade_tetra";
    private static final String TETRA_168_SHA = "c3dbef50ff92a27d39aa8bf5eb614b10ca69af6f68fa3702861d75e9ae2a429a";
    private static final String TETRA_171_HOTFIX_SHA = "4275273c372e79eeb225350c13160b0ba3305f15eb5ab0924cf19d96b5b36c26";
    private static final String NATIVE_SHA = "2a6eb8d2ead295cb3838b551b9f3cf0e81de97966dbc91b84cf2c7589f3a4361";
    private static final ResourceLocation ROOT = new ResourceLocation(ADDON_ID, "dangaku_root");
    private static final int LEASE_TICKS = 48;
    private static final Map<UUID, Lease> LEASES = new HashMap<>();
    private static volatile boolean verified;

    public enum Callback { CLICK, TICK, HIT }
    private enum Piece {
        SWEEP, RETURN, CIRCLE, HEAVY, AIR_SWEEP, AIR_RETURN, AIR_CIRCLE, AIR_HEAVY, RECOVERY, AIR_RECOVERY
    }

    /** Numeric durations come from the exact add-on's StyleBranchRules. */
    private enum Beat {
        SWEEP("sweep", "combo_a1", 11, Piece.SWEEP),
        RETURN("return", "combo_a2", 13, Piece.RETURN),
        CIRCLE("finish", "circle_slash", 18, Piece.CIRCLE),
        HEAVY("cleave", "combo_a4_ex", 24, Piece.HEAVY),
        AIR_SWEEP("air_first", "combo_a1", 11, Piece.AIR_SWEEP),
        AIR_RETURN("air_second", "combo_a2", 13, Piece.AIR_RETURN),
        AIR_CIRCLE("air_finish", "circle_slash", 18, Piece.AIR_CIRCLE),
        AIR_HEAVY("air_heavy", "combo_a4_ex", 24, Piece.AIR_HEAVY),
        RECOVER("recovery", null, 9, Piece.RECOVERY),
        CIRCLE_RECOVER("circle_recovery", null, 9, Piece.RECOVERY),
        AIR_RECOVER("air_recovery", null, 9, Piece.AIR_RECOVERY),
        AIR_CIRCLE_RECOVER("air_circle_recovery", null, 9, Piece.AIR_RECOVERY);

        final ResourceLocation id;
        final ResourceLocation delegate;
        final float duration;
        final Piece piece;
        AnimationAccessor<AttackAnimation> body;
        AnimationAccessor<StaticAnimation> tail;

        Beat(String path, String delegate, int ticks, Piece piece) {
            this.id = new ResourceLocation(ADDON_ID, "dangaku_" + path);
            this.delegate = delegate == null ? null : new ResourceLocation("slashblade", delegate);
            this.duration = ticks * .05F + .06F;
            this.piece = piece;
        }

        boolean airborne() { return switch (this) {
            case AIR_SWEEP, AIR_RETURN, AIR_CIRCLE, AIR_HEAVY, AIR_RECOVER, AIR_CIRCLE_RECOVER -> true;
            default -> false;
        }; }

        boolean follows(Beat next) {
            return this == next || switch (this) {
                case SWEEP, RETURN, HEAVY -> next == RECOVER;
                case CIRCLE -> next == CIRCLE_RECOVER;
                case AIR_SWEEP, AIR_RETURN, AIR_HEAVY -> next == AIR_RECOVER || next == RECOVER;
                case AIR_CIRCLE -> next == AIR_CIRCLE_RECOVER || next == CIRCLE_RECOVER;
                default -> false;
            };
        }

        AssetAccessor<? extends StaticAnimation> visual() { return delegate == null ? tail : body; }
        static Beat forId(ResourceLocation id) {
            for (Beat beat : values()) if (beat.id.equals(id)) return beat;
            return null;
        }
    }

    public static final class Prepared {
        private final ServerPlayer player;
        private final ItemStack blade;
        private final ISlashBladeState state;
        private final ResourceLocation previous;
        private final long last;
        private final Beat selected;

        private Prepared(ServerPlayer player, ItemStack blade, ISlashBladeState state, Beat selected) {
            this.player = player;
            this.blade = blade;
            this.state = state;
            this.previous = state.getComboSeq();
            this.last = state.getLastActionTime();
            this.selected = selected;
        }

        public AnimationAccessor<? extends AttackAnimation> motion() { return selected.body; }
    }

    private record Lease(Prepared prepared, ServerLevel level, long start, Beat shown, boolean confirmed) {}
    private record Track(AnimationAccessor<? extends StaticAnimation> source, float from, float to) {}
    private ESTetraDangakuCompat() {}

    @Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {}

        @SubscribeEvent
        public static void setup(FMLCommonSetupEvent event) {
            // Hash once during Forge setup, never while handling a swing. An
            // exploded dev directory or a different addon build fails closed.
            event.enqueueWork(() -> {
                if (!ModList.get().isLoaded(ADDON_ID)) return;
                // The published hotfix has byte-identical ordinary branch registrations,
                // aerial delegates and state rules. Its outer style constants and root
                // synchronization were audited separately; Hotfix2 is not admitted.
                verified = (matchesLoadedJar(ADDON_ID, "1.6.8", 12988404, TETRA_168_SHA)
                        || matchesLoadedJar(ADDON_ID, "1.7.1-hotfix", 13484896, TETRA_171_HOTFIX_SHA))
                        && matchesLoadedJar("slashblade", "1.9.65", 3852898, NATIVE_SHA);
                if (verified) LogUtils.getLogger().info(
                        "ESB: verified the exact Blade Tetra and Resharped binaries for the opt-in Dangaku compatibility lease.");
                else LogUtils.getLogger().info(
                        "ESB: the loaded Blade Tetra/Resharped artifacts do not match the audited Dangaku compatibility lease; no addon action will be enabled by this adapter.");
            });
        }

        private static boolean matchesLoadedJar(String id, String version, long size, String hash) {
            try {
                var file = ModList.get().getModFileById(id);
                if (file == null || file.getMods().stream().noneMatch(
                        info -> info.getModId().equals(id) && info.getVersion().toString().equals(version))) return false;
                var path = file.getFile().getFilePath();
                if (!Files.isRegularFile(path) || Files.size(path) != size) return false;
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (InputStream in = Files.newInputStream(path)) {
                    byte[] bytes = new byte[32768];
                    for (int read; (read = in.read(bytes)) > 0; ) digest.update(bytes, 0, read);
                }
                return MessageDigest.isEqual(digest.digest(), HexFormat.of().parseHex(hash));
            } catch (IOException | NoSuchAlgorithmException | RuntimeException unavailable) {
                return false;
            }
        }
    }

    public static Prepared prepare(ServerPlayer player, ItemStack blade, ISlashBladeState state, ResourceLocation next) {
        if (!verified || !ESCoreMotionConfig.fullNativeActionsEnabled() || player == null || state == null
                || !CombatOwnership.isManagedSword(player) || blade != player.getMainHandItem()
                || !ROOT.equals(state.getComboRoot()) || next == null || next.equals(state.getComboSeq())) return null;
        Beat beat = Beat.forId(next);
        if (beat == null || beat.delegate == null || beat.airborne() == player.onGround()
                || beat.body == null || !beat.body.isPresent()) return null;
        var reg = ComboStateRegistry.REGISTRY.get();
        if (!reg.containsKey(ROOT) || !reg.containsKey(beat.id) || !reg.containsKey(beat.delegate)) return null;
        return new Prepared(player, blade, state, beat);
    }

    public static boolean revalidate(ServerPlayer player, Prepared prepared) {
        return prepared != null && prepared.player == player
                && canUse(player, prepared.blade) && !player.isPassenger()
                && ROOT.equals(prepared.state.getComboRoot())
                && prepared.blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null) == prepared.state
                && Objects.equals(prepared.previous, prepared.state.getComboSeq())
                && prepared.last == prepared.state.getLastActionTime()
                && prepared.selected.airborne() != player.onGround();
    }

    public static boolean begin(ServerPlayer player, Prepared prepared) {
        if (!revalidate(player, prepared) || ESArtsRuntime.isNativeArtActive(player)) return false;
        LEASES.put(player.getUUID(), new Lease(prepared, player.serverLevel(), player.level().getGameTime(),
                prepared.selected, false));
        return true;
    }

    public static void finish(ServerPlayer player, Prepared prepared, boolean confirmed) {
        var lease = LEASES.get(player.getUUID());
        if (lease == null || lease.prepared() != prepared) return;
        if (!confirmed || approvedCurrent(player, lease) != prepared.selected) {
            // Nothing from a veto or reentrant replacement is allowed to keep the lease.
            LEASES.remove(player.getUUID(), lease);
            return;
        }
        LEASES.put(player.getUUID(), new Lease(prepared, lease.level(), lease.start(), lease.shown(), true));
    }

    public static boolean hasLease(LivingEntity user) {
        return user instanceof ServerPlayer player && LEASES.containsKey(player.getUUID());
    }

    private static boolean canUse(ServerPlayer player, ItemStack blade) {
        return verified && ESCoreMotionConfig.fullNativeActionsEnabled() && player.isAlive()
                && !player.isSpectator() && !player.isPassenger() && CombatOwnership.isManagedSword(player)
                && blade == player.getMainHandItem()
                && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch
                && !patch.getEntityState().hurt() && !patch.getEntityState().knockDown()
                && !CombatOwnership.isGuardActive(patch);
    }

    private static Beat approvedCurrent(ServerPlayer player, Lease lease) {
        Prepared p = lease.prepared();
        if (p.player != player || player.level() != lease.level() || !canUse(player, p.blade)
                || ESArtsRuntime.isNativeArtActive(player)
                || p.blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null) != p.state
                || !ROOT.equals(p.state.getComboRoot())) return null;
        long age = player.level().getGameTime() - lease.start(), last = p.state.getLastActionTime();
        if (age < 0 || age > LEASE_TICKS) return null;
        Beat current = Beat.forId(p.state.getComboSeq());
        if (current == p.selected) return last == lease.start() ? current : null;
        // Never authorize a MotionEvent replacement before the approved click.
        return lease.confirmed() && current != null && p.selected.follows(current)
                && current.delegate == null && last >= lease.start() && last <= player.level().getGameTime()
                ? current : null;
    }

    public static boolean callbackAllowed(LivingEntity user, ComboState receiver, Callback callback) {
        if (!(user instanceof ServerPlayer player) || receiver == null || callback == null) return false;
        var lease = LEASES.get(player.getUUID());
        if (lease == null) return false;
        Beat current = approvedCurrent(player, lease);
        if (current == null || (callback == Callback.TICK && !lease.confirmed())) return false;
        if (current.delegate == null && callback == Callback.HIT) return false;
        var registry = ComboStateRegistry.REGISTRY.get();
        if (registry.getValue(current.id) == receiver) return true;
        // Tetra delegates the whole original hook. Never match a foreign callback
        // by path/name or obtain its Consumer via reflection.
        return current.delegate != null && registry.getValue(current.delegate) == receiver;
    }

    public static void clear(ServerPlayer player) {
        var lease = LEASES.remove(player.getUUID());
        if (lease != null && lease.confirmed()
                && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch
                && playing(patch, lease.shown().visual())) {
            patch.stopPlaying(lease.shown().visual());
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        var lease = LEASES.get(player.getUUID());
        if (lease == null) return;
        Beat current = approvedCurrent(player, lease);
        if (!lease.confirmed() || current == null
                || !(EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch)
                || (patch.getEntityState().inaction() && !playing(patch, lease.shown().visual()))) {
            clear(player);
            return;
        }
        if (current == lease.shown() || current.visual() == null || !current.visual().isPresent()) return;
        patch.playAnimationSynchronized(current.visual(), 0.0F);
        LEASES.put(player.getUUID(), new Lease(lease.prepared(), lease.level(), lease.start(), current, true));
    }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
    }

    private static boolean playing(LivingEntityPatch<?> patch, AssetAccessor<? extends StaticAnimation> asset) {
        if (patch == null || asset == null) return false;
        var animation = patch.getAnimator().getPlayer(asset).orElse(null);
        return animation != null && asset.equals(animation.getRealAnimation());
    }

    public static boolean isPlaying(LivingEntityPatch<?> patch) {
        for (Beat beat : Beat.values()) if (playing(patch, beat.visual())) return true;
        return false;
    }

    public static void registerInto(AnimationBuilder builder) {
        // Register unconditionally on both sides, after existing assets, to
        // avoid differing accessor IDs when the add-on is not installed.
        for (Beat beat : Beat.values()) {
            String path = "biped/compat/dangaku/" + beat.id.getPath().substring("dangaku_".length());
            if (beat.delegate != null) {
                beat.body = builder.nextAccessor(path, accessor -> new Body(beat, accessor));
            } else {
                beat.tail = builder.nextAccessor(path, accessor -> new Tail(beat, accessor));
            }
        }
    }

    private static final class Body extends AttackAnimation {
        private final Beat beat;

        Body(Beat beat, AnimationAccessor<AttackAnimation> accessor) {
            super(.025F, accessor, Armatures.BIPED, new Phase(0.0F, 0.04F, 0.05F,
                    beat.duration, beat.duration, Armatures.BIPED.get().toolR, null));
            this.beat = beat;
            addProperty(ActionAnimationProperty.STOP_MOVEMENT, false);
            addProperty(ActionAnimationProperty.MOVE_ON_LINK, false);
            addProperty(ActionAnimationProperty.REMOVE_DELTA_MOVEMENT, false);
            // The real add-on graph owns the 4–7 / 8–12 tick split even while
            // this pose is visible. No borrowed long skill lock or extra evade.
            stateSpectrumBlueprint.clear();
            newTimePair(0.0F, beat.duration).addState(EntityState.UPDATE_LIVING_MOTION, false);
        }

        @Override public void loadAnimation() { animationClip = bake(beat); }
        @Override public float getPlaySpeed(LivingEntityPatch<?> patch, DynamicAnimation animation) { return 1.0F; }
        @Override protected boolean shouldMove(float elapsed) { return false; }
        @Override protected void attackTick(LivingEntityPatch<?> patch, AssetAccessor<? extends DynamicAnimation> animation) {}
    }

    private static final class Tail extends StaticAnimation {
        private final Beat beat;

        Tail(Beat beat, AnimationAccessor<StaticAnimation> accessor) {
            super(.045F, false, accessor, Armatures.BIPED);
            this.beat = beat;
        }

        @Override public void loadAnimation() { animationClip = bake(beat); }
    }

    private static List<Track> tracks(Piece piece) {
        return switch (piece) {
            case SWEEP -> List.of(new Track(Animations.TACHI_AUTO1, .05F, .46F));
            case RETURN -> List.of(new Track(Animations.TACHI_AUTO2, .04F, .49F));
            case CIRCLE -> List.of(new Track(Animations.TACHI_AUTO3, .06F, .43F),
                    new Track(Animations.UCHIGATANA_AUTO3, .08F, .45F));
            case HEAVY -> List.of(new Track(Animations.LONGSWORD_AUTO3, .03F, .54F),
                    new Track(Animations.TACHI_AUTO1, .05F, .46F));
            case AIR_SWEEP -> List.of(new Track(Animations.UCHIGATANA_AIR_SLASH, .04F, .49F));
            case AIR_RETURN -> List.of(new Track(Animations.LONGSWORD_AIR_SLASH, .05F, .49F));
            case AIR_CIRCLE -> List.of(new Track(Animations.UCHIGATANA_AIR_SLASH, .08F, .42F),
                    new Track(Animations.TACHI_AUTO3, .13F, .47F));
            case AIR_HEAVY -> List.of(new Track(Animations.LONGSWORD_AIR_SLASH, .04F, .36F),
                    new Track(Animations.GREATSWORD_AIR_SLASH, .07F, .48F));
            case RECOVERY -> List.of(new Track(Animations.UCHIGATANA_SHEATHING_AUTO, .29F, .58F));
            case AIR_RECOVERY -> List.of(new Track(Animations.UCHIGATANA_AIR_SLASH, .36F, .56F));
        };
    }

    private static AnimationClip bake(Beat beat) {
        var rig = Armatures.BIPED.get();
        var tracks = tracks(beat.piece);
        int count = Math.max(2, (int)Math.ceil(beat.duration * 60.0F));
        var clip = new AnimationClip();
        for (Joint joint : List.of(rig.rootJoint, rig.torso, rig.chest, rig.head,
                rig.shoulderR, rig.armR, rig.elbowR, rig.handR, rig.toolR,
                rig.shoulderL, rig.armL, rig.elbowL, rig.handL,
                rig.thighR, rig.thighL, rig.legR, rig.legL, rig.kneeR, rig.kneeL)) {
            var points = new ArrayList<Keyframe>(count + 1);
            for (int i = 0; i <= count; i++) {
                float t = i / (float)count;
                JointTransform pose = sample(tracks, joint, t);
                // The source animation contributes no translation to the actual entity.
                if (joint == rig.rootJoint) pose.translation().set(0F, 0F, 0F);
                points.add(new Keyframe(t * beat.duration, pose));
            }
            clip.addJointTransform(joint.getName(), new TransformSheet(points));
        }
        clip.setClipTime(beat.duration);
        clip.setBaked();
        return clip;
    }

    private static JointTransform sample(List<Track> tracks, Joint joint, float normalized) {
        if (tracks.size() == 1) return frame(tracks.get(0), joint, normalized);
        if (normalized < .50F) return frame(tracks.get(0), joint, normalized / .50F);
        var to = frame(tracks.get(1), joint, (normalized - .50F) / .50F);
        if (normalized >= .57F) return to;
        return JointTransform.interpolate(frame(tracks.get(0), joint, 1F), to, (normalized - .50F) / .07F);
    }

    private static JointTransform frame(Track track, Joint joint, float normalized) {
        var source = track.source().get().getAnimationClip();
        var sheet = source.getJointTransform(joint.getName());
        if (sheet == null) return JointTransform.empty();
        float t = Math.min(source.getClipTime(), track.from() + (track.to() - track.from()) * normalized);
        return sheet.getInterpolatedTransform(t).copy();
    }
}
