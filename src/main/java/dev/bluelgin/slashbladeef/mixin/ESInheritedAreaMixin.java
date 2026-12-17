package dev.bluelgin.slashbladeef.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.bluelgin.slashbladeef.combat.ability.defense.NativeAreaGuard;
import dev.bluelgin.slashbladeef.combat.ability.local.DriveOpeningCollision;
import net.minecraft.world.level.Level;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.function.Consumer;

@Mixin(value = AttackManager.class, remap = false)
public abstract class ESInheritedAreaMixin {
    @WrapOperation(method = "areaAttack(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;FZZZLjava/util/List;)Ljava/util/List;",
            at = @At(value = "INVOKE", target = "Lmods/flammpfeil/slashblade/util/TargetSelector;getTargettableEntitiesWithinAABB(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/LivingEntity;)Ljava/util/List;"),
            require = 1, allow = 1, remap = false)
    private static List<Entity> esb$horizontalOpeningCandidates(Level level, LivingEntity actor,
                                                               Operation<List<Entity>> original) {
        return DriveOpeningCollision.select(actor, () -> original.call(level, actor));
    }

    @WrapMethod(method = "areaAttack(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;FZZZLjava/util/List;)Ljava/util/List;",
            require = 1, allow = 1, remap = false)
    private static List<Entity> esb$physicalAreaFrame(LivingEntity actor, Consumer<LivingEntity> before,
                                                         float ratio, boolean force, boolean reset, boolean mute,
                                                         List<Entity> excluded, Operation<List<Entity>> original) {
        return NativeAreaGuard.physicalArea(actor, () -> original.call(actor, before, ratio, force, reset, mute, excluded));
    }

    @WrapOperation(method = "areaAttack(Lnet/minecraft/world/entity/LivingEntity;Ljava/util/function/Consumer;FZZZLjava/util/List;)Ljava/util/List;",
            at = @At(value = "INVOKE", target = "Lmods/flammpfeil/slashblade/util/AttackManager;doMeleeAttack(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/Entity;ZZF)V"),
            require = 1, allow = 1, remap = false)
    private static void esb$nativePhysicalAreaHit(LivingEntity actor, Entity victim, boolean force, boolean reset,
                                                  float ratio, Operation<Void> original) {
        NativeAreaGuard.meleeAttempt(actor, victim, () -> original.call(actor, victim, force, reset, ratio));
    }

    @WrapOperation(method = "areaAttack(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Consumer;DZZFLjava/util/List;)Ljava/util/List;",
            at = @At(value = "INVOKE", target = "Lmods/flammpfeil/slashblade/util/AttackManager;doAttackWith(Lnet/minecraft/world/damagesource/DamageSource;FLnet/minecraft/world/entity/Entity;ZZ)V"),
            require = 1, allow = 1, remap = false)
    private static void esb$nativeIndirectAreaHit(DamageSource source, float amount, Entity victim,
                                                   boolean force, boolean reset, Operation<Void> original,
                                                   Entity emitter, Consumer<LivingEntity> before, double reach,
                                                   boolean areaForce, boolean areaReset, float scale, List<Entity> excluded) {
        NativeAreaGuard.indirectAttempt(emitter, source, victim, () -> original.call(source, amount, victim, force, reset));
    }
}
