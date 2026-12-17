package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.commands.Commands;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.api.distmarker.Dist;

/** Local presentation inspection and session quality override; no combat packets. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT)
public final class ESWaveVisualCommands {
    @SubscribeEvent public static void register(RegisterClientCommandsEvent e){
        e.getDispatcher().register(Commands.literal("es_wave_visual").executes(ctx->{
            var mc=Minecraft.getInstance();if(mc.player!=null)mc.player.displayClientMessage(Component.literal(
                "wave visual quality="+ESWavePresentation.quality()+" shader="+(ESWaveShader.shader!=null)+
                " analytic="+dev.bluelgin.slashbladeef.config.ESWaveVisualConfig.ANALYTIC_SHADER.get()+
                " waveVertices="+ESWaveVolumeRenderer.lastVertices()+" combat "+ESCombatPresentation.frameDiagnostics()),false);
            return 1;
        }).then(Commands.literal("quality").then(Commands.argument("level",com.mojang.brigadier.arguments.IntegerArgumentType.integer(-1,3)).executes(ctx->{
            int quality=com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx,"level");
            ESWavePresentation.sessionQuality(quality);
            var mc=Minecraft.getInstance();if(mc.player!=null)mc.player.displayClientMessage(Component.literal("wave visual effective quality="+ESWavePresentation.quality()+" (session override)"),false);
            return 1;
        }))).then(Commands.literal("cut_refraction")
            .then(Commands.argument("enabled",com.mojang.brigadier.arguments.BoolArgumentType.bool()).executes(ctx->{
                boolean enabled=com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx,"enabled");
                ESCutMaterial.sessionRefraction(enabled);
                var mc=Minecraft.getInstance();
                if(mc.player!=null) mc.player.displayClientMessage(Component.literal(
                    "M03 scene refraction="+enabled+" (session setting, Ultra only)"),false);
                return 1;
            })))
            .then(Commands.literal("cut_trace")
                .executes(ctx->{
                    var history=ESCutVfx.traceHistory();
                    var logger=com.mojang.logging.LogUtils.getLogger();
                    logger.info("M03 render trace: {} transitions (local only)",history.size());
                    for (String line : history) logger.info("M03 render trace {}",line);
                    ctx.getSource().sendSuccess(()->Component.literal(
                        "M03: wrote "+history.size()+" render transitions to the client log"),false);
                    return 1;
                })
                .then(Commands.argument("enabled",com.mojang.brigadier.arguments.BoolArgumentType.bool()).executes(ctx->{
                    boolean enabled=com.mojang.brigadier.arguments.BoolArgumentType.getBool(ctx,"enabled");
                    ESCutVfx.trace(enabled);
                    ctx.getSource().sendSuccess(()->Component.literal("M03 render tracing="+enabled+" (session only)"),false);
                    return 1;
                }))));
    }
}
