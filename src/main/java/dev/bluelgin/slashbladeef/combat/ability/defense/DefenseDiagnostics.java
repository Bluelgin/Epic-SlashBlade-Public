package dev.bluelgin.slashbladeef.combat.ability.defense;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Bounded read-only evidence for real interactive acceptance, no log spam,
 * no entity references retained, no global damage event listener. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class DefenseDiagnostics {
    private static final int MAX=64;
    private record Entry(long sequence,long tick,UUID source,UUID owner,UUID target,int age,String family,DefenseScope.Trace trace){
        @Override public String toString(){
            return "defense tick="+tick+" source="+source+" owner="+owner+" target="+target+" age="+age
                    +(family.isEmpty() ? "" : " family="+family)+" reaction="+trace.reaction()+" facing="+trace.facing()+" payments="+trace.payments()
                    +" native_cost="+trace.originalCost()+" requested_cost="+trace.requestedCost()
                    +" debit_accepted="+trace.debitAccepted()+" hurts="+trace.hurts()
                    +" hurt_accepted="+trace.hurtAccepted()+" outcome="+trace.outcome()+" sequence="+sequence;
        }
    }
    private static final class History {
        private long cursor;
        private final ArrayDeque<Entry> entries=new ArrayDeque<>();
    }
    public record Batch(long cursor,boolean cursorAhead,boolean lost,List<String> lines){}
    private static final Map<ServerLevel,History> RECENT=new HashMap<>();
    private DefenseDiagnostics(){}
    public static void record(DamageSource source,Entity target,DefenseScope scope){
        record(source,target,scope,"");
    }
    public static void record(DamageSource source,Entity target,DefenseScope scope,String family){
        if(!(target instanceof ServerPlayer player)||source.getDirectEntity()==null)return;
        ServerLevel level=player.serverLevel();
        if(!level.getServer().isSameThread())return;
        Entity direct=source.getDirectEntity(),owner=source.getEntity();
        var history=RECENT.computeIfAbsent(level,k->new History());
        if(history.entries.size()>=MAX)history.entries.removeFirst();
        history.entries.addLast(new Entry(++history.cursor,level.getGameTime(),direct.getUUID(),owner==null?null:owner.getUUID(),
                player.getUUID(),direct.tickCount,family,scope.trace()));
    }
    public static List<String> recent(ServerLevel level){
        var history=RECENT.get(level);
        return history==null?List.of():history.entries.stream().map(Entry::toString).toList();
    }
    /** Cursor is local to the level lifetime. Inspection never clears history. */
    public static long cursor(ServerLevel level){
        var history=RECENT.get(level);
        return history==null?0:history.cursor;
    }
    public static Batch after(ServerLevel level,long exclusive){
        var history=RECENT.get(level);
        long cursor=history==null?0:history.cursor;
        if(exclusive>cursor)return new Batch(cursor,true,false,List.of());
        if(history==null||exclusive==cursor)return new Batch(cursor,false,false,List.of());
        return new Batch(cursor,false,exclusive<history.entries.getFirst().sequence()-1,
                history.entries.stream().filter(e->e.sequence()>exclusive).map(Entry::toString).toList());
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload e){if(e.getLevel() instanceof ServerLevel l)RECENT.remove(l);}
    @SubscribeEvent public static void stop(ServerStoppedEvent e){RECENT.clear();}
}
