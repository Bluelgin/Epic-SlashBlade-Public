package dev.bluelgin.slashbladeef.combat.ability.sword;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.*;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** Native adoption is observation only. No change to the native five
 * movement/aim/hit routines or existing Momentum payment ownership.
 * Budget exhaustion degrades to native; no world entity scans. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class SwordRuntime {
    private static final ResourceLocation ID=new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID,"summoned_sword");
    private static final int MAX=512, MAX_OWNER_EXPLICIT=64, MAX_PENDING_AGE=20, MAX_EVENTS=96;
    public static final String FINITE_TAG="sb_ef_bridge:finite_sword";
    private record Finite(UUID owner,UUID carrier,net.minecraft.world.item.ItemStack blade,long launch,long expires){}
    private record Pending(EntityAbstractSummonedSword sword,CastContext cast,AbilityAction parent,
                           boolean paid,int index,long expires,SwordState saved){}
    private static final class Entry{
        final EntityAbstractSummonedSword sword;
        SwordState state;
        SwordKind.Phase phase;
        Entry(EntityAbstractSummonedSword sword,SwordState state){
            this.sword=sword;this.state=state;phase=SwordKind.phase(sword);
        }
    }
    private static final class Arena{
        final Map<UUID,Pending> pending=new HashMap<>();
        final Map<UUID,Entry> live=new HashMap<>();
        final Map<UUID,Finite> finite=new HashMap<>();
        long adopted,restored,launched,armed,embedded,hit,wall,ended,guard,parry,guardBreak,dropped,rejected,burst,reflected;
        final long[] byKind=new long[SwordKind.values().length];
        long paid, budgetTick=Long.MIN_VALUE;int sent;
    }
    private static final Map<ServerLevel,Arena> LEVELS=new HashMap<>();
    private SwordRuntime(){}
    private static Arena arena(ServerLevel level){return LEVELS.computeIfAbsent(level,k->new Arena());}
    public static boolean canAccept(ServerLevel level,int count){
        if(!level.getServer().isSameThread()||!ESCoreMotionConfig.reconstructSummoned())return false;
        Arena a=LEVELS.get(level);return count>0&&count<=MAX&&(a==null||a.live.size()+a.pending.size()+count<=MAX);
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void join(EntityJoinLevelEvent event){
        if(event.isCanceled()||!(event.getLevel() instanceof ServerLevel level)
                ||!level.getServer().isSameThread()
                ||!(event.getEntity() instanceof EntityAbstractSummonedSword sword)||SwordKind.of(sword)==null)return;
        if(event.loadedFromDisk()&&sword.getTags().contains(FINITE_TAG)){
            // No transient composition contract survives restart. Do not
            // rearm a free owner ring or target-mounted array from old NBT.
            sword.discard();return;
        }
        if(!ESCoreMotionConfig.reconstructSummoned())return;
        // Only basic flight has the native save ABI needed for safe provenance
        // restore. Native rider flags and internal fireTime are not serialized.
        SwordState saved=SwordState.read(sword.getPersistentData());
        if(event.loadedFromDisk()||saved!=null){
            if(saved==null||saved.kind()!=SwordKind.BASIC||SwordKind.of(sword)!=SwordKind.BASIC)return;
        }
        CastContext cast=CastScope.current();AbilityAction parent=CastScope.currentAction();
        if(cast!=null&&!cast.dimension().equals(level.dimension().location()))return;
        if(!canAccept(level,1)){arena(level).rejected++;return;}
        arena(level).pending.putIfAbsent(sword.getUUID(),new Pending(sword,cast,parent,false,-1,
                level.getGameTime()+MAX_PENDING_AGE,saved));
    }
    /** Called AFTER successful native insertion and existing payment commit.
     * All members of the same paid input share one cast, not five/eight fees. */
    public static void paid(EntityAbstractSummonedSword sword,CastContext cast,int index){
        if(!(sword.level() instanceof ServerLevel level)||!level.getServer().isSameThread()
                ||!ESCoreMotionConfig.reconstructSummoned())return;
        var a=LEVELS.get(level);if(a==null)return;
        var p=a.pending.get(sword.getUUID());
        if(p!=null&&p.sword()==sword&&p.saved()==null)
            a.pending.put(sword.getUUID(),new Pending(sword,cast,null,true,index,p.expires(),null));
    }
    public static boolean canAcceptOwner(ServerLevel level,UUID owner,int count){
        Arena a=LEVELS.get(level);
        if(a==null)return count<=MAX_OWNER_EXPLICIT;
        long active=a.live.values().stream().filter(e->e.state.owner().equals(owner)).count();
        long pending=a.pending.values().stream().filter(p->p.cast()!=null&&p.cast().owner().equals(owner)).count();
        return active+pending+count<=MAX_OWNER_EXPLICIT;
    }
    public static boolean explicit(EntityAbstractSummonedSword sword,CastContext cast,AbilityAction parent,int index,int standby,Entity carrier){
        if(!(sword.level() instanceof ServerLevel level))return false;
        Arena a=LEVELS.get(level);if(a==null)return false;
        var p=a.pending.get(sword.getUUID());if(p==null||p.sword()!=sword||p.saved()!=null)return false;
        a.pending.put(sword.getUUID(),new Pending(sword,cast,parent,false,index,p.expires(),null));
        if(SwordKind.of(sword)!=SwordKind.BASIC){
            var owner=level.getServer().getPlayerList().getPlayer(cast.owner());
            if(carrier==null||owner==null)return false;
            a.finite.put(sword.getUUID(),new Finite(cast.owner(),carrier.getUUID(),owner.getMainHandItem(),
                    level.getGameTime()+standby,level.getGameTime()+100));
        }
        return true;
    }
    public static boolean ownsFiniteStandby(EntityAbstractSummonedSword sword){
        if(!(sword.level() instanceof ServerLevel level)||!ESCoreMotionConfig.reconstructSummoned())return false;
        Arena a=LEVELS.get(level);var f=a==null?null:a.finite.get(sword.getUUID());
        return f!=null&&level.getGameTime()<f.expires()&&sword.isPassenger();
    }
    /** Before native rideTick, reject only an explicit array whose caller
     * contract expired. Prevent dead/swap/dimension mounts from firing once
     * before end-of-tick cleanup. Native paid riders are unaffected. */
    public static boolean checkFinite(EntityAbstractSummonedSword sword){
        if(!sword.getTags().contains(FINITE_TAG)||!(sword.level() instanceof ServerLevel level))return true;
        Arena a=LEVELS.get(level);Finite f=a==null?null:a.finite.get(sword.getUUID());
        if(f==null){sword.discard();return false;}
        if(!sword.isPassenger()&&SwordKind.armed(sword)){
            a.finite.remove(sword.getUUID());sword.removeTag(FINITE_TAG);return true;
        }
        Entity owner=level.getEntity(f.owner()),mount=sword.getVehicle();
        if(!ESCoreMotionConfig.reconstructSummoned()||level.getGameTime()>=f.expires()
                ||!(owner instanceof ServerPlayer player)||!owner.isAlive()||!CombatOwnership.isManagedSword(player)
                ||player.getMainHandItem()!=f.blade()||mount==null||!mount.isAlive()||!mount.getUUID().equals(f.carrier())){
            sword.discard();a.finite.remove(sword.getUUID());return false;
        }
        return true;
    }
    private static void finiteTick(ServerLevel level,Arena a,Entry e){
        var sword=e.sword;Finite f=a.finite.get(sword.getUUID());
        if(f==null)return;
        if(!checkFinite(sword)||!a.finite.containsKey(sword.getUUID()))return;
        if(level.getGameTime()<f.launch()||SwordKind.armed(sword))return;
        if(sword instanceof mods.flammpfeil.slashblade.entity.EntitySpiralSwords ring)ring.doFire();
        else if(sword instanceof mods.flammpfeil.slashblade.entity.EntityBlisteringSwords array){
            ((SwordFireAccess)(Object)array).esb$armAt((long)array.tickCount+array.getDelay());array.doFire();
        }
        // Native Storm and Heavy Rain retain their own auto launch timing.
    }
    public static boolean pending(EntityAbstractSummonedSword sword){
        if(!(sword.level() instanceof ServerLevel level))return false;
        var a=LEVELS.get(level);var p=a==null?null:a.pending.get(sword.getUUID());
        return p!=null&&p.sword()==sword;
    }
    private static Entry activate(ServerLevel level,Arena a,Pending p){
        var sword=p.sword();
        if(sword.isRemoved()||level.getEntity(sword.getUUID())!=sword||level.getGameTime()>=p.expires())return null;
        SwordState state=p.saved();
        if(state!=null){
            // Native Projectile transient OWNERID is absent after reload;
            // resolve the validated persisted UUID before native owner getter.
            Entity owner=level.getEntity(state.owner());
            if(owner==null||!owner.isAlive())return null;
            sword.setShooter(owner);a.restored++;
        }else{
            if(!(sword.getShooter() instanceof ServerPlayer owner)||owner.level()!=level||!owner.isAlive()
                    ||!CombatOwnership.isManagedSword(owner))return null;
            CastContext cast=p.cast();
            if(cast==null)cast=CastContext.programmatic(owner);
            if(!cast.owner().equals(owner.getUUID()))return null;
            AbilityAction action=AbilityDispatcher.observeNative(level,cast,p.parent(),ID,sword.getUUID());
            if(action==null){a.rejected++;return null;}
            state=new SwordState(SwordKind.of(sword),owner.getUUID(),cast.castId(),action.id(),p.paid(),p.index());
            a.adopted++;
        }
        Entry e=new Entry(sword,state);a.live.put(sword.getUUID(),e);
        a.byKind[state.kind().ordinal()]++;
        if(state.paid())a.paid++;
        if(state.kind()==SwordKind.BASIC)state.save(sword.getPersistentData());
        emit(level,a,e,p.saved()!=null?SwordNetwork.Event.RESTORE:SwordNetwork.Event.SPAWN,null,sword.position());
        return e;
    }
    /** Adopt before a real first-tick hit when necessary, never by guessing
     * the weapon or art. Only the exact entity, not a UUID replacement. */
    public static SwordState ensure(EntityAbstractSummonedSword sword){
        if(!(sword.level() instanceof ServerLevel level)||!level.getServer().isSameThread()
                ||!ESCoreMotionConfig.reconstructSummoned())return null;
        Arena a=LEVELS.get(level);if(a==null)return null;
        Entry e=a.live.get(sword.getUUID());
        if(e==null){
            Pending p=a.pending.remove(sword.getUUID());
            if(p!=null&&p.sword()==sword)e=activate(level,a,p);
        }
        if(e==null||e.sword!=sword)return null;
        Entity owner=sword.getShooter();
        if(owner==null||!owner.getUUID().equals(e.state.owner())){
            a.live.remove(sword.getUUID());sword.getPersistentData().remove(SwordState.KEY);
            if(a.finite.remove(sword.getUUID())!=null)sword.discard();return null;
        }
        return e.state;
    }
    /** Transfer only after the audited native collision returns and stops
     * at its contact. Original root is provenance, not a new paid action. */
    public static boolean reflect(EntityAbstractSummonedSword sword,ServerPlayer defender,Vec3 contact,Vec3 reversed){
        if(!ESCoreMotionConfig.reflectSummonedBasic()||sword.isRemoved()||defender.level()!=sword.level()
                ||!defender.isAlive()||!Double.isFinite(contact.lengthSqr())||!Double.isFinite(reversed.lengthSqr()))return false;
        SwordState state=ensure(sword);
        if(state==null||state.kind()!=SwordKind.BASIC||state.reflections()>=SwordReflection.MAX_REFLECTIONS
                ||state.owner().equals(defender.getUUID()))return false;
        ServerLevel level=(ServerLevel)sword.level();Arena a=arena(level);Entry e=a.live.get(sword.getUUID());
        if(e==null)return false;
        sword.setShooter(defender);sword.resetAlreadyHits();sword.setPos(contact.x,contact.y,contact.z);
        sword.shoot(reversed.x,reversed.y,reversed.z,(float)reversed.length(),0);
        sword.hasImpulse=true;
        e.state=state.reflect(defender.getUUID());e.phase=SwordKind.Phase.FLIGHT;
        e.state.save(sword.getPersistentData());a.reflected++;
        emit(level,a,e,SwordNetwork.Event.REFLECT,defender,contact);
        return true;
    }
    public static SwordState observed(EntityAbstractSummonedSword sword){
        if(!(sword.level() instanceof ServerLevel level))return null;
        Arena a=LEVELS.get(level);Entry e=a==null?null:a.live.get(sword.getUUID());
        return e!=null&&e.sword==sword?e.state:null;
    }
    private static boolean budget(ServerLevel level,Arena a){
        long now=level.getGameTime();
        if(a.budgetTick!=now){a.budgetTick=now;a.sent=0;}
        if(a.sent>=MAX_EVENTS){a.dropped++;return false;}
        a.sent++;return true;
    }
    private static void emit(ServerLevel level,Arena a,Entry e,SwordNetwork.Event event,Entity target,Vec3 position){
        if(budget(level,a))SwordNetwork.publish(e.sword,e.state,e.phase,event,target,position);
    }
    public static void impact(EntityAbstractSummonedSword sword,SwordNetwork.Event event,Entity target,Vec3 position){
        SwordState state=ensure(sword);if(state==null)return;
        ServerLevel level=(ServerLevel)sword.level();Arena a=arena(level);Entry e=a.live.get(sword.getUUID());
        if(e==null)return;
        switch(event){
            case HIT -> a.hit++;
            case WALL -> a.wall++;
            case BURST -> a.burst++;
            case GUARD -> a.guard++;
            case PARRY -> a.parry++;
            case GUARD_BREAK -> a.guardBreak++;
            default -> {return;}
        }
        emit(level,a,e,event,target,position);
    }
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!(event.level instanceof ServerLevel level))return;
        Arena a=LEVELS.get(level);if(a==null)return;
        if(!ESCoreMotionConfig.reconstructSummoned()){
            for(var id:a.finite.keySet()){var entity=level.getEntity(id);if(entity!=null)entity.discard();}
            a.finite.clear();a.pending.clear();a.live.clear();return;
        }
        var pending=a.pending.values().iterator();
        while(pending.hasNext()){
            var p=pending.next();pending.remove();activate(level,a,p);
        }
        Iterator<Entry> live=a.live.values().iterator();
        while(live.hasNext()){
            Entry e=live.next();var sword=e.sword;
            if(sword.isRemoved()||sword.level()!=level||level.getEntity(sword.getUUID())!=sword){
                a.ended++;emit(level,a,e,SwordNetwork.Event.END,null,sword.position());a.finite.remove(sword.getUUID());live.remove();continue;
            }
            finiteTick(level,a,e);
            if(sword.isRemoved())continue;
            Entity owner=sword.getShooter();
            if(owner==null||!owner.getUUID().equals(e.state.owner())){
                sword.getPersistentData().remove(SwordState.KEY);
                if(a.finite.remove(sword.getUUID())!=null)sword.discard();live.remove();continue;
            }
            SwordKind.Phase phase=SwordKind.phase(sword);
            if(phase==e.phase)continue;
            e.phase=phase;
            SwordNetwork.Event kind=switch(phase){
                case STANDBY -> SwordNetwork.Event.STANDBY;
                case ARMED -> {a.armed++;yield SwordNetwork.Event.ARM;}
                case FLIGHT -> {a.launched++;yield SwordNetwork.Event.LAUNCH;}
                case EMBEDDED -> {a.embedded++;yield SwordNetwork.Event.EMBED;}
                case GROUNDED -> SwordNetwork.Event.GROUND;
            };
            emit(level,a,e,kind,null,sword.position());
        }
        // If adoption failed (expired/budget/owner), do not leave a free rider.
        a.finite.keySet().removeIf(id->{
            if(a.live.containsKey(id)||a.pending.containsKey(id))return false;
            Entity orphan=level.getEntity(id);if(orphan!=null&&orphan.getTags().contains(FINITE_TAG))orphan.discard();return true;
        });
    }
    public static String status(ServerLevel level){
        Arena a=LEVELS.get(level);if(a==null)a=new Arena();
        return "swords adopted="+a.adopted+" restored="+a.restored+" live="+a.live.size()+" pending="+a.pending.size()
                +" armed="+a.armed+" launch="+a.launched+" embedded="+a.embedded+" hit="+a.hit+" wall="+a.wall
                +" burst="+a.burst+" end="+a.ended+" guard="+a.guard+" parry="+a.parry+" guard_break="+a.guardBreak
                +" dropped="+a.dropped+" rejected="+a.rejected+" finite="+a.finite.size()+" reflected="+a.reflected
                +" paid="+a.paid+" kinds="+java.util.Arrays.toString(a.byKind);
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload e){if(e.getLevel() instanceof ServerLevel l)LEVELS.remove(l);}
    @SubscribeEvent public static void stop(ServerStoppedEvent e){LEVELS.clear();}
}
