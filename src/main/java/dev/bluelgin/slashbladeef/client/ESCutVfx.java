package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutNetwork;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutSpec;
import dev.bluelgin.slashbladeef.config.ESWaveVisualConfig;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Client-local history. Only native packets create strokes and collapse. */
final class ESCutVfx {
    private static final int VERTICES_PER_PASS = 20_480;
    private static final int MAX_VISIBLE = 64, MAX_TIMELINES = 256, MAX_RETIRING = 48;
    private static final MultiBufferSource.BufferSource BUFFERS =
        MultiBufferSource.immediate(new BufferBuilder(65_536));
    private static final Map<UUID, Draw> VISIBLE = new LinkedHashMap<>();
    private static final Map<UUID, Timeline> LIVE = new LinkedHashMap<>();
    private static final Map<UUID, Collapse> RETIRING = new LinkedHashMap<>();
    private static final Map<UUID, CutNetwork.Swing> CASTS = new LinkedHashMap<>();

    private static int draws, vertices, batches;
    private static final ESCutFrameTrace TRACE = new ESCutFrameTrace();
    private static int nativeMissing, nativeBudget;
    private static final long[] FRAME_TIME = new long[120], SUBMIT_TIME = new long[120];
    private static int sampleCount, sampleIndex, measuredDraws=-1, measuredMode=-1;
    private static long previousFrame;

    private record Draw(CutNetwork.Marker marker, Vec3 position, double age) {}
    private record Stroke(int nativeAge, long tick, boolean child) {}
    private record Collapse(CutNetwork.Marker marker, Vec3 position, long tick) {}


    private static final class Timeline {
        long lastSeen;
        long start = Long.MIN_VALUE;
        int pulseAge = -1, childAge = -1;
        boolean ended;
        final ArrayDeque<Stroke> strokes = new ArrayDeque<>(4);

        void add(Stroke stroke) {
            if (strokes.size() == 4) strokes.removeFirst();
            strokes.addLast(stroke);
        }
    }

    static boolean submit(EntityJudgementCut entity, float partial) {
        var marker = ESCutClient.marker(entity);
        if (marker == null) {
            if (TRACE.enabled()) nativeMissing++;
            return false;
        }
        if (VISIBLE.size()>=MAX_VISIBLE) {
            if (TRACE.enabled()) nativeBudget++;
            return false;
        }
        VISIBLE.put(entity.getUUID(),new Draw(marker,entity.getPosition(partial),ESCutClient.observedAge(entity)+partial));
        return true;
    }

    static void clear() {
        ESCutMaterial.clearScene();
        VISIBLE.clear();
        LIVE.clear();
        RETIRING.clear();
        CASTS.clear();
        draws=vertices=batches=sampleCount=sampleIndex=0;
        measuredDraws=measuredMode=-1;
        previousFrame=0;
        nativeMissing=nativeBudget=0;
        TRACE.clear();
    }

    static void trace(boolean enabled) {
        nativeMissing=nativeBudget=0;
        TRACE.setEnabled(enabled);
    }

    static java.util.List<String> traceHistory() { return TRACE.history(); }

    private static void traceFrame(long tick,int quality,boolean analytic) {
        if (TRACE.enabled()) {
            TRACE.frame(tick,quality,analytic,draws,vertices,ESCutMaterial.copies(),nativeMissing,nativeBudget);
            nativeMissing=nativeBudget=0;
        }
    }

    static void swing(CutNetwork.Swing swing) {
        boundedPut(CASTS,swing.cast(),swing,128);
        var world=Minecraft.getInstance().level;
        if (world==null) return;
        var owner=world.getEntity(swing.entityId());
        if (owner!=null && Minecraft.getInstance().player==owner)
            com.mojang.logging.LogUtils.getLogger().info("M03 accepted {} combo={} cast={}",swing.variant(),swing.combo(),swing.cast());
    }

    private static ESCutArt.Profile profile(CutNetwork.Marker marker) {
        CutNetwork.Swing swing=CASTS.get(marker.cast());
        return ESCutArt.Profile.of(swing!=null && swing.owner().equals(marker.owner()) && swing.session()==marker.session()
            ? swing.variant() : CutSpec.Variant.NORMAL);
    }

    static void receive(CutNetwork.Marker marker, long now) {
        if (marker.kind()==CutNetwork.Kind.TRACK || marker.kind()==CutNetwork.Kind.RESTORE) return;
        if (marker.kind()==CutNetwork.Kind.END) {
            Timeline prior=LIVE.get(marker.entity());
            if(prior!=null) { prior.ended=true; prior.strokes.clear(); prior.lastSeen=now; }
            return;
        }
        Timeline timeline=LIVE.get(marker.entity());
        if(timeline==null) {
            timeline=new Timeline();
            boundedPut(LIVE,marker.entity(),timeline,MAX_TIMELINES);
        }
        if(timeline.ended) return;
        timeline.lastSeen=now;
        Vec3 position=new Vec3(marker.x(),marker.y(),marker.z());
        switch(marker.kind()) {
            case START -> {
                if(timeline.start!=Long.MIN_VALUE) return;
                timeline.start=now;
            }
            case PULSE -> {
                if(marker.age()<=timeline.pulseAge) return;
                timeline.pulseAge=marker.age();
                timeline.add(new Stroke(marker.age(),now,false));
            }
            case CHILD -> {
                if(marker.age()<=timeline.childAge) return;
                timeline.childAge=marker.age();
                timeline.add(new Stroke(marker.age(),now,true));
            }
            case BURST -> {
                timeline.ended=true;
                timeline.strokes.clear();
                boundedPut(RETIRING,marker.entity(),new Collapse(marker,position,now),MAX_RETIRING);
            }
            default -> {}
        }
    }

    static void tick(long now) {
        LIVE.values().removeIf(t->now-t.lastSeen>28);
        RETIRING.values().removeIf(c->now-c.tick>=10);
        CASTS.values().removeIf(s->now-s.tick()>1040);

    }

    private static <K,T> void boundedPut(Map<K,T> map,K key,T value,int limit) {
        if(map.size()>=limit && !map.containsKey(key)) map.remove(map.keySet().iterator().next());
        map.put(key,value);
    }

    static void render(RenderLevelStageEvent event,long now,int quality) {
        long frameStart=System.nanoTime();
        ESCutMaterial.beginFrame();
        draws=VISIBLE.size(); vertices=batches=0;
        var camera=event.getCamera().getPosition();
        if(VISIBLE.isEmpty() && RETIRING.isEmpty()) {
            traceFrame(now,quality,false);
            measure(frameStart,quality);
            return;
        }
        int density=VISIBLE.size()+RETIRING.size();
        if(density>16) quality=0;
        else if(density>4) quality=Math.min(1,quality);
        boolean analytic=false;
        try {
            analytic=quality>0 && ESCutMaterial.supportsMaterial() && ESCutMaterial.shader!=null && ESWaveVisualConfig.ANALYTIC_SHADER.get();
            ESCutMaterial.prepareScene(analytic && quality==3 && ESCutMaterial.refractionEnabled(),
                activeIncisions(now,event.getPartialTick()),(float)(now%4096+event.getPartialTick()));
            for(int pass=0;pass<2;pass++) {
                boolean core=pass==1;
                var layer=core?ESWaveRenderTypes.energy():analytic?ESCutMaterial.layer():ESWaveRenderTypes.bodyCpu();
                var mesh=new ESCombatMesh(BUFFERS.getBuffer(layer),event.getPoseStack().last().pose(),camera,
                    VERTICES_PER_PASS,!core&&analytic);
                for (var c:RETIRING.values()) {
                    double dt=now-c.tick+event.getPartialTick();
                    double distance=camera.distanceToSqr(c.position);
                    if(distance<4096 && event.getFrustum().isVisible(new AABB(c.position,c.position).inflate(2.8)))
                        ESCutArt.collapse(mesh,c.position,c.marker.entity().hashCode(),profile(c.marker),
                            c.marker.color(),dt,distance>1024?0:quality,core);
                }
                // Confirmed opening accents precede the pulse history.
                for (var d:VISIBLE.values()) {
                    if(RETIRING.containsKey(d.marker.entity())) continue;
                    var p=profile(d.marker);
                    int seed=d.marker.entity().hashCode();
                    var timeline=LIVE.get(d.marker.entity());
                    if(timeline!=null && timeline.start!=Long.MIN_VALUE)
                        ESCutArt.focus(mesh,d.position,seed,p,d.marker.color(),now-timeline.start+event.getPartialTick(),core);
                }
                for(var d:VISIBLE.values()) {
                    var timeline=LIVE.get(d.marker.entity());
                    if(timeline==null || timeline.ended) continue;
                    int detail=camera.distanceToSqr(d.position)>1024?0:quality;
                    var p=profile(d.marker);
                    for(var s:timeline.strokes) {
                        if(quality==0 && s!=timeline.strokes.peekLast()) continue;
                        double dt=now-s.tick+event.getPartialTick();
                        ESCutArt.stroke(mesh,d.position,d.marker.entity().hashCode(),s.child?s.nativeAge+1:Math.max(0,(s.nativeAge-2)/2),
                            p,d.marker.color(),dt,s.child,detail,core);
                    }
                }
                vertices+=mesh.vertices();
                if(mesh.vertices()>0) batches++;
                BUFFERS.endBatch(layer);
            }
        } finally {
            traceFrame(now,quality,analytic);
            VISIBLE.clear();
            measure(frameStart,quality);
        }
    }

    private static boolean activeIncisions(long now,float partial) {
        for(var c:RETIRING.values())
            if(now-c.tick+partial<profile(c.marker).closure()) return true;
        for(var d:VISIBLE.values()) {
            var timeline=LIVE.get(d.marker.entity());
            if(timeline==null || timeline.ended) continue;
            var p=profile(d.marker);
            if(timeline.start!=Long.MIN_VALUE && now-timeline.start+partial<p.opening()) return true;
            for(var stroke:timeline.strokes)
                if(now-stroke.tick+partial<(stroke.child?Math.min(2.25,p.stroke()):p.stroke())) return true;
        }
        return false;
    }

    static int draws() { return draws; }
    static int vertices() { return vertices; }
    private static void measure(long start, int quality) {
        int mode=quality+(ESCutMaterial.copies()>0?4:0);
        if(draws!=measuredDraws || mode!=measuredMode) {
            sampleIndex=sampleCount=0;
            previousFrame=0;
            measuredDraws=draws;
            measuredMode=mode;
        }
        if(previousFrame!=0) {
            FRAME_TIME[sampleIndex]=start-previousFrame;
            SUBMIT_TIME[sampleIndex]=System.nanoTime()-start;
            sampleIndex=(sampleIndex+1)%FRAME_TIME.length;
            sampleCount=Math.min(sampleCount+1,FRAME_TIME.length);
        }
        previousFrame=start;
    }

    private static double percentile(long[] values) {
        long[] sorted=java.util.Arrays.copyOf(values,sampleCount);
        java.util.Arrays.sort(sorted);
        return sorted[Math.max(0,(int)Math.ceil(sampleCount*.95)-1)]/1_000_000.0;
    }

    static String diagnostics() {
        String counts="cutVertices="+vertices+" cutBatches="+batches+" cutShader="+(ESCutMaterial.shader!=null)+" sceneCopies="+ESCutMaterial.copies();
        if(sampleCount<5) return counts+" samples="+sampleCount;
        long total=0;
        for(int i=0;i<sampleCount;i++) total+=FRAME_TIME[i];
        return String.format(java.util.Locale.ROOT,"%s samples=%d fps=%.1f frameP95ms=%.2f cutCpuP95ms=%.2f",
            counts,sampleCount,1e9*sampleCount/total,percentile(FRAME_TIME),percentile(SUBMIT_TIME));
    }
    private ESCutVfx() {}
}
