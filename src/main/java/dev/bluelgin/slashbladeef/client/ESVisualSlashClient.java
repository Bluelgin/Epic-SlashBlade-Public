package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ESArtsNetwork;
import dev.bluelgin.slashbladeef.config.ESLegacyTrailConfig;
import dev.bluelgin.slashbladeef.combat.ESVisualStyleProfiles;
import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Render the original SlashBlade slash OBJ/texture with a DETACHED client-side
 * EntitySlashEffect instance. The fake entity is NEVER added to ClientLevel:
 * no F3+B entity hitbox, no AI targeting, no projectile or native hit tick.
 * Tick count is advanced only as an animation clock, without calling tick().
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESVisualSlashClient {
    private record Visual(EntitySlashEffect slash, int lifetime) {}
    private static final List<Visual> VISUALS = new ArrayList<>();
    private static final int MAX_VISUALS = 80;

    private ESVisualSlashClient() {}

    public static void receive(ESArtsNetwork.VisualSlash msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        // Ordinary attacks are strictly legacy-only. Only explicitly approved
        // Rapid/Rising hybrid profiles may add a detached modern arc.
        boolean legacy = ESLegacyTrailConfig.enabled();
        ESVisualStyleProfiles.Profile profile = ESVisualStyleProfiles.forCombo(msg.combo());
        if (legacy && !ESVisualStyleProfiles.allowsModernOverlay(msg.combo())) return;
        EntitySlashEffect effect = new EntitySlashEffect(SlashBlade.RegistryEvents.SlashEffect, mc.level);
        effect.setPos(msg.x(), msg.y(), msg.z());
        effect.setYRot(msg.yaw());
        effect.yRotO = msg.yaw();
        effect.setXRot(msg.pitch());
        effect.xRotO = msg.pitch();
        effect.setRotationRoll(msg.roll());
        effect.setRotationOffset(msg.offset());
        // Keep the modern overlay subdued: it punctuates the old Tool_R trail
        // rather than obscuring it. The original renderer retains its own
        // shader/lifetime alpha behavior, so brightness is only a tint.
        effect.setColor(legacy ? ESVisualStyleProfiles.tintForOverlay(
                msg.color(), profile.modernArcBrightness()) : msg.color());
        effect.setRank(msg.rank());
        effect.setBaseSize(legacy ? msg.baseSize() * profile.modernArcScale() : msg.baseSize());
        int lifetime = legacy ? profile.modernArcLifetime() : msg.lifetime();
        effect.setLifetime(lifetime);
        effect.setMute(msg.mute());
        effect.setIsCritical(msg.critical());
        if (VISUALS.size() >= MAX_VISUALS) VISUALS.remove(0);
        VISUALS.add(new Visual(effect, Math.max(1, lifetime)));
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) { VISUALS.clear(); return; }
        Iterator<Visual> iterator = VISUALS.iterator();
        while (iterator.hasNext()) {
            Visual visual = iterator.next();
            if (visual.slash().level() != mc.level || ++visual.slash().tickCount > visual.lifetime()) {
                iterator.remove();
            }
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || VISUALS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Vec3 camera = event.getCamera().getPosition();
        PoseStack stack = event.getPoseStack();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        for (Visual visual : VISUALS) {
            EntitySlashEffect effect = visual.slash();
            if (effect.level() != mc.level) continue;
            // Invoke the native SlashEffectRenderer directly. Calling the
            // EntityRenderDispatcher.render wrapper would ALSO draw its F3+B
            // debug bounding box, even for this detached visual-only object.
            stack.pushPose();
            stack.translate(effect.getX() - camera.x, effect.getY() - camera.y, effect.getZ() - camera.z);
            mc.getEntityRenderDispatcher().getRenderer(effect)
                    .render(effect, effect.getYRot(), event.getPartialTick(),
                            stack, buffer, LightTexture.FULL_BRIGHT);
            stack.popPose();
        }
        buffer.endBatch();
    }
}
