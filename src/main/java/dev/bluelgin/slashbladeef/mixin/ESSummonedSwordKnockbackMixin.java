package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.sword.SwordDefense;
import mods.flammpfeil.slashblade.entity.*;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.world.phys.EntityHitResult;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordHitAccess;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordRuntime;
import java.util.function.Consumer;

/** Each pinned special native onHitEntity has exactly one KnockBacks.action
 * consumer invocation before base hit. Native mob stun is unaffected. */
@Mixin(value={EntitySpiralSwords.class,EntityStormSwords.class,EntityBlisteringSwords.class,EntityHeavyRainSwords.class},remap=false)
public abstract class ESSummonedSwordKnockbackMixin {
    @Inject(method={"onHitEntity","m_5790_"},at=@At("HEAD"),cancellable=true,remap=false)
    private void esb$stopIntercepted(EntityHitResult result,CallbackInfo ci){
        if(((SwordHitAccess)(Object)this).esb$intercepted())ci.cancel();
    }
    @Inject(method={"rideTick","m_6083_"},at=@At("HEAD"),cancellable=true,remap=false)
    private void esb$finiteContract(CallbackInfo ci){
        if(!SwordRuntime.checkFinite((EntityAbstractSummonedSword)(Object)this))ci.cancel();
    }
    @Redirect(method={"onHitEntity","m_5790_"},at=@At(value="INVOKE",
            target="Ljava/util/function/Consumer;accept(Ljava/lang/Object;)V"),remap=false)
    private void esb$nativeKnockback(Consumer<Object> callback,Object victim){
        if(victim instanceof LivingEntity living)
            SwordDefense.beforeKnockback((EntityAbstractSummonedSword)(Object)this,living,()->callback.accept(victim));
        else callback.accept(victim);
    }
}
