package dev.bluelgin.slashbladeef.combat.ability.wave;

import java.util.ArrayList;
import java.util.List;

/** Shared, dependency-free ribbon geometry. Coordinates are in blocks, angles in degrees.
 * The visual edge and collision samples have the same centerline. */
public final class WaveGeometry {
    public static final int SEGMENTS = 16;
    public static final double MAX_HALF_WIDTH = 4.0;
    private static final double EPS = 1e-9;
    private WaveGeometry() {}

    public record V(double x, double y, double z) {
        public V add(V b) { return new V(x+b.x,y+b.y,z+b.z); }
        public V sub(V b) { return new V(x-b.x,y-b.y,z-b.z); }
        public V mul(double s) { return new V(x*s,y*s,z*s); }
        public double dot(V b) { return x*b.x+y*b.y+z*b.z; }
        public V cross(V b) { return new V(y*b.z-z*b.y,z*b.x-x*b.z,x*b.y-y*b.x); }
        public double length() { return Math.sqrt(dot(this)); }
        public boolean finite() { return Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(z); }
        public V unit() { double n=length(); if (!Double.isFinite(n)||n<EPS) throw new IllegalArgumentException("direction"); return mul(1/n); }
    }
    public record Shape(double halfWidth, double curvature, double thickness, double roll) {
        public Shape {
            if (!Double.isFinite(halfWidth)||halfWidth<0.1||halfWidth>MAX_HALF_WIDTH
                    || !Double.isFinite(curvature)||curvature<0||curvature>1
                    || !Double.isFinite(thickness)||thickness<0.02||thickness>0.5
                    || !Double.isFinite(roll)) throw new IllegalArgumentException("wave shape");
        }
        public static Shape nativeShape(double size, double roll) {
            return new Shape(size,0.35,0.10,roll);
        }
    }
    public record Frame(V forward, V edge, V normal) {}
    public record Vertex(V position, float u, float v) {}
    public record Sample(V center, double radius) {}
    public record Box(V min, V max) {
        public Box expanded(double r) { V d=new V(r,r,r); return new Box(min.sub(d),max.add(d)); }
    }

    public static Frame frame(V direction, double roll) {
        V f=direction.unit();
        V edge=f.cross(new V(0,1,0));
        if(edge.length()<EPS) edge=f.cross(new V(1,0,0));
        edge=edge.unit();
        V up=edge.cross(f).unit();
        double a=Math.toRadians(Math.IEEEremainder(roll,360));
        V e=edge.mul(Math.cos(a)).add(up.mul(Math.sin(a))).unit();
        return new Frame(f,e,e.cross(f).unit());
    }
    public static V center(Shape shape, Frame frame, double t) {
        if (!Double.isFinite(t)||Math.abs(t)>1) throw new IllegalArgumentException("ribbon coordinate");
        return frame.edge().mul(t*shape.halfWidth())
                .add(frame.forward().mul((1-t*t)*shape.curvature()*shape.halfWidth()));
    }
    /** Triangle strip, two vertices per station, no client classes. */
    public static List<Vertex> ribbon(Shape shape, Frame frame) { return ribbon(shape,frame,SEGMENTS); }
    /** Client LOD may reduce tessellation; server collision always uses SEGMENTS. */
    public static List<Vertex> ribbon(Shape shape,Frame frame,int segments) {
        if(segments<4||segments>32)throw new IllegalArgumentException("ribbon tessellation");
        List<Vertex> out=new ArrayList<>(2*(segments+1));
        for(int i=0;i<=segments;i++) {
            double t=2.0*i/segments-1;
            V c=center(shape,frame,t);
            double width=shape.thickness()*(0.20+0.80*(1-t*t));
            V offset=frame.forward().mul(width);
            out.add(new Vertex(c.add(offset),(float)i/segments,0));
            out.add(new Vertex(c.sub(offset),(float)i/segments,1));
        }
        return List.copyOf(out);
    }
    /** Bounded conservative samples: adjacent balls overlap over the curve.
     * Narrow phase uses expanded AABBs; it is conservative, not exact mesh CCD. */
    public static List<Sample> samples(Shape shape, Frame frame) {
        List<Sample> out=new ArrayList<>(SEGMENTS+1);
        V last=null;
        for(int i=0;i<=SEGMENTS;i++) {
            V c=center(shape,frame,2.0*i/SEGMENTS-1);
            double left=last==null?0:c.sub(last).length();
            double right=i==SEGMENTS?0:center(shape,frame,2.0*(i+1)/SEGMENTS-1).sub(c).length();
            double r=shape.thickness()+Math.max(left,right)*0.5;
            out.add(new Sample(c,r)); last=c;
        }
        return List.copyOf(out);
    }
    /** First contact parameter [0,1] for a moving point and closed AABB, or infinity.
     * Handles zero motion, starting inside, negative directions and grazing. */
    public static double sweep(V from,V to,Box box) {
        if(!from.finite()||!to.finite()||!box.min().finite()||!box.max().finite()) return Double.POSITIVE_INFINITY;
        V delta=to.sub(from);
        double[] p={from.x,from.y,from.z},d={delta.x,delta.y,delta.z},
                lo={box.min.x,box.min.y,box.min.z},hi={box.max.x,box.max.y,box.max.z};
        double enter=0,exit=1;
        for(int i=0;i<3;i++){
            if(lo[i]>hi[i]) return Double.POSITIVE_INFINITY;
            if(Math.abs(d[i])<EPS){if(p[i]<lo[i]||p[i]>hi[i])return Double.POSITIVE_INFINITY;continue;}
            double a=(lo[i]-p[i])/d[i],b=(hi[i]-p[i])/d[i];
            enter=Math.max(enter,Math.min(a,b));exit=Math.min(exit,Math.max(a,b));
            if(enter>exit)return Double.POSITIVE_INFINITY;
        }
        return enter;
    }
}
