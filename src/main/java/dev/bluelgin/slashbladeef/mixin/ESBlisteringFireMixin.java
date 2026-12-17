package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.sword.SwordFireAccess;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordRuntime;
import mods.flammpfeil.slashblade.entity.EntityBlisteringSwords;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=EntityBlisteringSwords.class,remap=false)
public abstract class ESBlisteringFireMixin implements SwordFireAccess {
    @Shadow private long fireTime;
    @Override public void esb$armAt(long nativeAge){fireTime=nativeAge;}
    // Native input release is not the authority for an explicitly composed
    // finite array. Its caller-owned standby ends at the recorded server time.
    @Inject(method="lambda$rideTick$8",at=@At("HEAD"),cancellable=true,remap=false)
    private void esb$explicitArm(mods.flammpfeil.slashblade.capability.inputstate.IInputState input,CallbackInfo ci){
        if(SwordRuntime.ownsFiniteStandby((EntityBlisteringSwords)(Object)this))ci.cancel();
    }
}
