package dev.bluelgin.slashbladeef.combat.ability;

import dev.bluelgin.slashbladeef.api.v1.NativeArts;
import dev.bluelgin.slashbladeef.combat.ESArtsRuntime;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutEmission;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutSpec;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordEmission;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordSpec;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveDefinition;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveEmission;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.util.KnockBacks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;

/** Internal adapter; only classes under api.v1 are the supported surface. */
public final class AddonArtsBridge {
    private AddonArtsBridge() {}

    public static NativeArts.Submission submit(ServerPlayer player, NativeArts.Plan plan) {
        if (player == null || plan == null) return NativeArts.Submission.REJECTED;
        var level = player.serverLevel();
        if (!level.getServer().isSameThread()) return NativeArts.Submission.NO_NATIVE_CAST;
        if (!ESCoreMotionConfig.addonApi()) return NativeArts.Submission.DISABLED;
        var cast = CastScope.current();
        if (cast == null || ESArtsRuntime.selectingContext(player) != cast
                || CastScope.currentAction() != null || cast.superArt()
                || cast.origin() != CastContext.Origin.ACTIVE_SELECTION
                || cast.resourcePolicy() != CastContext.ResourcePolicy.CALLER_OWNS_COST
                || !cast.owner().equals(player.getUUID())
                || !cast.dimension().equals(level.dimension().location())
                || level.getServer().getPlayerList().getPlayer(cast.owner()) != player)
            return NativeArts.Submission.NO_NATIVE_CAST;

        var steps = new ArrayList<AbilitySequence.Step>(plan.steps().size());
        for (var step : plan.steps()) {
            var effect = step.effect();
            AbilityRequest<?> request;
            if (effect instanceof NativeArts.Wave wave) {
                if (!ESCoreMotionConfig.reconstructDrive()) return NativeArts.Submission.DISABLED;
                request = new AbilityRequest<>(WaveEmission.TYPE, new WaveEmission.Spec(
                        WaveDefinition.DEFAULT, 0, 0, wave.lifetime(), Vec3.ZERO, wave.critical(),
                        wave.ratio(), KnockBacks.cancel, wave.speed(), wave.width(), 0, false, null));
            } else if (effect instanceof NativeArts.SpatialCut cut) {
                if (!ESCoreMotionConfig.reconstructCut()) return NativeArts.Submission.DISABLED;
                request = new AbilityRequest<>(CutEmission.TYPE,
                        new CutSpec(cut.just() ? CutSpec.Variant.JUST : CutSpec.Variant.NORMAL));
            } else if (effect instanceof NativeArts.PhantomSword sword) {
                if (!ESCoreMotionConfig.reconstructSummoned()) return NativeArts.Submission.DISABLED;
                Vec3 facing = player.getViewVector(1f);
                double norm = facing.lengthSqr();
                if (!Double.isFinite(norm) || norm < 1e-8) return NativeArts.Submission.REJECTED;
                request = new AbilityRequest<>(SwordEmission.TYPE, SwordSpec.basic(Vec3.ZERO,
                        facing, sword.speed(), sword.damage(), null));
            } else {
                return NativeArts.Submission.REJECTED;
            }
            steps.add(new AbilitySequence.Step(step.delay(), request));
        }
        var result = AbilitySequence.queueAddon(level, cast, new AbilitySequence.Plan(steps), ESCoreMotionConfig::addonApi);
        if (result.status() == AbilityDispatcher.Status.QUEUED) return NativeArts.Submission.QUEUED;
        return switch (result.reason()) {
            case "addon_requires_native_cast" -> NativeArts.Submission.NO_NATIVE_CAST;
            case "addon_already_queued" -> NativeArts.Submission.ALREADY_QUEUED;
            default -> NativeArts.Submission.REJECTED;
        };
    }
}
