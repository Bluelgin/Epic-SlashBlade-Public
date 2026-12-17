package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.combat.ESArtsNetwork;
import dev.bluelgin.slashbladeef.combat.ESArtsRuntime;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import java.util.*;

/** Client-only presentation timeline: authoritative transitions, never a cast executor.
 * Charge packets and actual accepted swing/emit events are correlated by owner/session.
 * SYNC is late tracking, not a cue to replay charge startup. */
public final class ESWaveTimeline {
    public enum Kind { CHARGE_START, CHARGE_STAGE, HOLDING, RELEASE, CANCEL, SYNC, SWING_START }
    public record Cue(Kind kind,UUID owner,long session,int stage,int age,int fullChargeTicks,int justTicks,
                      UUID cast,ResourceLocation art,long serverTick,long receivedTick){}
    private record Session(Cue cue,boolean terminal,long expires){}
    private static final Map<UUID,Session> SESSIONS=new LinkedHashMap<>();
    private static ClientLevel world;
    private static final int CAPACITY=128;
    private ESWaveTimeline(){}
    private static long refresh(){
        ClientLevel current=Minecraft.getInstance().level;
        if(current!=world){world=current;SESSIONS.clear();}
        if(current==null)return 0;
        long now=current.getGameTime();
        SESSIONS.entrySet().removeIf(e->{
            Session s=e.getValue();if(s.expires()>=now)return false;
            Player owner=current.getPlayerByUUID(e.getKey());
            return s.terminal()||owner==null||!ESArtsChargeClient.activeDriveSession(owner,s.cue().session());
        });
        return now;
    }
    private static void put(Cue cue,boolean terminal,long now){
        if(!SESSIONS.containsKey(cue.owner())&&SESSIONS.size()>=CAPACITY)return;
        SESSIONS.put(cue.owner(),new Session(cue,terminal,now+(terminal?20:120)));
    }
    static void charge(Player owner,ESArtsNetwork.ChargeState msg){
        if(!msg.drive())return;
        long now=refresh();if(world==null||owner.level()!=world)return;
        UUID id=owner.getUUID();Session previous=SESSIONS.get(id);
        if(previous!=null&&previous.cue().session()>msg.session())return;
        boolean same=previous!=null&&previous.cue().session()==msg.session();
        Cue before=same?previous.cue():null;
        Kind kind=switch(msg.phase()){
            case RELEASED -> Kind.RELEASE;
            case CANCELED -> Kind.CANCEL;
            case HOLDING -> same?Kind.HOLDING:Kind.SYNC;
            case CHARGING -> !same?(msg.age()<=2?Kind.CHARGE_START:Kind.SYNC):Kind.CHARGE_STAGE;
        };
        boolean terminal=kind==Kind.RELEASE||kind==Kind.CANCEL;
        if(same&&previous.terminal()&&!terminal)return;
        // Preserve cast/art from an already arrived SWING_START packet.
        Cue cue=new Cue(kind,id,msg.session(),before==null?msg.stage():Math.max(msg.stage(),before.stage()),msg.age(),msg.fullChargeTicks(),msg.justTicks(),
                before==null?null:before.cast(),before==null?null:before.art(),before==null?-1:before.serverTick(),now);
        put(cue,terminal,now);
    }
    static void swing(WaveNetwork.Swing msg){
        long now=refresh();if(world==null||!world.dimension().location().equals(msg.dimension()))return;
        Session previous=SESSIONS.get(msg.owner());
        if(previous!=null&&previous.cue().session()>msg.session())return;
        Cue before=previous!=null&&previous.cue().session()==msg.session()?previous.cue():null;
        Cue cue=new Cue(Kind.SWING_START,msg.owner(),msg.session(),msg.stage(),
                before==null?0:before.age(),before==null?0:before.fullChargeTicks(),before==null?0:before.justTicks(),
                msg.cast(),msg.art(),msg.tick(),now);
        put(cue,true,now);
    }
    public static Cue latest(UUID owner){
        refresh();Session s=SESSIONS.get(owner);return s==null?null:s.cue();
    }
}
