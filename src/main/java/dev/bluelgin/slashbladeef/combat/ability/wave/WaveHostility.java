package dev.bluelgin.slashbladeef.combat.ability.wave;

import mods.flammpfeil.slashblade.SlashBladeConfig;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;

/** Read-only ESB clash eligibility, deliberately not native hit eligibility.
 * TargetSelector.test mutates RevengeAttacker tags, so never run it speculatively.
 * Actual projectile damage still uses the native selector. */
public final class WaveHostility {
    private WaveHostility(){}
    public static boolean hostile(LivingEntity a,LivingEntity b){
        if(a==b||!a.isAlive()||!b.isAlive()||a.isSpectator()||b.isSpectator()
                ||a.isAlliedTo(b)||b.isAlliedTo(a))return false;
        if(a instanceof ServerPlayer x&&b instanceof ServerPlayer y)
            return SlashBladeConfig.PVP_ENABLE.get()&&x.canHarmPlayer(y)&&y.canHarmPlayer(x);
        if(pet(a)||pet(b))return false;
        // Explicit aggression or hostile mob opposition. No neutral-friendly clash
        // unless the native friendly-fire option actually permits it.
        if(aggressive(a,b)||aggressive(b,a))return true;
        if(a instanceof Player)return b instanceof Enemy;
        if(b instanceof Player)return a instanceof Enemy;
        return a instanceof Enemy&&b instanceof Enemy||SlashBladeConfig.FRIENDLY_ENABLE.get();
    }
    private static boolean pet(LivingEntity e){return e instanceof OwnableEntity o&&o.getOwner() instanceof Player;}
    private static boolean aggressive(LivingEntity a,LivingEntity b){
        return a.getLastHurtByMob()==b||a instanceof Mob m&&m.getTarget()==b;
    }
}
