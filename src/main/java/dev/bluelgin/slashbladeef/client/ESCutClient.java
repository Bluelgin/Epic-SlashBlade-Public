package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutNetwork;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.LinkedHashMap;
import java.util.UUID;

/** Bounded, UUID-checked presentation input for Sol's renderer.
 * Do not replay launch on late tracking or restored entities. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class ESCutClient {
    private static final int MAX=256;
    private record Entry(CutNetwork.Marker marker,long received){}
    private static final LinkedHashMap<UUID,Entry> MARKERS=new LinkedHashMap<>();
    private static final java.util.ArrayDeque<CutNetwork.Marker> EVENTS=new java.util.ArrayDeque<>();
    private static final java.util.ArrayDeque<CutNetwork.Swing> SWINGS=new java.util.ArrayDeque<>();
    private static final java.util.ArrayDeque<CutNetwork.Defense> DEFENSES=new java.util.ArrayDeque<>();
    private static ClientLevel world;
    private ESCutClient(){}
    private static ClientLevel sync(){
        ClientLevel next=Minecraft.getInstance().level;
        if(world!=next){MARKERS.clear();EVENTS.clear();SWINGS.clear();DEFENSES.clear();world=next;}
        return next;
    }
    public static void receiveDefense(CutNetwork.Defense d){
        ClientLevel level=sync();
        if(level==null||!level.dimension().location().equals(d.dimension())||d.age()<0||d.age()>1001
                ||d.outcome()==dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope.Outcome.NONE
                ||!Double.isFinite(d.x())||!Double.isFinite(d.y())||!Double.isFinite(d.z()))return;
        var target=level.getEntity(d.targetId());
        if(target!=null&&!target.getUUID().equals(d.target()))return;
        if(DEFENSES.size()>=MAX)DEFENSES.removeFirst();DEFENSES.addLast(d);
    }
    public static java.util.List<CutNetwork.Defense> drainDefenses(){
        sync();var out=java.util.List.copyOf(DEFENSES);DEFENSES.clear();return out;
    }
    public static void receiveSwing(CutNetwork.Swing swing){
        ClientLevel level=sync();
        if(level==null||!level.dimension().location().equals(swing.dimension())
                ||swing.session()<=0||swing.stage()<0||swing.stage()>3)return;
        if(SWINGS.size()>=MAX)SWINGS.removeFirst();SWINGS.addLast(swing);
    }
    public static java.util.List<CutNetwork.Swing> drainSwings(){
        sync();var out=java.util.List.copyOf(SWINGS);SWINGS.clear();return out;
    }
    public static void receive(CutNetwork.Marker m){
        ClientLevel level=sync();
        if(level==null||!level.dimension().location().equals(m.dimension())
                ||m.age()<0||m.lifetime()<0||m.lifetime()>1000||m.stage()<0||m.stage()>3
                ||!Double.isFinite(m.x())||!Double.isFinite(m.y())||!Double.isFinite(m.z()))return;
        var old=MARKERS.get(m.entity());
        if(old!=null&&old.marker().tick()>m.tick())return;
        if(m.kind()!=CutNetwork.Kind.TRACK){
            if(EVENTS.size()>=MAX)EVENTS.removeFirst();EVENTS.addLast(m);
        }
        if(m.kind()==CutNetwork.Kind.END){MARKERS.remove(m.entity());return;}
        if(old==null&&MARKERS.size()>=MAX)MARKERS.remove(MARKERS.keySet().iterator().next());
        MARKERS.put(m.entity(),new Entry(m,level.getGameTime()));
    }
    /** Drain actual lifecycle events; renderer must never infer damage from them. */
    public static java.util.List<CutNetwork.Marker> drainEvents(){
        sync();var out=java.util.List.copyOf(EVENTS);EVENTS.clear();return out;
    }
    public static CutNetwork.Marker marker(EntityJudgementCut cut){
        if(sync()!=cut.level())return null;
        Entry entry=MARKERS.get(cut.getUUID());
        return entry!=null&&entry.marker().entityId()==cut.getId()?entry.marker():null;
    }
    /** Age is presentation-only; actual native entity drives removal and damage. */
    public static int observedAge(EntityJudgementCut cut){
        var m=marker(cut);if(m==null)return cut.tickCount;
        var entry=MARKERS.get(cut.getUUID());
        return (int)Math.min(1020L,m.age()+Math.max(0L,world.getGameTime()-entry.received()));
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        ClientLevel level=sync();if(level==null)return;
        long now=level.getGameTime();
        EVENTS.removeIf(m->now-m.tick()>20);
        SWINGS.removeIf(m->now-m.tick()>20);
        DEFENSES.removeIf(m->now-m.tick()>20);
        MARKERS.values().removeIf(e->{
            var m=e.marker();long age=now-e.received();
            var entity=level.getEntity(m.entityId());
            return age>Math.min(1020L,Math.max(20L,(long)m.lifetime()-m.age()+20))
                    ||(age>20&&(entity==null||!entity.getUUID().equals(m.entity())||entity.isRemoved()));
        });
    }
}
