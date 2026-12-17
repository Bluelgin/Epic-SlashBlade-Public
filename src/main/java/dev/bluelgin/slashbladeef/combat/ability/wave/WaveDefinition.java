package dev.bluelgin.slashbladeef.combat.ability.wave;

/** Immutable, validated capability parameters, independent of a named sword.
 * Default preserves the original native projectile properties. */
public record WaveDefinition(String material,double curvature,double thickness,double widthScale,
                             double speedScale,double lifetimeScale,int minimumPierce,
                             double pressureScale,boolean enhancedGuard,boolean reflect,boolean clash,
                             double growthPerTick,double speedPerTick,double turnPerTick) {
    public static final WaveDefinition DEFAULT=new WaveDefinition("sb_ef_bridge:default",.35,.10,1,1,1,0,1,true,true,true);
    public WaveDefinition(String material,double curvature,double thickness,double widthScale,double speedScale,double lifetimeScale,
                          int minimumPierce,double pressureScale,boolean enhancedGuard,boolean reflect,boolean clash){
        this(material,curvature,thickness,widthScale,speedScale,lifetimeScale,minimumPierce,pressureScale,enhancedGuard,reflect,clash,0,1,0);
    }
    public WaveDefinition {
        if(material==null||material.length()>128||!material.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                ||!bounded(curvature,0,1)||!bounded(thickness,.02,.5)
                ||!bounded(widthScale,.25,2)||!bounded(speedScale,.25,2)||!bounded(lifetimeScale,.25,2)
                ||minimumPierce<0||minimumPierce>8||!bounded(pressureScale,.25,4)
                ||!bounded(growthPerTick,-.1,.1)||!bounded(speedPerTick,.90,1.10)||!bounded(turnPerTick,-12,12))
            throw new IllegalArgumentException("wave definition");
    }
    private static boolean bounded(double n,double min,double max){return Double.isFinite(n)&&n>=min&&n<=max;}
    public WaveGeometry.Shape shape(double width,double roll){return new WaveGeometry.Shape(width,curvature,thickness,roll);}
    public double width(double nativeWidth){return widthScale==1?nativeWidth:Math.max(.1,Math.min(4,nativeWidth*widthScale));}
    public double speed(double nativeSpeed){return speedScale==1?nativeSpeed:Math.min(16,nativeSpeed*speedScale);}
    public double lifetime(double nativeLife){return lifetimeScale==1?nativeLife:Math.max(1,Math.min(100,nativeLife*lifetimeScale));}
    public boolean dynamic(){return growthPerTick!=0||speedPerTick!=1||turnPerTick!=0;}
    public double pressure(double nativePressure){return Math.max(1,Math.min(100,nativePressure*pressureScale));}
}
