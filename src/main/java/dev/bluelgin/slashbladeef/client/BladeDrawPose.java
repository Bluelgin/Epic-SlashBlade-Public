package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.combat.ESBladeMotions;
import dev.bluelgin.slashbladeef.combat.ESGroundMotions;
import dev.bluelgin.slashbladeef.combat.ESAirMotions;
import dev.bluelgin.slashbladeef.combat.ESNativeArtMotions;
import dev.bluelgin.slashbladeef.combat.ESCoreArtMotions;
import dev.bluelgin.slashbladeef.combat.ESBasicSwordMotions;
import dev.bluelgin.slashbladeef.combat.ESBranchMotions;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.client.renderer.model.BladeModelManager;
import mods.flammpfeil.slashblade.init.DefaultResources;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.AnimationPlayer;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/** Client-side alignment for Resharped models using its native OBJ convention. */
final class BladeDrawPose {
    static final float OBJ_SCALE = 1.0F / 128.0F;
    static final float SHEATHED_TIME = 0.45F;
    private static final float PALM_FROM_WRIST = 0.21F;
    private static final float SHEATH_YAW = (float) Math.toRadians(82);
    private static final float SHEATH_PITCH = (float) Math.toRadians(8);

    private BladeDrawPose() {}

    /** Returns whether the blade is in the sheath or still in the sheathing motion. */
    static boolean adjust(Matrix4f blade, Matrix4f sheath, LivingEntityPatch<?> patch,
                          OpenMatrix4f[] poses, ISlashBladeState state, float partialTicks,
                          boolean tachiFusion, boolean customSheathTransform) {
        if (!(patch instanceof PlayerPatch<?> player)) return false;
        var modelId = state.getModel().orElse(DefaultResources.resourceDefaultModel);
        var model = BladeModelManager.getInstance().getModel(modelId);
        var anchors = BladeModelCalibration.forModel(modelId, model);
        if (anchors == null || !anchors.hasSheath()) return false;

        if (!customSheathTransform) {
            if (!(patch.getArmature() instanceof HumanoidArmature armature)
                    || armature.handL.getId() >= poses.length || armature.torso.getId() >= poses.length) return false;
            float brace = tachiFusion ? ESTachiGripClient.braceWeight(player, partialTicks) : 0.0F;
            float pitch = ESNativeArtMotions.sheathPitch(player, partialTicks);
            if (pitch == 0) pitch = Math.max(0, ESGroundMotions.sheathPitch(player, partialTicks));
            orientSheath(sheath, armature, poses, anchors, brace, pitch);
        }

        float travel = anchors.travel(state.isBroken()) * OBJ_SCALE;
        // The confirmed new action owns the hands before any stale Tachi
        // insertion projection. Never create a sheath on a no-scabbard blade.
        float returnTime = returnAge(player, partialTicks);
        if (returnTime >= 0) {
            if (!tipFirstInsert(blade, sheath, anchors, state.isBroken(), returnTime))
                insert(blade, sheath, travel, returnTime);
            return true;
        }
        float artDraw = ESNativeArtMotions.drawAge(player, partialTicks);
        if (artDraw >= 0) {
            alignDraw(blade, sheath, travel, artDraw, 0, .055F, .095F);
            return false;
        }
        float drawTime = ESBasicSwordMotions.drawTime(player, partialTicks);
        if (drawTime < 0) drawTime = ESGroundMotions.drawTime(player, partialTicks);
        if (drawTime >= 0) {
            alignDraw(blade, sheath, travel, drawTime, 0, 0.034F, 0.08F);
            return false;
        }

        // EF plays scrap on the high composite layer. The previous Tachi
        // attack can still exist on the base layer while scrap owns the arms.
        // Run the fusion insertion before consulting these lower-layer motions.
        if (tachiFusion) {
            float projected = ESTachiSheathClient.insertionAge(player.getOriginal(), partialTicks);
            if (projected >= 0) {
                float nativeTime = timeAt(player, Animations.BIPED_UCHIGATANA_SCRAP, partialTicks);
                float scrapTime = nativeTime < 0 ? projected : Math.max(projected, nativeTime);
                if (scrapTime >= SHEATHED_TIME) {
                    // Both OBJ groups share the bind pose. Keep the exact final
                    // sheath matrix (including any addon offhand corrections).
                    blade.set(sheath);
                } else if (!tipFirstInsert(blade, sheath, anchors, state.isBroken(), scrapTime)) {
                    insert(blade, sheath, travel, scrapTime);
                }
                return true;
            }
        }

        if (ESBladeMotions.isPlaying(player) || ESCoreArtMotions.isPlaying(player)
                || ESBasicSwordMotions.isPlaying(player)
                || ESBranchMotions.isPlaying(player)) return false;

        if (!tachiFusion) {
            float time = timeAt(player, Animations.BIPED_UCHIGATANA_SCRAP, partialTicks);
            if (time >= 0) {
                if (!dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.saAxisInsert()
                        || !tipFirstInsert(blade, sheath, anchors, state.isBroken(), time)) {
                    insert(blade, sheath, travel, time);
                }
                return true;
            }
        }

        if (draw(blade, sheath, player, Animations.UCHIGATANA_SHEATHING_AUTO, partialTicks, travel, 0, 0.034F, 0.08F)
                || draw(blade, sheath, player, Animations.UCHIGATANA_SHEATHING_DASH, partialTicks, travel, 0.08F, 0.16F, 0.19F)
                || draw(blade, sheath, player, Animations.UCHIGATANA_SHEATH_AIR_SLASH, partialTicks, travel, 0.04F, 0.14F, 0.20F)
                || draw(blade, sheath, player, Animations.BATTOJUTSU, partialTicks, travel, 0.64F, 0.70F, 0.73F)
                || draw(blade, sheath, player, Animations.BATTOJUTSU_DASH, partialTicks, travel, 0.64F, 0.70F, 0.73F)) {
            return false;
        }

        if (!tachiFusion && ESBasicSwordMotions.isSheathed(player)) {
            blade.set(sheath);
            return true;
        }
        return false;
    }

    private static float returnAge(PlayerPatch<?> player, float partialTicks) {
        float art = ESNativeArtMotions.sheathAge(player, partialTicks);
        if (art >= 0) return art;
        float ground = ESGroundMotions.sheathAge(player, partialTicks);
        return ground >= 0 ? ground : ESAirMotions.sheathAge(player, partialTicks);
    }

    static float insertionTime(PlayerPatch<?> player, float partialTicks) {
        float returnTime = returnAge(player, partialTicks);
        if (returnTime >= 0) return Math.min(returnTime, SHEATHED_TIME);
        float time = timeAt(player, Animations.BIPED_UCHIGATANA_SCRAP, partialTicks);
        if (time >= 0) return Math.min(time, SHEATHED_TIME);
        return ESBasicSwordMotions.isSheathed(player) ? SHEATHED_TIME : 0;
    }

    static void insert(Matrix4f blade, Matrix4f sheath, float travel, float time) {
        // Approach the opening, then slide the tip down the same axis.
        if (time >= SHEATHED_TIME) {
            blade.set(sheath);
        } else {
            float blend = smooth(0.17F, 0.29F, time);
            float inserted = smooth(0.29F, SHEATHED_TIME, time);
            alignBlade(blade, sheath, travel * (1 - inserted), blend);
        }
    }

    private static final float AXIS_ENTRY = .29F;
    private static final float TIP_CLEARANCE = .055F;

    static float axisInsertionSlide(float travel, float clip) {
        return (travel + TIP_CLEARANCE) * (1 - smooth(AXIS_ENTRY, SHEATHED_TIME, clip));
    }

    /** Aim the measured tip outside the opening, then translate rigidly along the sheath. */
    static boolean tipFirstInsert(Matrix4f blade, Matrix4f sheath, BladeModelCalibration.Anchors a,
                                   boolean broken, float clip) {
        float travel = a.travel(broken) * OBJ_SCALE;
        if (!a.hasSheath() || !Float.isFinite(travel) || travel < .08F || travel > 2.6F) return false;
        if (clip <= .065F) return true;
        float slide = axisInsertionSlide(travel, clip);
        if (clip >= AXIS_ENTRY) {
            blade.set(sheath).translate(slide, 0, 0);
            return true;
        }
        float influence = smooth(.065F, AXIS_ENTRY, clip);
        // The calibrated mouth centre defines the tip axis until the final seated pose.
        Vector3f tip = new Vector3f((broken ? a.brokenTipX() : a.tipX()) * OBJ_SCALE,
                a.gripY() * OBJ_SCALE, a.gripZ() * OBJ_SCALE);
        Vector3f current = blade.transformPosition(tip, new Vector3f());
        Vector3f outside = new Matrix4f(sheath).translate(slide, 0, 0)
                .transformPosition(tip, new Vector3f());
        var rotation = blade.getNormalizedRotation(new Quaternionf())
                .slerp(sheath.getNormalizedRotation(new Quaternionf()), influence);
        Vector3f steeredTip = current.lerp(outside, influence);
        // Move in tip-space rather than rotating the whole blade around its grip.
        Vector3f origin = steeredTip.sub(rotation.transform(tip, new Vector3f()));
        blade.translationRotate(origin, rotation);
        return true;
    }

    static void orientSheath(Matrix4f sheath, HumanoidArmature armature,
                            OpenMatrix4f[] poses, BladeModelCalibration.Anchors anchors) {
        orientSheath(sheath, armature, poses, anchors, 0.0F, 0.0F);
    }

    private static void orientSheath(Matrix4f sheath, HumanoidArmature armature,
                                     OpenMatrix4f[] poses, BladeModelCalibration.Anchors anchors,
                                     float brace, float pitchOffset) {
        Matrix4f wrist = OpenMatrix4f.exportToMojangMatrix(poses[armature.handL.getId()]);
        Vector3f palm = wrist.transformPosition(0, PALM_FROM_WRIST, 0, new Vector3f());
        Matrix4f torso = OpenMatrix4f.exportToMojangMatrix(poses[armature.torso.getId()]);
        // The OBJ opening points along +X. The EF torso faces -Z, so turn the
        // opening forward with a slight lift and let the tail trail by the hip.
        Quaternionf rotation = torso.getNormalizedRotation(new Quaternionf());
        int pelvisIndex = armature.rootJoint.getId();
        if (brace > 0.0F && pelvisIndex >= 0 && pelvisIndex < poses.length && poses[pelvisIndex] != null) {
            // Follow the hip rather than the striking torso as the left hand braces.
            var pelvis = OpenMatrix4f.exportToMojangMatrix(poses[pelvisIndex]);
            rotation.slerp(pelvis.getNormalizedRotation(new Quaternionf()), brace);
        }
        rotation.rotateY(SHEATH_YAW).rotateZ(SHEATH_PITCH + pitchOffset);
        sheath.translationRotate(palm, rotation)
                .translate(-anchors.gripX() * OBJ_SCALE,
                        -anchors.gripY() * OBJ_SCALE, -anchors.gripZ() * OBJ_SCALE);
    }

    private static boolean draw(Matrix4f blade, Matrix4f sheath, PlayerPatch<?> player,
                                AssetAccessor<? extends StaticAnimation> animation, float partialTicks,
                                float travel, float start, float clear, float release) {
        float time = timeAt(player, animation, partialTicks);
        if (time < 0) return false;
        alignDraw(blade, sheath, travel, time, start, clear, release);
        return true;
    }

    private static void alignDraw(Matrix4f blade, Matrix4f sheath, float travel, float time,
                                  float start, float clear, float release) {
        if (time < release) {
            alignBlade(blade, sheath, travel * smooth(start, clear, time), 1 - smooth(clear, release, time));
        }
    }

    private static float timeAt(PlayerPatch<?> player, AssetAccessor<? extends StaticAnimation> animation,
                                float partialTicks) {
        AnimationPlayer playback = player.getAnimator().getPlayer(animation).orElse(null);
        if (playback == null) return -1;
        if (!playback.getRealAnimation().equals(animation)) return -1;
        if (!playback.getAnimation().equals(animation)) return 0;
        return Mth.lerp(partialTicks, playback.getPrevElapsedTime(), playback.getElapsedTime());
    }

    private static void alignBlade(Matrix4f blade, Matrix4f sheath, float slide, float weight) {
        if (weight <= 0) return;
        Matrix4f aligned = new Matrix4f(sheath).translate(slide, 0, 0);
        blend(blade, aligned, weight);
    }

    static void blend(Matrix4f blade, Matrix4f target, float weight) {
        Vector3f origin = blade.getTranslation(new Vector3f()).lerp(target.getTranslation(new Vector3f()), weight);
        Quaternionf rotation = blade.getNormalizedRotation(new Quaternionf())
                .slerp(target.getNormalizedRotation(new Quaternionf()), weight);
        blade.translationRotate(origin, rotation);
    }

    static float smooth(float start, float end, float time) {
        float fraction = Mth.clamp((time - start) / (end - start), 0, 1);
        return fraction * fraction * (3 - 2 * fraction);
    }
}
