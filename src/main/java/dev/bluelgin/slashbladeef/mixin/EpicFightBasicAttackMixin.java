package dev.bluelgin.slashbladeef.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.bluelgin.slashbladeef.combat.EpicSlashBladeComboRouter;
import dev.bluelgin.slashbladeef.combat.ESBladeSkills;
import dev.bluelgin.slashbladeef.combat.ESDamageAuditRuntime;
import net.minecraft.network.FriendlyByteBuf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.Animator;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.skill.BasicAttack;
import yesman.epicfight.skill.SkillContainer;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;
import yesman.epicfight.world.capabilities.item.CapabilityItem;

import java.util.List;

/**
 * The Combo preview must be NON-MUTATING until the EF basic attack passes
 * stamina/skill validation. Only the accepted EF animation commits Combo.
 * We do not replace EF damage, animation sync, or the skill implementation.
 */
@Mixin(value = BasicAttack.class, remap = false)
public abstract class EpicFightBasicAttackMixin {
    @Inject(method = "executeOnServer", at = @At("HEAD"), cancellable = true, remap = false)
    private void es$clearPriorPreview(SkillContainer container, FriendlyByteBuf args, CallbackInfo ci) {
        EpicSlashBladeComboRouter.discardPending();
        var player = container.getServerExecutor().getOriginal();
        if (EpicSlashBladeComboRouter.isTooEarly(player) || !EpicSlashBladeComboRouter.prepareNative(player)) {
            ci.cancel();
        }
    }

    @Inject(method = "executeOnServer", at = @At("RETURN"), remap = false)
    private void es$finishPreview(SkillContainer container, FriendlyByteBuf args, CallbackInfo ci) {
        EpicSlashBladeComboRouter.discardPending();
    }

    // Pinned EF BasicAttack 20.14.17 has a single AnimationAccessor local here.
    // A canceled/redirected BladeMotionEvent must not publish EF's old animation.
    @WrapOperation(method = "executeOnServer", at = @At(value = "INVOKE",
            target = "Lyesman/epicfight/skill/BasicAttack;checkConsumption(Lyesman/epicfight/skill/SkillContainer;ZZ)Z"),
            require = 1, allow = 1, remap = false)
    private boolean es$acceptNativeMotion(BasicAttack attack, SkillContainer container, boolean dash, boolean air,
            Operation<Boolean> original, @Local(ordinal = 0) AnimationAccessor<?> animation) {
        if (!original.call(attack, container, dash, air)) return false;
        var patch = container.getServerExecutor();
        return EpicSlashBladeComboRouter.confirmNative(patch.getOriginal(), patch, animation);
    }

    @Redirect(
            method = "executeOnServer",
            at = @At(value = "INVOKE",
                    target = "Lyesman/epicfight/world/capabilities/item/CapabilityItem;getAutoAttackMotion(Lyesman/epicfight/world/capabilities/entitypatch/player/PlayerPatch;)Ljava/util/List;",
                    remap = false),
            remap = false)
    private List<AnimationAccessor<? extends AttackAnimation>> es$previewSlashBladeCombo(
            CapabilityItem capability, PlayerPatch<?> playerPatch) {
        return EpicSlashBladeComboRouter.select(capability, playerPatch);
    }

    @Redirect(
            method = "executeOnServer",
            at = @At(value = "INVOKE",
                    target = "Lyesman/epicfight/api/animation/Animator;playAnimation(Lyesman/epicfight/api/asset/AssetAccessor;F)V",
                    remap = false),
            remap = false)
    private void es$commitOnlyAfterAcceptedAttack(Animator animator,
            AssetAccessor<? extends StaticAnimation> animation, float transition,
            SkillContainer container, FriendlyByteBuf args) {
        var patch = container.getServerExecutor();
        boolean audit = ESDamageAuditRuntime.isAuditing(patch.getOriginal());
        boolean sheathed = audit && ESBladeSkills.fusionSheathed(patch);
        EpicSlashBladeComboRouter.commitAccepted(patch.getOriginal(), patch, animation);
        animator.playAnimation(animation, transition);
        if (audit && animation.get() instanceof AttackAnimation attack) {
            ESDamageAuditRuntime.basicMotion(patch.getOriginal(), animation.registryName(), sheathed,
                    attack.getPlaySpeed(patch, attack));
        }
    }
}

