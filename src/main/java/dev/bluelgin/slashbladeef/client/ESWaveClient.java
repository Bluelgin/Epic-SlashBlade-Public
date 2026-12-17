package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveGeometry;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveNetwork;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.LinkedHashMap;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Shared physical shape, native synced fields and original material rendering:
 * client-only vertex submission. No game state, no attack or resource methods. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class ESWaveClient {
    private static final int MAX_MARKERS=512;
    private static final int MAX_MARKER_AGE=240;
    private record Seen(WaveNetwork.Marker marker,long expires,long receivedClock,int entityAge){}
    private static final Map<UUID,Seen> MARKERS=new LinkedHashMap<>();
    private record Cached(WaveGeometry.Shape shape,WaveGeometry.Frame frame,int segments,List<WaveGeometry.Vertex> mesh){}
    private static final Map<UUID,Cached> MESHES=new LinkedHashMap<>();
    /** Immutable input for the presentation renderer; LOD never changes collision. */
    public record RenderFrame(WaveNetwork.Marker marker,WaveGeometry.Shape shape,WaveGeometry.Frame frame,
                              List<WaveGeometry.Vertex> vertices,int segments,float age,float lifetime,int color){}
    private static final ArrayDeque<WaveNetwork.Impact> IMPACTS=new ArrayDeque<>();
    private static ClientLevel world;
    private static long clock;
    private ESWaveClient(){}
    private static void refresh(){
        ClientLevel current=Minecraft.getInstance().level;
        if(current!=world){MARKERS.clear();MESHES.clear();IMPACTS.clear();world=current;clock=0;}
    }
    public static void receive(WaveNetwork.Marker marker){
        refresh();
        if(world==null||!world.dimension().location().equals(marker.dimension()))return;
        if(!MARKERS.containsKey(marker.uuid())&&MARKERS.size()>=MAX_MARKERS)return;
        var entity=world.getEntity(marker.entityId());
        int localAge=entity instanceof EntityDrive&&entity.getUUID().equals(marker.uuid())?entity.tickCount:-1;
        MARKERS.put(marker.uuid(),new Seen(marker,clock+MAX_MARKER_AGE,clock,localAge));
    }
    public static void receiveSwing(WaveNetwork.Swing swing){ESWaveTimeline.swing(swing);}
    public static void receiveImpact(WaveNetwork.Impact impact){
        refresh();if(world==null||!world.dimension().location().equals(impact.dimension()))return;
        if(IMPACTS.size()>=128)IMPACTS.removeFirst();
        IMPACTS.addLast(impact);
    }
    /** Sol's client presentation consumer. No server or damage callback. */
    public static List<WaveNetwork.Impact> drainImpacts(){
        refresh();var events=List.copyOf(IMPACTS);IMPACTS.clear();return events;
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event){
        if(event.phase!=TickEvent.Phase.END)return;
        refresh();clock++;
        MARKERS.values().removeIf(s->s.expires()<=clock&&!present(s));
        MESHES.keySet().removeIf(id->!MARKERS.containsKey(id));
    }
    private static boolean present(Seen seen){
        if(world==null)return false;
        var entity=world.getEntity(seen.marker().entityId());
        return entity instanceof EntityDrive&&entity.getUUID().equals(seen.marker().uuid());
    }
    /** Server-confirmed immutable presentation metadata; never a gameplay authority. */
    public static WaveNetwork.Marker markerFor(EntityDrive drive){
        refresh();
        Seen seen=MARKERS.get(drive.getUUID());
        return world!=null&&drive.level()==world&&seen!=null&&seen.marker().entityId()==drive.getId()?seen.marker():null;
    }
    /** null means retain the native renderer's decision for an unmarked/invalid wave. */
    public static Boolean visible(EntityDrive drive,Frustum frustum,double cameraX,double cameraY,double cameraZ){
        var marker=markerFor(drive);if(marker==null)return null;
        try{
            var shape=new WaveGeometry.Shape(drive.getBaseSize(),marker.curvature(),marker.thickness(),drive.getRotationRoll());
            double d=drive.distanceToSqr(cameraX,cameraY,cameraZ),range=64+4*shape.halfWidth();
            if(d>range*range&&!drive.shouldRenderAtSqrDistance(d))return false;
            if(drive.noCulling)return true;
            double extent=shape.halfWidth()*(1+shape.curvature())+shape.thickness()+2.0;
            Vec3 now=drive.position();Vec3 old=now.subtract(drive.getDeltaMovement());
            return frustum.isVisible(new AABB(now,old).inflate(extent));
        }catch(IllegalArgumentException invalid){return null;}
    }
    public static RenderFrame frameFor(EntityDrive drive,float partial){
        WaveNetwork.Marker marker=markerFor(drive);
        if(marker==null)return null;
        WaveGeometry.Shape shape;
        WaveGeometry.Frame frame;
        try {
            shape=new WaveGeometry.Shape(drive.getBaseSize(),marker.curvature(),marker.thickness(),drive.getRotationRoll());
            Vec3 f=drive.getDeltaMovement();
            if(f.lengthSqr()<1e-12)f=drive.getLookAngle();
            frame=WaveGeometry.frame(new WaveGeometry.V(f.x,f.y,f.z),shape.roll());
        }catch(IllegalArgumentException invalid){return null;}
        float life=drive.getLifetime();
        if(!Float.isFinite(life)||life<=0)return null;
        double distance=drive.distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
        int segments=distance>64*64?4:distance>32*32?8:WaveGeometry.SEGMENTS;
        Cached cached=MESHES.get(drive.getUUID());
        if(cached==null||!cached.shape().equals(shape)||!cached.frame().equals(frame)||cached.segments()!=segments){
            cached=new Cached(shape,frame,segments,WaveGeometry.ribbon(shape,frame,segments));
            MESHES.put(drive.getUUID(),cached);
        }
        Seen seen=MARKERS.get(drive.getUUID());
        float serverAge=seen.marker().serverAge()+Math.max(0,seen.entityAge()<0?clock-seen.receivedClock():drive.tickCount-seen.entityAge())+partial;
        return new RenderFrame(marker,shape,frame,cached.mesh(),segments,serverAge,life,drive.getColor()&0xffffff);
    }
    public static boolean render(EntityDrive drive,float partial,PoseStack pose,MultiBufferSource buffers){
        RenderFrame frame=frameFor(drive,partial);
        if(frame==null)return false;
        ESWaveAfterlight.observe(drive,frame);
        return ESWaveVolumeRenderer.submit(drive,frame,partial);
    }

}
