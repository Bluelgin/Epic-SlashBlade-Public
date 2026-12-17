package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.wave.WaveAccess;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveCollision;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.event.ForgeEventFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Only exact adopted Drive receives edge-wall sweep. Keep actual native
 * Forge projectile impact event, actual block position and cancellation. */
@Mixin(value=EntityAbstractSummonedSword.class,remap=false)
public abstract class ESWaveBlockCollisionMixin {
    @Redirect(method={"tick","m_8119_"},at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;m_45547_(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"),remap=false)
    private BlockHitResult es$edgeWall(Level level,ClipContext context){
        BlockHitResult nativeHit=level.clip(context);
        Object self=this;
        if(self instanceof EntityDrive drive&&self instanceof WaveAccess access&&access.esb$isManagedWave()){
            var start=drive.position();
            var wall=WaveCollision.wallContact(drive,start,start.add(drive.getDeltaMovement()),nativeHit);
            access.esb$recordWall(wall);
            if(wall!=null)return wall.hit();
        }
        return nativeHit;
    }
    @Redirect(method={"tick","m_8119_"},at=@At(value="INVOKE",
            target="Lnet/minecraftforge/event/ForgeEventFactory;onProjectileImpact(Lnet/minecraft/world/entity/projectile/Projectile;Lnet/minecraft/world/phys/HitResult;)Z"),remap=false)
    private boolean es$observeWallAttempt(Projectile projectile,HitResult hit){
        boolean canceled=ForgeEventFactory.onProjectileImpact(projectile,hit);
        if(projectile instanceof WaveAccess access&&access.esb$isManagedWave()){
            if(hit.getType()==HitResult.Type.BLOCK)access.esb$nativeWallAttempted();
            if(canceled&&hit instanceof EntityHitResult entityHit)access.esb$nativeEntityCanceled(entityHit.getEntity());
        }
        return canceled;
    }
}
