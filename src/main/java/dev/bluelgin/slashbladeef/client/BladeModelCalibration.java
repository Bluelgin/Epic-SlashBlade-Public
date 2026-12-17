package dev.bluelgin.slashbladeef.client;

import com.mojang.logging.LogUtils;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import mods.flammpfeil.slashblade.client.renderer.model.obj.Vertex;
import mods.flammpfeil.slashblade.client.renderer.model.obj.WavefrontObject;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;

/** Measures the same model the native layer draws. Replacement models get new measurements. */
final class BladeModelCalibration {
    private static final Logger LOGGER = LogUtils.getLogger();
    // Called on the render thread. Cache failures too, without retaining old resource-pack models.
    private static final Map<WavefrontObject, Optional<Anchors>> CACHE = new WeakHashMap<>();

    record Anchors(float mouthX, float gripX, float gripY, float gripZ,
                   float handleX, float handleY, float handleZ,
                   float tipX, float brokenTipX, boolean hasSheath) {
        float travel(boolean broken) {
            return Math.max(0, mouthX - (broken ? brokenTipX : tipX));
        }
    }

    private BladeModelCalibration() {}

    static Anchors forModel(ResourceLocation modelId, WavefrontObject model) {
        if (model == null) return null;
        return CACHE.computeIfAbsent(model, mesh -> {
            Anchors anchors = measure(mesh);
            LOGGER.debug("SlashBlade visual calibration for {}: {}", modelId, anchors);
            return Optional.ofNullable(anchors);
        }).orElse(null);
    }

    private static Anchors measure(WavefrontObject model) {
        Bounds blade = bounds(model, "blade", Float.NEGATIVE_INFINITY);
        Bounds sheath = bounds(model, "sheath", Float.NEGATIVE_INFINITY);
        if (blade == null) return null;
        if (sheath == null) {
            // A blade-only model keeps a drawn grip; there is no invisible sheath to reach for.
            float handleLength = Math.min(40, (blade.maxX - blade.minX) * 0.15F);
            float mouthX = blade.maxX - handleLength;
            Bounds butt = bounds(model, "blade", blade.maxX - 1.0F);
            float y = (butt.minY + butt.maxY) * 0.5F;
            float z = (butt.minZ + butt.maxZ) * 0.5F;
            float handle = (mouthX + blade.maxX) * 0.5F;
            return new Anchors(mouthX, handle, y, z, handle, y, z, blade.minX, blade.minX, false);
        }

        // Resharped draws the blade and sheath in the same OBJ coordinates.
        // The opening is on the +X end, next to the hilt. Require that the
        // blade tip and hilt actually straddle it before attempting alignment.
        float mouthX = sheath.maxX;
        if (mouthX <= blade.minX || mouthX >= blade.maxX || mouthX <= sheath.minX) return null;

        float gripDepth = Math.min(13.0F, (mouthX - sheath.minX) * 0.08F);
        // Use the cross-section at the mouth so hanging cords and the curved
        // far end of the mesh do not shift the left-hand grip sideways.
        Bounds mouth = bounds(model, "sheath", mouthX - Math.min(1.0F, gripDepth));
        if (mouth == null) return null;
        // The scabbard grip sits behind its opening. The sword handle extends
        // in the opposite direction from the opening to the blade group's butt.
        Bounds butt = bounds(model, "blade", blade.maxX - 1.0F);
        Bounds brokenBlade = bounds(model, "blade_damaged", Float.NEGATIVE_INFINITY);
        float brokenTip = brokenBlade == null ? mouthX : brokenBlade.minX;
        return new Anchors(mouthX, mouthX - gripDepth,
                (mouth.minY + mouth.maxY) * 0.5F, (mouth.minZ + mouth.maxZ) * 0.5F,
                (mouthX + blade.maxX) * 0.5F,
                (butt.minY + butt.maxY) * 0.5F, (butt.minZ + butt.maxZ) * 0.5F,
                blade.minX, brokenTip, true);
    }

    private static Bounds bounds(WavefrontObject model, String name, float minX) {
        Bounds bounds = new Bounds();
        for (var group : model.groupObjects) {
            if (!name.equalsIgnoreCase(group.name)) continue;
            for (var face : group.faces) {
                for (Vertex vertex : face.vertices) {
                    if (vertex.x >= minX) bounds.include(vertex);
                }
            }
        }
        return Float.isFinite(bounds.minX) ? bounds : null;
    }

    private static final class Bounds {
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        float maxZ = Float.NEGATIVE_INFINITY;

        void include(Vertex vertex) {
            if (!Float.isFinite(vertex.x) || !Float.isFinite(vertex.y) || !Float.isFinite(vertex.z)) return;
            minX = Math.min(minX, vertex.x);
            minY = Math.min(minY, vertex.y);
            minZ = Math.min(minZ, vertex.z);
            maxX = Math.max(maxX, vertex.x);
            maxY = Math.max(maxY, vertex.y);
            maxZ = Math.max(maxZ, vertex.z);
        }
    }
}
