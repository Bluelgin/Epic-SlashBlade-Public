package dev.bluelgin.slashbladeef.combat.ability.cut;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefensePolicy;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import dev.bluelgin.slashbladeef.combat.ability.defense.KnockbackSnapshot;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Spatial defense is local to the actual target and native phase. A parry
 * never reflects, removes or grants immunity to the whole shared area. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class CutDefense {
    private static final int MAX_CHILDREN=256, MAX_CHILD_AGE=100;
    private record Child(EntitySlashEffect entity,UUID cut,CutState state,long expires){}
    public record Origin(UUID cut,CutState state,boolean child,boolean critical){}
    private static final Map<ServerLevel,Map<UUID,Child>> CHILDREN=new HashMap<>();
    private static final ThreadLocal<ArrayDeque<Area>> AREAS=new ThreadLocal<>();
    private static final class Area {
        final Entity direct;
        KnockbackSnapshot snapshot;
        Area(Entity direct){this.direct=direct;}
    }
    private CutDefense(){}
    private static boolean tracked(Entity direct){
        if(!ESCoreMotionConfig.reconstructCutDefense()||!(direct.level() instanceof ServerLevel level)
                ||!level.getServer().isSameThread())return false;
        if(direct.getClass()==EntityJudgementCut.class)return ((CutAccess)(Object)direct).esb$cutState()!=null;
        if(direct.getClass()!=EntitySlashEffect.class)return false;
        var entries=CHILDREN.get(level);
        var child=entries==null?null:entries.get(direct.getUUID());
        return child!=null&&child.entity()==direct&&level.getGameTime()<child.expires();
    }
    /** The original area query and callback run once, in the native order.
     * Scope only the exact native cut/critical child area call, not the
     * global event bus. Exception-safe stack handles reentrant area attacks. */
    public static List<Entity> aroundArea(Entity direct,Consumer<LivingEntity> before,
            Function<Consumer<LivingEntity>,List<Entity>> original){
        if(!tracked(direct))return original.apply(before);
        var stack=AREAS.get();if(stack==null){stack=new ArrayDeque<>();AREAS.set(stack);}
        var area=new Area(direct);stack.push(area);
        try{
            return original.apply(target->{
                area.snapshot=null;
                if(!(target instanceof ServerPlayer)){before.accept(target);return;}
                area.snapshot=KnockbackSnapshot.capture(target,()->before.accept(target));
            });
        }finally{
            stack.pop();if(stack.isEmpty())AREAS.remove();
        }
    }
    private static KnockbackSnapshot takeSnapshot(Entity direct,Entity target){
        var stack=AREAS.get();var area=stack==null?null:stack.peek();
        if(area==null||area.direct!=direct||area.snapshot==null||!(target instanceof LivingEntity living)||!area.snapshot.matches(living))return null;
        var snap=area.snapshot;area.snapshot=null;return snap;
    }
    public static void child(EntityJudgementCut parent,EntitySlashEffect child){
        if(!(parent.level() instanceof ServerLevel level)||child.level()!=level
                ||!level.getServer().isSameThread()||!ESCoreMotionConfig.reconstructCutDefense())return;
        CutState state=((CutAccess)(Object)parent).esb$cutState();
        if(state==null||child.getShooter()==null||!state.owner().equals(child.getShooter().getUUID()))return;
        var entries=CHILDREN.computeIfAbsent(level,k->new HashMap<>());
        if(entries.size()<MAX_CHILDREN&&entries.putIfAbsent(child.getUUID(),
                new Child(child,parent.getUUID(),state,level.getGameTime()+MAX_CHILD_AGE))==null)
            CutRuntime.childDefenseRegistered(level);
    }
    public static Origin origin(DamageSource source,Entity target){
        if(!(target instanceof ServerPlayer)||!ESCoreMotionConfig.reconstructCutDefense()||!DefenseScope.supports(source)
                ||!(target.level() instanceof ServerLevel level)||!level.getServer().isSameThread())return null;
        Entity direct=source.getDirectEntity(),owner=source.getEntity();
        if(direct==null||owner==null||direct.level()!=level||owner.level()!=level||owner==target)return null;
        if(direct.getClass()==EntityJudgementCut.class){
            var cut=(EntityJudgementCut)direct;
            CutState state=((CutAccess)(Object)cut).esb$cutState();
            if(state!=null&&state.owner().equals(owner.getUUID())&&cut.getShooter()==owner)
                return new Origin(cut.getUUID(),state,false,cut.getIsCritical());
        }else if(direct.getClass()==EntitySlashEffect.class){
            var entries=CHILDREN.get(level);var child=entries==null?null:entries.get(direct.getUUID());
            if(child!=null&&child.entity()==direct&&level.getGameTime()<child.expires()
                    &&child.state().owner().equals(owner.getUUID())&&child.entity().getShooter()==owner)
                return new Origin(child.cut(),child.state(),true,true);
        }
        return null;
    }
    /** Native doManagedAttack runs exactly once, retaining its flags, lambda,
     * callback and hurt. Restore pre-native invulnerability only on an actually
     * canceled EF hit; never overwrite a successful native hit. */
    public static void around(DamageSource source,Entity target,Runnable original){
        Origin origin=origin(source,target);
        if(origin==null){DefenseScope.withoutScope(original);return;}
        KnockbackSnapshot snap=takeSnapshot(source.getDirectEntity(),target);
        int oldInvulnerability=target.invulnerableTime;
        try(var scope=DefenseScope.open(source.getDirectEntity(),target,source,
                DefensePolicy.cut(origin.critical()),null,snap==null?null:snap::detach)){
            try{original.run();}finally{if(snap!=null)snap.finish(scope.canceledHit());}
            dev.bluelgin.slashbladeef.combat.ability.defense.DefenseDiagnostics.record(source,target,scope);
            if(scope.canceledHit()){
                target.invulnerableTime=Math.max(oldInvulnerability,target.invulnerableTime);
                CutRuntime.defended((ServerLevel)target.level(),origin.child(),scope.outcome());
                CutNetwork.defense(origin,source.getDirectEntity(),(ServerPlayer)target,scope.outcome());
            }
        }
    }
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event){
        if(event.phase!=TickEvent.Phase.END||!(event.level instanceof ServerLevel level))return;
        var entries=CHILDREN.get(level);if(entries==null)return;
        long now=level.getGameTime();
        entries.values().removeIf(e->e.entity().isRemoved()||now>=e.expires());
        if(entries.isEmpty())CHILDREN.remove(level);
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload event){
        if(event.getLevel() instanceof ServerLevel level)CHILDREN.remove(level);
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){CHILDREN.clear();}
}
