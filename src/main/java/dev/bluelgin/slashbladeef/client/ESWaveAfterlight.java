package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.*;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveNetwork;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

/** Bounded snapshots of actually observed flight; no extrapolated attacks. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT)
public final class ESWaveAfterlight {
    private record Snapshot(ESWaveClient.RenderFrame frame,Vec3 at,long tick){}
    private static final class Flight {
        final ArrayDeque<Snapshot> history=new ArrayDeque<>();
        long terminal=-1;
        int phase;
    }
    private static final Map<UUID,Flight> FLIGHTS=new LinkedHashMap<>();
    private static ClientLevel world;
    private ESWaveAfterlight(){}
    private static void refresh(){var w=Minecraft.getInstance().level;if(world!=w){FLIGHTS.clear();world=w;}}
    static void observe(EntityDrive drive,ESWaveClient.RenderFrame frame){
        refresh();if(world==null)return;
        Flight f=FLIGHTS.get(drive.getUUID());
        if(f==null){if(FLIGHTS.size()>=64)return;f=new Flight();FLIGHTS.put(drive.getUUID(),f);}
        if(f.phase!=frame.marker().phase()){f.history.clear();f.phase=frame.marker().phase();}
        long tick=world.getGameTime();
        if(!f.history.isEmpty()&&f.history.getLast().tick()==tick)return;
        if(f.history.size()>=4)f.history.removeFirst();
        f.history.addLast(new Snapshot(frame,drive.position(),tick));
    }
    static void impact(WaveNetwork.Impact hit){
        refresh();var f=FLIGHTS.get(hit.uuid());if(f==null)return;
        switch(hit.kind()){
            case PARRY -> {f.history.clear();f.terminal=-1;}
            case WALL,EXPIRE -> f.terminal=world.getGameTime();
            // CLASH/HIT/GUARD can leave a real piercing/surviving wave. Never infer removal.
            default -> {}
        }
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES)return;
        refresh();if(world==null)return;
        long tick=world.getGameTime();
        FLIGHTS.values().removeIf(f->f.history.isEmpty()||tick-f.history.getLast().tick()>8);
        if(ESWavePresentation.quality()==0||FLIGHTS.isEmpty())return;
        var mc=Minecraft.getInstance();var camera=e.getCamera().getPosition();
        var pose=e.getPoseStack();var buffers=mc.renderBuffers().bufferSource();
        var out=buffers.getBuffer(ESWaveRenderTypes.energy());pose.pushPose();pose.translate(-camera.x,-camera.y,-camera.z);
        int budget=ESWavePresentation.quality()==1?1024:4096;
        for(var flight:FLIGHTS.values())for(var s:flight.history){
            double elapsed=tick-s.tick()+e.getPartialTick();
            if(elapsed<1||elapsed>7||s.at().distanceToSqr(camera)>4096)continue;
            // Removed waves only dissolve when confirmed by a server terminal event.
            var entity=world.getEntity(s.frame().marker().entityId());
            boolean gone=entity==null||!entity.getUUID().equals(s.frame().marker().uuid());
            if(gone&&flight.terminal<0)continue;
            double progress=elapsed/7;
            var mesh=s.frame().vertices();
            for(int i=0;i<s.frame().segments()&&budget>=4;i++){
                double mask=ESWaveEnvelope.erosion((i+.5)/s.frame().segments(),.7,progress);
                int alpha=(int)(45*(1-progress)*mask*ESWaveMaterials.get(s.frame().marker().material()).trail());if(alpha<1)continue;
                int k=i*2;
                vertex(out,pose,s,mesh.get(k),alpha);vertex(out,pose,s,mesh.get(k+1),alpha);
                vertex(out,pose,s,mesh.get(k+3),alpha);vertex(out,pose,s,mesh.get(k+2),alpha);budget-=4;
            }
        }
        pose.popPose();buffers.endBatch(ESWaveRenderTypes.energy());
    }
    private static void vertex(VertexConsumer out,PoseStack pose,Snapshot s,dev.bluelgin.slashbladeef.combat.ability.wave.WaveGeometry.Vertex vertex,int alpha){
        var p=vertex.position();int c=s.frame().color();
        out.vertex(pose.last().pose(),(float)(s.at().x+p.x()),(float)(s.at().y+p.y()),(float)(s.at().z+p.z())).color(c>>16&255,c>>8&255,c&255,alpha).endVertex();
    }
}
