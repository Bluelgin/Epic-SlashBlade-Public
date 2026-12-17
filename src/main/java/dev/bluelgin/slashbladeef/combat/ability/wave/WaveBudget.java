package dev.bluelgin.slashbladeef.combat.ability.wave;

import net.minecraft.server.level.ServerLevel;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import java.util.Map;
import java.util.WeakHashMap;

/** Hard per-level/tick limits for ESB-added geometry, separate from native fallback.
 * Clash preflight cannot starve ordinary combat. Counters reserve worst-case work
 * before running it, so they bound work rather than pretending to measure MSPT. */
public final class WaveBudget {
    public enum Pool { COMBAT, CLASH }
    public enum Work { TRIANGLES, BLOCKS, RAYS, FACET_PAIRS }
    private static final int[][] LIMITS={{32768,8192,2048,0},{8192,2048,512,32768}};
    private static final Map<ServerLevel,Window> LEVELS=new WeakHashMap<>();
    private static final class Window{
        long tick=Long.MIN_VALUE,fallbacks;
        final int[][] used=new int[2][4],peak=new int[2][4];
        void reset(long now){
            if(tick==now)return;
            tick=now;
            for(int[] row:used)java.util.Arrays.fill(row,0);
        }
    }
    private WaveBudget(){}
    private static Window window(ServerLevel level){
        Window w=LEVELS.computeIfAbsent(level,k->new Window());w.reset(level.getServer().getTickCount());return w;
    }
    public static boolean take(EntityDrive drive,Pool pool,Work work,int count){
        if(!(drive.level() instanceof ServerLevel level))return false;
        Window w=window(level);int p=pool.ordinal(),k=work.ordinal();
        if(count<0||count>LIMITS[p][k]-w.used[p][k])return false;
        w.used[p][k]+=count;w.peak[p][k]=Math.max(w.peak[p][k],w.used[p][k]);return true;
    }
    public static void fallback(EntityDrive drive){
        if(drive.level() instanceof ServerLevel level)window(level).fallbacks++;
    }
    public static String report(ServerLevel level){
        Window w=window(level);
        return " budget_fallbacks="+w.fallbacks+" peak_mesh="+w.peak[0][0]+"/"+LIMITS[0][0]
                +" peak_blocks="+w.peak[0][1]+"/"+LIMITS[0][1]
                +" peak_rays="+w.peak[0][2]+"/"+LIMITS[0][2]
                +" peak_clash_mesh="+w.peak[1][0]+"/"+LIMITS[1][0]
                +" peak_clash_blocks="+w.peak[1][1]+"/"+LIMITS[1][1]
                +" peak_clash_rays="+w.peak[1][2]+"/"+LIMITS[1][2]
                +" peak_clash_facets="+w.peak[1][3]+"/"+LIMITS[1][3];
    }
}
