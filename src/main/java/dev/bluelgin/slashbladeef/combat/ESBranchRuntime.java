package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Server-owned alternatives to the third ground attack. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESBranchRuntime {
    private static final ResourceLocation A2 = new ResourceLocation("slashblade", "combo_a2");
    private static final ResourceLocation A3 = new ResourceLocation("slashblade", "combo_a3");
    private static final int MAX_SESSION_TICKS = 36;
    private static final Map<UUID, Active> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> MODIFIER_HELD = new ConcurrentHashMap<>();

    private record Active(ItemStack blade, ResourceLocation combo,
                          AnimationAccessor<? extends AttackAnimation> animation, long started) {}

    private ESBranchRuntime() {}

    public static void setModifier(ServerPlayer player, boolean held) {
        if (held && ESCoreMotionConfig.basicSwordDerivations()
                && CombatOwnership.isManagedSword(player)) {
            MODIFIER_HELD.put(player.getUUID(), true);
        } else {
            MODIFIER_HELD.remove(player.getUUID());
        }
    }

    /** Only inspect vanilla's already-resolved virtual next Combo. */
    public static ESBranchMotions.Branch choose(
            ServerPlayer player, ResourceLocation previous, ResourceLocation next) {
        if (!ESCoreMotionConfig.basicSwordDerivations() || !CombatOwnership.isManagedSword(player)
                || !player.onGround() || player.isSprinting() || previous == null || next == null
                || ESArtsRuntime.isNativeArtActive(player)) return null;
        // Keymapping-held state, not native Sneak, for stage-specific branches.
        if (!Boolean.TRUE.equals(MODIFIER_HELD.get(player.getUUID()))) return null;

        if (!previous.equals(A2) || !next.equals(A3)) return null;
        return ESBranchMotions.Branch.SWEEP;
    }

    public static void begin(ServerPlayer player, ItemStack blade, ResourceLocation nativeCombo,
                             ESBranchMotions.Branch branch,
                             AnimationAccessor<? extends AttackAnimation> animation) {
        if (!CombatOwnership.isManagedSword(player) || animation == null || branch == null
                || !A3.equals(nativeCombo)) return;
        ACTIVE.put(player.getUUID(), new Active(blade, nativeCombo, animation,
                player.level().getGameTime()));
    }

    public static void clear(ServerPlayer player) {
        ACTIVE.remove(player.getUUID());
    }

    private static Active current(ServerPlayer player) {
        Active active = ACTIVE.get(player.getUUID());
        if (active == null || !player.isAlive() || !ESCoreMotionConfig.basicSwordDerivations()
                || !CombatOwnership.isManagedSword(player) || ESArtsRuntime.isNativeArtActive(player)
                || active.blade() != player.getMainHandItem()
                || player.level().getGameTime() - active.started() > MAX_SESSION_TICKS) return null;
        boolean matches = active.blade().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> active.combo().equals(state.getComboSeq())).orElse(false);
        return matches ? active : null;
    }

    /** Suppress the native A3 callbacks while either EF branch is active. */
    public static boolean suppressNativeCallback(LivingEntity user) {
        return user instanceof ServerPlayer player && current(player) != null;
    }

    /** Lift fallback's EF hit veto solely for this actual branch animation. */
    public static boolean ownsEfHit(LivingEntityPatch<?> patch, AttackAnimation animation) {
        if (!(patch.getOriginal() instanceof ServerPlayer player)) return false;
        Active active = current(player);
        return active != null && active.animation().get() == animation;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()
                || !(event.player instanceof ServerPlayer player)) return;
        Active active = ACTIVE.get(player.getUUID());
        if (active == null) return;
        Active valid = current(player);
        if (valid == null) {
            ACTIVE.remove(player.getUUID(), active);
            return;
        }
        long age = player.level().getGameTime() - active.started();
        if (age > 2 && EpicFightCapabilities.getPlayerPatch(player) instanceof ServerPlayerPatch patch) {
            var playback = patch.getAnimator().getPlayerFor(active.animation());
            if (!active.animation().equals(playback.getRealAnimation())) {
                ACTIVE.remove(player.getUUID(), active);
                active.blade().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
                    if (active.combo().equals(state.getComboSeq()))
                        state.setComboSeq(state.getComboRoot());
                });
                ESComboFallbackRuntime.clear(player);
                return;
            }
        }

    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            clear(player);
            MODIFIER_HELD.remove(player.getUUID());
        }
    }
}
