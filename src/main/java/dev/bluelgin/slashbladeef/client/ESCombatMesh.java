package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Terrain-depth-tested world-space ribbons shared by cuts, swords and contact accents. */
final class ESCombatMesh {
    private final VertexConsumer out;
    private final Matrix4f matrix;
    private final Vec3 camera;
    private final boolean textured;
    private int remaining;
    private final int budget;

    ESCombatMesh(VertexConsumer out, Matrix4f matrix, Vec3 camera, int budget) {
        this(out,matrix,camera,budget,false);
    }

    ESCombatMesh(VertexConsumer out, Matrix4f matrix, Vec3 camera, int budget, boolean textured) {
        this.textured=textured;
        this.out = out;
        this.matrix = matrix;
        this.camera = camera;
        this.budget = budget;
        remaining = budget;
    }

    int vertices() { return budget-remaining; }

    void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color, double near, double far) {
        if (remaining < 4) return;
        remaining -= 4;
        vertex(a, color, near,0,0);
        vertex(b, color, near,1,0);
        vertex(c, color, far,1,1);
        vertex(d, color, far,0,1);
    }

    void gradientQuad(Vec3 a, Vec3 b, Vec3 c, Vec3 d, int color,
                      double aa, double ab, double ac, double ad) {
        if(remaining<4) return;
        remaining-=4;
        vertex(a,color,aa,0,0);
        vertex(b,color,ab,1,0);
        vertex(c,color,ac,1,1);
        vertex(d,color,ad,0,1);
    }

    void featheredRibbon(Vec3 a, Vec3 b, Vec3 wa, Vec3 wb, int color,
                         double aa, double ab, float v0, float v1, int style) {
        float center=style*4+1;
        patch(a.subtract(wa),a,b,b.subtract(wb),color,0,aa,ab,0,center-1,center,v0,v1);
        patch(a,a.add(wa),b.add(wb),b,color,aa,0,0,ab,center,center+1,v0,v1);
    }

    private void patch(Vec3 a,Vec3 b,Vec3 c,Vec3 d,int color,double aa,double ab,double ac,double ad,
                       float u0,float u1,float v0,float v1) {
        if(remaining<4) return;
        remaining-=4;
        vertex(a,color,aa,u0,v0);
        vertex(b,color,ab,u1,v0);
        vertex(c,color,ac,u1,v1);
        vertex(d,color,ad,u0,v1);
    }

    void softRibbon(Vec3 a,Vec3 b,Vec3 width,double taper,int color,double alpha,double endAlpha) {
        featheredRibbon(a,b,width,width.scale(taper),color,alpha,endAlpha,0,1,0);
    }

    void ribbon(Vec3 a, Vec3 b, Vec3 width, double taper, int color, double alpha, double endAlpha) {
        Vec3 end = width.scale(taper);
        quad(a.add(width), a.subtract(width), b.subtract(end), b.add(end), color, alpha, endAlpha);
    }

    private void vertex(Vec3 position, int color, double alpha,float u,float v) {
        var target=out.vertex(matrix, (float)(position.x-camera.x), (float)(position.y-camera.y), (float)(position.z-camera.z));
        if(textured) target.uv(u,v);
        target.color(color >> 16 & 255, color >> 8 & 255, color & 255, (int)(255*Mth.clamp(alpha,0,1))).endVertex();
    }

    static int highlight(int color) {
        return ((color & 0xfefefe) >>> 1) + 0x7f7f7f;
    }

    static Vec3 perpendicular(Vec3 axis) {
        return axis.cross(Math.abs(axis.y) > .85 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0)).normalize();
    }
}
