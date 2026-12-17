package dev.bluelgin.slashbladeef.geometry;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;

/** Reads server datapack: data/<namespace>/sb_ef_blade_geometry/*.json. */
public final class BladeGeometryReloadListener extends SimpleJsonResourceReloadListener {
    public BladeGeometryReloadListener() {
        super(new Gson(), "sb_ef_blade_geometry");
    }

    @Override
    protected void apply(java.util.Map<ResourceLocation, JsonElement> data,
                         ResourceManager resources, ProfilerFiller profiler) {
        BladeGeometryProfiles.install(data);
    }
}
