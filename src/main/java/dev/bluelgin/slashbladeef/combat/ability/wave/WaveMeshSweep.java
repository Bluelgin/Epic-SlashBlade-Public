package dev.bluelgin.slashbladeef.combat.ability.wave;

import java.util.ArrayList;
import java.util.List;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveGeometry.*;

/** Continuous separating-axis test of a translating ribbon triangle against an AABB.
 * Exact for each piecewise planar triangle, static target box and fixed orientation.
 * Padding is an explicit gameplay tolerance, not sample-spacing inflation.
 * All geometry is relative to the wave's start, avoiding large world projections. */
public final class WaveMeshSweep {
    public static final double HIT_PADDING = .10;
    private static final double EPS=1e-10;
    private WaveMeshSweep(){}
    private record Axis(V unit,double min,double max){}
    public record Hit(double time,V point){}
    public record Prepared(List<Triangle> triangles,Box bounds){}
    public record QueryBox(V center,V half,boolean valid){
        public static QueryBox of(Box box){
            V lo=box.min(),hi=box.max();
            return new QueryBox(lo.add(hi).mul(.5),hi.sub(lo).mul(.5),lo.finite()&&hi.finite()
                    &&lo.x()<=hi.x()&&lo.y()<=hi.y()&&lo.z()<=hi.z());
        }
    }
    public static final class Triangle {
        private final V a,b,c;
        private final List<Axis> axes;
        public Triangle(V a,V b,V c){
            this.a=a;this.b=b;this.c=c;
            var list=new ArrayList<Axis>(13);
            V x=new V(1,0,0),y=new V(0,1,0),z=new V(0,0,1);
            add(list,x);add(list,y);add(list,z);
            V ab=b.sub(a),bc=c.sub(b),ca=a.sub(c);
            add(list,ab.cross(bc));
            for(V edge:List.of(ab,bc,ca)){
                add(list,edge.cross(x));add(list,edge.cross(y));add(list,edge.cross(z));
            }
            axes=List.copyOf(list);
        }
        public V a(){return a;} public V b(){return b;} public V c(){return c;}
        private void add(List<Axis> list,V raw){
            double len=raw.length();
            if(!Double.isFinite(len)||len<EPS)return;
            V u=raw.mul(1/len);
            double p=a.dot(u),q=b.dot(u),r=c.dot(u);
            list.add(new Axis(u,Math.min(p,Math.min(q,r)),Math.max(p,Math.max(q,r))));
        }
        public double time(V motion,Box box){
            return time(motion,QueryBox.of(box));
        }
        public double time(V motion,QueryBox box){
            if(!motion.finite()||!box.valid())return Double.POSITIVE_INFINITY;
            V center=box.center(),half=box.half();
            double enter=0,exit=1;
            for(Axis axis:axes){
                V u=axis.unit;
                double extent=Math.abs(u.x())*half.x()+Math.abs(u.y())*half.y()+Math.abs(u.z())*half.z();
                double p=center.dot(u),speed=motion.dot(u);
                double lo=p-extent-axis.max,hi=p+extent-axis.min;
                if(Math.abs(speed)<EPS){
                    if(lo>EPS||hi<-EPS)return Double.POSITIVE_INFINITY;
                    continue;
                }
                double t0=lo/speed,t1=hi/speed;
                enter=Math.max(enter,Math.min(t0,t1));
                exit=Math.min(exit,Math.max(t0,t1));
                if(enter>exit+EPS)return Double.POSITIVE_INFINITY;
            }
            return enter>1+EPS?Double.POSITIVE_INFINITY:Math.max(0,Math.min(1,enter));
        }
        private static double coord(V p,int axis){return axis==0?p.x():axis==1?p.y():p.z();}
        private static List<V> clip(List<V> points,int axis,double limit,boolean lower){
            if(points.isEmpty())return points;
            var out=new ArrayList<V>(points.size()+1);
            V prev=points.get(points.size()-1);
            double pd=(coord(prev,axis)-limit)*(lower?1:-1);
            for(V next:points){
                double nd=(coord(next,axis)-limit)*(lower?1:-1);
                if((pd>=-EPS)!=(nd>=-EPS)){
                    double denominator=pd-nd;
                    if(Math.abs(denominator)>EPS)out.add(prev.add(next.sub(prev).mul(Math.max(0,Math.min(1,pd/denominator)))));
                }
                if(nd>=-EPS)out.add(next);
                prev=next;pd=nd;
            }
            return out;
        }
        /** A witness on the translated triangle clipped by the contact box. */
        public V point(V motion,Box box,double t){
            V d=motion.mul(t);
            List<V> p=List.of(a.add(d),b.add(d),c.add(d));
            for(int axis=0;axis<3;axis++){
                p=clip(p,axis,coord(box.min(),axis),true);
                p=clip(p,axis,coord(box.max(),axis),false);
            }
            if(p.isEmpty())return null;
            V sum=new V(0,0,0);
            for(V v:p)sum=sum.add(v);
            return sum.mul(1.0/p.size());
        }
    }
    public static List<Triangle> prepare(Shape shape,Frame frame){return mesh(shape,frame).triangles();}
    public static Prepared mesh(Shape shape,Frame frame){
        var mesh=WaveGeometry.ribbon(shape,frame);
        var triangles=new ArrayList<Triangle>(WaveGeometry.SEGMENTS*2);
        for(int i=0;i<WaveGeometry.SEGMENTS;i++){
            int k=i*2;
            V a=mesh.get(k).position(),b=mesh.get(k+1).position(),
                    c=mesh.get(k+3).position(),d=mesh.get(k+2).position();
            triangles.add(new Triangle(a,b,c));triangles.add(new Triangle(a,c,d));
        }
        V lo=new V(Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY);
        V hi=new V(Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY);
        for(var vertex:mesh){V p=vertex.position();
            lo=new V(Math.min(lo.x(),p.x()),Math.min(lo.y(),p.y()),Math.min(lo.z(),p.z()));
            hi=new V(Math.max(hi.x(),p.x()),Math.max(hi.y(),p.y()),Math.max(hi.z(),p.z()));
        }
        return new Prepared(List.copyOf(triangles),new Box(lo,hi));
    }
    public static Hit first(List<Triangle> triangles,V motion,Box box){
        double best=Double.POSITIVE_INFINITY;
        V witness=null;
        QueryBox query=QueryBox.of(box);
        for(Triangle triangle:triangles){
            double t=triangle.time(motion,query);
            if(!Double.isFinite(t)||t>=best)continue;
            V p=triangle.point(motion,box,t);
            if(p==null)continue;
            best=t;witness=p;
        }
        return witness==null?null:new Hit(best,witness);
    }
}
