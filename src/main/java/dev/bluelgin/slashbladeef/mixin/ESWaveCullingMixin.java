package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.client.ESWaveClient;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Client-only: reconstructed ribbons can extend outside the native small box.
 * Pinned 1.20.1 EntityRenderer.shouldRender / m_5523_. Other renderers unchanged. */
@Mixin(value=EntityRenderer.class,remap=false)
public abstract class ESWaveCullingMixin {
    @Inject(method={"shouldRender","m_5523_"},at=@At("HEAD"),cancellable=true,remap=false)
    private void es$waveBounds(Entity entity,Frustum frustum,double x,double y,double z,CallbackInfoReturnable<Boolean> cir){
        if(entity.getClass()!=EntityDrive.class)return;
        Boolean visible=ESWaveClient.visible((EntityDrive)entity,frustum,x,y,z);
        if(visible!=null)cir.setReturnValue(visible);
    }
}
