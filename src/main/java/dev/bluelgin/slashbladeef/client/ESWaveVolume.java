package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.combat.ability.wave.WaveGeometry;

/** Original lenticular afterbody, anchored at the authoritative physical cutting edge.
 * Trailing energy and normal relief are cosmetic; never used by collision. */
public final class ESWaveVolume {
    private ESWaveVolume(){}
    public record Mesh(float[] positions,float[] uv,int segments,int bands){}
    public static Mesh build(WaveGeometry.Shape shape,WaveGeometry.Frame frame,int segments,int bands,double body,double density){
        float[] positions=new float[(segments+1)*(bands+1)*2*3];
        float[] uv=new float[(segments+1)*(bands+1)*2*2];
        for(int side=0;side<2;side++)for(int i=0;i<=segments;i++)for(int j=0;j<=bands;j++){
            double u=i/(double)segments,v=j/(double)bands,t=2*u-1,taper=Math.pow(Math.max(0,1-t*t),.7);
            var center=WaveGeometry.center(shape,frame,t);
            double edge=shape.thickness()*(.2+.8*(1-t*t));
            double reach=Math.min(2,shape.halfWidth()*.48*body)*taper;
            double relief=Math.min(shape.thickness()*1.2,(shape.thickness()*.75+shape.halfWidth()*.055)*body*Math.sqrt(density))*Math.sin(Math.PI*v)*taper*(side==0?1:-1);
            double retreat=edge-v*(edge*2+reach);
            var f=frame.forward();var n=frame.normal();int k=((side*(segments+1)+i)*(bands+1)+j);
            positions[k*3]=(float)(center.x()+f.x()*retreat+n.x()*relief);
            positions[k*3+1]=(float)(center.y()+f.y()*retreat+n.y()*relief);
            positions[k*3+2]=(float)(center.z()+f.z()*retreat+n.z()*relief);
            uv[k*2]=(float)u;uv[k*2+1]=(float)v;
        }
        return new Mesh(positions,uv,segments,bands);
    }
    public static double charge(int stage){return 1+.16*Math.max(0,Math.min(3,stage));}
    public static double pressure(float pressure){return .8+.4*ESWaveEnvelope.clamp(pressure/60.0);}
}
