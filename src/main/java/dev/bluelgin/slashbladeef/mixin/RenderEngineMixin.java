package dev.bluelgin.slashbladeef.mixin;

import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.bluelgin.slashbladeef.client.SlashBladeBridgeItemRenderer;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.client.events.engine.RenderEngine;
import yesman.epicfight.client.renderer.patched.item.RenderItemBase;

/**
 * Client-only. EF's renderer lookup checks per-item JSON first, then walks
 * the item's Java superclasses. Register the base SlashBlade renderer in that
 * class fallback map after every resource reload.
 *
 * Explicit item_skins configurations always win, including third-party ones.
 */
@Mixin(value = RenderEngine.class, remap = false)
public abstract class RenderEngineMixin {
    @Shadow @Final private Map<Class<?>, RenderItemBase> itemRendererMapByClass;

    @Inject(method = "reloadItemRenderers", at = @At("TAIL"), remap = false)
    private void sb_ef_bridge$registerDefaultBladeSkin(Map<ResourceLocation, JsonElement> objects, CallbackInfo ci) {
        this.itemRendererMapByClass.put(ItemSlashBlade.class, new SlashBladeBridgeItemRenderer(new JsonObject()));
    }
}
