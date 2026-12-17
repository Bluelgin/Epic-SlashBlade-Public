package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.*;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveGeometry;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.*;

/** One batched body pass then one edge/detail pass per rendered frame, not per wave. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT)
public final class ESWaveVolumeRenderer {
    private record Draw(ESWaveClient.RenderFrame frame,double speed,Vec3 position){}
    private record Cached(WaveGeometry.Shape shape,WaveGeometry.Frame frame,int segments,int bands,ESWaveMaterials.Material material,double weight,ESWaveVolume.Mesh mesh,long seen){}
    private static final Map<UUID,Draw> DRAW=new LinkedHashMap<>();
    private static final Map<UUID,Cached> CACHE=new LinkedHashMap<>();
    private static final MultiBufferSource.BufferSource BUFFERS=MultiBufferSource.immediate(new BufferBuilder(32768));
    private static ClientLevel world;
    private static int lastVertices;
    private ESWaveVolumeRenderer(){}
    private static void refresh(){var w=Minecraft.getInstance().level;if(w!=world){world=w;DRAW.clear();CACHE.clear();}}
    static boolean submit(EntityDrive drive,ESWaveClient.RenderFrame f,float partial){
        refresh();if(DRAW.size()>=256&&!DRAW.containsKey(drive.getUUID()))return false;
        DRAW.put(drive.getUUID(),new Draw(f,drive.getDeltaMovement().length(),new Vec3(
            net.minecraft.util.Mth.lerp(partial,drive.xOld,drive.getX()),net.minecraft.util.Mth.lerp(partial,drive.yOld,drive.getY()),net.minecraft.util.Mth.lerp(partial,drive.zOld,drive.getZ()))));
        return true;
    }
    public static int lastVertices(){return lastVertices;}
    @SubscribeEvent public static void render(RenderLevelStageEvent e){
        if(e.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES)return;
        refresh();if(world==null)return;
        long now=world.getGameTime();CACHE.values().removeIf(c->now-c.seen()>20);
        int q=ESWavePresentation.quality(),bands=q==0||DRAW.size()>96?2:q==1?3:5;
        boolean shader=q>0&&ESWaveShader.shader!=null&&dev.bluelgin.slashbladeef.config.ESWaveVisualConfig.ANALYTIC_SHADER.get();
        var camera=e.getCamera().getPosition();var pose=e.getPoseStack();
        lastVertices=0;
        try{
            var out=BUFFERS.getBuffer(shader?ESWaveRenderTypes.material():ESWaveRenderTypes.bodyCpu());
            for(var draw:DRAW.values()){
                var f=draw.frame();var m=ESWaveMaterials.get(f.marker().material());
                double weight=ESWaveVolume.charge(f.marker().stage())*ESWaveVolume.pressure(f.marker().pressure())/(1+.08*(Math.rint(Math.min(4,draw.speed())*4)/4));
                var c=CACHE.get(f.marker().uuid());
                if(c==null||!c.shape().equals(f.shape())||!c.frame().equals(f.frame())||c.bands()!=bands||c.segments()!=f.segments()||!c.material().equals(m)||c.weight()!=weight){
                    c=new Cached(f.shape(),f.frame(),f.segments(),bands,m,weight,ESWaveVolume.build(f.shape(),f.frame(),f.segments(),bands,m.body()*weight,m.density()),now);
                    if(CACHE.size()>=256&&!CACHE.containsKey(f.marker().uuid()))CACHE.remove(CACHE.keySet().iterator().next());
                }else c=new Cached(c.shape(),c.frame(),c.segments(),c.bands(),c.material(),c.weight(),c.mesh(),now);
                CACHE.put(f.marker().uuid(),c);
                pose.pushPose();pose.translate(draw.position().x-camera.x,draw.position().y-camera.y,draw.position().z-camera.z);
                body(out,pose,draw,c.mesh(),m,shader);pose.popPose();
            }
            BUFFERS.endBatch();out=BUFFERS.getBuffer(ESWaveRenderTypes.energy());
            for(var draw:DRAW.values()){
                pose.pushPose();pose.translate(draw.position().x-camera.x,draw.position().y-camera.y,draw.position().z-camera.z);
                edge(out,pose,draw);if(q>=2)details(out,pose,draw,q);if(q>=3)air(out,pose,draw);pose.popPose();
            }
            BUFFERS.endBatch();
        }finally{DRAW.clear();}
    }
    private static void body(VertexConsumer out,PoseStack pose,Draw draw,ESWaveVolume.Mesh mesh,ESWaveMaterials.Material m,boolean shader){
        var f=draw.frame();float life=(float)ESWaveEnvelope.life(f.lifetime()-f.age());
        double establish=.72+.28*ESWaveEnvelope.smooth(f.age()/2.0);
        double density=m.density()*ESWaveVolume.pressure(f.marker().pressure())/(1+.08*(Math.rint(Math.min(4,draw.speed())*4)/4));
        for(int side=0;side<2;side++)for(int i=0;i<mesh.segments();i++)for(int band=0;band<mesh.bands();band++){
            if(lastVertices>=65536)return;
            int a=(side*(mesh.segments()+1)+i)*(mesh.bands()+1)+band,b=a+mesh.bands()+1;
            vertex(out,pose,draw,mesh,a,m,shader,life,establish,density);vertex(out,pose,draw,mesh,a+1,m,shader,life,establish,density);
            vertex(out,pose,draw,mesh,b+1,m,shader,life,establish,density);vertex(out,pose,draw,mesh,b,m,shader,life,establish,density);lastVertices+=4;
        }
    }
    private static void vertex(VertexConsumer out,PoseStack p,Draw d,ESWaveVolume.Mesh mesh,int k,ESWaveMaterials.Material m,boolean shader,float life,double establish,double density){
        float u=mesh.uv()[k*2],v=mesh.uv()[k*2+1];int color=d.frame().color();
        double noise=ESWaveEnvelope.filament(u,v,d.frame().age(),m.flow()*(1+Math.min(2,d.speed())*.2));
        double alpha=(.2+.32*density)*Math.pow(1-v,.75)*life*establish;
        if(!shader)alpha*=.55+.45*noise;
        alpha=ESWaveEnvelope.clamp(alpha*m.brightness()*ESWaveEnvelope.erosion(u,v,(1-life)*m.erosion()));
        double ramp=.52+.48*(1-v),white=.12*Math.pow(1-v,8);
        int r=(int)((color>>16&255)*ramp),g=(int)((color>>8&255)*ramp),b=(int)((color&255)*ramp);
        var consumer=out.vertex(p.last().pose(),mesh.positions()[k*3],mesh.positions()[k*3+1],mesh.positions()[k*3+2]);
        if(shader)consumer.uv(u+(float)(d.frame().age()*m.flow()*.012),v);
        consumer.color((int)(r+(255-r)*white),(int)(g+(255-g)*white),(int)(b+(255-b)*white),(int)(255*Math.min(.8,alpha*m.brightness()))).endVertex();
    }
    private static void edge(VertexConsumer out,PoseStack pose,Draw d){
        var f=d.frame();var m=ESWaveMaterials.get(f.marker().material());
        float alpha=(float)ESWaveEnvelope.life(f.lifetime()-f.age());
        for(int i=0;i<f.segments();i++){
            var a=f.vertices().get(i*2).position();var b=f.vertices().get((i+1)*2).position();
            double taper=Math.pow(Math.sin(Math.PI*(i+.5)/f.segments()),.65);
            var width=f.frame().forward().mul(f.shape().thickness()*.32/m.sharpness()*taper);
            point(out,pose,a,f.color(),alpha,.55);point(out,pose,a.sub(width),f.color(),alpha,.18);
            point(out,pose,b.sub(width),f.color(),alpha,.18);point(out,pose,b,f.color(),alpha,.55);
            // Cross-section ridge keeps side views readable without a facing-camera billboard.
            var normal=f.frame().normal().mul(f.shape().thickness()*.30*taper);
            point(out,pose,a.add(normal),f.color(),alpha*.75f,.22);point(out,pose,a.sub(normal),f.color(),alpha*.75f,.22);
            point(out,pose,b.sub(normal),f.color(),alpha*.75f,.22);point(out,pose,b.add(normal),f.color(),alpha*.75f,.22);lastVertices+=8;
        }
    }
    private static void air(VertexConsumer out,PoseStack pose,Draw d){
        var f=d.frame();
        // Ultra-only pale air streamlets behind observed geometry; no screen refraction.
        for(int i=2;i<f.segments()-2;i+=4){
            if(lastVertices>=67584)return;
            var a=f.vertices().get(i*2+1).position();var b=f.vertices().get((i+2)*2+1).position();
            var shift=f.frame().forward().mul(-.5);var lift=f.frame().normal().mul(.025);
            float alpha=(float)(.09*ESWaveEnvelope.life(f.lifetime()-f.age()));
            point(out,pose,a.add(shift).add(lift),0xc4d4d8,alpha,0);point(out,pose,a.add(shift).sub(lift),0xc4d4d8,alpha,0);
            point(out,pose,b.add(shift).sub(lift),0xc4d4d8,alpha,0);point(out,pose,b.add(shift).add(lift),0xc4d4d8,alpha,0);lastVertices+=4;
        }
    }
    private static void details(VertexConsumer out,PoseStack pose,Draw d,int quality){
        var f=d.frame();var m=ESWaveMaterials.get(f.marker().material());int chips=(int)(m.fragments()*(quality==3?12:7));
        for(int j=0;j<chips&&lastVertices<67584;j++){
            int i=1+Math.floorMod(j*7+f.marker().uuid().hashCode(),f.segments()-1);
            double phase=(f.age()*.09+j*.618)%1;
            var base=f.vertices().get(i*2+1).position();var forward=f.frame().forward();var normal=f.frame().normal();
            var at=base.sub(forward.mul(.1+phase*.7*m.trail())).add(normal.mul(Math.sin(j*5.3)*phase*.12));
            var tail=at.sub(forward.mul(.05+.13*phase));var w=f.frame().edge().mul(.008*(1-phase));
            float alpha=(float)((1-phase)*.38*ESWaveEnvelope.life(f.lifetime()-f.age()));
            point(out,pose,at.add(w),f.color(),alpha,.15);point(out,pose,at.sub(w),f.color(),alpha,.15);point(out,pose,tail,f.color(),alpha,.15);point(out,pose,tail,f.color(),alpha,.15);lastVertices+=4;
        }
    }

    private static void point(VertexConsumer out,PoseStack p,WaveGeometry.V at,int color,float alpha,double white){
        int r=color>>16&255,g=color>>8&255,b=color&255;
        out.vertex(p.last().pose(),(float)at.x(),(float)at.y(),(float)at.z()).color((int)(r+(255-r)*white),(int)(g+(255-g)*white),(int)(b+(255-b)*white),(int)(255*alpha)).endVertex();
    }
}
