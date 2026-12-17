package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.injection.Redirect;
import yesman.epicfight.skill.Skill;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;
import yesman.epicfight.world.entity.eventlistener.TakeDamageEvent;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESArtsRuntime;
import dev.bluelgin.slashbladeef.combat.ESBladeSkills;
import dev.bluelgin.slashbladeef.combat.ESWeaponCategories;
import dev.bluelgin.slashbladeef.combat.ESWeaponPresets;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import yesman.epicfight.skill.SkillContainer;

import yesman.epicfight.skill.guard.GuardSkill;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;
import yesman.epicfight.world.capabilities.item.CapabilityItem;
import yesman.epicfight.world.capabilities.item.CapabilityItem.WeaponCategories;
import yesman.epicfight.world.capabilities.item.WeaponCategory;

import java.util.Map;
import java.util.function.BiFunction;

@Mixin(value = GuardSkill.class, remap = false)
abstract class ESGuardSkillMixin {
    // Exact pinned EF 8049910 callback and SRG invocation, no global DamageSource mutation.
    @Redirect(method="lambda$onInitiate$16(Lyesman/epicfight/skill/SkillContainer;Lyesman/epicfight/world/entity/eventlistener/TakeDamageEvent$Attack;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/damagesource/DamageSource;m_7270_()Lnet/minecraft/world/phys/Vec3;"),remap=false)
    private net.minecraft.world.phys.Vec3 es$waveGuardDirection(DamageSource source,SkillContainer container,TakeDamageEvent.Attack event){
        return DefenseScope.guardSourcePosition(source,event.getPlayerPatch().getOriginal());
    }
    @Inject(method="isBlockableSource",at=@At("HEAD"),cancellable=true,remap=false)
    private void es$allowManagedIndirectWave(DamageSource source,boolean advanced,CallbackInfoReturnable<Boolean> cir){
        if(DefenseScope.blockable(source))cir.setReturnValue(true);
    }
    @Inject(method="getGuardMotion",at=@At("HEAD"),remap=false)
    private void es$waveGuardType(SkillContainer container,PlayerPatch<?> patch,CapabilityItem capability,
            GuardSkill.BlockType type,CallbackInfoReturnable<?> cir){
        DefenseScope.guardMotion(patch.getOriginal(),type==GuardSkill.BlockType.GUARD_BREAK);
    }
    @Inject(method="dealEvent",at=@At("RETURN"),remap=false)
    private void es$confirmedWaveGuard(PlayerPatch<?> patch,TakeDamageEvent.Attack event,boolean advanced,CallbackInfo ci){
        if(event.isCanceled())DefenseScope.confirmed(event.getDamageSource(),patch.getOriginal(),event.isParried());
    }

    @Redirect(method="guard",at=@At(value="INVOKE",
            target="Lyesman/epicfight/world/capabilities/entitypatch/player/ServerPlayerPatch;consumeForSkill(Lyesman/epicfight/skill/Skill;Lyesman/epicfight/skill/Skill$Resource;F)Z"),remap=false)
    private boolean es$waveGuardCost(ServerPlayerPatch patch,Skill skill,Skill.Resource resource,float amount,
            SkillContainer container,CapabilityItem capability,TakeDamageEvent.Attack event,
            float knockback,float impact,boolean advanced){
        float requested=DefenseScope.guardCost(event.getDamageSource(),patch.getOriginal(),amount);
        boolean paid=patch.consumeForSkill(skill,resource,requested);
        DefenseScope.paymentResult(event.getDamageSource(),patch.getOriginal(),amount,requested,paid);
        return paid;
    }

    @Redirect(method="guard",at=@At(value="INVOKE",
            target="Lyesman/epicfight/world/capabilities/entitypatch/player/ServerPlayerPatch;knockBackEntity(Lnet/minecraft/world/phys/Vec3;F)V"),remap=false)
    private void es$defenseKnockback(ServerPlayerPatch patch,net.minecraft.world.phys.Vec3 position,float strength,
            SkillContainer container,CapabilityItem capability,TakeDamageEvent.Attack event,
            float knockback,float impact,boolean advanced){
        patch.knockBackEntity(DefenseScope.guardKnockbackPosition(event.getDamageSource(),patch.getOriginal(),position),strength);
    }

    @Inject(method = "isExecutableState", at = @At("HEAD"), cancellable = true)
    private void es$allowGuardOverOwnCharge(PlayerPatch<?> patch, CallbackInfoReturnable<Boolean> cir) {
        if (CombatOwnership.isManagedSword(patch.getOriginal()) && patch.isHoldingSkill(ESBladeSkills.SLASH_ART)) {
            cir.setReturnValue(patch.isEpicFightMode() && !patch.isInAir()
                    && !patch.getEntityState().hurt() && patch.getEntityState().canUseSkill());
        }
    }

    @Inject(method = "startHolding", at = @At("HEAD"))
    private void es$resetChargeBeforeGuard(SkillContainer guard, CallbackInfo ci) {
        var patch = guard.getExecutor();
        if (CombatOwnership.isManagedSword(patch.getOriginal()) && patch.isHoldingSkill(ESBladeSkills.SLASH_ART)) {
            if (patch.getOriginal() instanceof ServerPlayer player) ESArtsRuntime.cancelCharge(player, "guard");
            patch.resetHolding();
        }
    }

    @Inject(method = "startHolding", at = @At("RETURN"))
    private void es$leaveSheathOnGuard(SkillContainer guard, CallbackInfo ci) {
        var patch = guard.getExecutor();
        if (!guard.isActivated() || !(patch.getOriginal() instanceof ServerPlayer player)
                || !CombatOwnership.isManagedSword(player)) return;

        ESArtsRuntime.cancelCharge(player, "guard");
        if (player.getUseItem().getItem() instanceof ItemSlashBlade) player.stopUsingItem();

    }

    @Shadow @Final protected Map<WeaponCategory, BiFunction<CapabilityItem, PlayerPatch<?>, ?>> guardMotions;
    @Shadow @Final protected Map<WeaponCategory, BiFunction<CapabilityItem, PlayerPatch<?>, ?>> guardBreakMotions;
    @Shadow @Final protected Map<WeaponCategory, BiFunction<CapabilityItem, PlayerPatch<?>, ?>> advancedGuardMotions;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void es$includeSlashBlade(GuardSkill.Builder builder, CallbackInfo ci) {
        esb$includeMotion(guardMotions, true);
        esb$includeMotion(advancedGuardMotions, true);
        esb$includeMotion(guardBreakMotions, false);
    }

    private static void esb$includeMotion(Map<WeaponCategory, BiFunction<CapabilityItem, PlayerPatch<?>, ?>> motions,
                                          boolean canUseTachi) {
        var uchigatana = motions.get(WeaponCategories.UCHIGATANA);
        if (uchigatana == null) return;
        var tachi = canUseTachi ? motions.get(WeaponCategories.TACHI) : null;
        if (tachi == null) {
            motions.putIfAbsent(ESWeaponCategories.SLASHBLADE, uchigatana);
            return;
        }
        motions.putIfAbsent(ESWeaponCategories.SLASHBLADE, (capability, patch) -> {
            Object original = uchigatana.apply(capability, patch);
            // EF probes this same callback for availability, including in
            // Impact Guard. Preserve the old null/non-null contract exactly.
            if (original == null || !ESWeaponPresets.owns(capability)
                    || !ESWeaponPresets.usesTachiGuard(patch)) return original;
            // The Parrying subclass still owns its counter and chooses a
            // variant from the original TACHI list. No gameplay interception.
            Object presentation = tachi.apply(capability, patch);
            return presentation == null ? original : presentation;
        });
    }
}
