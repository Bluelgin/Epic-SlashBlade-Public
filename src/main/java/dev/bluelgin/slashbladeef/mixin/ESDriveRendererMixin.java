package dev.bluelgin.slashbladeef.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.client.ESWaveClient;
import mods.flammpfeil.slashblade.client.renderer.entity.DriveRenderer;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the server-confirmed reconstructed native wave gets the baseline mesh. */
@Mixin(value=DriveRenderer.class,remap=false)
public abstract class ESDriveRendererMixin {
    @Inject(method="render(Lmods/flammpfeil/slashblade/entity/EntityDrive;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At("HEAD"),cancellable=true,remap=false)
    private void es$waveMesh(EntityDrive drive,float yaw,float partial,PoseStack pose,MultiBufferSource buffers,int light,CallbackInfo ci){
        if(ESWaveClient.render(drive,partial,pose,buffers))ci.cancel();
    }
}
