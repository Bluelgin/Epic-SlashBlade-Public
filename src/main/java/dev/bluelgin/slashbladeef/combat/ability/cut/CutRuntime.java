package dev.bluelgin.slashbladeef.combat.ability.cut;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.*;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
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

/** Capture synchronous scope at insertion, validate final native owner at first tick.
 * No replacement, attack cancellation, target guessing or fee. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class CutRuntime {
    private static final ResourceLocation CUT=new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID,"spatial_cut");
    private static final ResourceLocation CHILD=new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID,"spatial_cut_child");
    private static final int MAX_PENDING=256, MAX_AGE=20;
    private record Pending(EntityJudgementCut entity, CastContext cast, AbilityAction parent, long expires) {}
    private static final Map<ServerLevel,Map<UUID,Pending>> LEVELS=new HashMap<>();
    private static final Map<ServerLevel,Counts> COUNTS=new HashMap<>();
    private static final class Counts { long adopted,restored,ended,rejected,pulses,bursts,damageEvents,dropped,children,childLineage,childDamageEvents,guards,parries,breaks,childDefenses,childDefenseTracked; long budgetTick=Long.MIN_VALUE; int sent; }
    private CutRuntime(){}

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void join(EntityJoinLevelEvent event){
        if(event.isCanceled()||event.loadedFromDisk()||!(event.getLevel() instanceof ServerLevel level)
                ||!level.getServer().isSameThread()||!ESCoreMotionConfig.reconstructCut()
                ||event.getEntity().getClass()!=EntityJudgementCut.class)return;
        EntityJudgementCut cut=(EntityJudgementCut)event.getEntity();
        CastContext cast=CastScope.current();
        AbilityAction parent=CastScope.currentAction();
        if(cast!=null&&!cast.dimension().equals(level.dimension().location()))return;
        if(cast==null&&cut.getShooter() instanceof ServerPlayer owner&&owner.level()==level
                &&CombatOwnership.isManagedSword(owner))cast=CastContext.programmatic(owner);
        var pending=LEVELS.computeIfAbsent(level,k->new HashMap<>());
        if(pending.size()>=MAX_PENDING){counts(level).rejected++;return;}
        pending.putIfAbsent(cut.getUUID(),new Pending(cut,cast,parent,level.getGameTime()+MAX_AGE));
    }
    public static boolean canAccept(ServerLevel level){
        if(!level.getServer().isSameThread()||!ESCoreMotionConfig.reconstructCut())return false;
        var pending=LEVELS.get(level);return pending==null||pending.size()<MAX_PENDING;
    }
    public static boolean hasPending(EntityJudgementCut cut){
        if(!(cut.level() instanceof ServerLevel level)||!level.getServer().isSameThread())return false;
        var pending=LEVELS.get(level);var entry=pending==null?null:pending.get(cut.getUUID());
        return entry!=null&&entry.entity()==cut&&level.getGameTime()<entry.expires();
    }
    public static CutState activate(EntityJudgementCut cut){
        if(!(cut.level() instanceof ServerLevel level)||!level.getServer().isSameThread())return null;
        var pending=LEVELS.get(level);
        if(pending==null)return null;
        Pending entry=pending.remove(cut.getUUID());
        if(pending.isEmpty())LEVELS.remove(level);
        if(entry==null||entry.entity()!=cut||level.getGameTime()>=entry.expires()
                ||!ESCoreMotionConfig.reconstructCut()||cut.getClass()!=EntityJudgementCut.class
                ||!(cut.getShooter() instanceof ServerPlayer owner)||owner.level()!=level||!owner.isAlive()
                ||!CombatOwnership.isManagedSword(owner))return null;
        CastContext cast=entry.cast();
        if(cast!=null&&!cast.owner().equals(owner.getUUID()))return null;
        if(cast==null)cast=CastContext.programmatic(owner);
        AbilityAction action=AbilityDispatcher.observeNative(level,cast,entry.parent(),CUT,cut.getUUID());
        if(action==null){counts(level).rejected++;return null;}
        counts(level).adopted++;
        return new CutState(owner.getUUID(),cast.castId(),action.id(),cast.chargeSession(),
                Math.max(0,Math.min(3,cast.chargeStage())));
    }
    /** Only restore visual identity; never recreate an expired dispatcher root. */
    public static CutState restore(EntityJudgementCut cut,CutState.Saved saved){
        if(saved==null||!(cut.level() instanceof ServerLevel level)||!ESCoreMotionConfig.reconstructCut()
                ||cut.getClass()!=EntityJudgementCut.class)return null;
        // Pinned Projectile#getOwner first consults transient OWNERID; on reload
        // -1 clears vanilla UUID. Resolve the persisted UUID before that getter.
        var owner=level.getEntity(saved.state().owner());
        if(owner==null||!owner.isAlive())return null;
        cut.setShooter(owner);
        // Native tickCount is incremented before tick. Resume after last saved
        // age so critical ages 1-3 and previous even pulses cannot replay.
        cut.tickCount=Math.max(cut.tickCount,saved.age()+1);
        counts(level).restored++;return saved.state();
    }
    public static void ended(EntityJudgementCut cut){
        if(cut.level() instanceof ServerLevel level)counts(level).ended++;
    }
    /** Called only after the original native child insertion returned true.
     * Record a distinct child action if a live parent exists; never resurrect
     * dispatcher state on restore or change the child damage path. */
    public static void child(EntityJudgementCut cut,net.minecraft.world.entity.Entity spawned){
        if(!(cut.level() instanceof ServerLevel level)||spawned.getClass()!=mods.flammpfeil.slashblade.entity.EntitySlashEffect.class)return;
        Counts c=counts(level);c.children++;
        AbilityAction parent=AbilityDispatcher.nativeAction(level,cut.getUUID());
        var child=(mods.flammpfeil.slashblade.entity.EntitySlashEffect)spawned;
        CutDefense.child(cut,child);
        if(parent!=null&&child.getShooter()!=null&&parent.cast().owner().equals(child.getShooter().getUUID())
                &&AbilityDispatcher.observeNative(level,parent.cast(),parent,CHILD,child.getUUID())!=null)c.childLineage++;
    }
    public static void childDefenseRegistered(ServerLevel level){counts(level).childDefenseTracked++;}
    public static void defended(ServerLevel level,boolean child,dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope.Outcome outcome){
        Counts c=counts(level);
        switch(outcome){
            case GUARD -> c.guards++;
            case PARRY -> c.parries++;
            case GUARD_BREAK -> c.breaks++;
            default -> {return;}
        }
        if(child)c.childDefenses++;
    }
    public static boolean allowDefensePacket(ServerLevel level){
        Counts c=counts(level);long now=level.getGameTime();
        if(c.budgetTick!=now){c.budgetTick=now;c.sent=0;}
        if(c.sent>=64){c.dropped++;return false;}c.sent++;return true;
    }
    public static void pulse(EntityJudgementCut cut){
        if(cut.level() instanceof ServerLevel level)counts(level).pulses++;
    }
    public static void burst(EntityJudgementCut cut){
        if(cut.level() instanceof ServerLevel level)counts(level).bursts++;
    }
    public static boolean allowPhasePacket(EntityJudgementCut cut){
        if(!(cut.level() instanceof ServerLevel level))return false;
        return allowDefensePacket(level);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void damage(net.minecraftforge.event.entity.living.LivingDamageEvent event){
        if(!event.isCanceled()&&event.getAmount()>0
                &&event.getSource().getDirectEntity() instanceof EntityJudgementCut cut
                &&cut.level() instanceof ServerLevel level
                &&((CutAccess)(Object)cut).esb$cutState()!=null)counts(level).damageEvents++;
        else if(!event.isCanceled()&&event.getAmount()>0
                &&event.getSource().getDirectEntity() instanceof mods.flammpfeil.slashblade.entity.EntitySlashEffect child
                &&child.level() instanceof ServerLevel level){
            AbilityAction action=AbilityDispatcher.nativeAction(level,child.getUUID());
            if(action!=null&&CHILD.equals(action.ability()))counts(level).childDamageEvents++;
        }
    }
    private static Counts counts(ServerLevel level){return COUNTS.computeIfAbsent(level,k->new Counts());}
    public static String status(ServerLevel level){
        var c=COUNTS.get(level);if(c==null)c=new Counts();
        var p=LEVELS.get(level);
        return "cut adopted="+c.adopted+" restored="+c.restored+" ended="+c.ended
                +" rejected="+c.rejected+" pending="+(p==null?0:p.size())
                +" pulses="+c.pulses+" bursts="+c.bursts+" damage_events="+c.damageEvents+" dropped_phase="+c.dropped
                +" children="+c.children+" child_lineage="+c.childLineage+" child_damage_events="+c.childDamageEvents
                +" guard="+c.guards+" parry="+c.parries+" guard_break="+c.breaks+" child_defense="+c.childDefenses
                +" child_defense_tracked="+c.childDefenseTracked;
    }
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!(event.level instanceof ServerLevel level))return;
        var p=LEVELS.get(level);if(p==null)return;
        long now=level.getGameTime();
        p.values().removeIf(e->e.entity().isRemoved()||now>=e.expires());
        if(p.isEmpty())LEVELS.remove(level);
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload event){
        if(event.getLevel() instanceof ServerLevel level){LEVELS.remove(level);COUNTS.remove(level);}
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){LEVELS.clear();COUNTS.clear();}
}
