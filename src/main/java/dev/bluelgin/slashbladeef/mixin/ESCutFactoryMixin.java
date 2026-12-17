package dev.bluelgin.slashbladeef.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutAccess;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import mods.flammpfeil.slashblade.slasharts.JudgementCut;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Record Super formation at the precise native spawn after selection and exclusions. */
@Mixin(value=JudgementCut.class,remap=false)
public abstract class ESCutFactoryMixin {
    @WrapOperation(method="doJudgementCutSuper(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/List;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),
            require=1,allow=1,remap=false)
    private static boolean esb$markSuperCut(Level level,Entity entity,Operation<Boolean> original) {
        if (!level.isClientSide() && entity.getClass() == EntityJudgementCut.class)
            ((CutAccess)(Object)entity).esb$markSuperCut();
        return original.call(level,entity);
    }
}
