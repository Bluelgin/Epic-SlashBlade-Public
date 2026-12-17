package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeRuntime;
import dev.bluelgin.slashbladeef.combat.ability.local.DriveOpeningCollision;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = ComboStateRegistry.class, remap = false)
public abstract class ESDriveContactDefenseMixin {
    @Redirect(method = "lambda$static$365(Lnet/minecraft/world/entity/LivingEntity;)V",
            at = @At(value = "INVOKE", target = "Lmods/flammpfeil/slashblade/util/AttackManager;doSlash(Lnet/minecraft/world/entity/LivingEntity;FLnet/minecraft/world/phys/Vec3;ZZD)Lmods/flammpfeil/slashblade/entity/EntitySlashEffect;"),
            require = 1, allow = 1, remap = false)
    private static EntitySlashEffect esb$stampHorizontalOpening(LivingEntity user, float roll, Vec3 offset,
                                                               boolean mute, boolean critical, double ratio) {
        EntitySlashEffect effect = AttackManager.doSlash(user, roll, offset, mute, critical, ratio);
        DriveOpeningCollision.admit(effect, user, ratio);
        return LocalStrikeRuntime.trackDriveContact(effect);
    }

    @Redirect(method = {"lambda$static$371(Lnet/minecraft/world/entity/LivingEntity;)V",
            "lambda$static$377(Lnet/minecraft/world/entity/LivingEntity;)V"},
            at = @At(value = "INVOKE", target = "Lmods/flammpfeil/slashblade/util/AttackManager;doSlash(Lnet/minecraft/world/entity/LivingEntity;FLnet/minecraft/world/phys/Vec3;ZZD)Lmods/flammpfeil/slashblade/entity/EntitySlashEffect;"),
            require = 2, allow = 2, remap = false)
    private static EntitySlashEffect esb$trackNativeAdjacentSlash(LivingEntity user, float roll, Vec3 offset,
                                                                 boolean mute, boolean critical, double ratio) {
        return LocalStrikeRuntime.trackDriveContact(AttackManager.doSlash(user, roll, offset, mute, critical, ratio));
    }
}
