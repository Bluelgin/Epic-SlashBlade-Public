package dev.bluelgin.slashbladeef.geometry;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.init.DefaultResources;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import yesman.epicfight.api.collider.Collider;
import yesman.epicfight.api.collider.MultiOBBCollider;
import yesman.epicfight.api.collider.OBBCollider;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Server-authoritative blade shape registry. Datapacks describe geometry in
 * Epic Fight Tool_R joint coordinates, NOT screen/world coordinates.
 *
 * No client OBJ is ever consulted for authoritative hits. Both normal and
 * broken colliders are sampled by Epic Fight's existing attack-phase sweeps.
 * The same validated wire data may be sent to clients for EF collider debug.
 */
public final class BladeGeometryProfiles {
    private BladeGeometryProfiles() {}

    public record WireEntry(ResourceLocation id, String json) {}
    private record Profile(ResourceLocation id, ResourceLocation item, ResourceLocation model,
                           String translationKey, int priority, Collider normal, Collider broken) {
        boolean matches(ItemStack stack, ISlashBladeState state) {
            if (item != null && !item.equals(ForgeRegistries.ITEMS.getKey(stack.getItem()))) return false;
            if (model != null) {
                ResourceLocation actualModel = state.getModel().orElseGet(() -> {
                    // Vanilla SlashBlade's default state has Optional.empty()
                    // for getModel(), yet renders DefaultResources.resourceDefaultModel.
                    // Apply this fallback only to uncustomized native items:
                    // named blade translation keys must not inherit a random
                    // generic model's hitbox without an explicit profile.
                    ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(stack.getItem());
                    if (itemId != null && "slashblade".equals(itemId.getNamespace())
                            && state.getTranslationKey().isBlank()) {
                        return DefaultResources.resourceDefaultModel;
                    }
                    return null;
                });
                if (!model.equals(actualModel)) return false;
            }
            if (translationKey != null && !translationKey.equals(state.getTranslationKey())) return false;
            return true;
        }

        int specificity() {
            return (model != null ? 100 : 0) + (translationKey != null ? 100 : 0)
                    + (item != null ? 10 : 0);
        }
    }

    private static volatile List<Profile> active = List.of();
    private static volatile List<WireEntry> wire = List.of();

    public static List<WireEntry> wireSnapshot() {
        return wire;
    }

    public static int count() {
        return active.size();
    }

    /** Apply only after parsing the whole resource set. Invalid entries are skipped individually. */
    public static void install(Map<ResourceLocation, JsonElement> resources) {
        List<WireEntry> entries = new ArrayList<>();
        resources.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
            if (!entry.getValue().isJsonObject()) return;
            // Only validated profiles enter the client sync or authoritative cache.
            try {
                if (parse(entry.getKey(), entry.getValue().getAsJsonObject()) != null) {
                    entries.add(new WireEntry(entry.getKey(), entry.getValue().toString()));
                }
            } catch (RuntimeException ignored) {
                // A malformed addon datapack must not crash the whole server.
            }
        });
        installWire(entries);
    }

    /** Called on the network client thread via consumerMainThread. Never from a client renderer. */
    public static void installWire(List<WireEntry> entries) {
        List<Profile> parsed = new ArrayList<>();
        List<WireEntry> accepted = new ArrayList<>();
        for (WireEntry entry : entries) {
            if (accepted.size() >= 512 || entry.json().length() > 8192) continue;
            try {
                JsonObject obj = JsonParser.parseString(entry.json()).getAsJsonObject();
                Profile profile = parse(entry.id(), obj);
                if (profile != null) {
                    parsed.add(profile);
                    accepted.add(entry);
                }
            } catch (RuntimeException ignored) {
                // Ignore an invalid profile without enabling a broader hitbox.
            }
        }
        parsed.sort(Comparator.<Profile>comparingInt(Profile::priority).reversed()
                .thenComparing(Comparator.comparingInt(Profile::specificity).reversed())
                .thenComparing(p -> p.id().toString()));
        active = List.copyOf(parsed);
        wire = List.copyOf(accepted);
    }

    public static Collider match(ItemStack stack) {
        if (!(stack.getItem() instanceof ItemSlashBlade)) return null;
        ISlashBladeState state = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        Profile profile = findProfile(stack, state);
        if (profile == null) return null;
        // MultiOBBCollider clones its samples when sweeping, and its deepCopy returns null.
        Collider selected = state.isBroken() ? profile.broken() : profile.normal();
        return selected instanceof MultiOBBCollider ? selected : selected.deepCopy();
    }

    public static ResourceLocation matchedProfileId(ItemStack stack) {
        if (!(stack.getItem() instanceof ItemSlashBlade)) return null;
        Profile profile = findProfile(stack, stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null));
        return profile == null ? null : profile.id();
    }

    private static Profile findProfile(ItemStack stack, ISlashBladeState state) {
        if (state == null) return null;
        for (Profile profile : active) {
            if (profile.matches(stack, state)) return profile;
        }
        return null;
    }

    private static Profile parse(ResourceLocation id, JsonObject root) {
        JsonObject selector = root.getAsJsonObject("selector");
        if (selector == null) throw new IllegalArgumentException("Missing selector for " + id);
        ResourceLocation item = optionalId(selector, "item");
        ResourceLocation model = optionalId(selector, "model");
        String translation = selector.has("translation_key") ? selector.get("translation_key").getAsString() : null;
        if (item == null && model == null && translation == null) {
            throw new IllegalArgumentException("A global collision override is not allowed: " + id);
        }
        int priority = root.has("priority") ? root.get("priority").getAsInt() : 0;
        if (priority < -1000 || priority > 1000) throw new IllegalArgumentException("Invalid priority: " + id);
        var normalShape = root.getAsJsonObject("collider");
        var brokenShape = root.has("broken_collider") ? root.getAsJsonObject("broken_collider") : null;
        Collider normal = collider(normalShape);
        Collider broken = brokenShape == null ? normal : collider(brokenShape);
        // Even a replacement of the builtin profile is not eligible unless
        // both shapes and the selector still match the measured stock blade.
        if ("sb_ef_bridge".equals(id.getNamespace()) && "default_blade".equals(id.getPath())
                && item == null && translation == null && DefaultResources.resourceDefaultModel.equals(model)
                && stockShape(normalShape, false) && stockShape(brokenShape, true)) {
            normal = new ESNativeClosedCollider(false);
            broken = new ESNativeClosedCollider(true);
        }
        return new Profile(id, item, model, translation, priority, normal, broken);
    }

    private static boolean stockShape(JsonObject obj, boolean broken) {
        if (obj == null || (obj.has("number") && obj.get("number").getAsInt() != 5)) return false;
        var size = triple(obj, "size", true);
        var center = triple(obj, "center", false);
        return size[0] == .26 && size[1] == .26 && size[2] == (broken ? .6336 : 1.3396)
                && center[0] == 0 && center[1] == (broken ? .0281 : -.0369)
                && center[2] == (broken ? -.2675 : -.9735);
    }

    private static ResourceLocation optionalId(JsonObject obj, String key) {
        if (!obj.has(key)) return null;
        ResourceLocation id = ResourceLocation.tryParse(obj.get(key).getAsString());
        if (id == null) throw new IllegalArgumentException("Invalid resource ID: " + key);
        return id;
    }

    private static double[] triple(JsonObject obj, String key, boolean halfExtent) {
        JsonArray arr = obj.getAsJsonArray(key);
        if (arr == null || arr.size() != 3) throw new IllegalArgumentException("Expected 3-element " + key);
        double[] result = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = arr.get(i).getAsDouble();
            if (!Double.isFinite(v) || Math.abs(v) > 6.0 || (halfExtent && (v <= 0 || v > 4))) {
                throw new IllegalArgumentException("Out of bounds: " + key);
            }
            result[i] = v;
        }
        return result;
    }

    private static Collider collider(JsonObject obj) {
        if (obj == null) throw new IllegalArgumentException("Missing collider");
        int count = obj.has("number") ? obj.get("number").getAsInt() : 5;
        if (count < 1 || count > 12) throw new IllegalArgumentException("Collider sample count out of range");
        double[] size = triple(obj, "size", true);
        double[] center = triple(obj, "center", false);
        if (count == 1) {
            return new OBBCollider(size[0], size[1], size[2], center[0], center[1], center[2]);
        }
        return new MultiOBBCollider(count, size[0], size[1], size[2],
                center[0], center[1], center[2]);
    }
}
