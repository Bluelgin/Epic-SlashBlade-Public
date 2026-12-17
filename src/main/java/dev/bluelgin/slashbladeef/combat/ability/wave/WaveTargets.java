package dev.bluelgin.slashbladeef.combat.ability.wave;

import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.entity.PartEntity;
import java.util.UUID;

/** A multipart target has one logical hit identity, not one per hitbox.
 * Native explicit force-hit calls still retain their original behavior. */
public final class WaveTargets {
    private WaveTargets(){}
    public static UUID identity(Entity entity){
        if(entity instanceof PartEntity<?> part)return part.getParent().getUUID();
        return entity.getUUID();
    }
    public static boolean otherWave(Entity entity){
        return entity instanceof EntityDrive&&entity instanceof WaveAccess access&&access.esb$isManagedWave();
    }
}
