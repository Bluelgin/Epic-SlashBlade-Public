package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.capability.concentrationrank.ConcentrationRankCapabilityProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ordinary EF melee owns all collisions; a detached original-model
 * SlashBlade flash is emitted during its actual EF attacking phase.
 * No EntitySlashEffect enters a world and no other attack callback is invoked.
 * Other complex native-hit fallback states are intentionally excluded.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESVisualSwingRuntime {
    private record Mark(String combo, long tick) {}
    private static final Map<UUID, Mark> LAST = new ConcurrentHashMap<>();
    private ESVisualSwingRuntime() {}

    public static void onAttackWindow(LivingEntityPatch<?> patch, AttackAnimation animation) {
        if (!(patch.getOriginal() instanceof ServerPlayer player)
                || !CombatOwnership.isManagedSword(player)
                || ESAnimationProfiles.isPreviewActive(player)
                || ESArtsRuntime.isNativeArtActive(player)
                || ESComboFallbackRuntime.isActive(player)
                || ESRapidSlashRuntime.visualOnly(player)) return;

        ResourceLocation combo = player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getComboSeq()).orElse(null);
        if (combo == null || !"slashblade".equals(combo.getNamespace())) return;
        boolean opening = "combo_a1".equals(combo.getPath()) || "combo_a2".equals(combo.getPath());
        if (!opening && !ESBasicSwordMotions.isForCombo(combo, animation.getAccessor())) return;

        long tick = player.level().getGameTime();
        Mark before = LAST.get(player.getUUID());
        // EF evaluates its strike window each tick. Render only on its first tick.
        if (before != null && before.combo().equals(combo.getPath())
                && tick - before.tick() <= 5) return;
        LAST.put(player.getUUID(), new Mark(combo.getPath(), tick));

        int color = player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getColorCode()).orElse(0xFFFFFF);
        var tune = ESAnimationProfiles.tuning(player, combo);
        float rank = player.getCapability(ConcentrationRankCapabilityProvider.RANK_POINT)
                .map(value -> value.getRankLevel(player.level().getGameTime())).orElse(0.0F);
        Vec3 forward = player.getLookAngle();
        float baseRoll = switch (combo.getPath()) {
            case "combo_a1" -> 75.0F;
            case "combo_a3" -> 55.0F;
            case "combo_a4" -> -55.0F;
            default -> -75.0F;
        };
        // Ordinary cuts use the legacy trail with the default visual style.
        // This packet is used only by clients that explicitly disable the
        // legacy renderer for modern-only visual comparison.
        ESArtsNetwork.broadcastVisualSlash(player, new ESArtsNetwork.VisualSlash(
            combo, player.getX() + forward.x * 0.45,
            player.getY() + player.getEyeHeight() * 0.75,
            player.getZ() + forward.z * 0.45,
            player.getYRot() + tune.yaw(), 0.0F,
            baseRoll + tune.roll(), 0.0F, color, rank, 1.0F, 8, true, false));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) LAST.remove(player.getUUID());
    }
}
