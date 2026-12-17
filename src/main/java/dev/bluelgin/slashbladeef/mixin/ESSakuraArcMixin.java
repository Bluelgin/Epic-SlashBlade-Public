package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeRuntime;
import mods.flammpfeil.slashblade.slasharts.SakuraEnd;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = SakuraEnd.class, remap = false)
public abstract class ESSakuraArcMixin {
    @Redirect(method = "doSlash(Lnet/minecraft/world/entity/LivingEntity;FILnet/minecraft/world/phys/Vec3;ZZDLmods/flammpfeil/slashblade/util/KnockBacks;)Lmods/flammpfeil/slashblade/entity/EntitySlashEffect;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1, allow = 1, remap = false)
    private static boolean esb$recordSakura(Level level, Entity entity) {
        return LocalStrikeRuntime.insert(level, entity, LocalStrikeRuntime.Family.SAKURA);
    }
}
