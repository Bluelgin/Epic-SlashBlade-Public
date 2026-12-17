package dev.bluelgin.slashbladeef.combat.ability.wave;

import net.minecraft.server.level.ServerLevel;
import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Per-level counters; no per-projectile log spam or strong level retention. */
public final class WaveDiagnostics {
    private static final Map<ServerLevel,EnumMap<WaveNetwork.Kind,Long>> COUNTS=new WeakHashMap<>();
    private WaveDiagnostics(){}
    public static void record(ServerLevel level,WaveNetwork.Kind kind){
        COUNTS.computeIfAbsent(level,k->new EnumMap<>(WaveNetwork.Kind.class)).merge(kind,1L,Long::sum);
    }
    public static String status(ServerLevel level){
        var counts=COUNTS.get(level);
        var result=new StringBuilder("waves");
        for(var kind:WaveNetwork.Kind.values()){
            result.append(' ').append(kind.name().toLowerCase(java.util.Locale.ROOT)).append('=')
                    .append(counts==null?0:counts.getOrDefault(kind,0L));
        }
        return result+WaveBudget.report(level);
    }
}
