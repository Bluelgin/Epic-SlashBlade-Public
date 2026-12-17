package dev.bluelgin.slashbladeef.mixin;

import dev.bluelgin.slashbladeef.combat.MomentumSummonedSwords;
import dev.bluelgin.slashbladeef.combat.MomentumSummonedSwords.Kind;
import mods.flammpfeil.slashblade.ability.SummonedSwordArts;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.common.util.NonNullConsumer;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordRuntime;
import mods.flammpfeil.slashblade.entity.EntitySpiralSwords;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SummonedSwordArts.class, remap = false)
abstract class ESSummonedSwordCostMixin {
    // Verified against the pinned Resharped JAR. Each is the execution body
    // after native condition checks and immediately around native payment/spawn.
    private static final String BASIC = "lambda$onInputChange$7";
    private static final String SPIRAL = "lambda$performSpiralSwords$17";
    private static final String STORM = "lambda$performStormSwords$20";
    private static final String BLISTERING = "lambda$performBlisteringSwords$23";
    private static final String HEAVY_RAIN = "lambda$performHeavyRains$26";

    @Inject(method = "onInputChange", at = @At("HEAD"))
    private void es$basic(InputCommandEvent event, CallbackInfo ci) {
        MomentumSummonedSwords.beginInput(event);
    }

    @Inject(method = "performSpiralSwords", at = @At("HEAD"), cancellable = true)
    private void es$spiral(int power, Long press, LivingEntity entity, CallbackInfo ci) {
        if (!MomentumSummonedSwords.beginSpecial(entity, press, Kind.SPIRAL)) ci.cancel();
    }

    @Inject(method = "performStormSwords", at = @At("HEAD"), cancellable = true)
    private void es$storm(int power, Long press, LivingEntity entity, CallbackInfo ci) {
        if (!MomentumSummonedSwords.beginSpecial(entity, press, Kind.STORM)) ci.cancel();
    }

    @Inject(method = "performBlisteringSwords", at = @At("HEAD"), cancellable = true)
    private void es$blistering(int power, Long press, LivingEntity entity, long now, CallbackInfo ci) {
        if (!MomentumSummonedSwords.beginSpecial(entity, press, Kind.BLISTERING)) ci.cancel();
    }

    @Inject(method = "performHeavyRains", at = @At("HEAD"), cancellable = true)
    private void es$heavyRain(int power, Long press, LivingEntity entity, long now, CallbackInfo ci) {
        if (!MomentumSummonedSwords.beginSpecial(entity, press, Kind.HEAVY_RAIN)) ci.cancel();
    }

    // Only the actual native blade capability callback is transaction-scoped.
    // onInputChange ordinal0 is the scheduler/input capability, ordinal1 the
    // real basic emission. Each special has exactly one emission ifPresent.
    @Redirect(method="onInputChange",at=@At(value="INVOKE",
            target="Lnet/minecraftforge/common/util/LazyOptional;ifPresent(Lnet/minecraftforge/common/util/NonNullConsumer;)V",ordinal=1),remap=false)
    private void esb$basicTransaction(LazyOptional<ISlashBladeState> optional,NonNullConsumer<ISlashBladeState> action,InputCommandEvent event){
        MomentumSummonedSwords.withCast(event.getEntity(),Kind.BASIC,()->optional.ifPresent(action));
    }
    @Redirect(method="performSpiralSwords",at=@At(value="INVOKE",
            target="Lnet/minecraftforge/common/util/LazyOptional;ifPresent(Lnet/minecraftforge/common/util/NonNullConsumer;)V"),remap=false)
    private void esb$spiralTransaction(LazyOptional<ISlashBladeState> optional,NonNullConsumer<ISlashBladeState> action,
            int power,Long press,LivingEntity owner){
        MomentumSummonedSwords.withCast(owner,Kind.SPIRAL,()->optional.ifPresent(action));
    }
    @Redirect(method="performStormSwords",at=@At(value="INVOKE",
            target="Lnet/minecraftforge/common/util/LazyOptional;ifPresent(Lnet/minecraftforge/common/util/NonNullConsumer;)V"),remap=false)
    private void esb$stormTransaction(LazyOptional<ISlashBladeState> optional,NonNullConsumer<ISlashBladeState> action,
            int power,Long press,LivingEntity owner){
        MomentumSummonedSwords.withCast(owner,Kind.STORM,()->optional.ifPresent(action));
    }
    @Redirect(method="performBlisteringSwords",at=@At(value="INVOKE",
            target="Lnet/minecraftforge/common/util/LazyOptional;ifPresent(Lnet/minecraftforge/common/util/NonNullConsumer;)V"),remap=false)
    private void esb$blisteringTransaction(LazyOptional<ISlashBladeState> optional,NonNullConsumer<ISlashBladeState> action,
            int power,Long press,LivingEntity owner,long now){
        MomentumSummonedSwords.withCast(owner,Kind.BLISTERING,()->optional.ifPresent(action));
    }
    @Redirect(method="performHeavyRains",at=@At(value="INVOKE",
            target="Lnet/minecraftforge/common/util/LazyOptional;ifPresent(Lnet/minecraftforge/common/util/NonNullConsumer;)V"),remap=false)
    private void esb$rainTransaction(LazyOptional<ISlashBladeState> optional,NonNullConsumer<ISlashBladeState> action,
            int power,Long press,LivingEntity owner,long now){
        MomentumSummonedSwords.withCast(owner,Kind.HEAVY_RAIN,()->optional.ifPresent(action));
    }
    // Explicit finite rings are a separate caller-owned cast; native M input
    // must not release them or interpret them as an existing paid ring.
    @Inject(method={"lambda$performSpiralSwords$13","lambda$performSpiralSwords$14"},at=@At("HEAD"),cancellable=true,remap=false)
    private static void esb$separateRing(Entity entity,CallbackInfoReturnable<Boolean> cir){
        if(entity instanceof EntitySpiralSwords ring&&SwordRuntime.ownsFiniteStandby(ring))cir.setReturnValue(false);
    }

    // The pinned JAR compiles the normal and Heavy Rain callbacks as instance
    // lambdas, and the other three as static lambdas. Mixin checks both forms.
    @Redirect(method = {BASIC, HEAVY_RAIN}, at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;getTargetEntity(Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/entity/Entity;"))
    private Entity es$instanceTarget(ISlashBladeState state, Level level) {
        return es$target(state, level);
    }

    @Redirect(method = STORM, at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;getTargetEntity(Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/entity/Entity;"))
    private static Entity es$target(ISlashBladeState state, Level level) {
        return MomentumSummonedSwords.target(state.getTargetEntity(level));
    }

    @Redirect(method = {BASIC, HEAVY_RAIN}, at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;getProudSoulCount()I"))
    private int es$instanceBalance(ISlashBladeState state) {
        return es$balance(state);
    }

    @Redirect(method = {SPIRAL, STORM, BLISTERING}, at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;getProudSoulCount()I"))
    private static int es$balance(ISlashBladeState state) {
        return MomentumSummonedSwords.substituteBalance(state.getProudSoulCount());
    }

    @Redirect(method = {BASIC, HEAVY_RAIN}, at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;setProudSoulCount(I)V"))
    private void es$instanceCost(ISlashBladeState state, int remaining) {
        es$cost(state, remaining);
    }

    @Redirect(method = {SPIRAL, STORM, BLISTERING}, at = @At(value = "INVOKE",
            target = "Lmods/flammpfeil/slashblade/capability/slashblade/ISlashBladeState;setProudSoulCount(I)V"))
    private static void es$cost(ISlashBladeState state, int remaining) {
        if (!MomentumSummonedSwords.replacesSoulCost()) state.setProudSoulCount(remaining);
    }

    @Redirect(method = {BASIC, HEAVY_RAIN}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean es$instanceSpawn(Level level, Entity sword) {
        return es$spawn(level, sword);
    }

    @Redirect(method = {SPIRAL, STORM, BLISTERING}, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"))
    private static boolean es$spawn(Level level, Entity sword) {
        boolean added = level.addFreshEntity(sword);
        if (added) MomentumSummonedSwords.spawned(sword);
        else if (MomentumSummonedSwords.replacesSoulCost()) sword.stopRiding();
        return added;
    }
}
