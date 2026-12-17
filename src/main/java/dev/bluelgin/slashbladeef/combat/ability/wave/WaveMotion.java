package dev.bluelgin.slashbladeef.combat.ability.wave;

/** Explicit per-tick capability motion. No target acquisition, teleport or
 * additional spawn. Native drag/gravity still execute after this modifier. */
public final class WaveMotion {
    private WaveMotion(){}
    public record Step(double width,WaveGeometry.V velocity){}
    public static Step next(WaveDefinition d,double width,WaveGeometry.V v){
        if(!Double.isFinite(width)||width<.1||width>4||!v.finite())throw new IllegalArgumentException("motion state");
        if(!d.dynamic())return new Step(width,v);
        double nextWidth=Math.max(.1,Math.min(4,width+d.growthPerTick()));
        double length=v.length();
        if(!Double.isFinite(length)||length>16)return new Step(width,v);
        if(length<1e-9)return new Step(nextWidth,v);
        double angle=Math.toRadians(d.turnPerTick());
        double cos=Math.cos(angle),sin=Math.sin(angle);
        var rotated=new WaveGeometry.V(v.x()*cos-v.z()*sin,v.y(),v.x()*sin+v.z()*cos);
        return new Step(nextWidth,rotated.mul(Math.min(16,length*d.speedPerTick())/length));
    }
}
