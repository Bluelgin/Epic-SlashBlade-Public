package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESArtsRuntime;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.injection.Redirect;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * There must be exactly one authority for a basic strike. Resharped normally
 * runs a native combo on Item#onLeftClickEntity and returns true, preventing
 * Epic Fight's later vanilla Player#attack from completing.
 *
 * Battle mode: let EF's strike run through vanilla damage/hurtEnemy once, and
 * never generate a competing native combo. A currently active Epic Fight hit
 * is also allowed to finish across a mode-switch boundary.
 * Mining/vanilla mode: leave Resharped exactly as it was.
 */
@Mixin(value = ItemSlashBlade.class, remap = false)
public abstract class ItemSlashBladeMixin {
    // Pinned 8090912 bytecode: lambda$inventoryTick$15 calls the resolver
    // (which can advance timeout/click callbacks) and then ComboState.tickAction.
    // Wrap only these exact calls, not the entire inventoryTick or event bus.
    @Redirect(method = "lambda$inventoryTick$15(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;IZLmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;)V",
            at = @At(value = "INVOKE", target = "Lmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;resolvCurrentComboState(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/resources/ResourceLocation;"),
            remap = false)
    private static ResourceLocation es$traceNativeArtResolution(ISlashBladeState state, LivingEntity user,
            ItemStack stack, Level level, Entity entity, int slot, boolean selected, ISlashBladeState originalState) {
        return ESArtsRuntime.withNativeInventoryContext(user, stack, state,
                () -> state.resolvCurrentComboState(user));
    }

    @Redirect(method = "lambda$inventoryTick$15(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;IZLmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;)V",
            at = @At(value = "INVOKE", target = "Lmods/flammpfeil/slashblade/registry/combo/ComboState;tickAction(Lnet/minecraft/world/entity/LivingEntity;)V"),
            remap = false)
    private static void es$traceNativeArtTick(ComboState combo, LivingEntity user,
            ItemStack stack, Level level, Entity entity, int slot, boolean selected, ISlashBladeState state) {
        ESArtsRuntime.withNativeInventoryContext(user, stack, state, () -> {
            combo.tickAction(user);
            return null;
        });
    }

    @Inject(method = {"use", "m_7203_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void es$skipNativeRightClick(Level level, Player user, InteractionHand hand,
            CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir) {
        if (CombatOwnership.isManagedSword(user)) {
            cir.setReturnValue(InteractionResultHolder.pass(user.getItemInHand(hand)));
        }
    }

    @Inject(method = {"onUseTick", "m_5929_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void es$skipNativeHold(Level level, LivingEntity user, ItemStack stack,
            int ticksLeft, CallbackInfo ci) {
        if (CombatOwnership.isManagedSword(user)) ci.cancel();
    }

    /**
     * Block only the actual native item release when Epic Fight owns input.
     * Resharped's shared SA selector stays callable by native compositions:
     * selecting a follow-up is not a second player release or a new ESB fee.
     */
    @Inject(method = {"releaseUsing", "m_5551_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void es$noSecondaryChargeInEfMode(ItemStack stack, Level level,
            LivingEntity user, int ticksLeft, CallbackInfo ci) {
        if (CombatOwnership.isManagedSword(user)) ci.cancel();
    }

    @Inject(method = "onLeftClickEntity", at = @At("HEAD"), cancellable = true, remap = false)
    private void sb_ef_bridge$epicFightOwnsStrike(ItemStack stack, Player player, Entity target,
                                                   CallbackInfoReturnable<Boolean> cir) {
        if (CombatOwnership.isManagedSword(player) || CombatOwnership.isEpicFightHit(player)) {
            cir.setReturnValue(false);
        }
    }
}
