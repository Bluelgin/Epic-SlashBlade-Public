package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;

/** Optional scene sampling on feathered incision geometry. */
@Mod.EventBusSubscriber(modid="sb_ef_bridge", value=Dist.CLIENT, bus=Mod.EventBusSubscriber.Bus.MOD)
public final class ESCutMaterial extends RenderType {
    static ShaderInstance shader;
    private static com.mojang.blaze3d.pipeline.RenderTarget scene;
    private static boolean copyFailed;
    private static int copies;
    private static Boolean sessionRefraction;

    static void sessionRefraction(boolean enabled) { sessionRefraction=enabled; }
    static boolean refractionEnabled() {
        return sessionRefraction!=null ? sessionRefraction
            : dev.bluelgin.slashbladeef.config.ESWaveVisualConfig.CUT_REFRACTION.get();
    }


    static void clearScene() {
        // ShaderInstance retains sampler IDs across applies. Detach before deletion.
        if(shader!=null) {
            shader.safeGetUniform("Refract").set(0f);
            int neutral=net.minecraft.client.Minecraft.getInstance().getTextureManager()
                .getTexture(net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation()).getId();
            shader.setSampler("SceneColor",neutral);
            shader.setSampler("SceneDepth",neutral);
        }
        if(scene!=null) scene.destroyBuffers();
        scene=null;
        copies=0;
    }

    static boolean supportsMaterial() {
        var mods=net.minecraftforge.fml.ModList.get();
        return !mods.isLoaded("oculus") && !mods.isLoaded("iris");
    }

    static int copies() { return copies; }
    static void beginFrame() { copies=0; }

    static void prepareScene(boolean enabled,boolean active,float time) {
        copies=0;
        if(shader==null) return;
        shader.safeGetUniform("Refract").set(0f);
        shader.safeGetUniform("CutTime").set(time);
        shader.safeGetUniform("RefractionStrength").set(
            ESCutArt.Profile.of(dev.bluelgin.slashbladeef.combat.ability.cut.CutSpec.Variant.NORMAL).refraction(),
            ESCutArt.Profile.of(dev.bluelgin.slashbladeef.combat.ability.cut.CutSpec.Variant.JUST).refraction(),
            ESCutArt.Profile.of(dev.bluelgin.slashbladeef.combat.ability.cut.CutSpec.Variant.SUPER).refraction());
        if(!enabled || copyFailed || !supportsMaterial()) {
            if(scene!=null) clearScene();
            return;
        }
        // Retain one reusable target across gaps between authoritative pulses.
        if(!active) return;
        var main=net.minecraft.client.Minecraft.getInstance().getMainRenderTarget();
        if(main.getDepthTextureId()<0 || main.width<=0 || main.height<=0) return;
        try {
            if(scene==null) scene=new com.mojang.blaze3d.pipeline.TextureTarget(main.width,main.height,true,
                net.minecraft.client.Minecraft.ON_OSX);
            else if(scene.width!=main.width || scene.height!=main.height)
                scene.resize(main.width,main.height,net.minecraft.client.Minecraft.ON_OSX);
            // One shared copy for every cut; no effect can sample its own output.
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER,main.frameBufferId);
            com.mojang.blaze3d.systems.RenderSystem.bindTexture(scene.getColorTextureId());
            org.lwjgl.opengl.GL11.glCopyTexSubImage2D(org.lwjgl.opengl.GL11.GL_TEXTURE_2D,0,0,0,0,0,main.width,main.height);
            scene.copyDepthFrom(main);
            shader.setSampler("SceneColor",scene.getColorTextureId());
            shader.setSampler("SceneDepth",scene.getDepthTextureId());
            shader.safeGetUniform("SceneSize").set((float)main.width,(float)main.height);
            shader.safeGetUniform("Refract").set(1f);
            copies=1;
        } catch(RuntimeException failure) {
            copyFailed=true;
            clearScene();
            shader.safeGetUniform("Refract").set(0f);
            LogUtils.getLogger().warn("M03 scene copy unavailable; keeping feathered incision material",failure);
        } finally {
            main.bindWrite(true);
        }
    }

    private static final RenderType LAYER=create("es_cut_fault_glass",DefaultVertexFormat.POSITION_TEX_COLOR,
        VertexFormat.Mode.QUADS,65_536,false,true,CompositeState.builder()
            .setShaderState(new ShaderStateShard(()->shader)).setTransparencyState(TRANSLUCENT_TRANSPARENCY)
            .setCullState(NO_CULL).setDepthTestState(LEQUAL_DEPTH_TEST).setWriteMaskState(COLOR_WRITE)
            .createCompositeState(false));

    private ESCutMaterial() {
        super("es_cut_unused",DefaultVertexFormat.POSITION_COLOR,VertexFormat.Mode.QUADS,256,false,true,()->{},()->{});
    }

    static RenderType layer() { return LAYER; }

    @SubscribeEvent
    public static void reload(RegisterShadersEvent event) {
        ESCutArt.reload(event.getResourceProvider());
        clearScene();
        copyFailed=false;
        shader=null;
        try {
            event.registerShader(new ShaderInstance(event.getResourceProvider(),
                new ResourceLocation("sb_ef_bridge","cut_fault_glass"),DefaultVertexFormat.POSITION_TEX_COLOR),s->shader=s);
        } catch(IOException ex) {
            LogUtils.getLogger().warn("Spatial cut shader unavailable; using the CPU fault volume",ex);
        }
    }
}
