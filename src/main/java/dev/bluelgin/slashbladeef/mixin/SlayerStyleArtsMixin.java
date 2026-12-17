package dev.bluelgin.slashbladeef.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESAirMobility;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import dev.bluelgin.slashbladeef.combat.ESMobilityRouter;
import mods.flammpfeil.slashblade.ability.SlayerStyleArts;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import net.minecraftforge.event.TickEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * V-key ability arbitration in fusion mode. ES validates EF action state and
 * supplies the EF lock-on target; native validated displacement executes once.
 */
@Mixin(value = SlayerStyleArts.class, remap = false)
public abstract class SlayerStyleArtsMixin {
    @Inject(method = "onInputChange", at = @At("HEAD"), cancellable = true, remap = false)
    private void es$dispatchNativeTrick(InputCommandEvent event, CallbackInfo ci) {
        if (!CombatOwnership.isManagedSword(event.getEntity())) return;
        ESMobilityRouter.dispatch(event);
        ci.cancel();
    }

    @Inject(method = "handleTickStart", at = @At("HEAD"), cancellable = true, remap = false)
    private void es$advanceOnlyApprovedTrickTimers(TickEvent.PlayerTickEvent event, CallbackInfo ci) {
        if (!CombatOwnership.isManagedSword(event.player)) return;
        ESMobilityRouter.tickManagedTricks(event);
        ci.cancel();
    }

    @WrapOperation(method = "applyBasicTrickEffects", at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/ability/Untouchable;setUntouchable(Lnet/minecraft/world/entity/LivingEntity;I)V"),
            require = 1, allow = 1, remap = false)
    private void es$noExtraVImmunity(LivingEntity entity, int ticks, Operation<Void> original) {
        if (!ESAirMobility.skipNativeImmunity(entity)) original.call(entity, ticks);
    }

    @WrapOperation(method = "prepareTeleportEffects", at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/ability/Untouchable;setUntouchable(Lnet/minecraft/world/entity/LivingEntity;I)V"),
            require = 1, allow = 1, remap = false)
    private static void es$noArrivalImmunity(LivingEntity entity, int ticks, Operation<Void> original) {
        if (!ESAirMobility.skipNativeImmunity(entity)) original.call(entity, ticks);
    }

    @Inject(method = "executeAirTrickTeleport", at = @At("HEAD"), cancellable = true, remap = false)
    private void es$validateArrival(Player player, CallbackInfo ci) {
        if (ESAirMobility.cancelBlockedArrival(player)) ci.cancel();
    }
}
