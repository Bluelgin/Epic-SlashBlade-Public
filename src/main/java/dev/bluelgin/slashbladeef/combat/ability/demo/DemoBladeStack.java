package dev.bluelgin.slashbladeef.combat.ability.demo;

import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;

/** Builds an operator sample whose Resharped state survives Creative's share-tag packet. */
final class DemoBladeStack {
    static final String MARKER = "sb_ef_bridge:demo_profile";

    private DemoBladeStack() {}

    static ItemStack create(ItemSlashBlade item, String profile, ResourceLocation art) {
        var stack = new ItemStack(item);
        var state = stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
        if (state == null) return ItemStack.EMPTY;
        // Resharped only publishes bladeState through getShareTag if the state is nonempty.
        state.setNonEmpty();
        state.setSealed(false);
        state.setSlashArtsKey(art);
        stack.enchant(Enchantments.SHARPNESS, 1);
        stack.getOrCreateTag().putString(MARKER, profile);
        stack.setHoverName(Component.translatable("item.sb_ef_bridge.demo_" + profile));
        item.getShareTag(stack);
        return stack;
    }
}
