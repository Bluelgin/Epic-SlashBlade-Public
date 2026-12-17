package dev.bluelgin.slashbladeef.client.basic;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ESArtsNetwork;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.ArrayDeque;

/** Bounded, observer-visible styling of a confirmed ESB ground contact. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, value = Dist.CLIENT)
public final class ESForgedContactVfx {
    private static final int MAX = 12;
    private static final double RANGE_SQR = 32 * 32;
    private static final ResourceLocation CUT = texture("bc_cut");
    private static final ResourceLocation CHIP = texture("bc_chip");
    private static final ArrayDeque<Cue> ACTIVE = new ArrayDeque<>();
    private static ClientLevel world;

    private record Cue(long id, long start, Vec3 at, Vec3 tangent, Vec3 normal, int stage) {
        int life() { return stage == 3 ? 5 : 4; }
    }
    private ESForgedContactVfx() {}

    private static ResourceLocation texture(String id) {
        return new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "textures/effect/basic/flow/" + id + ".png");
    }

    private static void refresh(ClientLevel level) {
        if (world != level) {
            ACTIVE.clear();
            world = level;
        }
    }

    public static void receive(ESArtsNetwork.ForgedContact packet) {
        var mc = Minecraft.getInstance();
        refresh(mc.level);
        if (world == null || mc.player == null || !ESCoreMotionConfig.forgedContactClient()
                || packet.stage() < 1 || packet.stage() > 3 || Math.abs(world.getGameTime() - packet.tick()) > 12
                || !Double.isFinite(packet.x()) || !Double.isFinite(packet.y()) || !Double.isFinite(packet.z())
                || !Float.isFinite(packet.dx()) || !Float.isFinite(packet.dz())) return;
        var at = new Vec3(packet.x(), packet.y(), packet.z());
        if (mc.player.distanceToSqr(at) > RANGE_SQR) return;
        for (var cue : ACTIVE) if (cue.id == packet.action()) return;
        var towards = new Vec3(packet.dx(), 0, packet.dz()).normalize();
        if (towards.lengthSqr() < .5) return;
        Vec3 side = new Vec3(-towards.z, 0, towards.x);
        // Directional profile of the three ground phases, in target-relative space.
        // This is an approximation, not a replicated blade/collision pose.
        double rise = packet.stage() == 2 ? .26 : packet.stage() == 3 ? -.55 : -.20;
        if (packet.stage() == 2) side = side.reverse();
        if (ACTIVE.size() == MAX) ACTIVE.removeFirst();
        ACTIVE.addLast(new Cue(packet.action(), world.getGameTime(), at, side.add(0, rise, 0).normalize(),
                towards, packet.stage()));
        LogUtils.getLogger().debug("ESB forged contact: stage={} action={} server_tick={}",
                packet.stage(), packet.action(), packet.tick());
    }

    @SubscribeEvent
    public static void draw(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        var mc = Minecraft.getInstance();
        refresh(mc.level);
        if (world == null || !ESCoreMotionConfig.forgedContactClient()) { ACTIVE.clear(); return; }
        long now = world.getGameTime();
        ACTIVE.removeIf(c -> now < c.start || now - c.start >= c.life());
        if (ACTIVE.isEmpty()) return;
        var cam = event.getCamera();
        var eye = cam.getPosition();
        var right = new Vector3f(1, 0, 0).rotate(cam.rotation());
        var up = new Vector3f(0, 1, 0).rotate(cam.rotation());
        var pose = event.getPoseStack().last();
        var buffers = mc.renderBuffers().bufferSource();

        for (int layer = 0; layer < 2; layer++) {
            var type = RenderType.entityTranslucent(layer == 0 ? CUT : CHIP);
            var out = buffers.getBuffer(type);
            for (var c : ACTIVE) {
                var anchor = c.at.subtract(eye);
                if (anchor.lengthSqr() < .12 || anchor.lengthSqr() > RANGE_SQR) continue;
                float tick = now - c.start + event.getPartialTick();
                float age = Mth.clamp(tick / c.life(), 0, 1);
                float sx = right.x * (float)c.tangent.x + right.y * (float)c.tangent.y + right.z * (float)c.tangent.z;
                float sy = up.x * (float)c.tangent.x + up.y * (float)c.tangent.y + up.z * (float)c.tangent.z;
                float angle = sx * sx + sy * sy < .01F ? .25F : (float)Math.atan2(sy, sx);
                boolean finish = c.stage == 3;
                if (layer == 0) {
                    float flash = Mth.clamp(1 - tick / (finish ? 2.65F : 2F), 0, 1);
                    if (flash > 0) quad(pose, out, anchor, right, up, angle, finish ? .57F : .40F, flash);
                } else {
                    for (int i = 0; i < (finish ? 5 : 3); i++) {
                        double spread = age * (finish ? .94 : .59) * (.57 + i * .15);
                        Vec3 at = anchor.add(c.tangent.scale(spread + .07 + i * .035))
                                .add(c.normal.scale(.025 + age * .12))
                                .add(0, age * ((i % 3) - 1) * .32 + i * .031 - .055, 0);
                        quad(pose, out, at, right, up, angle + (i % 3 - 1) * .24F,
                                (finish ? .19F : .13F) * (1F - .40F * age),
                                (1F - age) * (.90F - i * .075F));
                    }
                }
            }
            buffers.endBatch(type);
        }
    }

    private static void quad(PoseStack.Pose p, VertexConsumer out, Vec3 center, Vector3f r0, Vector3f u0,
                             float angle, float size, float alpha) {
        var r = new Vector3f(r0).mul(Mth.cos(angle)).fma(Mth.sin(angle), u0).mul(size);
        var u = new Vector3f(u0).mul(Mth.cos(angle)).fma(-Mth.sin(angle), r0).mul(size);
        int a = Math.round(255 * Mth.clamp(alpha, 0, 1));
        vertex(p, out, center, r, u, -1, 1, 0, 0, a);
        vertex(p, out, center, r, u, -1, -1, 0, 1, a);
        vertex(p, out, center, r, u, 1, -1, 1, 1, a);
        vertex(p, out, center, r, u, 1, 1, 1, 0, a);
    }

    private static void vertex(PoseStack.Pose p, VertexConsumer v, Vec3 c, Vector3f r, Vector3f u,
                               int sx, int sy, float x, float y, int a) {
        v.vertex(p.pose(), (float)c.x + r.x*sx + u.x*sy, (float)c.y + r.y*sx + u.y*sy,
                (float)c.z + r.z*sx + u.z*sy).color(255,255,255,a).uv(x,y)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(p.normal(),0,1,0).endVertex();
    }
}
