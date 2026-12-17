package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.combat.ability.cut.CutSpec;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Deterministic incision families, organized around one dominant spatial direction. */
final class ESCutArt {
    record Profile(double radius, double opening, double stroke, double closure,
                   int collapseAxes, double width, double bodyOpacity, float refraction, int style) {
        static Profile of(CutSpec.Variant variant) { return profiles[variant.ordinal()]; }
    }

    private static final Profile[] DEFAULTS = {
        new Profile(1.13,2.2,4.0,6.5,2,.077,.43,2.4f,0),
        new Profile(1.02,1.1,2.6,4.0,2,.050,.36,3.2f,1),
        new Profile(1.48,2.8,4.5,8.0,4,.086,.48,4.8f,2)
    };
    private static Profile[] profiles = DEFAULTS;
    private static final int STEPS = 24;
    private record Axis(Vec3[] points, Vec3[] width, Vec3[] depth) {}
    private static final Axis[][] FORMS = new Axis[8][5];
    private static final double[] ANGLES = {0,1.08,-1.03,.48,-.53};
    private static final int[] ENDS={3,STEPS-3};
    private static final double[] ROLLS = {0,.60,-.66,1.04,-1.13};

    static {
        for(int seed=0;seed<FORMS.length;seed++) {
            double yaw=seed*2.399963;
            Vec3 primary=new Vec3(Math.cos(yaw),.18*Math.sin(seed*.9),Math.sin(yaw)).normalize();
            Vec3 vertical=new Vec3(0,1,0);
            for(int plane=0;plane<5;plane++) {
                Vec3 heading=primary.scale(Math.cos(ANGLES[plane])).add(vertical.scale(Math.sin(ANGLES[plane]))).normalize();
                Vec3 side=ESCombatMesh.perpendicular(heading);
                Vec3 normal=heading.cross(side).normalize();
                side=side.scale(Math.cos(ROLLS[plane])).add(normal.scale(Math.sin(ROLLS[plane])));
                normal=heading.cross(side).normalize();
                Vec3[] points=new Vec3[STEPS+1], widths=new Vec3[STEPS+1], depths=new Vec3[STEPS+1];
                for(int i=0;i<=STEPS;i++) {
                    double t=(double)i/STEPS;
                    double s=t*2-1;
                    double taper=Math.pow(Math.sin(Math.PI*t),1.1);
                    // A shallow S shear has a cutting axis without closing into a ring.
                    points[i]=heading.scale(1.24*s)
                        .add(side.scale((.16+plane*.012)*s*(1-s*s)
                            +.024*Math.sin(t*Math.PI*6+seed+plane)*Math.sin(Math.PI*t)))
                        .add(normal.scale(.09*Math.sin(Math.PI*t)*s));
                    widths[i]=side.scale(taper*(.86+.14*Math.sin(t*8+seed+plane)));
                    depths[i]=normal.scale(taper);
                }
                FORMS[seed][plane]=new Axis(points,widths,depths);
            }
        }
    }

    static void reload(net.minecraft.server.packs.resources.ResourceProvider resources) {
        Profile[] next=DEFAULTS.clone();
        try {
            var resource=resources.getResource(new net.minecraft.resources.ResourceLocation("sb_ef_bridge","vfx/cut_profiles.json"));
            if(resource.isPresent()) try(var reader=resource.get().openAsReader()) {
                var root=com.google.gson.JsonParser.parseReader(reader).getAsJsonObject();
                for(var variant:CutSpec.Variant.values()) {
                    int i=variant.ordinal();
                    String key=variant.name().toLowerCase(java.util.Locale.ROOT);
                    if(!root.has(key)) continue;
                    var json=root.getAsJsonObject(key);
                    Profile d=DEFAULTS[i];
                    next[i]=new Profile(d.radius,
                        number(json,"opening_ticks",d.opening,.5,5),
                        number(json,"stroke_ticks",d.stroke,1,7),
                        number(json,"closure_ticks",d.closure,2,10),
                        d.collapseAxes,
                        number(json,"width",d.width,.025,.12),
                        number(json,"body_opacity",d.bodyOpacity,.12,.65),
                        (float)number(json,"refraction_pixels",d.refraction,0,6),i);
                }
            }
            profiles=next;
        } catch(java.io.IOException|RuntimeException ex) {
            profiles=DEFAULTS;
            com.mojang.logging.LogUtils.getLogger().warn("Invalid cut visual profiles; using built-in profiles",ex);
        }
    }

    private static double number(com.google.gson.JsonObject json,String key,double fallback,double min,double max) {
        double value=json.has(key)?json.get(key).getAsDouble():fallback;
        if(!Double.isFinite(value)) throw new IllegalArgumentException(key+" must be finite");
        return Mth.clamp(value,min,max);
    }

    static void stroke(ESCombatMesh mesh,Vec3 at,int seed,int index,Profile p,int color,
                       double age,boolean child,int detail,boolean core) {
        double duration=child?Math.min(2.25,p.stroke):p.stroke;
        double t=age/duration;
        if(t<0 || t>=1) return;
        // Confirmed onset already crosses the center: sparse frames must not show only a detached endpoint.
        double head=1-Math.pow(1-Mth.clamp(t*3.5+.36,0,1),2);
        double tail=.95*smooth((t-.38)/.62);
        incision(mesh,at,seed,index,p,color,tail,head,1-smooth((t-.30)/.70),
            child?.72:1,detail,core);
    }

    private static void incision(ESCombatMesh mesh,Vec3 at,int seed,int index,Profile p,int color,
                                 double tail,double head,double opacity,double scale,int detail,boolean core) {
        Axis axis=FORMS[Math.floorMod(seed,8)][Math.floorMod(index,5)];
        double radius=p.radius*scale;
        int step=detail==0?4:detail==1?2:1;
        for(int i=0;i<STEPS;i+=step) {
            int j=i+step;
            double v0=(double)i/STEPS, v1=(double)j/STEPS;
            if(v1<=tail || v0>=head) continue;
            double a0=opacity*smooth((head-v0)*12)*smooth((v0-tail)*12);
            double a1=opacity*smooth((head-v1)*12)*smooth((v1-tail)*12);
            Vec3 a=at.add(axis.points[i].scale(radius)), b=at.add(axis.points[j].scale(radius));
            Vec3 wa=axis.width[i].scale(p.width*radius), wb=axis.width[j].scale(p.width*radius);
            Vec3 da=axis.depth[i].scale(p.width*.5), db=axis.depth[j].scale(p.width*.5);
            if(core) {
                // Unequal lips leave a narrow dark shear between them, rather than a luminous tube.
                ribbon(mesh,a.add(wa.scale(.34)),b.add(wb.scale(.34)),wa.scale(.14),wb.scale(.14),
                    ESCombatMesh.highlight(color),a0,a1,v0,v1,p.style);
                if(detail>0)
                    ribbon(mesh,a.subtract(wa.scale(.29)),b.subtract(wb.scale(.29)),wa.scale(.10),wb.scale(.10),
                        color,a0*.52,a1*.52,v0,v1,p.style);
                ribbon(mesh,a,b,da.scale(.65),db.scale(.65),color,a0*.8,a1*.8,v0,v1,p.style);
                if(detail>=2)
                    ribbon(mesh,a.add(da.scale(1.4)),b.add(db.scale(1.4)),wa.scale(.44),wb.scale(.44),
                        color,a0*.3,a1*.3,v0,v1,p.style);
            } else {
                ribbon(mesh,a,b,wa,wb,tint(color,.18),a0*p.bodyOpacity,a1*p.bodyOpacity,v0,v1,p.style);
                // A second feathered shear face retains depth when the primary slit is edge-on.
                ribbon(mesh,a,b,da.scale(1.2),db.scale(1.2),tint(color,.18),
                    a0*p.bodyOpacity*.75,a1*p.bodyOpacity*.75,v0,v1,p.style);
                ribbon(mesh,a,b,wa.scale(2.6),wb.scale(2.6),tint(color,.12),a0*.12,a1*.12,v0,v1,p.style);
            }
        }
    }

    static void focus(ESCombatMesh mesh,Vec3 at,int seed,Profile p,int color,double age,boolean core) {
        double t=age/p.opening;
        if(t<0 || t>=1) return;
        Axis axis=FORMS[Math.floorMod(seed,8)][0];
        double alpha=Math.sin(t*Math.PI)*(core?.4:.1);
        double travel=1.12-.6*smooth(t);
        for(int end:ENDS) {
            Vec3 outside=axis.points[end].scale(p.radius*travel);
            Vec3 inside=outside.scale(.74);
            Vec3 width=axis.depth[end].scale(core?.012:.055);
            ribbon(mesh,at.add(outside),at.add(inside),width,Vec3.ZERO,color,alpha,0,0,1,p.style);
        }
    }

    static void collapse(ESCombatMesh mesh,Vec3 at,int seed,Profile p,int color,double age,int detail,boolean core) {
        double t=age/p.closure;
        if(t<0 || t>=1) return;
        double close=smooth(t);
        int axes=detail==0?Math.min(2,p.collapseAxes):p.collapseAxes;
        for(int i=0;i<axes;i++)
            incision(mesh,at,seed,i*2,p,color,close*.5,1-close*.5,
                (1-t)*(1-t),1-.04*close,detail,core);
    }

    private static void ribbon(ESCombatMesh mesh,Vec3 a,Vec3 b,Vec3 wa,Vec3 wb,int color,
                               double aa,double ab,double v0,double v1,int style) {
        mesh.featheredRibbon(a,b,wa,wb,color,aa,ab,(float)v0,(float)v1,style);
    }

    private static double smooth(double t) { t=Mth.clamp(t,0,1);return t*t*(3-2*t); }
    private static int tint(int c,double f) {
        return (int)((c>>16&255)*f)<<16 | (int)((c>>8&255)*f)<<8 | (int)((c&255)*f);
    }
    private ESCutArt() {}
}
