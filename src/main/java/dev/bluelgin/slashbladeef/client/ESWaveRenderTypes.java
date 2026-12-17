package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;

/** Built-in position/color shader, double-sided additive light with terrain depth testing.
 * No depth write: translucent layers cannot punch holes in each other or later effects. */
public final class ESWaveRenderTypes extends RenderType {
    private ESWaveRenderTypes(){super("es_wave_unused",DefaultVertexFormat.POSITION_COLOR,VertexFormat.Mode.QUADS,256,false,true,()->{},()->{});}
    private static final RenderType ENERGY=create("es_wave_energy",DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS,4096,false,true,CompositeState.builder()
            .setShaderState(RENDERTYPE_LIGHTNING_SHADER).setTransparencyState(LIGHTNING_TRANSPARENCY)
            .setCullState(NO_CULL).setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE)
            .createCompositeState(false));
    private static final RenderType BODY_CPU=create("es_wave_body_cpu",DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS,4096,false,true,CompositeState.builder()
            .setShaderState(new ShaderStateShard(net.minecraft.client.renderer.GameRenderer::getPositionColorShader))
            .setTransparencyState(TRANSLUCENT_TRANSPARENCY).setCullState(NO_CULL)
            .setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE).createCompositeState(false));
    public static RenderType bodyCpu(){return BODY_CPU;}
    private static final RenderType MATERIAL=create("es_wave_material",DefaultVertexFormat.POSITION_TEX_COLOR,
            VertexFormat.Mode.QUADS,4096,false,true,CompositeState.builder()
            .setShaderState(new ShaderStateShard(()->ESWaveShader.shader)).setTransparencyState(TRANSLUCENT_TRANSPARENCY)
            .setCullState(NO_CULL).setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE)
            .createCompositeState(false));
    public static RenderType material(){return MATERIAL;}
    public static RenderType energy(){return ENERGY;}
}
