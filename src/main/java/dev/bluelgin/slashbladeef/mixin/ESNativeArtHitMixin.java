package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ESArtsRuntime;
import dev.bluelgin.slashbladeef.combat.ESBasicSwordMotions;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import yesman.epicfight.api.animation.types.DynamicAnimation;
import yesman.epicfight.api.animation.property.AnimationProperty.AttackAnimationProperty;
import dev.bluelgin.slashbladeef.combat.ESBranchRuntime;
import dev.bluelgin.slashbladeef.combat.ESComboFallbackRuntime;
import dev.bluelgin.slashbladeef.combat.ESRapidSlashRuntime;
import dev.bluelgin.slashbladeef.combat.ESAnimationProfiles;
import dev.bluelgin.slashbladeef.combat.ESVisualSwingRuntime;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.EntityState;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.api.utils.AttackResult;
import yesman.epicfight.world.damagesource.EpicFightDamageSource;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

/**
 * During ES native special arts, EF's synchronized attack animation is visual
 * only; original Resharped SA entities/area effects own the damage. Do not
 * suppress sound, state, recovery or animation sync.
 */
@Mixin(value = AttackAnimation.class, remap = false)
public abstract class ESNativeArtHitMixin {
    @Inject(method = "getPlaySpeed", at = @At("RETURN"), cancellable = true)
    private void esb$tachiPreviewClock(LivingEntityPatch<?> patch, DynamicAnimation animation,
                                      CallbackInfoReturnable<Float> cir) {
        var attack = (AttackAnimation)(Object)this;
        if (!ESBasicSwordMotions.matchesTachiGroundAsset(patch, attack.getAccessor())) return;
        // Match the pinned TachiItem's unmodified main-hand rating:
        // player base 4.0 plus its -2.8 modifier. Keep EF's recipe/rounding,
        // without changing the held blade's actual attributes or other actions.
        float reference = 1.2F;
        float factor = attack.getProperty(AttackAnimationProperty.ATTACK_SPEED_FACTOR).orElse(1F);
        float raw = attack.getProperty(AttackAnimationProperty.BASIS_ATTACK_SPEED)
                .map(basis -> reference / basis).orElse(attack.getTotalTime() * reference);
        float stock = 1F + (Math.round(raw * 1000F) / 1000F - 1F) * factor;
        // Keep the finishing beat at native pace. Speed up only the first two
        // admitted assets, after EF rounding so the multiplier is exactly 1.08.
        var asset = attack.getAccessor();
        boolean quickLead = Animations.TACHI_AUTO1.equals(asset) || Animations.TACHI_AUTO2.equals(asset);
        cir.setReturnValue(quickLead ? stock * 1.08F : stock);
    }

    @Inject(method = "hurtCollidingEntities", at = @At("HEAD"), cancellable = true, remap = false)
    private void es$noDuplicateSpecialArtMelee(LivingEntityPatch<?> patch, float previous, float current,
            EntityState previousState, EntityState state, AttackAnimation.Phase phase, CallbackInfo ci) {
        if (ESRapidSlashRuntime.suppressCancelledBatto(patch, (AttackAnimation)(Object)this)
                || ESAnimationProfiles.isPreviewAnimation(patch.getOriginal(), (AttackAnimation)(Object)this)
                || ESArtsRuntime.suppressesEfHit(patch, ((AttackAnimation)(Object)this).getAccessor())
                || (ESComboFallbackRuntime.suppressesEfHit(patch.getOriginal(), (AttackAnimation)(Object)this)
                    && !ESBranchRuntime.ownsEfHit(patch, (AttackAnimation)(Object)this))) ci.cancel();
    }

    @WrapOperation(method = "hurtCollidingEntities", at = @At(value = "INVOKE",
            target = "Lyesman/epicfight/world/capabilities/entitypatch/LivingEntityPatch;attack(Lyesman/epicfight/world/damagesource/EpicFightDamageSource;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/InteractionHand;)Lyesman/epicfight/api/utils/AttackResult;"))
    private AttackResult es$verifyRapidDamage(LivingEntityPatch<?> patch, EpicFightDamageSource damage,
                                             Entity target, InteractionHand hand, Operation<AttackResult> original) {
        if (!ESRapidSlashRuntime.observesDashDamage(patch)) return original.call(patch, damage, target, hand);
        var attack = (AttackAnimation)(Object)this;
        return ESRapidSlashRuntime.verifyDashDamage(patch, attack, damage, attack.getTrueEntity(target), hand,
                () -> original.call(patch, damage, target, hand));
    }

    @Inject(method = "hurtCollidingEntities", at = @At("TAIL"), remap = false)
    private void es$advanceRapidOnRealEFHit(LivingEntityPatch<?> patch, float previous, float current,
            EntityState previousState, EntityState state, AttackAnimation.Phase phase, CallbackInfo ci) {
        ESVisualSwingRuntime.onAttackWindow(patch, (AttackAnimation)(Object)this);
        ESRapidSlashRuntime.onEfAttackWindow(patch);
        ESRapidSlashRuntime.onEfConfirmedHit(patch);
    }
}
