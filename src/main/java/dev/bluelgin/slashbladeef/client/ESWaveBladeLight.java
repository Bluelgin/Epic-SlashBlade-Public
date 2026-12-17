package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.renderer.*;
import net.minecraft.world.entity.player.Player;

/** Uses renderer-parent anchors in that same parent pass, never guesses world coordinates. */
final class ESWaveBladeLight {
    private record Previous(long session,float age,ESWavePoseClient.Point start,ESWavePoseClient.Point tip){}
    private static final java.util.WeakHashMap<Player,Previous> PREVIOUS=new java.util.WeakHashMap<>();
    static void render(Player owner,PoseStack pose,MultiBufferSource buffers,float partial) {
        var cue=ESWaveTimeline.latest(owner.getUUID());
        var sample=ESWavePoseClient.latest(owner);
        if(cue==null||sample==null||cue.kind()==ESWaveTimeline.Kind.CANCEL)return;
        boolean terminal=cue.kind()==ESWaveTimeline.Kind.RELEASE||cue.kind()==ESWaveTimeline.Kind.SWING_START;
        long age=owner.level().getGameTime()-cue.receivedTick();
        if(terminal&&age>4)return;
        var start=sample.edgeStart();var tip=sample.tip();
        float dx=tip.x()-start.x(),dy=tip.y()-start.y(),dz=tip.z()-start.z();
        float length=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);if(length<.001)return;
        // Thin cross-section, aligned along the sampled physical blade.
        float nx=-dy,ny=dx,nz=0,n=(float)Math.sqrt(nx*nx+ny*ny);
        if(n<.001){nx=0;ny=-dz;nz=dy;n=(float)Math.sqrt(ny*ny+nz*nz);}
        var cutSwing=ESCombatPresentation.recentSwing(owner.getUUID());
        boolean cutRelease=terminal&&cutSwing!=null&&cutSwing.session()==sample.session();
        float width=(.004f+.006f*cue.stage()+(cutRelease?.004f:0))/n;nx*=width;ny*=width;nz*=width;
        var state=owner.getMainHandItem().getCapability(mods.flammpfeil.slashblade.item.ItemSlashBlade.BLADESTATE).orElse(null);
        if(state==null)return;
        int color=state.getColorCode();
        var out=buffers.getBuffer(ESWaveRenderTypes.energy());
        var before=PREVIOUS.put(owner,new Previous(sample.session(),sample.entityAge(),start,tip));
        if(terminal&&before!=null&&before.session()==sample.session()&&sample.entityAge()-before.age()>0&&sample.entityAge()-before.age()<1.2f){
            int a=65;
            anchor(out,pose,before.tip(),color,a);anchor(out,pose,before.start(),color,a/3);
            anchor(out,pose,start,color,a/3);anchor(out,pose,tip,color,a);
        }
        for(int i=0;i<12;i++) {
            float a=i/12f,b=(i+1)/12f;
            float pulse=(float)(.5+.5*Math.sin(i*1.8-(owner.tickCount+partial)*(.4+.2*cue.stage())));
            double flow = Math.pow(pulse, 1.6);
            double concentration = Math.sin(Math.PI*(i+.5)/12);
            double gain = .6+.13*cue.stage();
            int alpha=(int)((36+155*flow)*concentration*gain*(terminal?Math.max(0,1-age/5f):1));
            point(out,pose,start,dx,dy,dz,a,nx,ny,nz,alpha,color);
            point(out,pose,start,dx,dy,dz,a,-nx,-ny,-nz,alpha,color);
            point(out,pose,start,dx,dy,dz,b,-nx,-ny,-nz,alpha,color);
            point(out,pose,start,dx,dy,dz,b,nx,ny,nz,alpha,color);
        }
    }
    private static void anchor(VertexConsumer out,PoseStack pose,ESWavePoseClient.Point p,int color,int alpha){
        out.vertex(pose.last().pose(),p.x(),p.y(),p.z()).color(color>>16&255,color>>8&255,color&255,alpha).endVertex();
    }
    private static void point(VertexConsumer out,PoseStack p,ESWavePoseClient.Point s,float dx,float dy,float dz,float t,float nx,float ny,float nz,int alpha,int color){
        out.vertex(p.last().pose(),s.x()+dx*t+nx,s.y()+dy*t+ny,s.z()+dz*t+nz).color((color>>16&255),(color>>8&255),(color&255),alpha).endVertex();
    }
}
