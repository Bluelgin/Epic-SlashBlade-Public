package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESArtsRuntime;
import mods.flammpfeil.slashblade.ability.SuperSlashArts;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import java.util.function.Consumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Native sprint-standstill super art is a queued combat action. Preserve its
 * blade data but don't let it run outside EF's skill state machine. The second
 * gate covers scheduled callbacks after a mode change.
 */
@Mixin(value = SuperSlashArts.class, remap = false)
public abstract class SuperSlashArtsMixin {
    @Inject(method = "onInputChange", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$useEpicFightInnateSkill(InputCommandEvent event, CallbackInfo ci) {
        if (CombatOwnership.isManagedSword(event.getEntity())) ci.cancel();
    }

    @Inject(method = "releaseSSA", at = @At("HEAD"), cancellable = true, remap = false)
    private static void sb_ef_bridge$noQueuedNativeSuperArt(ServerPlayer player, CallbackInfo ci) {
        if (CombatOwnership.isManagedSword(player) && !ESArtsRuntime.isSelecting(player)) ci.cancel();
    }
    @WrapOperation(method = "lambda$releaseSSA$6", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;m_41622_(ILnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;)V"),
            require = 1, allow = 1, remap = false)
    private static <T extends LivingEntity> void es$deferSuperWear(ItemStack blade, int wear, T user,
                                                                  Consumer<T> broken, Operation<Void> original) {
        if (!ESArtsRuntime.isSelecting(user)) original.call(blade, wear, user, broken);
    }
}
