package dev.bluelgin.slashbladeef.client;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ESWeaponPresets;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationPlayer;
import yesman.epicfight.api.animation.Joint;
import yesman.epicfight.api.animation.LivingMotions;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.client.animation.ClientAnimator;
import yesman.epicfight.api.client.forgeevent.PrepareModelEvent;
import yesman.epicfight.api.utils.math.OpenMatrix4f;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.model.armature.HumanoidArmature;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;

/** Client pose adjustments; Epic Fight owns guard activation and resolution. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID,
        bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class ESGuardVisualClient {
    private ESGuardVisualClient() {}

    private static boolean playing(LivingEntityPatch<?> patch,
                                   AnimationAccessor<? extends StaticAnimation> animation) {
        AnimationPlayer player = patch.getAnimator().getPlayer(animation).orElse(null);
        return player != null && animation.equals(player.getRealAnimation());
    }

    /** Recognize a ready native pose/reaction, never a raw guard key or a guessed hit. */
    static boolean tachiGuardPresentation(PlayerPatch<?> player) {
        if (!ESWeaponPresets.usesTachiGuard(player) || !player.getOriginal().isAlive()
                || !(player.getAnimator() instanceof ClientAnimator animator)
                || playing(player, Animations.BIPED_COMMON_NEUTRALIZED)) return false;
        if (playing(player, Animations.LONGSWORD_GUARD_HIT)
                || playing(player, Animations.LONGSWORD_GUARD_ACTIVE_HIT1)
                || playing(player, Animations.LONGSWORD_GUARD_ACTIVE_HIT2)) return true;
        if (player.getEntityState().hurt()) return false;
        return playing(player, Animations.LONGSWORD_GUARD)
                || (CombatOwnership.isGuardActive(player)
                    && LivingMotions.BLOCK.equals(animator.currentCompositeMotion())
                    && Animations.LONGSWORD_GUARD.equals(animator.getCompositeLivingMotion(LivingMotions.BLOCK)));
    }

    @SubscribeEvent
    public static void prepareThirdPerson(PrepareModelEvent event) {
        var patch = event.getEntityPatch();
        prepareArm(patch, patch.getArmature().getPoseMatrices(), event.getPartialTicks(), false);
    }

    /** Updates the render matrices before the mesh and held-item layer draw. */
    public static void prepareArm(LivingEntityPatch<?> patch, OpenMatrix4f[] poses, float partialTicks,
                                  boolean firstPerson) {
        if (!(patch instanceof PlayerPatch<?> player) || !(patch.getArmature() instanceof HumanoidArmature armature)) return;
        if (!tachiGuardPresentation(player)) {
            ESArtsChargeClient.prepareArms(patch, poses, partialTicks, firstPerson);
            ESImpactFeedback.prepare(patch, poses, firstPerson);
        }
        ESTachiGripClient.prepare(player, armature, poses, partialTicks);
    }

    static void rotateBranch(OpenMatrix4f[] poses, Joint joint, Vector3f pivot, Quaternionf delta) {
        Matrix4f rotation = new Matrix4f().translation(pivot).rotate(delta).translate(-pivot.x, -pivot.y, -pivot.z);
        transformBranch(poses, joint, rotation);
    }

    static void transformBranch(OpenMatrix4f[] poses, Joint joint, Matrix4f transform) {
        poses[joint.getId()] = OpenMatrix4f.importFromMojangMatrix(matrix(poses, joint).mulLocal(transform));
        for (Joint child : joint.getSubJoints()) transformBranch(poses, child, transform);
    }

    private static Matrix4f matrix(OpenMatrix4f[] poses, Joint joint) {
        return OpenMatrix4f.exportToMojangMatrix(poses[joint.getId()]);
    }

    /** EF guard can take priority before the sheath animation has caught up. */
    static boolean useHeldBlade(LivingEntityPatch<?> patch, boolean sheathing) {
        return patch instanceof PlayerPatch<?> player && (tachiGuardPresentation(player)
                || (sheathing && CombatOwnership.isGuardActive(player)));
    }
}
