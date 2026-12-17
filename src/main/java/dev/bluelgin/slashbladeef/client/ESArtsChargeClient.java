package dev.bluelgin.slashbladeef.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ESArtsNetwork;
import dev.bluelgin.slashbladeef.combat.ESArtsRuntime;
import dev.bluelgin.slashbladeef.combat.ESChargeStages;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.init.DefaultResources;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.item.SwordType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

import java.util.Map;
import java.util.WeakHashMap;

/** Visual pose and input slowdown driven by the server's Sword Arts charge. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, value = Dist.CLIENT)
public final class ESArtsChargeClient {
    private static final float USE_ITEM_MOVEMENT = 0.2F;
    private static final float RECOVERY_TICKS = 3.0F;
    private static final float PALM_FROM_ELBOW = 0.26F;
    private static final RenderType LIGHT = RenderType.entityTranslucentEmissive(
            new ResourceLocation("minecraft", "textures/particle/glow.png"));
    private static final RenderType INLET = chargeMask("charge_inlet");
    private static final RenderType LOCK = chargeMask("charge_lock");
    private static final RenderType CORE = chargeMask("charge_core");
    private static final RenderType FOCUS = chargeMask("tier_focus");
    private static final RenderType FULL = chargeMask("tier_full");
    private static final Map<Player, Charge> CHARGES = new WeakHashMap<>();
    // Keep terminal sessions after their visual pose has been removed.
    private static final Map<Player, Long> ENDED = new WeakHashMap<>();
    private static final Map<Player, ReleasePose> RELEASE_POSES = new WeakHashMap<>();

    private record ReleasePose(int started, int slot, ItemStack blade,
                               OpenMatrix4f[] third, OpenMatrix4f[] first) {}

    private static final class Charge {
        int started;
        final long session;
        int stage;
        final int fullCharge;
        final boolean drive;
        final boolean extendedDrive;
        final int justTicks;
        final ItemStack blade;
        final int slot;
        int stopped = -1;
        float startClip = -1;
        Matrix4f lastBlade;
        OpenMatrix4f[] thirdPose;
        OpenMatrix4f[] firstPose;
        int thirdPoseTick = -100;
        int firstPoseTick = -100;
        float lastSupportTime = -1;
        float moving;
        float grounded;
        int lastArtStage = -1;

        Charge(Player player, ESArtsNetwork.ChargeState msg) {
            session = msg.session();
            stage = msg.stage();
            started = player.tickCount - msg.age();
            fullCharge = Math.max(1, msg.fullChargeTicks());
            drive = msg.drive();
            extendedDrive = msg.extendedDrive();
            justTicks = Math.max(0, msg.justTicks());
            blade = player.getMainHandItem();
            slot = player.getInventory().selected;
            grounded = player.onGround() ? 1 : 0;
        }
    }

    private ESArtsChargeClient() {}

    public static void renderChargeBar(net.minecraft.client.gui.GuiGraphics graphics, float partialTicks,
                                       int width, int height) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        var charge = charge(player, EpicFightCapabilities.getPlayerPatch(player));
        if (charge == null || charge.stopped >= 0) return;
        float age = chargeAge(player, charge, partialTicks);
        float progress = Mth.clamp(age / ESChargeStages.threshold(charge.fullCharge, 3, charge.drive, charge.extendedDrive), 0, 1);
        boolean just = age >= charge.fullCharge && age < charge.fullCharge + charge.justTicks;
        int x = width / 2 - 40;
        int y = height / 2 + 20;
        graphics.fill(x - 1, y - 1, x + 81, y + 5, 0xB0000000);
        graphics.fill(x, y, x + 80, y + 4, 0xFF25303D);
        graphics.fill(x, y, x + Math.round(80 * progress), y + 4,
                just ? 0xFFFFE8AD : progress >= 1 ? 0xFF92CDE8 : 0xFF689DBA);
        for (int stage = 1; stage <= 3; stage++) {
            int threshold = ESChargeStages.threshold(charge.fullCharge, stage, charge.drive, charge.extendedDrive);
            int marker = x + Math.round(80F * threshold
                    / ESChargeStages.threshold(charge.fullCharge, 3, charge.drive, charge.extendedDrive));
            graphics.fill(marker - 1, y - 2, marker, y + 6,
                    charge.stage >= stage ? 0xFFFFE8AD : 0xFF6B7782);
        }
    }

    public static void receive(ESArtsNetwork.ChargeState msg) {
        var level = Minecraft.getInstance().level;
        if (level == null || !(level.getEntity(msg.entityId()) instanceof Player player)) return;
        Charge charge = CHARGES.get(player);
        if (msg.session() <= ENDED.getOrDefault(player, -1L)) return;
        if (charge != null && msg.session() < charge.session) return;
        ESWaveTimeline.charge(player,msg);
        if (msg.phase() == ESArtsRuntime.ChargePhase.RELEASED
                || msg.phase() == ESArtsRuntime.ChargePhase.CANCELED) ENDED.put(player, msg.session());
        if (msg.phase() == ESArtsRuntime.ChargePhase.RELEASED) {
            if (charge != null && charge.session == msg.session()) {
                RELEASE_POSES.put(player, new ReleasePose(player.tickCount, charge.slot, charge.blade,
                        player.tickCount - charge.thirdPoseTick <= 2 ? charge.thirdPose : null,
                        player.tickCount - charge.firstPoseTick <= 2 ? charge.firstPose : null));
            }
            if (charge == null || charge.session == msg.session()) CHARGES.remove(player);
        } else if (msg.phase() == ESArtsRuntime.ChargePhase.CANCELED) {
            if (charge != null && charge.session == msg.session()) {
                charge.stopped = player.tickCount;
                if (player instanceof LocalPlayer) {
                    var patch = EpicFightCapabilities.getPlayerPatch(player);
                    if (patch != null && patch.isHoldingSkill(
                            dev.bluelgin.slashbladeef.combat.ESBladeSkills.SLASH_ART)) patch.resetHolding();
                }
            }
        } else if (charge != null && charge.session == msg.session()) {
            if (charge.stopped >= 0) return;
            charge.started = player.tickCount - msg.age();
            charge.stage = Math.max(charge.stage, msg.stage());
        } else {
            RELEASE_POSES.remove(player);
            CHARGES.put(player, new Charge(player, msg));
        }
    }

    static boolean activeDriveSession(Player player,long session){
        Charge active=charge(player,EpicFightCapabilities.getPlayerPatch(player));
        return active!=null&&active.drive&&active.session==session&&active.stopped<0;
    }
    private static Charge charge(Player player, PlayerPatch<?> patch) {
        Charge charge = CHARGES.get(player);
        if (charge == null) return null;
        if (patch == null || !player.isAlive() || (player.getInventory().selected != charge.slot || player.getMainHandItem().getItem() != charge.blade.getItem())
                || !CombatOwnership.isManagedSword(player) || CombatOwnership.isGuardActive(patch)
                || patch.getEntityState().hurt()
                || (charge.stopped >= 0 && player.tickCount - charge.stopped >= RECOVERY_TICKS)) {
            CHARGES.remove(player);
            return null;
        }
        return charge;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void slowMovement(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer player)
                || player.isPassenger() || player.isUsingItem() || Minecraft.getInstance().screen != null) return;
        var patch = EpicFightCapabilities.getPlayerPatch(player);
        Charge charge = charge(player, patch);
        if (charge == null || charge.stopped >= 0) return;
        event.getInput().leftImpulse *= USE_ITEM_MOVEMENT;
        event.getInput().forwardImpulse *= USE_ITEM_MOVEMENT;
        player.setSprinting(false);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        CHARGES.clear();
        ENDED.clear();
        RELEASE_POSES.clear();
    }

    static void prepareArms(LivingEntityPatch<?> patch, OpenMatrix4f[] poses, float partialTicks,
                            boolean firstPerson) {
        if (!(patch instanceof PlayerPatch<?> player) || !(patch.getArmature() instanceof HumanoidArmature armature)) return;
        var entity = player.getOriginal();
        Charge charge = charge(entity, player);
        if (charge == null) {
            blendRelease(entity, player, armature, poses, partialTicks, firstPerson);
            return;
        }
        var renderer = SlashBladeBridgeItemRenderer.rendererFor(charge.blade);
        var anchors = anchors(charge.blade.getCapability(ItemSlashBlade.BLADESTATE).orElse(null));
        if (renderer == null || anchors == null) return;
        boolean noSheath = !anchors.hasSheath() || SwordType.from(charge.blade).contains(SwordType.NOSCABBARD);
        if (charge.startClip < 0) charge.startClip = BladeDrawPose.insertionTime(player, partialTicks);
        float age = chargeAge(entity, charge, partialTicks);
        float clip = clipTime(charge, age);
        float weight = BladeDrawPose.smooth(0, 2, age) * recoveryWeight(entity, charge, partialTicks);
        if (weight <= 0) return;
        var samplePose = noSheath ? Animations.BIPED_HOLD_UCHIGATANA.get().getRawPose(0)
                : Animations.BIPED_UCHIGATANA_SCRAP.get().getRawPose(clip);
        var sample = armature.getPoseAsTransformMatrix(samplePose, false);
        float now = entity.tickCount + partialTicks;
        float elapsed = charge.lastSupportTime < 0 ? 0 : Mth.clamp(now - charge.lastSupportTime, 0, 2);
        charge.lastSupportTime = now;
        float response = 1 - (float)Math.exp(-elapsed / 3.0F);
        charge.moving = Mth.lerp(response, charge.moving,
                entity.getDeltaMovement().horizontalDistanceSqr() > 0.0001D ? 1 : 0);
        charge.grounded = Mth.lerp(response, charge.grounded, entity.onGround() ? 1 : 0);
        if (!firstPerson) {
            // A held SA needs an authored support silhouette. Otherwise the
            // underlying idle/sheathing cycle can keep turning the pelvis.
            // Fade this base away while walking or airborne to retain locomotion.
            Quaternionf aim = matrix(poses, armature.head).getUnnormalizedRotation(new Quaternionf());
            var stance = armature.getPoseAsTransformMatrix(
                    Animations.BIPED_HOLD_UCHIGATANA.get().getRawPose(0), false);
            Matrix4f identity = new Matrix4f();
            blendArm(armature.rootJoint, poses, stance, identity, identity, identity,
                    weight * (1 - charge.moving) * charge.grounded);
            Quaternionf head = matrix(poses, armature.head).getUnnormalizedRotation(new Quaternionf());
            ESGuardVisualClient.rotateBranch(poses, armature.head,
                    matrix(poses, armature.head).getTranslation(new Vector3f()), new Quaternionf(aim).mul(head.invert()));
            ESChargeBodyPose.apply(armature, poses, age, charge.fullCharge,
                    ESChargeStages.threshold(charge.fullCharge, 2, charge.drive, charge.extendedDrive),
                    ESChargeStages.threshold(charge.fullCharge, 3, charge.drive, charge.extendedDrive), weight, charge.moving, charge.grounded,
                    dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.deepChargePose());
        }
        Matrix4f chest = matrix(poses, armature.chest);
        Matrix4f sampleChest = matrix(sample, armature.chest);
        blendArm(armature.shoulderR, poses, sample, chest, sampleChest, chest, weight);
        blendArm(armature.shoulderL, poses, sample, chest, sampleChest, chest, weight);
        float pulse = 0;
        for (int stage = 1; stage <= 3; stage++) {
            float since = age - ESChargeStages.threshold(charge.fullCharge, stage, charge.drive, charge.extendedDrive);
            if (since >= 0 && since < 3) pulse += Mth.sin(since * Mth.PI / 3) * 0.006F;
        }
        boolean art = dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.saChargeArt();
        if (art) {
            float seated = age - charge.fullCharge;
            // A small, damped seat accent. Both hands follow it before the existing grip solve.
            if (charge.stage >= 1 && seated >= 0 && seated < 2.5F) {
                pulse -= .016F * Mth.sin(seated * Mth.PI / 2.5F);
            }
        }
        float breathing = age >= ESChargeStages.threshold(charge.fullCharge, 3, charge.drive, charge.extendedDrive)
                ? Mth.sin(age * 0.18F) * 0.0015F : 0;
        Matrix4f tension = new Matrix4f().translation(0, (pulse + breathing) * weight, 0);
        ESGuardVisualClient.transformBranch(poses, armature.shoulderL, tension);
        ESGuardVisualClient.transformBranch(poses, armature.shoulderR, tension);
        if (charge.stopped < 0 && !noSheath) {
            Matrix4f sheath = renderer.chargeSheath(player, armature, poses, anchors);
            float slide = chargeInsertionSlide(charge, anchors, clip);
            Vector3f grip = grip(sheath.translate(slide, 0, 0), anchors);
            float contact = insertionBlend(clip) * weight;
            // Meet with both hands: a long handle must not pull the right hand
            // outside its reach. Move the supporting hand before solving grip.
            for (int i = 0; i < 3 && contact > 0; i++) {
                Vector3f shoulder = matrix(poses, armature.armR).getTranslation(new Vector3f());
                float reach = shoulder.distance(matrix(poses, armature.handR).getTranslation(new Vector3f()))
                        + PALM_FROM_ELBOW - 0.004F;
                Vector3f inward = new Vector3f(shoulder).sub(grip);
                float excess = inward.length() - reach;
                if (excess <= 0) break;
                inward.normalize().mul(Math.min(excess + 0.003F, 0.08F) * contact);
                Vector3f left = matrix(poses, armature.handL).transformPosition(0, 0.21F, 0, new Vector3f());
                reachArm(armature, poses, left.add(inward), false, 0.21F);
                sheath = renderer.chargeSheath(player, armature, poses, anchors);
                grip = grip(sheath.translate(slide, 0, 0), anchors);
            }
            reachArm(armature, poses, palm(poses, armature).lerp(grip, contact), true, PALM_FROM_ELBOW);
        }
        if (firstPerson) {
            // The hip-height third-person pose falls below EF's first-person view.
            // Move both arms together so both attachments keep their relative alignment.
            Matrix4f offset = new Matrix4f().translation(0.03F * weight, 0.24F * weight, -0.95F * weight);
            ESGuardVisualClient.transformBranch(poses, armature.shoulderR, offset);
            ESGuardVisualClient.transformBranch(poses, armature.shoulderL, offset);
        }
        if (charge.stopped < 0) {
            if (firstPerson) {
                charge.firstPose = copyPose(poses);
                charge.firstPoseTick = entity.tickCount;
            } else {
                charge.thirdPose = copyPose(poses);
                charge.thirdPoseTick = entity.tickCount;
            }
        }
    }

    private static OpenMatrix4f[] copyPose(OpenMatrix4f[] poses) {
        OpenMatrix4f[] copy = new OpenMatrix4f[poses.length];
        for (int i = 0; i < poses.length; i++) copy[i] = new OpenMatrix4f(poses[i]);
        return copy;
    }

    private static void blendRelease(Player entity, PlayerPatch<?> player, HumanoidArmature armature,
                                     OpenMatrix4f[] poses, float partialTicks, boolean firstPerson) {
        ReleasePose release = RELEASE_POSES.get(entity);
        if (release == null) return;
        float age = entity.tickCount - release.started + partialTicks;
        if (age >= RECOVERY_TICKS || !entity.isAlive() || player.getEntityState().hurt()
                || CombatOwnership.isGuardActive(player) || !CombatOwnership.isManagedSword(entity)
                || entity.getInventory().selected != release.slot
                || entity.getMainHandItem().getItem() != release.blade.getItem()) {
            RELEASE_POSES.remove(entity);
            return;
        }
        OpenMatrix4f[] from = firstPerson ? release.first : release.third;
        if (from == null || from.length != poses.length) return;
        // Blend local bones, preserving bone lengths. The native SA is already
        // running: this only eases its first three rendered ticks from the hold.
        Matrix4f identity = new Matrix4f();
        blendArm(armature.rootJoint, poses, from, identity, identity, identity,
                1 - BladeDrawPose.smooth(0, RECOVERY_TICKS, Math.max(0, age)));
    }

    static void blendArm(Joint joint, OpenMatrix4f[] poses, OpenMatrix4f[] sample,
                                 Matrix4f parent, Matrix4f sampleParent, Matrix4f blendedParent, float weight) {
        Matrix4f current = matrix(poses, joint);
        Matrix4f target = matrix(sample, joint);
        Matrix4f local = new Matrix4f(parent).invert().mul(current);
        BladeDrawPose.blend(local, new Matrix4f(sampleParent).invert().mul(target), weight);
        Matrix4f blended = new Matrix4f(blendedParent).mul(local);
        poses[joint.getId()] = OpenMatrix4f.importFromMojangMatrix(blended);
        for (Joint child : joint.getSubJoints()) {
            blendArm(child, poses, sample, current, target, blended, weight);
        }
    }

    private static Matrix4f matrix(OpenMatrix4f[] poses, Joint joint) {
        return OpenMatrix4f.exportToMojangMatrix(poses[joint.getId()]);
    }

    private static Vector3f palm(OpenMatrix4f[] poses, HumanoidArmature armature) {
        return matrix(poses, armature.handR).transformPosition(0, PALM_FROM_ELBOW, 0, new Vector3f());
    }

    private static Vector3f grip(Matrix4f blade, BladeModelCalibration.Anchors anchors) {
        float scale = BladeDrawPose.OBJ_SCALE;
        return blade.transformPosition(anchors.handleX() * scale, anchors.handleY() * scale,
                anchors.handleZ() * scale, new Vector3f());
    }

    private static float insertionBlend(float clip) {
        return BladeDrawPose.smooth(0.17F, 0.37F, clip);
    }

    private static float insertionSlide(float clip) {
        // The handle can travel only as far as the arm can reach. Long models
        // swing into alignment before a short slide seats them in the sheath.
        return 0.24F * (1 - BladeDrawPose.smooth(0.27F, BladeDrawPose.SHEATHED_TIME, clip));
    }

    private static float chargeInsertionSlide(Charge charge, BladeModelCalibration.Anchors anchors, float clip) {
        if (dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.saAxisInsert()) {
            float travel = anchors.travel(SwordType.from(charge.blade).contains(SwordType.BROKEN)) * BladeDrawPose.OBJ_SCALE;
            if (Float.isFinite(travel) && travel >= .08F && travel <= 2.6F) {
                float axisSlide = BladeDrawPose.axisInsertionSlide(travel, clip);
                return Mth.lerp(BladeDrawPose.smooth(.15F, .29F, clip), insertionSlide(clip), axisSlide);
            }
        }
        return insertionSlide(clip);
    }

    private static BladeModelCalibration.Anchors anchors(ISlashBladeState state) {
        if (state == null) return null;
        var model = state.getModel().orElse(DefaultResources.resourceDefaultModel);
        return BladeModelCalibration.forModel(model, BladeModelManager.getInstance().getModel(model));
    }

    private static void reachArm(HumanoidArmature armature, OpenMatrix4f[] poses, Vector3f target,
                                 boolean right, float lowerLength) {
        Joint upperJoint = right ? armature.armR : armature.armL;
        Joint lowerJoint = right ? armature.handR : armature.handL;
        Vector3f shoulder = matrix(poses, upperJoint).getTranslation(new Vector3f());
        Vector3f elbow = matrix(poses, lowerJoint).getTranslation(new Vector3f());
        Vector3f upper = new Vector3f(elbow).sub(shoulder);
        Vector3f axis = new Vector3f(target).sub(shoulder);
        float upperLength = upper.length();
        float distance = axis.length();
        if (upperLength < 0.001F || distance < 0.001F) return;
        axis.div(distance);
        distance = Mth.clamp(distance, Math.abs(upperLength - lowerLength) + 0.002F,
                upperLength + lowerLength - 0.002F);

        // Keep the bend on the sampled elbow's side of the shoulder-to-hand line.
        Vector3f bend = new Vector3f(upper).fma(-upper.dot(axis), axis);
        if (bend.lengthSquared() < 1.0E-5F) return;
        bend.normalize();
        float along = (upperLength * upperLength + distance * distance - lowerLength * lowerLength)
                / (2.0F * distance);
        float height = Mth.sqrt(Math.max(0, upperLength * upperLength - along * along));
        Vector3f newUpper = new Vector3f(axis).mul(along).fma(height, bend);
        ESGuardVisualClient.rotateBranch(poses, upperJoint, shoulder,
                new Quaternionf().rotationTo(upper.normalize(), new Vector3f(newUpper).normalize()));

        Matrix4f forearm = matrix(poses, lowerJoint);
        Vector3f newElbow = forearm.getTranslation(new Vector3f());
        Vector3f current = forearm.transformDirection(0, 1, 0, new Vector3f()).normalize();
        Vector3f direction = axis.mul(distance).sub(newUpper).normalize();
        ESGuardVisualClient.rotateBranch(poses, lowerJoint, newElbow,
                new Quaternionf().rotationTo(current, direction));
    }

    private static float chargeAge(Player player, Charge charge, float partialTicks) {
        float age = charge.stopped < 0 ? player.tickCount - charge.started + partialTicks
                : charge.stopped - charge.started;
        return charge.stage < 3 ? Math.min(age, ESChargeStages.threshold(charge.fullCharge, charge.stage + 1, charge.drive, charge.extendedDrive) - 0.01F) : age;
    }

    private static float clipTime(Charge charge, float age) {
        return Mth.lerp(Mth.clamp(age / charge.fullCharge, 0, 1), charge.startClip, BladeDrawPose.SHEATHED_TIME);
    }

    private static float recoveryWeight(Player player, Charge charge, float partialTicks) {
        return charge.stopped < 0 ? 1
                : 1 - BladeDrawPose.smooth(0, RECOVERY_TICKS, player.tickCount - charge.stopped + partialTicks);
    }

    static boolean adjustBlade(Matrix4f blade, Matrix4f heldBlade, Matrix4f sheath, LivingEntityPatch<?> patch,
                               OpenMatrix4f[] poses, ISlashBladeState state, float partialTicks) {
        if (!(patch instanceof PlayerPatch<?> player)
                || !(patch.getArmature() instanceof HumanoidArmature armature)) return false;
        var entity = player.getOriginal();
        Charge charge = charge(entity, player);
        if (charge == null || charge.startClip < 0 || SwordType.from(charge.blade).contains(SwordType.NOSCABBARD)) return false;
        if (charge.stopped >= 0) {
            if (charge.lastBlade != null) {
                BladeDrawPose.blend(blade, new Matrix4f(sheath).mul(charge.lastBlade),
                        recoveryWeight(entity, charge, partialTicks));
            }
            return false;
        }

        var anchors = anchors(state);
        if (anchors == null || !anchors.hasSheath()) return false;
        float scale = BladeDrawPose.OBJ_SCALE;
        float age = chargeAge(entity, charge, partialTicks);
        float clip = clipTime(charge, age);
        if (dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.saAxisInsert()
                && BladeDrawPose.tipFirstInsert(blade.set(heldBlade), sheath, anchors, state.isBroken(), clip)) {
            charge.lastBlade = new Matrix4f(sheath).invert().mul(blade);
            return clip >= .29F;
        }
        if (clip >= BladeDrawPose.SHEATHED_TIME) {
            blade.set(sheath);
        } else {
            float weight = insertionBlend(clip);
            Vector3f position = grip(heldBlade, anchors).lerp(palm(poses, armature), weight);
            Quaternionf rotation = heldBlade.getNormalizedRotation(new Quaternionf())
                    .slerp(sheath.getNormalizedRotation(new Quaternionf()), weight);
            blade.translationRotate(position, rotation)
                    .translate(-anchors.handleX() * scale, -anchors.handleY() * scale, -anchors.handleZ() * scale);
        }
        charge.lastBlade = new Matrix4f(sheath).invert().mul(blade);
        return clip >= 0.29F;
    }

    /** Uses the same sheath transform as the native item layer, including its OBJ scale. */
    static void renderGlow(Matrix4f blade, Matrix4f sheath, LivingEntityPatch<?> patch, ISlashBladeState state,
                           PoseStack matrices, MultiBufferSource buffers, float partialTicks) {
        if (!(patch instanceof PlayerPatch<?> player)) return;
        var entity = player.getOriginal();
        Charge charge = charge(entity, player);
        if (charge == null || charge.stopped >= 0 || charge.startClip < 0) return;
        var anchors = anchors(state);
        if (anchors == null) return;
        float scale = BladeDrawPose.OBJ_SCALE;
        float age = chargeAge(entity, charge, partialTicks);
        boolean noSheath = !anchors.hasSheath() || SwordType.from(charge.blade).contains(SwordType.NOSCABBARD);
        Matrix4f mouth = new Matrix4f(noSheath ? blade : sheath).translate(
                (noSheath ? anchors.handleX() : anchors.mouthX()) * scale + 0.035F,
                (noSheath ? anchors.handleY() : anchors.gripY()) * scale,
                (noSheath ? anchors.handleZ() : anchors.gripZ()) * scale);
        float progress = Mth.clamp(age / ESChargeStages.threshold(charge.fullCharge, 3, charge.drive, charge.extendedDrive), 0, 1);
        float flash = 1 - BladeDrawPose.smooth(0, Math.max(1, charge.justTicks), age - charge.fullCharge);
        if (age < charge.fullCharge) flash = 0;
        for (int stage = 2; stage <= 3; stage++) {
            float since = age - ESChargeStages.threshold(charge.fullCharge, stage, charge.drive, charge.extendedDrive);
            if (since >= 0 && since < 4) flash = Math.max(flash, 1 - since / 4);
        }
        float glowProgress = progress >= 1 ? 0.96F + 0.04F * Mth.sin(age * 0.18F) : progress;
        int color = state.getColorCode() & 0xFFFFFF;
        Matrix4f body = matrices.last().pose();
        if (dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.saChargeArt()) {
            var modelId = state.getModel().orElse(DefaultResources.resourceDefaultModel);
            var model = BladeModelManager.getInstance().getModel(modelId);
            var skin = state.getTexture().orElse(DefaultResources.resourceDefaultTexture);
            if (model != null) color = BladeTrailColor.forBlade(model, skin, anchors, state.isBroken());
            var mc = Minecraft.getInstance();
            boolean close = mc.getCameraEntity() == entity && mc.options.getCameraType().isFirstPerson();
            if (charge.lastArtStage != charge.stage) {
                charge.lastArtStage = charge.stage;
                com.mojang.logging.LogUtils.getLogger().debug(
                        "ESB SA charge art: stage={} entity={} session={} age={}", charge.stage, entity.getId(), charge.session, age);
            }
            drawChargeArt(buffers, new Matrix4f(body).mul(mouth), charge, age, flash, color, close);
            return;
        }
        VertexConsumer vertices = buffers.getBuffer(LIGHT);
        drawIncomingLight(vertices, body, mouth.getTranslation(new Vector3f()), age, charge.fullCharge, progress);
        drawGlow(vertices, new Matrix4f(body).mul(mouth), age, glowProgress, flash, color);
    }

    private static RenderType chargeMask(String name) {
        return RenderType.entityTranslucentEmissive(new ResourceLocation(
                SlashBladeEpicFightBridge.MOD_ID, "textures/effect/charge/" + name + ".png"));
    }

    private static void drawChargeArt(MultiBufferSource buffers, Matrix4f mouth, Charge charge,
                                      float age, float flash, int color, boolean close) {
        // Older clients can sample between server updates but never unlock a threshold.
        float ready = Mth.clamp(age / charge.fullCharge, 0, 1);
        float view = close ? .64F : 1F;
        int r = 64 + (color >>> 16 & 255) * 191 / 255;
        int g = 64 + (color >>> 8 & 255) * 191 / 255;
        int b = 64 + (color & 255) * 191 / 255;
        float inlet = charge.stage == 0 ? BladeDrawPose.smooth(0, 3, age) * (.28F + .62F * ready)
                : .28F * (1 - BladeDrawPose.smooth(0, 4, age - charge.fullCharge));
        if (inlet > .01F) {
            float size = Mth.lerp(ready, .35F, .16F) * view;
            var rotating = new Matrix4f(mouth).rotateX(.55F * (1F - ready));
            chargeCross(buffers.getBuffer(INLET), rotating, size, r, g, b, (int)(inlet * 235));
        }
        if (charge.stage == 0) return;
        float coreBreath = charge.stage == 3 ? .90F + .10F * Mth.sin(age * .23F) : 1F;
        var core = charge.extendedDrive && charge.stage >= 2
                ? (charge.stage == 3 ? FULL : FOCUS) : CORE;
        float size = charge.extendedDrive && charge.stage >= 2 ? .20F + .04F * charge.stage
                : .105F + .024F * charge.stage;
        chargeCross(buffers.getBuffer(core), mouth, size * view * coreBreath,
                r, g, b, close ? 150 : 205);
        if (flash > .01F) {
            // Accents are short and local to the metal. Stage snapshots arriving late do not replay them.
            float gain = charge.stage == 1 ? flash : flash * .68F;
            chargeCross(buffers.getBuffer(LOCK), mouth, (.17F + .18F * gain) * view,
                    (r + 255) / 2, (g + 255) / 2, (b + 255) / 2, (int)(245 * gain));
        }
    }

    private static void chargeCross(VertexConsumer vertices, Matrix4f mouth, float size,
                                    int red, int green, int blue, int alpha) {
        quad(vertices, mouth, size, red, green, blue, alpha);
        quad(vertices, new Matrix4f(mouth).rotateX(Mth.HALF_PI), size, red, green, blue, alpha);
    }

    private static void drawIncomingLight(VertexConsumer vertices, Matrix4f body, Vector3f mouth,
                                          float age, int fullCharge, float progress) {
        // Scatter the sources around the player's feet and upper body in model space.
        // All streams end at the current sheath opening, even if the player moves.
        int streams = progress < 1.0F ? 12 : 5;
        for (int i = 0; i < streams; i++) {
            float delay = (i % 4) * 0.075F;
            float flow = progress < 1.0F
                    ? Mth.clamp((progress - delay) / (1.0F - delay), 0, 1)
                    : ((age - fullCharge) / 15.0F + i / (float) streams) % 1.0F;
            float opacity = BladeDrawPose.smooth(0, 0.13F, flow)
                    * (1 - BladeDrawPose.smooth(0.78F, 1, flow));
            if (opacity <= 0) continue;

            float angle = i * 2.399963F;
            float radius = (0.84F + (i % 4) * 0.22F) * (progress < 1.0F ? 1.0F : 0.68F);
            float height = i % 3 == 0 ? 0.06F : 0.42F + (i % 5) * 0.31F;
            Vector3f source = new Vector3f(radius * Mth.cos(angle), height, radius * Mth.sin(angle));
            Vector3f point = source.lerp(mouth, flow * flow).add(
                    -Mth.sin(angle) * 0.32F * Mth.sin(flow * Mth.PI),
                    0.26F * Mth.sin(flow * Mth.PI),
                    Mth.cos(angle) * 0.32F * Mth.sin(flow * Mth.PI));
            Vector3f direction = new Vector3f(mouth).sub(point).normalize();
            Quaternionf rotation = new Quaternionf().rotationTo(0, 1, 0, direction.x, direction.y, direction.z);
            Matrix4f streak = new Matrix4f(body).translate(point).rotate(rotation).scale(1, 2.6F, 1);
            boolean sunlit = i % 3 == 0;
            glow(vertices, streak, 0.046F, sunlit ? 255 : 165, 245, sunlit ? 154 : 196,
                    (int) (opacity * (progress < 1.0F ? 230 : 142)));
        }
    }

    private static void drawGlow(VertexConsumer vertices, Matrix4f mouth, float age,
                                 float progress, float flash, int color) {
        // The sheath retains the blade's own colour at the centre of the incoming light.
        int red = 110 + ((color >> 16) & 255) * 145 / 255;
        int green = 110 + ((color >> 8) & 255) * 145 / 255;
        int blue = 110 + (color & 255) * 145 / 255;
        float size = 0.042F + 0.077F * progress + 0.135F * flash;
        int alpha = (int) (95 + 82 * progress + 78 * flash);
        glow(vertices, mouth, size, red, green, blue, alpha);
        if (progress >= 1 && flash <= 0) return;
        for (int i = 0; i < 5; i++) {
            float angle = age * 0.42F + i * Mth.TWO_PI / 5.0F;
            float radius = 0.30F * (1 - progress) + 0.23F * flash;
            Matrix4f mote = new Matrix4f(mouth).translate(0.44F * radius + 0.01F,
                    radius * Mth.cos(angle), radius * Mth.sin(angle));
            glow(vertices, mote, 0.024F, red, green, blue, (int) (190 * Math.max(1 - progress, flash)));
        }
    }

    private static void glow(VertexConsumer vertices, Matrix4f matrix, float size,
                             int red, int green, int blue, int alpha) {
        quad(vertices, matrix, size, red, green, blue, alpha);
        quad(vertices, new Matrix4f(matrix).rotateY(Mth.HALF_PI), size, red, green, blue, alpha);
        quad(vertices, new Matrix4f(matrix).rotateX(Mth.HALF_PI), size, red, green, blue, alpha);
    }

    private static void quad(VertexConsumer vertices, Matrix4f matrix, float size,
                             int red, int green, int blue, int alpha) {
        Vector3f normal = matrix.transformDirection(0, 0, 1, new Vector3f()).normalize();
        vertex(vertices, matrix, normal, -size, -size, 0, 1, red, green, blue, alpha);
        vertex(vertices, matrix, normal, size, -size, 1, 1, red, green, blue, alpha);
        vertex(vertices, matrix, normal, size, size, 1, 0, red, green, blue, alpha);
        vertex(vertices, matrix, normal, -size, size, 0, 0, red, green, blue, alpha);
    }

    private static void vertex(VertexConsumer vertices, Matrix4f matrix, Vector3f normal, float x, float y,
                               float u, float v, int red, int green, int blue, int alpha) {
        vertices.vertex(matrix, x, y, 0).color(red, green, blue, alpha).uv(u, v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(LightTexture.FULL_BRIGHT)
                .normal(normal.x, normal.y, normal.z).endVertex();
    }
}
