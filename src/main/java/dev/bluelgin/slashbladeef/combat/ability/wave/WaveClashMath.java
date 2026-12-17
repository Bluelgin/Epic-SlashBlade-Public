package dev.bluelgin.slashbladeef.combat.ability.wave;

import java.util.List;

/** Relative-motion CCD between two bounded sets of overlapping sphere samples.
 * This is conservative relative to the rendered ribbon, not exact mesh CCD. */
public final class WaveClashMath {
    private WaveClashMath(){}
    public static double spheres(WaveGeometry.V relative,WaveGeometry.V movement,double radius){
        if(!relative.finite()||!movement.finite()||!Double.isFinite(radius)||radius<0)return Double.POSITIVE_INFINITY;
        double c=relative.dot(relative)-radius*radius;
        if(c<=0)return 0;
        double a=movement.dot(movement),b=relative.dot(movement);
        if(a<1e-12||b>=0)return Double.POSITIVE_INFINITY;
        double discriminant=b*b-a*c;
        if(discriminant<0)return Double.POSITIVE_INFINITY;
        double t=(-b-Math.sqrt(discriminant))/a;
        return t>=0&&t<=1?t:Double.POSITIVE_INFINITY;
    }
    public static double firstContact(WaveGeometry.V a,WaveGeometry.V da,List<WaveGeometry.Sample> as,
                                      WaveGeometry.V b,WaveGeometry.V db,List<WaveGeometry.Sample> bs){
        var origin=a.sub(b);var motion=da.sub(db);
        double best=Double.POSITIVE_INFINITY;
        for(var x:as)for(var y:bs){
            double t=spheres(origin.add(x.center()).sub(y.center()),motion,x.radius()+y.radius());
            if(t<best)best=t;
            if(best==0)return 0;
        }
        return best;
    }
    /** Continuous SAT for two translating ribbon triangles, including coplanar
     * edges. Padding is a small explicit projection tolerance, not the old
     * sample radius; orientations are fixed during this tick. */
    public static final double CLASH_PADDING=.04;
    private static final double EPS=1e-10;
    public record Facet(WaveGeometry.V a,WaveGeometry.V b,WaveGeometry.V c,
                        List<WaveGeometry.V> edges,WaveGeometry.V normal,
                        WaveGeometry.V min,WaveGeometry.V max){}
    public static List<Facet> facets(List<WaveMeshSweep.Triangle> triangles){
        var result=new java.util.ArrayList<Facet>(triangles.size());
        for(var triangle:triangles){
            var a=triangle.a();var b=triangle.b();var c=triangle.c();
            var ab=b.sub(a);var bc=c.sub(b);var ca=a.sub(c);
            result.add(new Facet(a,b,c,List.of(ab,bc,ca),ab.cross(bc),
                    min(a,min(b,c)),max(a,max(b,c))));
        }
        return List.copyOf(result);
    }
    private static WaveGeometry.V min(WaveGeometry.V a,WaveGeometry.V b){
        return new WaveGeometry.V(Math.min(a.x(),b.x()),Math.min(a.y(),b.y()),Math.min(a.z(),b.z()));
    }
    private static WaveGeometry.V max(WaveGeometry.V a,WaveGeometry.V b){
        return new WaveGeometry.V(Math.max(a.x(),b.x()),Math.max(a.y(),b.y()),Math.max(a.z(),b.z()));
    }
    private static boolean overlaps(WaveGeometry.V lo,WaveGeometry.V hi,Facet b){
        return lo.x()<=b.max.x()+CLASH_PADDING&&hi.x()>=b.min.x()-CLASH_PADDING
                &&lo.y()<=b.max.y()+CLASH_PADDING&&hi.y()>=b.min.y()-CLASH_PADDING
                &&lo.z()<=b.max.z()+CLASH_PADDING&&hi.z()>=b.min.z()-CLASH_PADDING;
    }
    public record Contact(double time,WaveGeometry.V point){}
    public static double meshContact(WaveGeometry.V a,WaveGeometry.V da,List<Facet> as,
                                     WaveGeometry.V b,WaveGeometry.V db,List<Facet> bs){
        Contact hit=meshWitness(a,da,as,b,db,bs);return hit==null?Double.POSITIVE_INFINITY:hit.time();
    }
    /** Contact position uses overlapping facet bounds at TOI. This is a bounded
     * presentation approximation, not an exact triangle intersection witness. */
    public static Contact meshWitness(WaveGeometry.V a,WaveGeometry.V da,List<Facet> as,
                                     WaveGeometry.V b,WaveGeometry.V db,List<Facet> bs){
        if(!a.finite()||!b.finite()||!da.finite()||!db.finite())return null;
        var shift=a.sub(b);var motion=da.sub(db);var zero=new WaveGeometry.V(0,0,0);
        var lower=min(zero,motion);var upper=max(zero,motion);
        double best=Double.POSITIVE_INFINITY;
        Facet first=null,second=null;
        outer:for(Facet x:as){
            var lo=x.min.add(shift).add(lower);var hi=x.max.add(shift).add(upper);
            for(Facet y:bs){
                if(!overlaps(lo,hi,y))continue;
                double t=triangleContact(x,y,shift,motion);
                if(t<best){best=t;first=x;second=y;}
                if(best==0)break outer;
            }
        }
        if(first==null)return null;
        var ap=a.add(da.mul(best));var bp=b.add(db.mul(best));
        var lo=max(first.min.add(ap),second.min.add(bp));var hi=min(first.max.add(ap),second.max.add(bp));
        return new Contact(best,lo.add(hi).mul(.5));
    }
    private static double triangleContact(Facet a,Facet b,WaveGeometry.V shift,WaveGeometry.V motion){
        double[] range={0,1};
        if(!axis(a,b,shift,motion,a.normal,range)||!axis(a,b,shift,motion,b.normal,range))return Double.POSITIVE_INFINITY;
        // Face-edge axes cover the degenerate coplanar case; edge cross axes
        // cover general nonparallel triangles. Extra valid axes can only reject
        // a genuinely separated pair.
        for(var x:a.edges){
            if(!axis(a,b,shift,motion,a.normal.cross(x),range))return Double.POSITIVE_INFINITY;
            for(var y:b.edges)if(!axis(a,b,shift,motion,x.cross(y),range))return Double.POSITIVE_INFINITY;
        }
        for(var y:b.edges)if(!axis(a,b,shift,motion,b.normal.cross(y),range))return Double.POSITIVE_INFINITY;
        return Math.max(0,Math.min(1,range[0]));
    }
    private static boolean axis(Facet a,Facet b,WaveGeometry.V shift,WaveGeometry.V motion,WaveGeometry.V raw,double[] range){
        double len=raw.length();
        if(len<EPS||!Double.isFinite(len))return true;
        var u=raw.mul(1/len);
        double p=a.a.dot(u),q=a.b.dot(u),r=a.c.dot(u),offset=shift.dot(u);
        double amin=Math.min(p,Math.min(q,r))+offset,amax=Math.max(p,Math.max(q,r))+offset;
        p=b.a.dot(u);q=b.b.dot(u);r=b.c.dot(u);
        double lo=Math.min(p,Math.min(q,r))-CLASH_PADDING-amax;
        double hi=Math.max(p,Math.max(q,r))+CLASH_PADDING-amin;
        double speed=motion.dot(u);
        if(Math.abs(speed)<EPS)return lo<=EPS&&hi>=-EPS;
        double t0=lo/speed,t1=hi/speed;
        range[0]=Math.max(range[0],Math.min(t0,t1));range[1]=Math.min(range[1],Math.max(t0,t1));
        return range[0]<=range[1]+EPS;
    }
    public static double exchangedPressure(double a,double b){
        if(!Double.isFinite(a)||!Double.isFinite(b)||a<=0||b<=0)return 0;
        return Math.min(a,b);
    }
}
