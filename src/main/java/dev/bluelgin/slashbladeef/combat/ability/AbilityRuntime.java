package dev.bluelgin.slashbladeef.combat.ability;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveCollision;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveChargeProfile;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveState;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveDefinition;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveProfiles;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Capture lineage at insertion, validate the finalized entity before its first simulation.
 * WaveEdge sets shooter and parameters after insertion. Never replace the returned entity. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AbilityRuntime {
    private static final int MAX_PENDING_PER_LEVEL = 256;
    private static final int MAX_PENDING_TICKS = 20;
    private static final ResourceLocation DRIVE = new ResourceLocation("sb_ef_bridge","drive");
    private static final Map<ServerLevel, Map<UUID, Pending>> LEVELS = new HashMap<>();
    private record Pending(EntityDrive entity, CastContext cast, AbilityAction parent, long expires, WaveDefinition definition,boolean activeCharge,AbilityDispatcher.HitFollowUp onHit) {}
    private AbilityRuntime() {}

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void onJoin(EntityJoinLevelEvent event) {
        if(event.isCanceled()||event.loadedFromDisk()||!(event.getLevel() instanceof ServerLevel level)
                ||!ESCoreMotionConfig.reconstructDrive()||event.getEntity().getClass()!=EntityDrive.class)return;
        EntityDrive drive=(EntityDrive)event.getEntity();
        // Scope is synchronous. Capture it even if WaveEdge has not set the shooter yet.
        CastContext cast=CastScope.current();
        AbilityAction parent=CastScope.currentAction();
        if(cast!=null&&!cast.dimension().equals(level.dimension().location()))return;
        if(cast==null&&drive.getShooter() instanceof ServerPlayer owner&&owner.level()==level
                &&CombatOwnership.isManagedSword(owner))cast=CastContext.programmatic(owner);
        var pending=LEVELS.computeIfAbsent(level,ignored->new HashMap<>());
        if(pending.size()>=MAX_PENDING_PER_LEVEL)return;
        pending.putIfAbsent(drive.getUUID(),new Pending(drive,cast,parent,level.getGameTime()+MAX_PENDING_TICKS,WaveProfiles.current(),WaveProfiles.activeChargeAllowed(),null));
    }

    public static boolean canAcceptWave(ServerLevel level){
        if(!level.getServer().isSameThread()||!ESCoreMotionConfig.reconstructDrive())return false;
        var pending=LEVELS.get(level);return pending==null||pending.size()<MAX_PENDING_PER_LEVEL;
    }
    public static boolean hasPendingWave(EntityDrive drive){
        if(!(drive.level() instanceof ServerLevel level)||!level.getServer().isSameThread())return false;
        var pending=LEVELS.get(level);Pending p=pending==null?null:pending.get(drive.getUUID());
        return p!=null&&p.entity()==drive&&level.getGameTime()<p.expires();
    }

    /** Explicit server-side per-entity selection, no new cast or cost. */
    public static boolean selectWave(EntityDrive drive,WaveDefinition definition){
        if(drive==null||definition==null||!(drive.level() instanceof ServerLevel level)
                ||!level.getServer().isSameThread())return false;
        var pending=LEVELS.get(level);if(pending==null)return false;
        Pending p=pending.get(drive.getUUID());
        if(p==null||p.entity()!=drive||level.getGameTime()>=p.expires())return false;
        pending.put(drive.getUUID(),new Pending(drive,p.cast(),p.parent(),p.expires(),definition,p.activeCharge(),p.onHit()));return true;
    }

    /** Typed emission may attach a one-shot child only to its own pending native projectile. */
    public static boolean setWaveHitFollowUp(EntityDrive drive,AbilityDispatcher.HitFollowUp followUp){
        if(followUp==null||!(drive.level() instanceof ServerLevel level)||!level.getServer().isSameThread())return false;
        var pending=LEVELS.get(level);
        Pending p=pending==null?null:pending.get(drive.getUUID());
        if(p==null||p.entity()!=drive||p.parent()==null||p.parent()!=CastScope.currentAction()
                ||p.onHit()!=null||level.getGameTime()>=p.expires())return false;
        pending.put(drive.getUUID(),new Pending(drive,p.cast(),p.parent(),p.expires(),p.definition(),p.activeCharge(),followUp));
        return true;
    }

    /** Called exactly once before native tick; failure leaves native mechanics unchanged. */
    public static WaveState activate(EntityDrive drive) {
        if(!(drive.level() instanceof ServerLevel level))return null;
        var pending=LEVELS.get(level);
        if(pending==null)return null;
        Pending entry=pending.remove(drive.getUUID());
        if(pending.isEmpty())LEVELS.remove(level);
        if(entry==null||entry.entity()!=drive||level.getGameTime()>=entry.expires()
                ||!ESCoreMotionConfig.reconstructDrive()||drive.getClass()!=EntityDrive.class
                ||!(drive.getShooter() instanceof ServerPlayer owner)||owner.level()!=level
                ||!owner.isAlive()||!CombatOwnership.isManagedSword(owner))return null;
        try { WaveCollision.shape(drive); } catch(IllegalArgumentException invalid){return null;}
        CastContext cast=entry.cast();
        if(cast!=null&&!cast.owner().equals(owner.getUUID()))return null;
        if(cast==null)cast=CastContext.programmatic(owner);
        // Native damage authority is intentional until the actual EF defense contract is verified.
        AbilityAction identity=AbilityDispatcher.observeNative(level,cast,entry.parent(),DRIVE,drive.getUUID());
        if(identity==null)return null;
        if(entry.onHit()!=null)AbilityDispatcher.armNativeHit(level,drive.getUUID(),identity,entry.onHit());
        // Only proven active native arts may change original factory parameters.
        if(entry.activeCharge()&&cast.origin()==CastContext.Origin.ACTIVE_SELECTION&&!cast.superArt()
                &&DriveAbility.isNativeArt(cast.art())&&cast.chargeStage()>1){
            boolean extended = cast.extendedDrive() && DriveAbility.isHorizontal(cast.art());
            WaveChargeProfile profile=extended ? WaveChargeProfile.extended(cast.chargeStage())
                    : WaveChargeProfile.of(cast.chargeStage());
            var motion=drive.getDeltaMovement();
            float speed=drive.getSpeed(), life=drive.getLifetime();
            if(Float.isFinite(speed)&&speed>0&&speed<=13
                    &&Double.isFinite(motion.lengthSqr())&&motion.lengthSqr()<=169
                    &&Float.isFinite(life)&&life>0&&life<=100){
                drive.setBaseSize((float)profile.size(drive.getBaseSize()));
                double velocity = extended ? Math.min(profile.velocity(),
                        13 / Math.max(speed, motion.length())) : profile.velocity();
                drive.setSpeed((float)(speed * velocity));
                drive.setDeltaMovement(motion.scale(velocity));
                drive.setLifetime((float)profile.life(life));
                drive.setPierce((byte)profile.pierce(drive.getPierce()));
                if (extended) com.mojang.logging.LogUtils.getLogger().info(
                        "ESB horizontal Drive wave: session={} stage={} width={} speed={} damage unchanged",
                        cast.chargeSession(), cast.chargeStage(), drive.getBaseSize(), drive.getSpeed());
            }
        }
        WaveDefinition definition=entry.definition();
        // Explicit profile modifiers apply once, after the original factory and charge stage.
        // Keep default native values unchanged and never touch raw damage or owner effects.
        if(definition.widthScale()!=1)drive.setBaseSize((float)definition.width(drive.getBaseSize()));
        if(definition.speedScale()!=1){
            var motion=drive.getDeltaMovement();double length=motion.length();
            if(Double.isFinite(length)&&length>1e-9)drive.setDeltaMovement(motion.scale(definition.speed(length)/length));
            if(Float.isFinite(drive.getSpeed())&&drive.getSpeed()>0)drive.setSpeed((float)definition.speed(drive.getSpeed()));
        }
        if(definition.lifetimeScale()!=1&&Float.isFinite(drive.getLifetime())&&drive.getLifetime()>0)
            drive.setLifetime((float)definition.lifetime(drive.getLifetime()));
        if(definition.minimumPierce()>drive.getPierce())drive.setPierce((byte)definition.minimumPierce());
        int stage=cast.origin()==CastContext.Origin.ACTIVE_SELECTION&&!cast.superArt()
                &&DriveAbility.isNativeArt(cast.art())?cast.chargeStage():0;
        return new WaveState(cast.castId(),identity.id(),owner.getUUID(),owner.getUUID(),stage,0,
                definition.pressure(WaveState.initialPressure(drive.getBaseSize(),drive.getDeltaMovement().length(),stage)),
                java.util.Set.of(),stage>0?cast.chargeSession():0,definition);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.LevelTickEvent event) {
        if(event.phase!=TickEvent.Phase.END||!(event.level instanceof ServerLevel level))return;
        var pending=LEVELS.get(level);
        if(pending==null)return;
        long now=level.getGameTime();
        pending.values().removeIf(p->p.entity().isRemoved()||now>=p.expires());
        if(pending.isEmpty())LEVELS.remove(level);
    }

    @SubscribeEvent public static void onUnload(LevelEvent.Unload event){
        if(event.getLevel() instanceof ServerLevel level)LEVELS.remove(level);
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){LEVELS.clear();}
}
