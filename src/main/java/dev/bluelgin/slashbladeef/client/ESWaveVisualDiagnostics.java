package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.skill.SkillSlots;

/** Read-only client inspection for reproducible art acceptance; never sends a combat request. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT)
public final class ESWaveVisualDiagnostics {
    @SubscribeEvent public static void register(RegisterClientCommandsEvent event){
        event.getDispatcher().register(Commands.literal("es_wave_debug").executes(ctx->{
            var mc=Minecraft.getInstance();if(mc.player==null)return 0;
            var patch=EpicFightCapabilities.getPlayerPatch(mc.player);
            var cap=EpicFightCapabilities.getItemStackCapability(mc.player.getMainHandItem());
            var skill=patch==null?null:patch.getSkill(SkillSlots.WEAPON_INNATE);
            var momentum=BladeMomentumHud.currentState();
            var innate=skill==null?null:skill.getSkill();
            String admission=innate instanceof dev.bluelgin.slashbladeef.combat.ESSlashArtSkill
                ? " canExecute="+innate.canExecute(skill)+" executableState="+innate.isExecutableState(patch) : "";
            String result="wave_visual quality="+ESWavePresentation.quality()+" shader="+(ESWaveShader.shader!=null)
                +" vertices="+ESWaveVolumeRenderer.lastVertices()+" managed="+dev.bluelgin.slashbladeef.CombatOwnership.isManagedSword(mc.player)
                +" battle="+(patch!=null&&patch.isEpicFightMode())+" capability="+(cap==null?"null":cap.getClass().getSimpleName())
                +" innate="+(skill==null||skill.getSkill()==null?"none":skill.getSkill().getClass().getSimpleName())+" canCharge="+BladeMomentumHud.canCharge()
                +" momentum="+(momentum==null?"none":momentum.points()+"/"+momentum.maximum()+" progress="+momentum.progress()+" cost="+momentum.artCost()+" stage="+momentum.stage())
                +" innate_key="+yesman.epicfight.client.input.EpicFightKeyMappings.WEAPON_INNATE_SKILL.getTranslatedKeyMessage().getString()
                +" innate_down="+yesman.epicfight.client.input.EpicFightKeyMappings.WEAPON_INNATE_SKILL.isDown()
                +" attack_key="+mc.options.keyAttack.getTranslatedKeyMessage().getString()+" attack_down="+mc.options.keyAttack.isDown()
                +" holding="+(patch!=null&&patch.isHoldingAny())+" guard="+dev.bluelgin.slashbladeef.CombatOwnership.isGuardActive(patch)+admission;
            mc.player.displayClientMessage(Component.literal(result),false);
            com.mojang.logging.LogUtils.getLogger().info(result);return 1;
        }));
    }
}
