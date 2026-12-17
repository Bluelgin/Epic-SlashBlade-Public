package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutNetwork;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordKind;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordNetwork;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static dev.bluelgin.slashbladeef.client.ESCombatContacts.Kind.*;

/** Consumes confirmed client packets and native renderer submissions. Never searches the level. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, value = Dist.CLIENT)
public final class ESCombatPresentation {
    private static final MultiBufferSource.BufferSource BUFFERS =
        MultiBufferSource.immediate(new BufferBuilder(32768));
    private static final Map<UUID, SwordDraw> SWORDS = new LinkedHashMap<>();
    private static final Map<UUID, History> HISTORY = new LinkedHashMap<>();
    private static final Map<UUID, CutNetwork.Swing> SWINGS = new LinkedHashMap<>();
    private static final ArrayDeque<ESCombatContacts.Accent> ACCENTS = new ArrayDeque<>();

    private static ClientLevel world;
    private static int lastCuts, lastSwords, lastAccents, lastVertices;

    static String frameDiagnostics() {
        return sync()==null ? "world=none" : "cuts="+lastCuts+" swords="+lastSwords+" accents="+lastAccents+" vertices="+lastVertices+" "+ESCutVfx.diagnostics();
    }

    private record SwordDraw(SwordNetwork.Marker marker, Vec3 position, Vec3 direction, History history) {}


    private static final class History {
        final Vec3[] samples = new Vec3[7];
        long seen;
        long sampled = Long.MIN_VALUE;
        int count;
        int reflection = -1;

        void observe(Vec3 position, long tick, SwordNetwork.Marker marker) {
            seen = tick;
            if (marker.phase()!=SwordKind.Phase.FLIGHT || reflection!=marker.state().reflections()) {
                count=0;
                sampled=Long.MIN_VALUE;
            }
            reflection=marker.state().reflections();
            if (marker.phase()!=SwordKind.Phase.FLIGHT || sampled==tick) return;
            sampled=tick;
            if (count>0 && samples[0].distanceToSqr(position)>64) count=0;
            count=Math.min(count+1,samples.length);
            System.arraycopy(samples,0,samples,1,count-1);
            samples[0]=position;
        }
    }

    private static ClientLevel sync() {
        var current=Minecraft.getInstance().level;
        if (current!=world) {
            ESCutVfx.clear(); SWORDS.clear(); HISTORY.clear(); SWINGS.clear();
            ACCENTS.clear();
            lastCuts=lastSwords=lastAccents=lastVertices=0;
            world=current;
        }
        return current;
    }

    public static boolean cut(EntityJudgementCut entity, float partial) {
        return sync()!=null && ESCutVfx.submit(entity,partial);
    }

    public static void sword(EntityAbstractSummonedSword entity, float partial) {
        if (sync()==null || SWORDS.size()>=128) return;
        var marker=ESSwordClient.marker(entity);
        if (marker==null) return;
        Vec3 position=entity.getPosition(partial);
        History history=HISTORY.get(entity.getUUID());
        if (history==null) {
            if (HISTORY.size()>=256) HISTORY.remove(HISTORY.keySet().iterator().next());
            history=new History();
            HISTORY.put(entity.getUUID(),history);
        }
        history.observe(entity.position(),world.getGameTime(),marker);
        Vec3 direction=entity.getViewVector(partial);
        if (marker.phase()==SwordKind.Phase.FLIGHT && history.count>1) {
            Vec3 observed=position.subtract(history.samples[1]);
            if (observed.lengthSqr()>.0001) direction=observed.normalize();
        }
        SWORDS.put(entity.getUUID(),new SwordDraw(marker,position,direction,history));
    }

    static CutNetwork.Swing recentSwing(UUID owner) {
        if (sync()==null) return null;
        return SWINGS.get(owner);
    }

    private static void accent(ESCombatContacts.Kind kind, Vec3 position, Vec3 direction, int color, boolean spatial) {
        accent(kind,position,direction,color,spatial,false);
    }

    private static void accent(ESCombatContacts.Kind kind,Vec3 position,Vec3 direction,int color,boolean spatial,boolean sword) {
        if (ACCENTS.size()==96) ACCENTS.removeFirst();
        ACCENTS.addLast(new ESCombatContacts.Accent(kind,position,direction,color,spatial,sword,world.getGameTime()));
    }

    static void waveLaunch(Vec3 position, Vec3 direction, int color) {
        if (sync()!=null) accent(LAUNCH,position,direction,color,false);
    }

    private static final Vec3 UP = new Vec3(0,1,0);
    private static final int STEEL = 0xffcb83;

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase!=TickEvent.Phase.END || sync()==null) return;
        long now=world.getGameTime();
        SWINGS.values().removeIf(s->now-s.tick()>40);
        ESCutVfx.tick(now);
        HISTORY.values().removeIf(h->now-h.seen>12);
        ACCENTS.removeIf(a->now-a.born()>=a.duration());
        for (var swing : ESCutClient.drainSwings()) {
            if (SWINGS.size()>=64 && !SWINGS.containsKey(swing.owner())) SWINGS.remove(SWINGS.keySet().iterator().next());
            SWINGS.put(swing.owner(),swing);
            ESCutVfx.swing(swing);
        }
        for (var defense : ESCutClient.drainDefenses()) {
            Vec3 at=new Vec3(defense.x(),defense.y(),defense.z());
            var target=world.getEntity(defense.targetId());
            Vec3 normal=target==null ? UP : target.getLookAngle();
            switch(defense.outcome()) {
                case GUARD -> defense(GUARD,at,normal,true);
                case PARRY -> defense(PARRY,at,normal,true);
                case GUARD_BREAK -> defense(BREAK,at,normal,true);
                default -> {}
            }
        }
        for (var marker : ESCutClient.drainEvents()) ESCutVfx.receive(marker,now);
        for (var marker : ESSwordClient.drainEvents()) swordEvent(marker);
    }

    static void defense(ESCombatContacts.Kind kind, Vec3 position, Vec3 direction, boolean spatial) {
        defense(kind,position,direction,spatial,false);
    }

    private static void defense(ESCombatContacts.Kind kind,Vec3 position,Vec3 direction,boolean spatial,boolean sword) {
        if (sync()==null) return;
        accent(kind,position,direction,kind==PARRY ? 0xffe3a7 : STEEL,spatial,sword);
    }

    private static void swordEvent(SwordNetwork.Marker m) {
        Vec3 at=m.position();
        Vec3 direction=m.velocity();
        ESCombatContacts.Kind kind=switch(m.event()) {
            case SPAWN -> m.state().kind()==SwordKind.BASIC ? OPEN : ARM;
            case ARM -> ARM;
            case LAUNCH -> LAUNCH;
            case HIT -> HIT;
            case WALL, GROUND -> WALL;
            case BURST -> FADE;
            case REFLECT -> REFLECT;
            default -> null;
        };
        switch (m.event()) {
            case GUARD -> defense(GUARD,at,direction,false,true);
            case PARRY -> defense(PARRY,at,direction,false,true);
            case GUARD_BREAK -> defense(BREAK,at,direction,false,true);
            case REFLECT, END, EMBED, GROUND -> HISTORY.remove(m.entity());
            default -> {}
        }
        if (kind==null) return;
        accent(kind,at,direction,m.color(),false);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage()!=RenderLevelStageEvent.Stage.AFTER_PARTICLES || sync()==null) return;
        Vec3 camera=event.getCamera().getPosition();
        int quality=ESWavePresentation.quality();
        if (SWORDS.size()>100) quality=Math.min(quality,1);
        long now=world.getGameTime();
        var matrix=event.getPoseStack().last().pose();
        ESCutVfx.render(event,now,ESWavePresentation.quality());
        int cutVertices=ESCutVfx.vertices();
        if (SWORDS.isEmpty() && ACCENTS.isEmpty()) {
            lastCuts=ESCutVfx.draws(); lastVertices=cutVertices;
            lastSwords=lastAccents=0;
            return;
        }
        int vertices=0;
        try {
            for (int pass=0; pass<2; pass++) {
                boolean core=pass==1;
                var mesh=new ESCombatMesh(BUFFERS.getBuffer(core?ESWaveRenderTypes.energy():ESWaveRenderTypes.bodyCpu()),
                    matrix,camera,24576);
                // Confirmed contact survives the decorative submission budget.
                if(core) for(var a:ACCENTS)
                    if(camera.distanceToSqr(a.position())<4096) ESCombatContacts.draw(mesh,a,now-a.born()+event.getPartialTick(),quality);
                for(var draw:SWORDS.values()) {
                    int detail=camera.distanceToSqr(draw.position)>1024?0:quality;
                    ESSwordArt.draw(mesh,draw.marker,draw.position,draw.direction,draw.history.samples,
                        draw.history.count,now+event.getPartialTick(),detail,core);
                }
                vertices+=mesh.vertices();
                BUFFERS.endBatch();
            }
            lastCuts=ESCutVfx.draws(); lastSwords=SWORDS.size(); lastAccents=ACCENTS.size(); lastVertices=vertices+cutVertices;
        } finally {
            SWORDS.clear();
        }
    }

    private ESCombatPresentation() {}
}
