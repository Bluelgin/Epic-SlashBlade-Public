package dev.bluelgin.slashbladeef.mixin;

import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value=EntityAbstractSummonedSword.class,remap=false)
public interface ESWaveNativeAccess {
    @Invoker("isAlreadyHit") boolean es$alreadyHit(Entity entity);
}
