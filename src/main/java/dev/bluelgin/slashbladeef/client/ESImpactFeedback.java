package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.client.basic.ESBasicContactVfx;
import dev.bluelgin.slashbladeef.client.basic.ESBasicImpactProfile;
import dev.bluelgin.slashbladeef.combat.ESArtsNetwork;
import net.minecraft.world.phys.Vec3;
import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.combat.ESBasicSwordMotions;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import dev.bluelgin.slashbladeef.config.ESLegacyTrailConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/** Owner-only rendered pose accent. Never touches animation time or collision. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, value = Dist.CLIENT)
public final class ESImpactFeedback {
    private record Sample(OpenMatrix4f[] pose, long time, int animation) {}
    private static Sample third, first;
    private static long lastAction = -1, began;
    private static int animation;
    private static float holdMillis;
    private static ESArtsNetwork.Impact pending;
    private static long pendingUntil;

    private ESImpactFeedback() {}

    public static void receive(ESArtsNetwork.Impact msg) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || msg.action() <= lastAction) return;
        lastAction = msg.action();
        if (Math.abs(mc.level.getGameTime() - msg.tick()) > 4) return;
        pending = msg;
        pendingUntil = mc.level.getGameTime() + 2;
        began = 0;
        applyPending();
    }

    private static void applyPending() {
        if (pending == null) return;
        var mc = Minecraft.getInstance();
        var patch = mc.player == null ? null : EpicFightCapabilities.getPlayerPatch(mc.player);
        if (mc.level == null || patch == null || !ESCoreMotionConfig.impactFeedback()
                || !CombatOwnership.isManagedSword(mc.player) || CombatOwnership.isGuardActive(patch)
                || patch.getEntityState().hurt() || patch.isHoldingAny()
                || mc.level.getGameTime() > pendingUntil
                || Math.abs(mc.level.getGameTime() - pending.tick()) > 4) {
            pending = null;
            return;
        }
        // A fast server contact can precede the client's animation-link completion.
        if (!ESBasicSwordMotions.isCurrent(patch, pending.animation())) return;
        var msg = pending;
        pending = null;
        began = System.nanoTime();
        animation = msg.animation();
        int previewStage = ESCoreMotionConfig.basicImpactPolish()
                ? ESBasicSwordMotions.presentationStage(patch) : 0;
        if (msg.forged() && ESCoreMotionConfig.forgedContactClient()) {
            holdMillis = ESBasicImpactProfile.validStage(previewStage)
                    ? ESBasicImpactProfile.holdMillis(previewStage, ESCoreMotionConfig.longBasicFinisherHold())
                    : msg.finisher() ? 45 : 25;
            return;
        }
        if (ESBasicImpactProfile.validStage(previewStage)) {
            holdMillis = ESBasicImpactProfile.holdMillis(previewStage, ESCoreMotionConfig.longBasicFinisherHold());
            ESBasicContactVfx.emit(new Vec3(msg.x(), msg.y(), msg.z()), previewStage);
            LogUtils.getLogger().debug("ESB basic contact preview: stage={} hold_ms={} server_tick={}",
                    previewStage, holdMillis, msg.tick());
            return;
        }
        holdMillis = msg.finisher() ? 45 : 25;
        int stage = ESLegacyTrailConfig.basicPolish() ? ESBasicSwordMotions.presentationStage(patch) : 0;
        if (stage > 0) {
            // The existing server-confirmed packet admits one accent per swing.
            // Only the owner's particles change; no extra sound, damage or hit-stop.
            int count = stage == 3 ? 5 : 2;
            double spread = stage == 3 ? .18 : .10;
            for (int i = 0; i < count; i++) {
                mc.level.addParticle(ParticleTypes.CRIT, msg.x(), msg.y(), msg.z(),
                        (mc.level.random.nextFloat() - .5) * spread, .045,
                        (mc.level.random.nextFloat() - .5) * spread);
            }
            return;
        }
        for (int i = 0; i < (msg.finisher() ? 5 : 3); i++) {
            mc.level.addParticle(ParticleTypes.CRIT, msg.x(), msg.y(), msg.z(),
                    (mc.level.random.nextFloat() - .5) * .12, .06,
                    (mc.level.random.nextFloat() - .5) * .12);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) applyPending();
    }

    static void prepare(LivingEntityPatch<?> patch, OpenMatrix4f[] poses, boolean firstPerson) {
        var mc = Minecraft.getInstance();
        if (patch.getOriginal() != mc.player || !(patch instanceof PlayerPatch<?> player)) return;
        if (!CombatOwnership.isManagedSword(mc.player) || CombatOwnership.isGuardActive(player)
                || player.getEntityState().hurt() || player.isHoldingAny() || !ESBasicSwordMotions.isPlaying(player)) {
            clear(); return;
        }
        long now = System.nanoTime();
        Sample sample = firstPerson ? first : third;
        float elapsed = (now - began) / 1_000_000F;
        if (ESCoreMotionConfig.impactFeedback() && began != 0 && elapsed < holdMillis + 30
                && ESBasicSwordMotions.isCurrent(patch, animation) && sample != null
                && sample.animation == animation && now - sample.time < 120_000_000L
                && sample.pose.length == poses.length) {
            float weight = 1 - BladeDrawPose.smooth(holdMillis, holdMillis + 30, elapsed);
            var identity = new org.joml.Matrix4f();
            ESArtsChargeClient.blendArm(patch.getArmature().rootJoint, poses, sample.pose,
                    identity, identity, identity, weight);
            return;
        }
        OpenMatrix4f[] copy = new OpenMatrix4f[poses.length];
        for (int i = 0; i < poses.length; i++) copy[i] = new OpenMatrix4f(poses[i]);
        int id = ESBasicSwordMotions.currentId(patch);
        Sample next = new Sample(copy, now, id);
        if (firstPerson) first = next; else third = next;
    }

    private static void clear() { third = null; first = null; began = 0; }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear(); ESBasicContactVfx.clear(); pending = null; lastAction = -1;
    }
}
