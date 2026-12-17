package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.ability.cut.CutCollision;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutDefense;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope;
import dev.bluelgin.slashbladeef.combat.ability.defense.NativeAreaGuard;
import dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeDefense;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import java.util.function.Consumer;

/** Pinned 8090912: doAttackWith -> doManagedAttack -> lambda$doAttackWith$2
 * -> Entity.hurt. No extra hurt, no global LivingHurt cancellation. */
@Mixin(value=AttackManager.class,remap=false)
public abstract class ESCutDefenseMixin {
    @WrapOperation(method="areaAttack(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Consumer;DZZFLjava/util/List;)Ljava/util/List;",
            at=@At(value="INVOKE",target="Lmods/flammpfeil/slashblade/util/TargetSelector;getTargettableEntitiesWithinAABB(Lnet/minecraft/world/level/Level;DLnet/minecraft/world/entity/Entity;)Ljava/util/List;"),
            require=1,allow=1,remap=false)
    private static List<Entity> esb$cutCandidates(Level level,double reach,Entity direct,Operation<List<Entity>> original){
        return CutCollision.select(direct,()->original.call(level,reach,direct));
    }

    @WrapOperation(method="doAttackWith(Lnet/minecraft/world/damagesource/DamageSource;FLnet/minecraft/world/entity/Entity;ZZ)V",
            at=@At(value="INVOKE",target="Lmods/flammpfeil/slashblade/util/AttackManager;doManagedAttack(Ljava/util/function/Consumer;Lnet/minecraft/world/entity/Entity;ZZ)V"),require=1,allow=1,remap=false)
    private static void esb$managedCutAttack(Consumer<Entity> attack,Entity target,boolean force,boolean reset,
            Operation<Void> originalCall, DamageSource source,float amount,Entity originalTarget,boolean originalForce,boolean originalReset){
        Runnable original = () -> originalCall.call(attack,target,force,reset);
        boolean inherited = NativeAreaGuard.claimIndirect(source, target);
        if (CutDefense.origin(source, target) != null) CutDefense.around(source, target, original);
        else if (!LocalStrikeDefense.aroundIndirect(source, target, amount, original)) {
            if (inherited) NativeAreaGuard.aroundClaimedIndirect(source, target, amount, original);
            else DefenseScope.withoutScope(original);
        }
    }
    @WrapOperation(method="lambda$doAttackWith$2(Lnet/minecraft/world/damagesource/DamageSource;FLnet/minecraft/world/entity/Entity;)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/Entity;m_6469_(Lnet/minecraft/world/damagesource/DamageSource;F)Z"),require=1,allow=1,remap=false)
    private static boolean esb$actualCutHurt(Entity target,DamageSource source,float amount,Operation<Boolean> original){
        boolean accepted=original.call(target,source,amount);
        DefenseScope.hurtResult(source,target,accepted);
        return accepted;
    }
}
