package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

/** Confirmed visual feedback only. Native Resharped/EF own audio and playback modes. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,value=Dist.CLIENT)
public final class ESWavePresentation {
    private ESWavePresentation() {}
    // Vanilla particle setting provides three accessible quality tiers.
    private static Integer sessionQuality;
    public static void sessionQuality(int quality){sessionQuality=Math.max(-1,Math.min(3,quality));}
    public static int quality(){int q=sessionQuality!=null?sessionQuality:dev.bluelgin.slashbladeef.config.ESWaveVisualConfig.QUALITY.get();return q<0?2-Minecraft.getInstance().options.particles().get().getId():q;}
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e){
        if(e.phase!=TickEvent.Phase.END)return;
        var mc=Minecraft.getInstance();
        if(mc.level==null)return;
        int particles=0;
        var impacts=new java.util.ArrayList<>(ESWaveClient.drainImpacts());
        impacts.sort(java.util.Comparator.comparingInt(hit->switch(hit.kind()){
            case PARRY,GUARD_BREAK -> 0;case CLASH,GUARD -> 1;case HIT,WALL -> 2;default -> 3;
        }));
        for(var hit:impacts) {
            if(hit.kind()==dev.bluelgin.slashbladeef.combat.ability.wave.WaveNetwork.Kind.RESTORE)continue;
            if(mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(new net.minecraft.world.phys.Vec3(hit.x(),hit.y(),hit.z()))>4096)continue;
            var defense=switch(hit.kind()){
                case GUARD -> ESCombatContacts.Kind.GUARD;
                case PARRY -> ESCombatContacts.Kind.PARRY;
                case GUARD_BREAK -> ESCombatContacts.Kind.BREAK;
                default -> null;
            };
            if(defense!=null){
                var entity=mc.level.getEntity(hit.entityId());
                var direction=entity!=null&&entity.getUUID().equals(hit.uuid())
                    ? entity.getDeltaMovement() : net.minecraft.world.phys.Vec3.ZERO;
                ESCombatPresentation.defense(defense,new net.minecraft.world.phys.Vec3(hit.x(),hit.y(),hit.z()),direction,false);
            }else ESWaveContacts.accept(hit);
            if(hit.kind()==dev.bluelgin.slashbladeef.combat.ability.wave.WaveNetwork.Kind.EMIT){
                var entity=mc.level.getEntity(hit.entityId());
                if(entity!=null&&entity.getUUID().equals(hit.uuid()))
                    ESCombatPresentation.waveLaunch(new net.minecraft.world.phys.Vec3(hit.x(),hit.y(),hit.z()),
                        entity.getDeltaMovement(),hit.color());
            }
            ESWaveAfterlight.impact(hit);
            if(defense!=null)continue;
            int count=switch(hit.kind()) {case EMIT -> 2; case EXPIRE -> 3; case GUARD_BREAK,CLASH -> 16; case PARRY -> 12; default -> 6;};
            count=Math.max(2,count*(quality()+1)/3);
            int c=hit.color();
            var dust=new DustParticleOptions(new Vector3f((c>>16&255)/255f,(c>>8&255)/255f,(c&255)/255f),.65f);
            for(int i=0;i<count&&particles<96;i++,particles++) {
                double angle=i*2.399963, radius=.08+(.02*i);
                mc.level.addParticle(dust,hit.x()+Math.cos(angle)*radius,hit.y()+Math.sin(angle)*radius,hit.z(),0,0,0);
            }
        }
    }
}
