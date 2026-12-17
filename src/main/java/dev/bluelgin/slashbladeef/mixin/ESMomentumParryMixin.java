package dev.bluelgin.slashbladeef.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.bluelgin.slashbladeef.combat.MomentumScoring;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope;
import dev.bluelgin.slashbladeef.combat.ability.defense.ParryStaminaReceipt;
import org.spongepowered.asm.mixin.injection.Redirect;
import yesman.epicfight.skill.Skill;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import yesman.epicfight.skill.SkillContainer;
import yesman.epicfight.skill.guard.ParryingSkill;
import yesman.epicfight.world.capabilities.item.CapabilityItem;
import yesman.epicfight.world.entity.eventlistener.TakeDamageEvent;

@Mixin(value = ParryingSkill.class, remap = false)
abstract class ESMomentumParryMixin {
    // One synchronous EF guard call; a nested guard must never borrow the
    // outer attempt's authorization, even if a damage source is reused.
    @Unique private static final ThreadLocal<ParryStaminaReceipt> es$payment = new ThreadLocal<>();
    @Redirect(method="guard",at=@At(value="INVOKE",
            target="Lyesman/epicfight/world/capabilities/entitypatch/player/ServerPlayerPatch;consumeForSkill(Lyesman/epicfight/skill/Skill;Lyesman/epicfight/skill/Skill$Resource;F)Z"),remap=false)
    private boolean es$waveGuardCost(ServerPlayerPatch patch,Skill skill,Skill.Resource resource,float amount,
            SkillContainer container,CapabilityItem capability,TakeDamageEvent.Attack event,
            float knockback,float impact,boolean advanced){
        float requested=DefenseScope.guardCost(event.getDamageSource(),patch.getOriginal(),amount);
        boolean paid=patch.consumeForSkill(skill,resource,requested);
        DefenseScope.paymentResult(event.getDamageSource(),patch.getOriginal(),amount,requested,paid);
        var credit = es$payment.get();
        if (credit != null && resource == Skill.Resource.STAMINA) {
            credit.record(event, paid);
        }
        return paid;
    }

    @Redirect(method="guard",at=@At(value="INVOKE",
            target="Lyesman/epicfight/world/capabilities/entitypatch/player/ServerPlayerPatch;knockBackEntity(Lnet/minecraft/world/phys/Vec3;F)V"),remap=false)
    private void es$defenseKnockback(ServerPlayerPatch patch,net.minecraft.world.phys.Vec3 position,float strength,
            SkillContainer container,CapabilityItem capability,TakeDamageEvent.Attack event,
            float knockback,float impact,boolean advanced){
        patch.knockBackEntity(DefenseScope.guardKnockbackPosition(event.getDamageSource(),patch.getOriginal(),position),strength);
    }
    @Inject(method="getGuardMotion",at=@At("HEAD"),remap=false)
    private void es$defenseParryMotion(SkillContainer container,yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch<?> patch,
            CapabilityItem capability,yesman.epicfight.skill.guard.GuardSkill.BlockType type,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<?> cir){
        DefenseScope.guardMotion(patch.getOriginal(),type==yesman.epicfight.skill.guard.GuardSkill.BlockType.GUARD_BREAK);
    }

    @WrapMethod(method = "guard", require = 1, allow = 1, remap = false)
    private void es$rewardAuthorizedParry(SkillContainer container, CapabilityItem capability,
            TakeDamageEvent.Attack event, float knockback, float impact, boolean advanced, Operation<Void> original) {
        var previous = es$payment.get();
        var credit = new ParryStaminaReceipt(event);
        es$payment.set(credit);
        try {
            original.call(container, capability, event, knockback, impact, advanced);
            // Leave EF's parry/guard-break result intact. A genuinely authorized
            // zero-cost parry is valid; a denied stamina debit is not a reward.
            if ((!ESCoreMotionConfig.fullNativeActionsEnabled() || credit.isAuthorized())
                    && event.isCanceled() && event.isParried()
                    && container.getExecutor().getOriginal() instanceof ServerPlayer player) {
                MomentumScoring.parry(player, event.getDamageSource());
            }
        } finally {
            if (previous == null) es$payment.remove();
            else es$payment.set(previous);
        }
    }
}
