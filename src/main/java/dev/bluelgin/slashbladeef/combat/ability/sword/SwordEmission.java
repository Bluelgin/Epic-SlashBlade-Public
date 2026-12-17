package dev.bluelgin.slashbladeef.combat.ability.sword;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.*;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.entity.*;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** One typed native batch, caller owns cost. Native input remains independent.
 * Explicit finite owner standby is bounded and cannot become a free upkeep ring. */
public final class SwordEmission {
    public static final AbilityType<SwordSpec> TYPE=new AbilityType<>(new ResourceLocation(
            SlashBladeEpicFightBridge.MOD_ID,"emit_swords"),SwordSpec.class);
    private SwordEmission(){}
    private static Entity carrier(ServerLevel level,ServerPlayer owner,SwordSpec spec){
        if(spec.kind()==SwordKind.BASIC)return null;
        if(spec.target()==null)return owner;
        Entity target=level.getEntity(spec.target());
        if(target==null||target==owner||!target.isAlive()||target.isSpectator()
                ||!target.isPickable()||target.isAlliedTo(owner)||target.position().distanceToSqr(owner.position())>32*32)
            return null;
        return target;
    }
    private static Vec3 position(ServerPlayer owner,Entity carrier,SwordSpec spec){
        if(spec.kind()==SwordKind.BASIC)return owner.getEyePosition(1).add(spec.offset());
        if(spec.kind()==SwordKind.HEAVY_RAIN)return carrier.position().add(0,7,0);
        return carrier.position();
    }
    private static boolean loaded(ServerLevel level,Vec3 position){
        BlockPos p=BlockPos.containing(position);
        return !level.isOutsideBuildHeight(p)&&level.getWorldBorder().isWithinBounds(p)&&level.hasChunkAt(p);
    }
    public static void register(){
        AbilityDispatcher.register(TYPE,new AbilityExecutor<SwordSpec>(){
            @Override public Decision preflight(ServerLevel level,CastContext cast,SwordSpec spec){
                if(!ESCoreMotionConfig.reconstructSummoned())return Decision.UNSUPPORTED;
                ServerPlayer owner=level.getServer().getPlayerList().getPlayer(cast.owner());
                if(owner==null||owner.level()!=level||!owner.isAlive()||!CombatOwnership.isManagedSword(owner)
                        ||!SwordRuntime.canAccept(level,spec.count())||!SwordRuntime.canAcceptOwner(level,owner.getUUID(),spec.count()))
                    return Decision.REJECT;
                Entity mount=carrier(level,owner,spec);
                if(spec.kind()!=SwordKind.BASIC&&mount==null)return Decision.REJECT;
                Vec3 p=position(owner,mount,spec);
                // Native heavy-rain scatter is +-2.5 in X/Z. Check entire
                // possible rectangle before inserting any of the batch.
                if(!loaded(level,p))return Decision.REJECT;
                if(spec.kind()==SwordKind.HEAVY_RAIN)
                    for(int x:new int[]{-3,3})for(int z:new int[]{-3,3})
                        if(!loaded(level,p.add(x,0,z)))return Decision.REJECT;
                return Decision.ACCEPT;
            }
            @Override public ActionLedger.Authority authority(){return ActionLedger.Authority.NATIVE;}
            @Override public void execute(ServerLevel level,AbilityAction action,SwordSpec spec){
                ServerPlayer owner=level.getServer().getPlayerList().getPlayer(action.cast().owner());
                if(owner==null||owner.level()!=level||!owner.isAlive())throw new IllegalStateException("owner gone");
                Entity mount=carrier(level,owner,spec);
                if(spec.kind()!=SwordKind.BASIC&&mount==null)throw new IllegalStateException("carrier gone");
                int color=spec.color()!=null?spec.color():action.cast().bladeSnapshot().getCapability(ItemSlashBlade.BLADESTATE)
                        .map(ISlashBladeState::getColorCode).orElse(0xff3333ff);
                Vec3 pos=position(owner,mount,spec);
                for(int i=0;i<spec.count();i++){
                    EntityAbstractSummonedSword sword=switch(spec.kind()){
                        case BASIC -> new EntityAbstractSummonedSword(SlashBlade.RegistryEvents.SummonedSword,level);
                        case SPIRAL -> new EntitySpiralSwords(SlashBlade.RegistryEvents.SpiralSwords,level);
                        case STORM -> new EntityStormSwords(SlashBlade.RegistryEvents.StormSwords,level);
                        case BLISTERING -> new EntityBlisteringSwords(SlashBlade.RegistryEvents.BlisteringSwords,level);
                        case HEAVY_RAIN -> new EntityHeavyRainSwords(SlashBlade.RegistryEvents.HeavyRainSwords,level);
                    };
                    sword.setPos(pos.x,pos.y,pos.z);sword.setShooter(owner);
                    sword.setDamage(spec.damage());sword.setColor(color);sword.setRoll(spec.roll());
                    sword.setPierce((byte)spec.pierce());sword.setNoClip(spec.noClip());sword.setIsCritical(spec.critical());
                    sword.setDelay(spec.nativeDelay(i));
                    if(spec.kind()==SwordKind.BASIC){
                        Vec3 dir=spec.direction();
                        sword.shoot(dir.x,dir.y,dir.z,spec.speed(),0);
                    }else{
                        if(mount==null||!mount.isAlive()||mount.level()!=level||!sword.startRiding(mount,true))
                            throw new IllegalStateException("native mount rejected; no retry");
                        if(sword instanceof EntityHeavyRainSwords rain){
                            if(i>0)rain.setSpread(pos);rain.setXRot(-90);
                        }
                        // Only explicit owner arrays may remain free for a finite
                        // standby, never indefinitely. Persist a discard-on-load
                        // tag until actual native detachment.
                        sword.addTag(SwordRuntime.FINITE_TAG);
                    }
                    if(!level.addFreshEntity(sword)){
                        sword.stopRiding();
                        if(i==0&&spec.kind()==SwordKind.BASIC)
                            throw new AbilityExecutor.NoEffect("first native basic sword insertion refused");
                        throw new IllegalStateException("native sword insertion rejected; native state may already have changed");
                    }
                    if(!SwordRuntime.explicit(sword,action.cast(),action,i,spec.standbyTicks(),mount)){
                        if(spec.kind()!=SwordKind.BASIC)sword.discard();
                        throw new IllegalStateException("native sword not observed; no retry");
                    }
                }
            }
        });
    }
    public static AbilityDispatcher.Result submit(ServerLevel level,CastContext cast,AbilityAction parent,SwordSpec spec,int delay){
        return AbilityDispatcher.submit(level,cast,parent,new AbilityRequest<>(TYPE,spec),delay,AbilityDispatcher.Lifetime.MANAGED_OWNER);
    }
}
