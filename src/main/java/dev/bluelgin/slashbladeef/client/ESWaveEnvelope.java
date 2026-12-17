package dev.bluelgin.slashbladeef.client;

/** Pure presentation envelope: stable silhouette, travelling filaments, directional erosion. */
public final class ESWaveEnvelope {
    private ESWaveEnvelope(){}
    public static double clamp(double v){return Math.max(0,Math.min(1,v));}
    public static double smooth(double v){v=clamp(v);return v*v*(3-2*v);}
    public static double life(double remaining){return smooth(remaining/6);}
    public static double filament(double u,double v,double age,double flow){
        double a=Math.sin(u*31-v*7-age*.8*flow);
        double b=Math.sin(u*73+v*13+age*.43*flow);
        return clamp(.5+.32*a+.18*b);
    }
    public static double erosion(double u,double v,double progress){
        if(progress<=0)return 1;if(progress>=1)return 0;
        double boundary=.15+.7*(1-v)+.1*Math.sin(u*39)+.05*Math.sin(u*91);
        return smooth((boundary-progress)/.16+.5);
    }
}
