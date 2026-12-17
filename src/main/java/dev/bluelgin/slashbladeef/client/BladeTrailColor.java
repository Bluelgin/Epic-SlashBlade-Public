package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.client.renderer.model.obj.Face;
import mods.flammpfeil.slashblade.client.renderer.model.obj.WavefrontObject;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Samples the visible texels mapped to the metal portion of the rendered OBJ. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class BladeTrailColor {
    private static final int FALLBACK = 0xDCEBFF;
    private static final int MAX_FACES = 512;
    private static final Map<WavefrontObject, Map<Skin, Integer>> CACHE = new WeakHashMap<>();

    private record Skin(ResourceLocation texture, boolean broken) {}

    private BladeTrailColor() {}

    @SubscribeEvent
    public static void registerReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> CACHE.clear());
    }

    static int forBlade(WavefrontObject model, ResourceLocation texture,
                        BladeModelCalibration.Anchors anchors, boolean broken) {
        return ribbonColor(sampledColor(model, texture, anchors, broken));
    }

    static int ribbonColor(int rgb) { return rgb < 0 ? FALLBACK : rgb; }

    /** Negative means no mapped blade texel was readable; RGB black remains valid. */
    static int sampledColor(WavefrontObject model, ResourceLocation texture,
                            BladeModelCalibration.Anchors anchors, boolean broken) {
        var skins = CACHE.computeIfAbsent(model, ignored -> new HashMap<>());
        return skins.computeIfAbsent(new Skin(texture, broken), skin -> sample(model, skin, anchors));
    }

    private static int sample(WavefrontObject model, Skin skin, BladeModelCalibration.Anchors anchors) {
        float length = anchors.travel(skin.broken());
        if (length <= 0) return -1;
        try (var stream = Minecraft.getInstance().getResourceManager().open(skin.texture());
             NativeImage image = NativeImage.read(stream)) {
            ColorSum color = new ColorSum();
            String part = skin.broken() ? "blade_damaged" : "blade";
            for (var group : model.groupObjects) {
                if (!part.equalsIgnoreCase(group.name)) continue;
                int stride = Math.max(1, Mth.ceil(group.faces.size() / (float) MAX_FACES));
                for (int i = 0; i < group.faces.size(); i += stride) {
                    Face face = group.faces.get(i);
                    if (face.textureCoordinates == null || face.textureCoordinates.length != face.vertices.length) continue;
                    for (int j = 1; j + 1 < face.vertices.length; j++) {
                        sampleTriangle(image, face, j, anchors.mouthX(), length, color);
                    }
                }
            }
            return color.rgb();
        } catch (IOException | IllegalArgumentException ignored) {
            return -1;
        }
    }

    private static void sampleTriangle(NativeImage image, Face face, int j, float mouth, float length,
                                       ColorSum color) {
        var a = face.vertices[0];
        var b = face.vertices[j];
        var c = face.vertices[j + 1];
        var uvA = face.textureCoordinates[0];
        var uvB = face.textureCoordinates[j];
        var uvC = face.textureCoordinates[j + 1];
        if (uvA == null || uvB == null || uvC == null) return;
        float crossX = (b.y - a.y) * (c.z - a.z) - (b.z - a.z) * (c.y - a.y);
        float crossY = (b.z - a.z) * (c.x - a.x) - (b.x - a.x) * (c.z - a.z);
        float crossZ = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
        double area = Math.sqrt(crossX * crossX + crossY * crossY + crossZ * crossZ);
        if (area <= 0 || !Double.isFinite(area)) return;
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col + row < 4; col++) {
                float bf = (row + 0.33F) / 4.0F;
                float cf = (col + 0.33F) / 4.0F;
                float af = 1.0F - bf - cf;
                float along = (mouth - (a.x * af + b.x * bf + c.x * cf)) / length;
                if (along < 0.28F || along > 1.01F) continue;
                float u = uvA.u * af + uvB.u * bf + uvC.u * cf;
                float v = uvA.v * af + uvB.v * bf + uvC.v * cf;
                if (!Float.isFinite(u) || !Float.isFinite(v)) continue;
                // The native OBJ loader has already flipped V to image coordinates.
                int x = Mth.clamp(Mth.floor(u * image.getWidth()), 0, image.getWidth() - 1);
                int y = Mth.clamp(Mth.floor(v * image.getHeight()), 0, image.getHeight() - 1);
                color.add(image.getPixelRGBA(x, y), area * along);
            }
        }
    }

    private static final class ColorSum {
        double red;
        double green;
        double blue;
        double weight;

        void add(int abgr, double area) {
            int alpha = abgr >>> 24;
            if (alpha < 32) return;
            int r = abgr & 255;
            int g = (abgr >>> 8) & 255;
            int b = (abgr >>> 16) & 255;
            int high = Math.max(r, Math.max(g, b));
            int low = Math.min(r, Math.min(g, b));
            double w = area * (alpha / 255.0) * (0.55 + (high + high - low) / 255.0);
            red += r * w;
            green += g * w;
            blue += b * w;
            weight += w;
        }

        int rgb() {
            if (weight == 0) return -1;
            return ((int) Math.round(red / weight) << 16)
                    | ((int) Math.round(green / weight) << 8)
                    | (int) Math.round(blue / weight);
        }
    }
}
