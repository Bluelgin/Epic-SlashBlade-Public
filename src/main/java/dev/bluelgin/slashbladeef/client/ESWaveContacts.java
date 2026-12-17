package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.*;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayDeque;

/** Short-lived mesh fracture accents centered strictly on server contact witnesses. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT)
public final class ESWaveContacts {
    private record Contact(WaveNetwork.Impact hit,long born,net.minecraft.world.phys.Vec3 side,net.minecraft.world.phys.Vec3 up,double intensity) {}
    private static final ArrayDeque<Contact> ACTIVE=new ArrayDeque<>();
    private static ClientLevel world;
    private ESWaveContacts(){}
    private static void refresh(){var level=Minecraft.getInstance().level;if(world!=level){world=level;ACTIVE.clear();}}
    static void accept(WaveNetwork.Impact hit){
        refresh();if(world==null||hit.kind()==WaveNetwork.Kind.RESTORE||hit.kind()==WaveNetwork.Kind.EMIT||hit.kind()==WaveNetwork.Kind.EXPIRE)return;
        var entity=world.getEntity(hit.entityId());
        var forward=entity==null||!entity.getUUID().equals(hit.uuid())?net.minecraft.world.phys.Vec3.ZERO:entity.getDeltaMovement().normalize();
        if(forward.lengthSqr()<.1)forward=Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().subtract(hit.x(),hit.y(),hit.z()).normalize();
        if(forward.lengthSqr()<.1)forward=new net.minecraft.world.phys.Vec3(0,0,1);
        var side=forward.cross(new net.minecraft.world.phys.Vec3(0,1,0)).normalize();
        if(side.lengthSqr()<.1)side=new net.minecraft.world.phys.Vec3(1,0,0);
        var up=side.cross(forward).normalize();
        double intensity=.8+.4*ESWaveEnvelope.clamp(hit.pressure()/60.0);
        if(entity instanceof mods.flammpfeil.slashblade.entity.EntityDrive drive){
            var marker=ESWaveClient.markerFor(drive);
            if(marker!=null)intensity*=ESWaveMaterials.get(marker.material()).impact();
        }
        if(ACTIVE.size()>=64)ACTIVE.removeFirst();ACTIVE.addLast(new Contact(hit,world.getGameTime(),side,up,intensity));
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES)return;
        refresh();if(world==null)return;
        long now=world.getGameTime();ACTIVE.removeIf(c->now-c.born()>10);
        if(ACTIVE.isEmpty())return;
        var mc=Minecraft.getInstance();var camera=e.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();var out=buffers.getBuffer(ESWaveRenderTypes.energy());
        var pose=e.getPoseStack();pose.pushPose();pose.translate(-camera.x,-camera.y,-camera.z);
        for(var c:ACTIVE){
            var h=c.hit();double dx=h.x()-camera.x,dy=h.y()-camera.y,dz=h.z()-camera.z;
            if(dx*dx+dy*dy+dz*dz>4096)continue;
            double duration=switch(h.kind()){case HIT -> 4;case PARRY -> 7;case GUARD -> 6;default -> 10;};
            float age=(float)((now-c.born()+e.getPartialTick())/duration);
            if(age>=1)continue;
            boolean strong=h.kind()==WaveNetwork.Kind.CLASH||h.kind()==WaveNetwork.Kind.GUARD_BREAK;
            int rays=strong?12:h.kind()==WaveNetwork.Kind.PARRY?8:4;
            if(ESWavePresentation.quality()==0)rays=Math.min(4,rays);
            int color=h.color();
            for(int i=0;i<rays;i++){
                double angle=i*2.399963+h.phase();
                if(h.kind()==WaveNetwork.Kind.HIT)angle=i*Math.PI/2+.35;
                if(h.kind()==WaveNetwork.Kind.GUARD)angle=-Math.PI/2+i*Math.PI/(rays-1);
                if(h.kind()==WaveNetwork.Kind.PARRY)angle=i*Math.PI/4;
                double weight=.75+.5*ESWaveEnvelope.clamp(h.pressure()/60.0);
                double length=(strong?.65:.32)*(1-age)*weight,radius=Math.sqrt(age)*(strong?.8:.35)*weight;
                var direction=c.side().scale(Math.cos(angle)).add(c.up().scale(Math.sin(angle)));
                var width=c.side().scale(-Math.sin(angle)).add(c.up().scale(Math.cos(angle))).scale(.025*(1-age));
                var at=new net.minecraft.world.phys.Vec3(h.x(),h.y(),h.z()).add(direction.scale(radius));
                var tip=at.add(direction.scale(length));
                // A short bright core followed by colored, directional fracture.
                int alpha=(int)(220*(1-age)*(1-age));
                point(out,pose,at.subtract(width),color,alpha);point(out,pose,at.add(width),color,alpha);
                point(out,pose,tip,color,alpha);point(out,pose,tip,color,alpha);
            }
        }
        pose.popPose();buffers.endBatch(ESWaveRenderTypes.energy());
    }
    private static void point(VertexConsumer out,PoseStack p,net.minecraft.world.phys.Vec3 v,int color,int alpha){
        out.vertex(p.last().pose(),(float)v.x,(float)v.y,(float)v.z).color((color>>16&255),(color>>8&255),(color&255),alpha).endVertex();
    }
}
