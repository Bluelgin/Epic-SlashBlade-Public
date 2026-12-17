package dev.bluelgin.slashbladeef.combat.ability.wave;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.mixin.ESWaveNativeAccess;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.*;

/** Bounded per-level spatial hash; resolve hostile moving waves at START before
 * their native ticks. Skip pairs with an earlier wall or possible entity hit.
 * Conservative scheduling favors preserving valid earlier native damage. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class WaveClashRuntime {
    private static final int MAX_TRACKED=512,MAX_CELLS_PER_WAVE=64,MAX_PAIR_TESTS=256;
    private static final int CELL=8;
    private static final Map<ServerLevel,Map<UUID,EntityDrive>> LEVELS=new HashMap<>();
    private static final Map<ServerLevel,List<Contact>> DEFERRED=new HashMap<>();
    private record Cell(int x,int y,int z){}
    private record Pair(UUID a,UUID b){}
    private record Snapshot(EntityDrive drive,WaveState state,Vec3 start,Vec3 motion,
                            List<WaveClashMath.Facet> facets,AABB bounds,UUID owner,int phase,WaveGeometry.Shape shape){}
    private record Contact(Snapshot a,Snapshot b,double t,Vec3 point){}
    private WaveClashRuntime(){}
    public static void track(EntityDrive drive){
        if(!(drive.level() instanceof ServerLevel level))return;
        var map=LEVELS.computeIfAbsent(level,ignored->new HashMap<>());
        if(map.size()<MAX_TRACKED||map.containsKey(drive.getUUID()))map.put(drive.getUUID(),drive);
    }
    private static WaveGeometry.V v(Vec3 p){return new WaveGeometry.V(p.x,p.y,p.z);}
    private static Vec3 v(WaveGeometry.V p){return new Vec3(p.x(),p.y(),p.z());}
    private static Snapshot snapshot(EntityDrive drive){
        if(!drive.isAlive()||!(drive instanceof WaveAccess access)||!access.esb$isManagedWave()
                ||!access.esb$waveState().definition().clash())return null;
        Vec3 motion=drive.getDeltaMovement(),start=drive.position();
        if(!v(motion).finite()||!v(start).finite()||motion.lengthSqr()>256||motion.lengthSqr()<1e-10)return null;
        try{
            var shape=WaveCollision.shape(drive);
            var frame=WaveGeometry.frame(v(motion),shape.roll());
            var mesh=access.esb$preparedMesh(shape,frame);
            AABB bounds=new AABB(start.add(v(mesh.bounds().min())),start.add(v(mesh.bounds().max())))
                    .expandTowards(motion).inflate(WaveClashMath.CLASH_PADDING);
            var state=access.esb$waveState();
            return new Snapshot(drive,state,start,motion,access.esb$clashFacets(shape,frame),bounds,state.owner(),state.phase(),shape);
        }catch(IllegalArgumentException invalid){return null;}
    }
    private static boolean hostile(Snapshot a,Snapshot b){
        if(a.state.owner().equals(b.state.owner()))return false;
        Entity x=a.drive.getShooter(),y=b.drive.getShooter();
        if(!(x instanceof LivingEntity lx)||!(y instanceof LivingEntity ly)||x==y||x.isAlliedTo(y)||y.isAlliedTo(x)
                ||!x.getUUID().equals(a.state.owner())||!y.getUUID().equals(b.state.owner()))return false;
        if(x instanceof ServerPlayer px&&y instanceof ServerPlayer py&&(!px.canHarmPlayer(py)||!py.canHarmPlayer(px)))return false;
        return WaveHostility.hostile(lx,ly);
    }
    private static int cell(double x){return (int)Math.floor(x/CELL);}
    private static List<Cell> cells(AABB b){
        int x0=cell(b.minX),x1=cell(b.maxX),y0=cell(b.minY),y1=cell(b.maxY),z0=cell(b.minZ),z1=cell(b.maxZ);
        if((long)(x1-x0+1)*(y1-y0+1)*(z1-z0+1)>MAX_CELLS_PER_WAVE)return List.of();
        var result=new ArrayList<Cell>();
        for(int x=x0;x<=x1;x++)for(int y=y0;y<=y1;y++)for(int z=z0;z<=z1;z++)result.add(new Cell(x,y,z));
        return result;
    }
    private enum Before { CLEAR, ENTITY, UNSAFE }
    private static Before before(Snapshot s,double t){
        Vec3 end=s.start.add(s.motion.scale(t));
        var level=s.drive.level();
        if(!WaveCollision.loaded(s.drive,s.bounds))return Before.UNSAFE;
        var nativeWall=level.clip(new ClipContext(s.start,end,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,s.drive));
        var wall=WaveCollision.scanWall(s.drive,s.start,end,nativeWall,WaveBudget.Pool.CLASH);
        if(!wall.supported()||wall.contact()!=null)return Before.UNSAFE;
        var access=(ESWaveNativeAccess)(Object)s.drive;
        Entity owner=s.drive.getShooter();
        var found=WaveCollision.find(s.drive,s.start,end,e->e.isAlive()&&!e.isSpectator()&&e.isPickable()
                &&e!=owner&&!WaveTargets.otherWave(e)&&!access.es$alreadyHit(e)&&s.state.canAttempt(WaveTargets.identity(e))
                ,WaveBudget.Pool.CLASH);
        return !found.supported()?Before.UNSAFE:found.hit()==null?Before.CLEAR:Before.ENTITY;
    }
    @SubscribeEvent public static void tick(TickEvent.LevelTickEvent event){
        if(!(event.level instanceof ServerLevel level))return;
        if(event.phase==TickEvent.Phase.END){finishDeferred(level);return;}
        DEFERRED.remove(level);
        var tracked=LEVELS.get(level);
        if(tracked==null)return;
        tracked.values().removeIf(d->!d.isAlive()||d.level()!=level||level.getEntity(d.getUUID())!=d);
        if(tracked.isEmpty()){LEVELS.remove(level);return;}
        // Use the same prepared motion/width for clash preflight and the later native tick.
        for(EntityDrive drive:tracked.values())if(drive instanceof WaveAccess access)access.esb$prepareMotion();
        if(tracked.size()<2)return;
        var snapshots=new ArrayList<Snapshot>();
        for(EntityDrive drive:tracked.values()){var s=snapshot(drive);if(s!=null)snapshots.add(s);}
        snapshots.sort(Comparator.comparing(s->s.drive.getUUID()));
        if(snapshots.size()<2)return;
        Collections.rotate(snapshots,(int)(level.getGameTime()%snapshots.size()));
        Map<Cell,List<Snapshot>> index=new HashMap<>();
        Set<Pair> checked=new HashSet<>();
        List<Contact> contacts=new ArrayList<>();
        int tests=0;
        outer:for(Snapshot a:snapshots){
            List<Cell> occupied=cells(a.bounds);
            for(Cell cell:occupied){
                for(Snapshot b:index.getOrDefault(cell,List.of())){
                    UUID ua=a.drive.getUUID(),ub=b.drive.getUUID();
                    Pair key=ua.compareTo(ub)<0?new Pair(ua,ub):new Pair(ub,ua);
                    if(!checked.add(key))continue;
                    if(tests++>=MAX_PAIR_TESTS)break outer;
                    if(!a.bounds.intersects(b.bounds)||!hostile(a,b))continue;
                    if(!WaveBudget.take(a.drive,WaveBudget.Pool.CLASH,WaveBudget.Work.FACET_PAIRS,a.facets.size()*b.facets.size())){
                        WaveBudget.fallback(a.drive);break outer;
                    }
                    var hit=WaveClashMath.meshWitness(v(a.start),v(a.motion),a.facets,v(b.start),v(b.motion),b.facets);
                    if(hit!=null)contacts.add(new Contact(a,b,hit.time(),v(hit.point())));
                }
            }
            for(Cell cell:occupied)index.computeIfAbsent(cell,ignored->new ArrayList<>()).add(a);
        }
        contacts.sort(Comparator.comparingDouble(Contact::t).thenComparing(c->c.a.drive.getUUID()).thenComparing(c->c.b.drive.getUUID()));
        List<Contact> deferred=new ArrayList<>();
        for(Contact c:contacts){
            var a=c.a;var b=c.b;
            if(!a.drive.isAlive()||!b.drive.isAlive())continue;
            Before ba=before(a,c.t),bb=before(b,c.t);
            if(ba==Before.UNSAFE||bb==Before.UNSAFE)continue;
            if(ba==Before.ENTITY||bb==Before.ENTITY||!deferred.isEmpty()){
                // Preserve order: once there is an unresolved earlier contact,
                // no later contact can consume pressure before it.
                deferred.add(c);
            }else resolve(c);
        }
        if(!deferred.isEmpty())DEFERRED.put(level,List.copyOf(deferred));
    }
    private static boolean validAfter(ServerLevel level,Snapshot s,double t){
        if(!s.drive.isAlive()||!(s.drive instanceof WaveAccess access)||access.esb$waveState()!=s.state
                ||s.state.phase()!=s.phase||!s.owner.equals(s.state.owner()))return false;
        try{if(!s.shape.equals(WaveCollision.shape(s.drive)))return false;}catch(IllegalArgumentException ex){return false;}
        WaveTickTrace trace=access.esb$tickTrace();
        return trace!=null&&trace.permits(level.getServer().getTickCount(),v(s.start),v(s.motion),v(s.drive.position()),t);
    }
    private static void finishDeferred(ServerLevel level){
        var contacts=DEFERRED.remove(level);if(contacts==null)return;
        for(Contact c:contacts)if(validAfter(level,c.a,c.t)&&validAfter(level,c.b,c.t)&&hostile(c.a,c.b))resolve(c);
    }
    private static void resolve(Contact c){
        var a=c.a;var b=c.b;
        if(!a.drive.isAlive()||!b.drive.isAlive())return;
        double loss=WaveClashMath.exchangedPressure(a.state.pressure(),b.state.pressure());
        if(loss<=0)return;
        boolean aliveA=a.state.lose(loss),aliveB=b.state.lose(loss);
        Vec3 at=c.point;
        WaveNetwork.impact(a.drive,WaveNetwork.Kind.CLASH,at);WaveNetwork.impact(b.drive,WaveNetwork.Kind.CLASH,at);
        if(aliveA)WaveNetwork.adopted(a.drive);else a.drive.discard();
        if(aliveB)WaveNetwork.adopted(b.drive);else b.drive.discard();
    }
    @SubscribeEvent public static void unload(LevelEvent.Unload e){if(e.getLevel() instanceof ServerLevel l){LEVELS.remove(l);DEFERRED.remove(l);}}
    @SubscribeEvent public static void stop(ServerStoppedEvent e){LEVELS.clear();DEFERRED.clear();}
}
