package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.bluelgin.slashbladeef.client.basic.ESBasicTrailGrade;
import dev.bluelgin.slashbladeef.config.ESLegacyTrailConfig;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;

/** Swept blade surface, built from one swing's calibrated hilt and tip poses. */
final class ESBladeRibbon {
    record Sample(float tick, Vector3f near, Vector3f tip) {}

    private ESBladeRibbon() {}

    static boolean render(List<Sample> samples, float now, float began, float life, boolean finisher,
                       int color, Matrix4f matrix, MultiBufferSource buffers, ESBasicTrailGrade grade, boolean closeView) {
        boolean flow = grade != null && ESLegacyTrailConfig.basicDoubleFlow();
        boolean authored = flow || (grade != null && ESLegacyTrailConfig.basicAuthoredRibbon());
        boolean razor = grade != null && ESLegacyTrailConfig.basicRazorEdge();
        int fill = razor ? scaleColor(color, .63F) : glowColor(color, .13F);
        int edge = glowColor(color, razor ? .23F : .34F);
        int core = (razor || authored) ? glowColor(color, .87F) : edge;
        VertexConsumer vertices = buffers.getBuffer(authored ? RibbonState.authored(grade, flow) : RibbonState.TYPE);
        boolean drew = false;
        for (int i = 1; i < samples.size(); i++) {
            Sample older = samples.get(i - 1);
            Sample newer = samples.get(i);
            Vector3f from = new Vector3f(older.tip()).sub(older.near());
            Vector3f to = new Vector3f(newer.tip()).sub(newer.near());
            float fromLength = from.length();
            float toLength = to.length();
            if (fromLength < 0.08F || toLength < 0.08F || Math.max(fromLength, toLength) > 8.0F
                    || newer.tick() - older.tick() > 1.75F
                    || older.tip().distance(newer.tip()) > Math.max(2.0F, toLength * 2.0F)) continue;
            from.div(fromLength);
            to.div(toLength);
            float dot = Mth.clamp(from.dot(to), -1.0F, 1.0F);
            // Skip stationary/stabbing poses and reject unresolvable near flips.
            if (dot > 0.99997F || dot < -0.92F) continue;
            int steps = Mth.clamp(Mth.ceil((float) Math.acos(dot) / 0.17F), 1, 9);
            Edge previous = edgeAt(older, newer, from, to, fromLength, toLength, 0, now, began, life, finisher, grade, closeView);
            for (int step = 1; step <= steps; step++) {
                Edge next = edgeAt(older, newer, from, to, fromLength, toLength,
                        step / (float) steps, now, began, life, finisher, grade, closeView);
                if (previous.alpha() == 0 && next.alpha() == 0) {
                    previous = next;
                    continue;
                }
                drew = true;
                if (authored) {
                    texturedQuad(vertices, matrix, previous, next, glowColor(color, flow ? .19F : .42F), flow ? glowColor(color, .62F) : core,
                            !flow && grade == ESBasicTrailGrade.A3 && !closeView);
                } else if (razor) {
                    // The cool body, tinted shoulder and hot edge are bands of one sweep.
                    // Boost only new outer samples; keep the geometry and endpoints fixed.
                    float gain = firstPersonGain(closeView, finisher);
                    band(vertices, matrix, previous, next, 0, 1, fill, 0, .37F);
                    band(vertices, matrix, previous, next, 1, 4, edge, .37F, .78F);
                    band(vertices, matrix, previous, next, 4, 2, core, .78F * gain, gain, true);
                    band(vertices, matrix, previous, next, 2, 3, core, gain, .04F, true);
                } else {
                    band(vertices, matrix, previous, next, 0, 1, fill, 0.0F, 0.57F);
                    band(vertices, matrix, previous, next, 1, 2, edge, 0.57F, finisher ? 1.0F : 0.91F);
                    band(vertices, matrix, previous, next, 2, 3, edge, finisher ? 1.0F : 0.91F, 0.08F);
                }
                previous = next;
            }
        }
        return drew;
    }

    /** UV follows retained sample age and normalized blade span, never the camera. */
    private static void texturedQuad(VertexConsumer out, Matrix4f matrix, Edge from, Edge to,
                                     int innerTint, int outerTint, boolean readableFinisher) {
        if (from.alpha() == 0 && to.alpha() == 0) return;
        // Only third-person A3: spend less span on the transparent padding.
        // Both endpoints still sample transparent rows of the authored A3 mask.
        float innerV = readableFinisher ? 0.23F : 0F;
        float outerV = readableFinisher ? 0.95F : 1F;
        float gain = readableFinisher ? 1.17F : 1F;
        texturedVertex(out, matrix, from.point(0), from.head(), innerV, innerTint, from.alpha() * gain);
        texturedVertex(out, matrix, from.point(3), from.head(), outerV, outerTint, from.alpha() * gain);
        texturedVertex(out, matrix, to.point(3), to.head(), outerV, outerTint, to.alpha() * gain);
        texturedVertex(out, matrix, to.point(0), to.head(), innerV, innerTint, to.alpha() * gain);
    }

    private static void texturedVertex(VertexConsumer out, Matrix4f matrix, Vector3f point,
                                       float u, float v, int rgb, float alpha) {
        out.vertex(matrix, point.x, point.y, point.z).uv(u, v)
                .color((rgb >>> 16) & 255, (rgb >>> 8) & 255, rgb & 255, Mth.clamp(Math.round(255 * alpha), 0, 255))
                .endVertex();
    }

    private record Edge(Vector3f near, Vector3f blade, float inner, float shoulder, float alpha, float head) {
        Vector3f point(int index) {
            float width = switch (index) {
                case 0 -> inner;
                case 1 -> shoulder;
                case 2 -> 0.967F;
                case 4 -> Mth.lerp(.66F, shoulder, .967F);
                default -> 1.0F;
            };
            return new Vector3f(near).fma(width, blade);
        }
    }

    private static Edge edgeAt(Sample older, Sample newer, Vector3f from, Vector3f to,
                               float fromLength, float toLength, float t, float now,
                               float began, float life, boolean finisher, ESBasicTrailGrade grade, boolean closeView) {
        float time = Mth.lerp(t, older.tick(), newer.tick());
        float visible = 1.0F - Mth.clamp((now - time) / life, 0, 1);
        float fade = visible * visible * (3.0F - 2.0F * visible);
        float rise = Mth.clamp((time - began + 0.30F) / 0.65F, 0, 1);
        float taper = (finisher ? 0.87F : 0.76F) * visible;
        float alpha = fade * rise;
        if (grade != null) {
            // Narrow the rendered fill, never shorten the calibrated blade tip.
            taper *= grade.width(closeView);
            alpha = grade.opacity(visible, time - began, closeView);
        }
        Vector3f near = new Vector3f(older.near()).lerp(newer.near(), t);
        Vector3f blade = new Vector3f(from).lerp(to, t).normalize().mul(Mth.lerp(t, fromLength, toLength));
        return new Edge(near, blade, Math.max(0.025F, 0.94F - taper),
                0.959F - taper * 0.15F, alpha, visible);
    }

    private static void band(VertexConsumer vertices, Matrix4f matrix, Edge from, Edge to,
                             int inner, int outer, int color, float innerAlpha, float outerAlpha) {
        band(vertices, matrix, from, to, inner, outer, color, innerAlpha, outerAlpha, false);
    }

    private static void band(VertexConsumer vertices, Matrix4f matrix, Edge from, Edge to,
                             int inner, int outer, int color, float innerAlpha, float outerAlpha, boolean luminous) {
        if (from.alpha() == 0 && to.alpha() == 0) return;
        float af = from.alpha() * (luminous ? edgeHead(from.head()) : 1);
        float at = to.alpha() * (luminous ? edgeHead(to.head()) : 1);
        Vector3f a = from.point(inner);
        Vector3f b = from.point(outer);
        Vector3f c = to.point(outer);
        Vector3f d = to.point(inner);
        float aa = af * innerAlpha;
        float ab = af * outerAlpha;
        float ac = at * outerAlpha;
        float ad = at * innerAlpha;
        vertex(vertices, matrix, a, color, aa);
        vertex(vertices, matrix, b, color, ab);
        vertex(vertices, matrix, c, color, ac);
        vertex(vertices, matrix, d, color, ad);
    }

    private static void vertex(VertexConsumer vertices, Matrix4f matrix, Vector3f point, int rgb, float alpha) {
        vertices.vertex(matrix, point.x, point.y, point.z)
                .color((rgb >>> 16) & 255, (rgb >>> 8) & 255, rgb & 255, Mth.clamp(Math.round(255 * alpha), 0, 255))
                .endVertex();
    }

    static float edgeHead(float visible) {
        float t = Mth.clamp((visible - .22F) / .62F, 0, 1);
        return .35F + .65F * (t * t * (3 - 2 * t));
    }

    private static float firstPersonGain(boolean close, boolean finish) {
        return close ? .76F : finish ? 1.16F : 1F;
    }

    private static int scaleColor(int rgb, float scale) {
        return (Math.round((rgb >>> 16 & 255) * scale) << 16)
                | (Math.round((rgb >>> 8 & 255) * scale) << 8)
                | Math.round((rgb & 255) * scale);
    }

    private static int glowColor(int rgb, float white) {
        int r = (int) Mth.lerp(white, (rgb >>> 16) & 255, 255);
        int g = (int) Mth.lerp(white, (rgb >>> 8) & 255, 255);
        int b = (int) Mth.lerp(white, rgb & 255, 255);
        return (r << 16) | (g << 8) | b;
    }

    /** Alpha blending on both faces, without writing transparent pixels to depth. */
    private static final class RibbonState extends RenderStateShard {
        static final RenderType TYPE = RenderType.create("es_blade_ribbon", DefaultVertexFormat.POSITION_COLOR,
                VertexFormat.Mode.QUADS, 1024, false, true,
                RenderType.CompositeState.builder()
                        .setShaderState(POSITION_COLOR_SHADER)
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false));

        private static final RenderType A1 = authoredType("a1");
        private static final RenderType A2 = authoredType("a2");
        private static final RenderType A3 = authoredType("a3");

        private static final RenderType FLOW_A1 = authoredType("flow/a1");
        private static final RenderType FLOW_A2 = authoredType("flow/a2");
        private static final RenderType FLOW_A3 = authoredType("flow/a3");

        static RenderType authored(ESBasicTrailGrade grade, boolean flow) {
            if (flow) return switch (grade) {
                case A1 -> FLOW_A1;
                case A2 -> FLOW_A2;
                case A3 -> FLOW_A3;
            };
            return switch (grade) {
                case A1 -> A1;
                case A2 -> A2;
                case A3 -> A3;
            };
        }

        private static RenderType authoredType(String stage) {
            ResourceLocation texture = new ResourceLocation("sb_ef_bridge", "textures/effect/basic/" + stage + "_ribbon.png");
            return RenderType.create("es_blade_ribbon_" + stage.replace('/', '_'), DefaultVertexFormat.POSITION_TEX_COLOR,
                    VertexFormat.Mode.QUADS, 1024, false, true,
                    RenderType.CompositeState.builder()
                            .setShaderState(new ShaderStateShard(net.minecraft.client.renderer.GameRenderer::getPositionTexColorShader))
                            .setTextureState(new TextureStateShard(texture, true, false))
                            .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                            .setCullState(NO_CULL)
                            .setWriteMaskState(COLOR_WRITE)
                            .createCompositeState(false));
        }

        private RibbonState() {
            super("es_blade_ribbon", () -> {}, () -> {});
        }
    }

}
