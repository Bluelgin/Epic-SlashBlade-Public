package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeRuntime;
import mods.flammpfeil.slashblade.slasharts.CircleSlash;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = CircleSlash.class, remap = false)
public abstract class ESCircularArcMixin {
    @Redirect(method = "doCircleSlashAttack(Lnet/minecraft/world/entity/LivingEntity;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1, allow = 1, remap = false)
    private static boolean esb$recordCircle(Level level, Entity entity) {
        return LocalStrikeRuntime.insert(level, entity, LocalStrikeRuntime.Family.CIRCLE);
    }
}
