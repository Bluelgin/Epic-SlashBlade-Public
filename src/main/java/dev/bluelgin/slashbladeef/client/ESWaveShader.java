package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Optional original analytic material. The CPU silhouette remains the fallback. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.MOD)
public final class ESWaveShader {
    static ShaderInstance shader;
    private ESWaveShader(){}
    @SubscribeEvent public static void register(RegisterShadersEvent e){
        shader=null;
        try {
            e.registerShader(new ShaderInstance(e.getResourceProvider(),new ResourceLocation("sb_ef_bridge","wave_energy"),DefaultVertexFormat.POSITION_TEX_COLOR),s->shader=s);
        }catch(java.io.IOException ex){
            com.mojang.logging.LogUtils.getLogger().warn("Wave shader unavailable; retaining procedural CPU silhouette",ex);
        }
    }
}
