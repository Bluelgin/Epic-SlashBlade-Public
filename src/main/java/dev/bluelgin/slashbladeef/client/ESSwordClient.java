package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordNetwork;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Presentation data only, no damage or authoritative position. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class ESSwordClient {
    private static final int MAX=512;
    private record Entry(SwordNetwork.Marker marker,long received){}
    private static final LinkedHashMap<UUID,Entry> MARKERS=new LinkedHashMap<>();
    private static final ArrayDeque<Entry> EVENTS=new ArrayDeque<>();
    private static ClientLevel world;
    private ESSwordClient(){}
    private static ClientLevel sync(){
        var next=Minecraft.getInstance().level;
        if(world!=next){world=next;MARKERS.clear();EVENTS.clear();}
        return world;
    }
    public static void receive(SwordNetwork.Marker msg){
        var level=sync();
        if(level==null||!level.dimension().location().equals(msg.dimension())||!Float.isFinite(msg.roll())
                ||!Double.isFinite(msg.position().lengthSqr())||!Double.isFinite(msg.velocity().lengthSqr()))return;
        var entity=level.getEntity(msg.entityId());
        if(entity!=null&&!entity.getUUID().equals(msg.entity()))return;
        var prior=MARKERS.get(msg.entity());
        if(prior!=null&&prior.marker().tick()>msg.tick())return;
        Entry entry=new Entry(msg,level.getGameTime());
        if(msg.event()!=SwordNetwork.Event.TRACK){
            if(EVENTS.size()>=MAX)EVENTS.removeFirst();EVENTS.addLast(entry);
        }
        if(msg.event()==SwordNetwork.Event.END){MARKERS.remove(msg.entity());return;}
        if(prior==null&&MARKERS.size()>=MAX)MARKERS.remove(MARKERS.keySet().iterator().next());
        MARKERS.put(msg.entity(),entry);
    }
    public static SwordNetwork.Marker marker(EntityAbstractSummonedSword sword){
        if(sync()!=sword.level())return null;
        var entry=MARKERS.get(sword.getUUID());
        return entry!=null&&entry.marker().entityId()==sword.getId()?entry.marker():null;
    }
    public static List<SwordNetwork.Marker> drainEvents(){
        sync();var out=EVENTS.stream().map(Entry::marker).toList();EVENTS.clear();return out;
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e){
        if(e.phase!=TickEvent.Phase.END)return;
        var level=sync();if(level==null)return;
        long now=level.getGameTime();
        EVENTS.removeIf(x->now-x.received()>20);
        MARKERS.values().removeIf(x->{
            var entity=level.getEntity(x.marker().entityId());
            return now-x.received()>20&&(entity==null||entity.isRemoved()||!entity.getUUID().equals(x.marker().entity()));
        });
    }
}
