package dev.bluelgin.slashbladeef.client.basic;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

import java.util.ArrayDeque;

/** Local impact microbursts, anchored to the confirmed target's reported contact cue. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, value = Dist.CLIENT)
public final class ESBasicContactVfx {
    private static final RenderType TIP = RenderType.entityTranslucentEmissive(
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "textures/effect/basic/a3_spark_tip.png"));
    private static final RenderType SPLIT = RenderType.entityTranslucentEmissive(
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "textures/effect/basic/a3_spark_split.png"));
    private static final int MAX_BURSTS = 6;
    private static final ArrayDeque<Cue> ACTIVE = new ArrayDeque<>(MAX_BURSTS);
    private static ClientLevel world;

    private record Cue(Vec3 center, Vec3 toward, Vec3 side, int stage, long tick) {}

    private ESBasicContactVfx() {}
    private static void refresh() {
        var level = Minecraft.getInstance().level;
        if (world != level) {
            ACTIVE.clear();
            world = level;
        }
    }
    public static void clear() { ACTIVE.clear(); world = null; }

    /** Called by the already admitted, deduplicated owner impact path, never from input. */
    public static void emit(Vec3 at, int stage) {
        refresh();
        var owner = Minecraft.getInstance().player;
        if (world == null || owner == null || !ESBasicImpactProfile.validStage(stage)
                || !Double.isFinite(at.x) || !Double.isFinite(at.y) || !Double.isFinite(at.z)
                || owner.distanceToSqr(at) > 256) return;
        var delta = owner.position().subtract(at);
        var toward = new Vec3(delta.x, 0, delta.z).normalize();
        if (toward.lengthSqr() == 0) return;
        var side = new Vec3(-toward.z, 0, toward.x);
        if (stage == 2) side = side.reverse();
        // Slightly in front of the target cue, not a claim of exact collision geometry.
        var center = at.add(toward.scale(.31));
        if (ACTIVE.size() == MAX_BURSTS) ACTIVE.removeFirst();
        ACTIVE.addLast(new Cue(center, toward, side, stage, world.getGameTime()));
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        refresh();
        if (world == null) return;
        if (!ESCoreMotionConfig.basicImpactPolish()) { ACTIVE.clear(); return; }
        long now = world.getGameTime();
        ACTIVE.removeIf(cue -> now < cue.tick() || now - cue.tick() >= ESBasicImpactProfile.lifeTicks(cue.stage()));
        if (ACTIVE.isEmpty()) return;
        var mc = Minecraft.getInstance();
        var camera = event.getCamera().getPosition();
        var right = new Vector3f(1, 0, 0).rotate(event.getCamera().rotation());
        var up = new Vector3f(0, 1, 0).rotate(event.getCamera().rotation());
        var pose = event.getPoseStack().last();
        var buffers = mc.renderBuffers().bufferSource();
        var first = mc.options.getCameraType().isFirstPerson();
        for (int pass = 0; pass < 2; pass++) {
            var type = pass == 0 ? TIP : SPLIT;
            var out = buffers.getBuffer(type);
            for (var cue : ACTIVE) {
                float age = (now - cue.tick() + event.getPartialTick())
                            / ESBasicImpactProfile.lifeTicks(cue.stage());
                boolean finish = ESBasicImpactProfile.finisher(cue.stage());
                float alpha = ESBasicImpactProfile.alpha(age, finish);
                if (alpha <= 0) continue;
                for (int i = pass; i < ESBasicImpactProfile.count(cue.stage()); i += 2) {
                    double sign = i == 0 || i == 2 ? 1 : -.65;
                    double spread = (finish ? .29 : .19) * (.25 + age) * sign;
                    var at = cue.center().add(cue.side().scale(spread))
                            .add(cue.toward().scale((.04 + .13 * age) * (1 + i * .16)))
                            .add(0, (i - 1.25) * .073 + age * .11, 0).subtract(camera);
                    if (at.lengthSqr() < .08 || at.lengthSqr() > 256) continue;
                    float size = (finish ? .23F : .15F) * (first ? .74F : 1F)
                            * (1 - .37F * age) * (i == 0 ? 1F : .76F);
                    // Texture artwork has its own diagonal; don't rotate the actor or the camera.
                    float rotation = ((i & 1) == 0 ? .22F : -.36F) + (cue.stage() == 2 ? -.45F : 0F);
                    quad(pose, out, at, right, up, size, rotation, alpha, finish);
                }
            }
            buffers.endBatch(type);
        }
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer out, Vec3 center,
                             Vector3f cameraRight, Vector3f cameraUp, float size,
                             float rotation, float alpha, boolean finisher) {
        float sin = (float)Math.sin(rotation), cos = (float)Math.cos(rotation);
        var right = new Vector3f(cameraRight).mul(cos).fma(sin, cameraUp).mul(size);
        var up = new Vector3f(cameraUp).mul(cos).fma(-sin, cameraRight).mul(size * .76F);
        int a = Math.round(alpha * 255);
        put(pose, out, center, right, up, -1, 1, 0, 0, a, finisher);
        put(pose, out, center, right, up, -1, -1, 0, 1, a, finisher);
        put(pose, out, center, right, up, 1, -1, 1, 1, a, finisher);
        put(pose, out, center, right, up, 1, 1, 1, 0, a, finisher);
    }

    private static void put(PoseStack.Pose pose, VertexConsumer out, Vec3 c,
                            Vector3f r, Vector3f u, int sx, int sy, float uvX, float uvY,
                            int alpha, boolean finisher) {
        out.vertex(pose.pose(), (float)c.x + r.x * sx + u.x * sy, (float)c.y + r.y * sx + u.y * sy,
                    (float)c.z + r.z * sx + u.z * sy)
                .color(255, finisher ? 235 : 246, finisher ? 199 : 228, alpha).uv(uvX, uvY)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(pose.normal(), 0, 1, 0).endVertex();
    }
}
