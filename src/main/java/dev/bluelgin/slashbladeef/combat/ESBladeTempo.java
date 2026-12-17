package dev.bluelgin.slashbladeef.combat;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.Util;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Server-side selection by Resharped blade definition, with item IDs for unnamed blades. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID)
public final class ESBladeTempo extends SimpleJsonResourceReloadListener {
    enum Tier {
        LIGHT(0.96F), BALANCED(0.90F), HEAVY(0.84F);

        final float rate;

        Tier(float rate) {
            this.rate = rate;
        }
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<String, Tier> BUILTIN = builtins();
    private static volatile Map<String, Tier> profiles = BUILTIN;

    private ESBladeTempo() {
        super(new Gson(), "sb_ef_blade_tempo");
    }

    private static Map<String, Tier> builtins() {
        Map<String, Tier> profiles = new HashMap<>();
        putBuiltins(profiles, Tier.LIGHT, "slashblade_wood", "slashblade_bamboo", "slashblade_silverbamboo",
                "agito_rust", "koseki", "rodai_golden", "rodai_wooden", "yamato", "yasha");
        putBuiltins(profiles, Tier.BALANCED, "slashblade", "slashblade_white", "agito", "fox_black", "fox_white",
                "orotiagito_rust", "orotiagito_sealed", "rodai_iron", "rodai_stone", "ruby", "sabigatana",
                "sange", "tagayasan", "yasha_true", "yuzukitukumo");
        putBuiltins(profiles, Tier.HEAVY, "doutanuki", "muramasa", "orotiagito", "rodai_diamond", "rodai_netherite");
        return Map.copyOf(profiles);
    }

    private static void putBuiltins(Map<String, Tier> profiles, Tier tier, String... paths) {
        for (String path : paths) {
            profiles.put(Util.makeDescriptionId("item", new ResourceLocation("slashblade", path)), tier);
        }
    }

    static Tier forBlade(ItemStack blade) {
        String identity = blade.getCapability(ItemSlashBlade.BLADESTATE)
                .map(state -> state.getTranslationKey())
                .filter(key -> !key.isBlank())
                .orElseGet(() -> blade.getItem().getDescriptionId());
        return profiles.getOrDefault(identity, Tier.BALANCED);
    }

    @SubscribeEvent
    public static void onDatapackReload(AddReloadListenerEvent event) {
        event.addListener(new ESBladeTempo());
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> data, ResourceManager resources, ProfilerFiller profiler) {
        Map<String, Tier> loaded = new HashMap<>(BUILTIN);
        data.forEach((id, json) -> {
            var tier = json.isJsonObject() ? json.getAsJsonObject().get("tier") : null;
            if (tier != null && tier.isJsonPrimitive() && tier.getAsJsonPrimitive().isString()) {
                try {
                    loaded.put(Util.makeDescriptionId("item", id), Tier.valueOf(tier.getAsString().toUpperCase(Locale.ROOT)));
                    return;
                } catch (IllegalArgumentException ignored) {
                    // Keep the default when a datapack supplies an unknown tier.
                }
            }
            LOGGER.warn("Invalid blade tempo for {}. Expected light, balanced, or heavy.", id);
        });
        profiles = Map.copyOf(loaded);
    }
}
