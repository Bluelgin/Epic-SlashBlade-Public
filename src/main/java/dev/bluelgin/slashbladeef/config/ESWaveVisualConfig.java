package dev.bluelgin.slashbladeef.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/** Client appearance only; no server authority or attack timing options. */
public final class ESWaveVisualConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.IntValue QUALITY;
    public static final ForgeConfigSpec.BooleanValue ANALYTIC_SHADER;
    public static final ForgeConfigSpec.BooleanValue CUT_REFRACTION;
    static {
        var b=new ForgeConfigSpec.Builder();
        ANALYTIC_SHADER=b.comment("Optional original analytic material on medium/high. false keeps the CPU mesh material.").define("analytic_shader",true);
        CUT_REFRACTION=b.comment("Experimental M03 scene refraction at Ultra. Disabled with Oculus/Iris. Copies scene once per active frame.").define("cut_refraction",false);
        QUALITY=b.comment("-1 follows vanilla particles; 0 low, 1 medium, 2 high, 3 ultra. Physical silhouette is always visible.").defineInRange("quality",-1,-1,3);
        SPEC=b.build();
    }
    private ESWaveVisualConfig(){}
    public static void register(){ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT,SPEC,"sb_ef_bridge-wave-client.toml");}
}
