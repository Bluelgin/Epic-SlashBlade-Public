package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ESArtsNetwork.MomentumState;
import dev.bluelgin.slashbladeef.combat.SkillPointLedger;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Renders confirmed snapshots only. The outline is a quote, never a predicted debit. */
public final class BladeMomentumHud {
    private static final int SIZE = 16;
    private static final ResourceLocation EMPTY = texture("slot_empty");
    private static final ResourceLocation FILL = texture("slot_fill");
    private static final ResourceLocation QUOTE = texture("slot_preview");
    private static final ResourceLocation SWEEP = texture("slot_sweep");
    private static final ResourceLocation DENIED = texture("slot_denied");
    private static MomentumState snapshot;
    private static long gainAt = -10000, spendAt = -10000, deniedAt = -10000, lastSound = -10000;
    private static int spentFrom, spentTo;
    private static float visibleProgress;

    private BladeMomentumHud() {}

    private static ResourceLocation id(String path) {
        return new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, path);
    }

    private static ResourceLocation texture(String name) { return id("textures/gui/skill_points/" + name + ".png"); }

    public static void receive(MomentumState next) {
        if (snapshot != null && next.revision() <= snapshot.revision()) return;
        var prev = snapshot;
        snapshot = next;
        long now = Util.getMillis();
        if (prev == null || prev.session() != next.session() || !prev.enabled() || !next.enabled()) {
            visibleProgress = next.progress();
            gainAt = spendAt = deniedAt = -10000;
            return;
        }
        String cue = null;
        if (next.earned() > prev.earned()) {
            visibleProgress = next.progress();
            gainAt = now;
            cue = next.points() == next.maximum() ? "full" : "gain";
        }
        if (next.spent() > prev.spent()) {
            spendAt = now;
            spentFrom = next.points();
            spentTo = Math.min(next.maximum(), spentFrom + (int) Math.min(8, next.spent() - prev.spent()));
            if (cue == null) cue = "spend";
        }
        if (next.denied() > prev.denied()) {
            deniedAt = now;
            cue = "denied";
        }
        if (cue == null && next.stage() > prev.stage() && next.stage() >= 2 && affordable(next)) cue = "stage";
        if (cue != null) cue(cue, now);
    }

    private static boolean affordable(MomentumState state) {
        return state.points() - state.reservedPoints() >= state.artCost();
    }

    private static void cue(String name, long now) {
        float volume = ESCoreMotionConfig.skillPointCueVolume();
        var minecraft = Minecraft.getInstance();
        if (volume <= 0 || now - lastSound < 115
                || minecraft.getResourceManager().getResource(id("sounds/skill_points/" + name + ".ogg")).isEmpty()) return;
        lastSound = now;
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(
                SoundEvent.createVariableRangeEvent(id("skill_points." + name)), 1.0F, volume));
    }

    static MomentumState currentState() { return snapshot; }

    public static boolean canCharge() {
        // Let the server evaluate the blade in hand, including immediate swaps.
        // Once a preview is live, affordability is quoted independently of holding.
        return snapshot != null && snapshot.enabled() && (snapshot.stage() > 0 || affordable(snapshot));
    }

    private static void render(ForgeGui gui, GuiGraphics gfx, float partialTick, int width, int height) {
        var mc = Minecraft.getInstance();
        var state = snapshot;
        if (state == null || !state.enabled() || mc.player == null || mc.options.hideGui
                || mc.player.isSpectator() || !CombatOwnership.isManagedSword(mc.player)) return;
        int count = Mth.clamp(state.maximum(), 1, 8);
        int pitch = SIZE + 2;
        int columns = Mth.clamp((width - 8) / pitch, 1, count);
        int rows = (count + columns - 1) / columns;
        int w = columns * pitch - 2;
        int x = Mth.clamp(width - w - ESCoreMotionConfig.momentumHudRight(), 0, Math.max(0, width - w));
        int y = Mth.clamp(height - rows * pitch - ESCoreMotionConfig.momentumHudBottom(), 0, Math.max(0, height - rows * pitch - 10));
        long now = Util.getMillis();
        // At very low FPS leave the numeric progress exact, even while the art eases.
        visibleProgress = Mth.lerp(.25F, visibleProgress, state.progress());
        int progressPixels = Mth.clamp(Math.round(SIZE * visibleProgress / SkillPointLedger.FULL), 0, SIZE - 1);
        int available = state.points() - state.reservedPoints();
        boolean enough = affordable(state);
        boolean preview = state.stage() > 0 && state.artCost() > 0;
        boolean blockedNext = preview && enough && state.nextStageCost() > available;
        boolean renderedArt = mc.getResourceManager().getResource(EMPTY).isPresent();
        float gain = fade(now - gainAt, 360), spend = fade(now - spendAt, 260), denied = fade(now - deniedAt, 320);
        int bladeTint = mc.player.getMainHandItem().getCapability(
                mods.flammpfeil.slashblade.item.ItemSlashBlade.BLADESTATE)
                .map(blade -> (blade.getColorCode() & 0xFFFFFF) | 0x606060).orElse(0xB8E8FF);
        int theme = state.stage() == 4 ? 0xFFA36B : bladeTint;
        RenderSystem.enableBlend();
        try {
            for (int i = 0; i < count; i++) {
                int sx = x + (i % columns) * pitch, sy = y + (i / columns) * pitch;
                int retained = i < state.points() ? SIZE : i == state.points() ? progressPixels : 0;
                boolean isQuoted = preview && (enough ? i < available && i >= available - state.artCost()
                        : i < Math.min(count, state.artCost()));
                boolean isReserved = i >= available && i < state.points();
                draw(gfx, EMPTY, renderedArt, sx, sy, SIZE, 0xD4D4DC, 1);
                if (retained > 0) draw(gfx, FILL, renderedArt, sx, sy, retained,
                        retained == SIZE ? 0xFFFFFF : theme, isReserved ? .65F : 1.0F);
                if (gain > 0 && state.points() > 0 && (i == state.points() - 1 || state.points() == count))
                    draw(gfx, SWEEP, renderedArt, sx, sy, SIZE, theme, gain * .62F);
                if (spend > 0 && i >= spentFrom && i < spentTo)
                    draw(gfx, SWEEP, renderedArt, sx, sy, SIZE, theme, spend * .75F);
                if (isReserved || isQuoted) {
                    float breathe = .72F + .18F * Mth.sin(now / 145.0F);
                    draw(gfx, enough ? QUOTE : DENIED, renderedArt, sx, sy, SIZE, enough ? theme : 0xDC8B81, breathe);
                } else if (blockedNext && i >= available && i < Math.min(count, state.nextStageCost())) {
                    draw(gfx, DENIED, renderedArt, sx, sy, SIZE, 0xDC8B81, .52F);
                } else if (denied > 0 && i == Math.min(available, count - 1)) {
                    draw(gfx, DENIED, renderedArt, sx, sy, SIZE, 0xDC8B81, denied);
                }
            }
        } finally {
            gfx.setColor(1, 1, 1, 1);
            RenderSystem.disableBlend();
        }
        String label = preview ? available + "/" + count + "  -" + state.artCost()
                : available + "/" + count + (available < count ? "  " + (state.progress() / 100) + "%" : "");
        gfx.drawString(mc.font, label, Math.max(0, x + w - mc.font.width(label)), y + (rows - 1) * pitch + SIZE + 1,
                preview && !enough ? 0xFFC0B3 : 0xF4F4F9, true);
    }

    private static float fade(long age, int ms) { return Mth.clamp(1 - age / (float) ms, 0, 1); }

    private static void draw(GuiGraphics gfx, ResourceLocation sprite, boolean art, int x, int y,
                             int visible, int rgb, float alpha) {
        int shift = SIZE - visible;
        if (!art) {
            int a = (int) (240 * alpha) << 24;
            gfx.fill(x + 5, y + Math.max(1, shift), x + 11, y + SIZE - 1, a | (sprite.equals(EMPTY) ? 0x30343A : rgb));
            return;
        }
        gfx.setColor(((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f, alpha);
        // A 64px mask is laid into a 16px GUI square; clip the geometry, not the UV sampling.
        gfx.blit(sprite, x, y + shift, SIZE, visible, 0.0F, shift * 4.0F, 64, visible * 4, 64, 64);
    }

    @Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID,
            value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Overlay {
        @SubscribeEvent
        public static void register(RegisterGuiOverlaysEvent event) {
            event.registerAboveAll("blade_momentum", BladeMomentumHud::render);
        }
    }

    @Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class Connection {
        @SubscribeEvent
        public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
            snapshot = null;
            lastSound = -10000;
        }
    }
}
