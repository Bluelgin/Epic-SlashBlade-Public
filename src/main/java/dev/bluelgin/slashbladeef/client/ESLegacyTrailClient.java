package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ESAnimationProfiles;
import dev.bluelgin.slashbladeef.combat.ESBasicSwordMotions;
import dev.bluelgin.slashbladeef.combat.ESGroundSequencePace;
import dev.bluelgin.slashbladeef.client.basic.ESBasicTrailGrade;
import net.minecraft.client.Minecraft;
import dev.bluelgin.slashbladeef.combat.ESVisualStyleProfiles;
import dev.bluelgin.slashbladeef.client.ESBladeRibbon.Sample;
import dev.bluelgin.slashbladeef.config.ESLegacyTrailConfig;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.client.renderer.model.obj.WavefrontObject;
import mods.flammpfeil.slashblade.client.renderer.util.BladeRenderState;
import mods.flammpfeil.slashblade.init.DefaultResources;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * ES 0.5.6 — native 1.12.2 SlashBlade trail.obj + trail.png, rendered using
 * Resharped's current GL state pipeline and EF's real sword-tip trajectory.
 *
 * The actual legacy OBJ/PNG live under assets/sb_ef_bridge/model/util and
 * have Git blob SHAs identical to the original flammpfeil/SlashBlade 1.12.2.
 * Original 1.12.2 reference: LayerSlashBlade.java (see docs/legacy-trail.md).
 *
 * Important: this is a visual renderer. No new hit entity, collision, damage,
 * ItemStack change, Combo update or server-side processing is introduced.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESLegacyTrailClient {
    static final float RIBBON_NEAR_FRACTION = 0.14F;
    private static final ResourceLocation LEGACY_MODEL =
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "model/util/trail.obj");
    private static final ResourceLocation LEGACY_TEXTURE =
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "model/util/trail.png");
    // The 1.12.2 OBJ is a fan extending roughly -300 along both local axes.
    // We map it to the true calibrated length of each sword, rather than
    // assuming all addon OBJ models are identical.
    private static final float LEGACY_FAN_RADIUS = 290.0F;
    private static final float MIN_SAMPLE_TICKS = 0.12F;
    private static final float TRAIL_TICKS = 2.8F;
    private static final float MIN_TIP_DELTA = 0.006F;
    private static final int BLUR_PASSES = 3;
    private static final int MAX_SAMPLES = 28;

    private static final ThreadLocal<Capture> ACTIVE = new ThreadLocal<>();
    private static final Map<LivingEntity, Trail> HISTORY = new WeakHashMap<>();

    private static final class Trail {
        ItemStack stack;
        ResourceLocation combo;
        float lastTick = -10000F;
        float lastAttackTick = -10000F;
        float began = -10000F;
        boolean ribbon;
        ESBasicTrailGrade grade;
        boolean wasAttacking;
        boolean converted;
        final Deque<Sample> samples = new ArrayDeque<>();

        void clear() {
            samples.clear();
            lastTick = -10000F;
            lastAttackTick = -10000F;
            began = -10000F;
            wasAttacking = false;
        }
    }

    private static final class Capture {
        final LivingEntity entity;
        final ItemStack stack;
        final ResourceLocation combo;
        final int color;
        final WavefrontObject model;
        final ResourceLocation texture;
        final boolean ribbon;
        final boolean finisher;
        final boolean classicAfterglow;
        final ESBasicTrailGrade grade;
        final boolean closeView;
        final float now;
        final boolean attacking;
        final boolean converted;
        final boolean fullSwing;
        final BladeModelCalibration.Anchors anchors;
        final boolean broken;
        final Matrix4f inverseParent;
        Vector3f near;
        Vector3f tip;

        Capture(LivingEntity entity, LivingEntityPatch<?> patch, ItemStack stack,
                ISlashBladeState blade, PoseStack matrices, float partialTicks,
                ResourceLocation convertedCombo, boolean convertedSwing) {
            this.entity = entity;
            this.stack = stack;
            this.converted = convertedCombo != null;
            var nativeTachi = converted ? null : ESNativeTachiTrail.playback(patch);
            int nativeStage = nativeTachi == null ? 0 : ESNativeTachiTrail.stage(nativeTachi.getRealAnimation());
            this.combo = converted ? convertedCombo
                    : nativeStage > 0 ? new ResourceLocation("slashblade", "combo_a" + nativeStage) : blade.getComboSeq();
            this.now = entity.tickCount + partialTicks;

            this.ribbon = converted ? ESAnimationProfiles.isBasicA(combo) : nativeStage > 0 || isBasicRibbon(blade);
            this.finisher = ribbon && ("combo_a3".equals(combo.getPath()) || "combo_a4".equals(combo.getPath()));
            boolean polish = ribbon && ESLegacyTrailConfig.basicPolish();
            boolean classic = ribbon && ESLegacyTrailConfig.basicClassicAfterglow() && entity.onGround()
                    && SlashBladeBridgeItemRenderer.usesNativeLayer(entity);
            int stage = converted ? convertedStage(combo)
                    : nativeStage > 0 ? nativeStage : polish || classic ? ESBasicSwordMotions.presentationStage(patch) : 0;
            // Do not regrade a stale combo during a motion transition. A sheathed draw
            // is A1 only when the basic chain still reports that same native stage.
            boolean matchingBasic = stage > 0 && ("combo_a" + stage).equals(combo.getPath());
            this.grade = polish && matchingBasic ? ESBasicTrailGrade.forStage(stage) : null;
            this.classicAfterglow = classic && matchingBasic && stage <= 3
                    && "slashblade".equals(combo.getNamespace());
            this.fullSwing = grade != null && ESLegacyTrailConfig.basicFullSwing();
            boolean inSwing = false;
            if (fullSwing && nativeTachi != null && nativeTachi.getAnimation().equals(nativeTachi.getRealAnimation())
                    && nativeTachi.getRealAnimation().get() instanceof AttackAnimation attack) {
                var phase = attack.phases[0];
                float age = Mth.lerp(partialTicks, nativeTachi.getPrevElapsedTime(), nativeTachi.getElapsedTime());
                inSwing = ESGroundSequencePace.ribbonWindow(age, phase.preDelay, phase.contact, phase.recovery);
            } else if (fullSwing && nativeTachi == null && !converted) {
                inSwing = ESBasicSwordMotions.inPresentationSwing(patch, stage, partialTicks);
            }
            this.attacking = converted ? convertedSwing : patch.getEntityState().attacking() || inSwing;
            var mc = Minecraft.getInstance();
            this.closeView = mc.getCameraEntity() == entity
                    && mc.options.getCameraType().isFirstPerson();
            this.color = ribbon ? 0 : blade.getColorCode() & 0xFFFFFF;

            var modelId = blade.getModel().orElse(DefaultResources.resourceDefaultModel);
            this.model = BladeModelManager.getInstance().getModel(modelId);
            this.texture = blade.getTexture().orElse(DefaultResources.resourceDefaultTexture);
            this.anchors = BladeModelCalibration.forModel(modelId, model);
            this.broken = blade.isBroken();
            this.inverseParent = new Matrix4f(matrices.last().pose()).invert();
        }
    }

    private ESLegacyTrailClient() {}

    private static int convertedStage(ResourceLocation combo) {
        if (!"slashblade".equals(combo.getNamespace())) return 0;
        return switch (combo.getPath()) {
            case "combo_a1" -> 1;
            case "combo_a2" -> 2;
            case "combo_a3" -> 3;
            case "combo_a4" -> 4;
            default -> 0;
        };
    }

    private static boolean isBasicRibbon(ISlashBladeState blade) {
        return ESLegacyTrailConfig.enabled() && ESAnimationProfiles.isBasicA(blade.getComboSeq());
    }

    public static boolean hasBasicRibbon(ISlashBladeState blade) {
        if (!isBasicRibbon(blade)) return false;
        var modelId = blade.getModel().orElse(DefaultResources.resourceDefaultModel);
        var model = BladeModelManager.getInstance().getModel(modelId);
        var anchors = BladeModelCalibration.forModel(modelId, model);
        return anchors != null && anchors.travel(blade.isBroken()) > 0;
    }

    public static void begin(LivingEntity entity, LivingEntityPatch<?> patch, ItemStack stack,
                             ISlashBladeState blade, PoseStack matrices, float partialTicks) {
        if (!ESLegacyTrailConfig.enabled()) return;
        // Battojutsu has its own EF katana trail and afterimage; the old Rapid fan
        // would duplicate that authored strike. The ground A layers stay untouched.
        if (ESNativeTachiTrail.battoPlaying(patch)) return;
        // Do not double up normal trails with native special-art presentation.
        if (ESVisualStyleProfiles.forCombo(blade.getComboSeq()).mode()
                == ESVisualStyleProfiles.Mode.SPECIAL_ART) return;
        Capture ctx = new Capture(entity, patch, stack, blade, matrices, partialTicks, null, false);
        if (ctx.anchors != null) ACTIVE.set(ctx);
    }

    static void beginConverted(LivingEntity entity, LivingEntityPatch<?> patch, ItemStack stack,
                               ISlashBladeState blade, PoseStack matrices, float partial,
                               ESNativeEquipmentClient.Projection frame) {
        if (!ESLegacyTrailConfig.enabled()) {
            HISTORY.remove(entity);
            return;
        }
        var play = frame.playback();
        ResourceLocation combo = play.combo();
        boolean strike = frame.exposed() && !play.standby() && patch.getEntityState().attacking();
        if (!strike && frame.exposed() && !play.standby() && ESLegacyTrailConfig.basicFullSwing()
                && convertedStage(combo) > 0) {
            // In the opt-in full-swing style keep the real registered attack's
            // authored contact window, rather than looking at a stale state ID.
            var playback = patch.getAnimator().getPlayerFor(null);
            if (playback != null && playback.getRealAnimation() != null
                    && playback.getRealAnimation().get() instanceof AttackAnimation attack
                    && playback.getRealAnimation().equals(playback.getAnimation())) {
                for (var phase : attack.phases) {
                    strike |= ESGroundSequencePace.ribbonWindow(play.elapsed(), phase.preDelay, phase.contact, phase.recovery);
                }
            }
        }
        if (!strike) {
            var previous = HISTORY.get(entity);
            if (previous == null || !previous.converted || previous.stack != stack || previous.combo == null) return;
            // The natural tail and standby can fade old samples, but the
            // closed prop must never give the same ribbon a new trajectory.
            combo = previous.combo;
        }
        Capture ctx = new Capture(entity, patch, stack, blade, matrices, partial, combo, strike);
        if (ctx.anchors != null) ACTIVE.set(ctx);
    }

    /**
     * Called by the existing native blade-render Mixin exactly after Tool_R
     * correction and the native 1/128 OBJ scale are applied. Sample rendered
     * blade edge in the same local entity space as the renderer's parent pose.
     */
    public static void capture(PoseStack matrices) {
        Capture ctx = ACTIVE.get();
        if (ctx == null) return;
        float tipX = ctx.broken ? ctx.anchors.brokenTipX() : ctx.anchors.tipX();
        float nearX = ctx.anchors.mouthX() + (tipX - ctx.anchors.mouthX()) * RIBBON_NEAR_FRACTION;
        Matrix4f bladePose = matrices.last().pose();
        Vector3f near = bladePose.transformPosition(
                nearX, ctx.anchors.gripY(), ctx.anchors.gripZ(), new Vector3f());
        Vector3f tip = bladePose.transformPosition(
                tipX, ctx.anchors.gripY(), ctx.anchors.gripZ(), new Vector3f());
        ctx.near = ctx.inverseParent.transformPosition(near);
        ctx.tip = ctx.inverseParent.transformPosition(tip);
    }

    public static void end(PoseStack matrices, MultiBufferSource buffers) {
        Capture ctx = ACTIVE.get();
        ACTIVE.remove();
        if (ctx == null || ctx.near == null || ctx.tip == null) return;
        Trail trail = HISTORY.computeIfAbsent(ctx.entity, e -> new Trail());
        boolean changedCombo = trail.combo != null && !trail.combo.equals(ctx.combo);
        boolean newSwing = ctx.attacking && (changedCombo
                || (ctx.ribbon && !trail.wasAttacking && trail.began > -10000F));
        if (trail.converted != ctx.converted || trail.stack != ctx.stack || ctx.now < trail.lastTick
                || ctx.now - trail.lastTick > 4.5F || newSwing || ctx.ribbon != trail.ribbon
                || (ctx.grade != null && trail.grade != null && ctx.grade != trail.grade)) {
            trail.clear();
            trail.stack = ctx.stack;
        }

        trail.converted = ctx.converted;
        trail.ribbon = ctx.ribbon;
        if (ctx.grade != null || ctx.attacking || changedCombo || !ctx.ribbon) trail.grade = ctx.grade;
        if (ctx.ribbon) {
            renderRibbon(ctx, trail, matrices, buffers);
            return;
        }

        if (ctx.attacking) {
            trail.lastAttackTick = ctx.now;
            trail.combo = ctx.combo;
        }
        boolean fading = ctx.now - trail.lastAttackTick <= TRAIL_TICKS;
        // Keep the preceding windup's pose to establish true sword direction.
        // Stop appending during recovery, but let the older ghost arcs fade.
        if ((ctx.attacking || (!ctx.converted && !fading))
                && ctx.now - trail.lastTick >= MIN_SAMPLE_TICKS) {
            trail.samples.addLast(new Sample(ctx.now, ctx.near, ctx.tip));
            trail.lastTick = ctx.now;
        }
        while (!trail.samples.isEmpty() && (
                trail.samples.size() > MAX_SAMPLES
                        || ctx.now - trail.samples.peekFirst().tick() > TRAIL_TICKS)) {
            trail.samples.removeFirst();
        }

        if ((!ctx.attacking && !fading) || trail.samples.size() < 2) return;

        WavefrontObject model = BladeModelManager.getInstance().getModel(LEGACY_MODEL);
        // ModelManager returns a fallback sword OBJ for missing resources:
        // NEVER render that unrelated default blade as a sword trail.
        if (model == null || model.groupObjects.stream()
                .noneMatch(group -> "obj1".equals(group.name))) return;

        List<Sample> samples = new ArrayList<>(trail.samples);
        int rendered = 0;
        for (int i = samples.size() - 1; i > 0 && rendered < BLUR_PASSES; --i) {
            Sample newest = samples.get(i), older = samples.get(i - 1);
            float age = ctx.now - newest.tick();
            if (age < 0 || age > TRAIL_TICKS) continue;
            float movement = new Vector3f(newest.tip()).sub(older.tip()).length();
            if (movement < MIN_TIP_DELTA) continue;

            // Classic envelope: sin(progress * PI). The local "progress"
            // is derived from the recent EF blade motion's age, not from a
            // fixed old Combo swingDirection/swingAmplitude.
            float progress = Mth.clamp((age + 0.35F) / TRAIL_TICKS, 0.0F, 1.0F);
            float alpha = (float) Math.sin(progress * Math.PI);
            alpha *= (float) Math.pow(0.5D, rendered);
            if (!ctx.attacking) {
                alpha *= Mth.clamp(
                        1.0F - (ctx.now - trail.lastAttackTick) / TRAIL_TICKS, 0, 1);
            }
            if (alpha <= 0.01F) continue;
            if (renderLegacyArc(model, matrices, buffers, older, newest,
                    ctx.color, alpha, true)) rendered++;
        }
    }

    private static void renderRibbon(Capture ctx, Trail trail, PoseStack matrices, MultiBufferSource buffers) {
        float life = trail.grade != null ? trail.grade.lifetime()
                : ctx.finisher ? 3.9F : "combo_a1".equals(ctx.combo.getPath()) ? 2.9F : 3.3F;
        if (ctx.attacking) {
            if (!trail.wasAttacking) {
                trail.began = ctx.now;
                if (ctx.fullSwing && trail.grade != null) {
                    LogUtils.getLogger().debug("ESB ground blade trail: stage={} entity={} local_tick={}",
                            trail.grade.name(), ctx.entity.getId(), ctx.entity.level().getGameTime());
                }
            }
            trail.lastAttackTick = ctx.now;
        }
        trail.combo = ctx.combo;
        trail.wasAttacking = ctx.attacking;
        if (ctx.attacking || (!ctx.converted && ctx.now - trail.lastAttackTick > life)) {
            // Save just one windup pose so the ribbon starts on this swing.
            if (!ctx.attacking) {
                trail.samples.clear();
                trail.began = -10000F;
            }
            if (ctx.now - trail.lastTick >= MIN_SAMPLE_TICKS) {
                trail.samples.addLast(new Sample(ctx.now, ctx.near, ctx.tip));
                trail.lastTick = ctx.now;
            }
        }
        while (!trail.samples.isEmpty() && (trail.samples.size() > MAX_SAMPLES
                || ctx.now - trail.samples.peekFirst().tick() > life + 1.0F)) {
            trail.samples.removeFirst();
        }
        if (trail.samples.size() < 2 || ctx.anchors.travel(ctx.broken) <= 0) return;
        int sampled = BladeTrailColor.sampledColor(ctx.model, ctx.texture, ctx.anchors, ctx.broken);
        List<Sample> samples = new ArrayList<>(trail.samples);
        boolean rendered = ESBladeRibbon.render(samples, ctx.now, trail.began, life, ctx.finisher,
                BladeTrailColor.ribbonColor(sampled), matrices.last().pose(), buffers, trail.grade, ctx.closeView);
        if (rendered && ctx.classicAfterglow) {
            renderBasicAfterglow(ctx, trail, samples, sampled, matrices, buffers);
        }
    }

    /** A single optional old fan, behind the regular basic ribbon. */
    private static void renderBasicAfterglow(Capture ctx, Trail trail, List<Sample> samples, int sampled,
                                              PoseStack matrices, MultiBufferSource buffers) {
        float fade = Mth.clamp(1F - (ctx.now - trail.lastAttackTick) / 1.65F, 0F, 1F);
        if (fade <= 0.03F) return;
        WavefrontObject model = BladeModelManager.getInstance().getModel(LEGACY_MODEL);
        if (model == null || model.groupObjects.stream().noneMatch(group -> "obj1".equals(group.name))) return;
        // Same tint source as the main ribbon, but use neutral silver if a blade has no sample.
        int color = sampled >= 0 ? sampled : 0xD4D4D4;
        for (int i = samples.size() - 1; i > 0; --i) {
            Sample current = samples.get(i), older = samples.get(i - 1);
            float age = ctx.now - current.tick();
            float span = current.tick() - older.tick();
            if (age < 0.18F || age > 1.65F || span <= 0 || span > 1.75F) continue;
            float weight = (float) Math.sin(Math.PI * (age + 0.12F) / 1.8F);
            float opacity = (ctx.closeView ? .095F : .18F) * fade * weight;
            if (opacity > 0.014F && renderLegacyArc(model, matrices, buffers, older, current,
                    color, opacity, false)) return;
        }
    }

    /**
     * Map the ORIGINAL prebuilt fan to the 3D plane of the actual EF attack.
     *
     * The fan's original negative X axis grows from hilt to tip; its negative
     * Y axis trails opposite to the tip's frame-to-frame velocity. The
     * resulting basis adapts to horizontal, diagonal and upward sword swings
     * without any per-animation manually calibrated roll.
     */
    private static boolean renderLegacyArc(WavefrontObject model, PoseStack matrices,
                                           MultiBufferSource buffers, Sample older,
                                           Sample current, int color, float opacity, boolean subtract) {
        Vector3f radial = new Vector3f(current.tip()).sub(current.near());
        float length = radial.length();
        if (length < 0.08F || length > 8.0F) return false;
        radial.div(length);
        Vector3f velocity = new Vector3f(current.tip()).sub(older.tip());
        if (velocity.length() > Math.max(2.0F, length * 3.0F)) return false;

        // Eliminate lengthwise motion: a stab is NOT a rotating arc.
        velocity.fma(-velocity.dot(radial), radial);
        if (velocity.lengthSquared() < MIN_TIP_DELTA * MIN_TIP_DELTA) return false;
        velocity.normalize();

        Vector3f xAxis = new Vector3f(radial).negate();
        Vector3f yAxis = velocity;
        Vector3f zAxis = new Vector3f(xAxis).cross(yAxis);
        if (zAxis.lengthSquared() < 1.0e-5F) return false;
        zAxis.normalize();
        yAxis.set(zAxis).cross(xAxis).normalize();

        float scale = length * (subtract ? 1F : .93F) / LEGACY_FAN_RADIUS;
        Matrix4f fan = new Matrix4f().identity()
                .m00(xAxis.x * scale).m01(xAxis.y * scale).m02(xAxis.z * scale)
                .m10(yAxis.x * scale).m11(yAxis.y * scale).m12(yAxis.z * scale)
                .m20(zAxis.x * scale).m21(zAxis.y * scale).m22(zAxis.z * scale)
                .m30(current.near().x).m31(current.near().y).m32(current.near().z);

        int complement = 0xFFFFFF - (color & 0xFFFFFF);
        int subtractAlpha = Mth.clamp(Math.round(0x44 * opacity), 0, 255);
        int glowAlpha = Mth.clamp(Math.round(0x66 * opacity), 0, 255);
        if (glowAlpha <= 0 || (subtract && subtractAlpha <= 0)) return false;
        matrices.pushPose();
        try {
            matrices.last().pose().mul(fan);

            // Original LayerSlashBlade: GL_FUNC_REVERSE_SUBTRACT pass followed
            // by GL_FUNC_ADD color glow. Resharped 1.20.1 already exposes
            // managed RenderTypes for these exact GL blend equations.
            if (subtract) {
                BladeRenderState.setCol((subtractAlpha << 24) | complement);
                BladeRenderState.renderOverridedReverseLuminous(ItemStack.EMPTY, model,
                        "obj1", LEGACY_TEXTURE, matrices, buffers, LightTexture.FULL_BRIGHT);
            }

            BladeRenderState.setCol((glowAlpha << 24) | (color & 0xFFFFFF));
            BladeRenderState.renderOverridedLuminous(ItemStack.EMPTY, model,
                    "obj1", LEGACY_TEXTURE, matrices, buffers, LightTexture.FULL_BRIGHT);
        } finally {
            matrices.popPose();
        }
        return true;
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        HISTORY.clear();
        ACTIVE.remove();
    }
}
