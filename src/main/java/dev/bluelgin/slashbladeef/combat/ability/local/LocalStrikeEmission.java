package dev.bluelgin.slashbladeef.combat.ability.local;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ESComboPhaseRuntime;
import dev.bluelgin.slashbladeef.combat.ability.*;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.slasharts.SakuraEnd;
import mods.flammpfeil.slashblade.util.AttackManager;
import mods.flammpfeil.slashblade.util.KnockBacks;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Explicit opt-in local strikes. No second attack, retry, resource debit or movement. */
public final class LocalStrikeEmission {
    public static final AbilityType<LocalStrikeSpec.Arc> ARC = type("emit_local_arc", LocalStrikeSpec.Arc.class);
    public static final AbilityType<LocalStrikeSpec.Area> AREA = type("emit_local_area", LocalStrikeSpec.Area.class);
    private LocalStrikeEmission() {}

    private static <P> AbilityType<P> type(String path, Class<P> payload) {
        return new AbilityType<>(new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, path), payload);
    }

    private static ServerPlayer owner(ServerLevel level, CastContext cast) {
        return level.getServer().getPlayerList().getPlayer(cast.owner());
    }

    private interface NativeCall<P> {
        void run(ServerLevel level, ServerPlayer owner, P spec);
    }

    private static <P> void register(AbilityType<P> type, NativeCall<P> call) {
        AbilityDispatcher.register(type, new AbilityExecutor<P>() {
            @Override public Decision preflight(ServerLevel level, CastContext cast, P spec) {
                if (!ESCoreMotionConfig.reconstructLocalStrike()) return Decision.UNSUPPORTED;
                var player = owner(level, cast);
                if (!LocalStrikeRuntime.managed(level, player)) return Decision.REJECT;
                // A direct area must not fall into the existing EF-owned aerial cleave path.
                if (type.equals(AREA) && ESComboPhaseRuntime.isAerialCleave(player)) return Decision.REJECT;
                BlockPos at = player.blockPosition();
                return !level.isOutsideBuildHeight(at) && level.getWorldBorder().isWithinBounds(at)
                        && level.hasChunkAt(at) ? Decision.ACCEPT : Decision.REJECT;
            }
            @Override public ActionLedger.Authority authority() { return ActionLedger.Authority.NATIVE; }
            @Override public void execute(ServerLevel level, AbilityAction action, P spec) {
                call.run(level, owner(level, action.cast()), spec);
            }
        });
    }

    public static void register() {
        register(ARC, (level, player, spec) -> {
            var effect = SakuraEnd.doSlash(player, spec.roll(), Vec3.ZERO, false, false, spec.ratio());
            // The native factory can return a constructed entity even if admission was canceled.
            if (effect == null || level.getEntity(effect.getUUID()) != effect)
                throw new IllegalStateException("native local arc not admitted; no retry");
        });
        register(AREA, (level, player, spec) -> LocalStrikeRuntime.aroundDirect(player, LocalStrikeRuntime.Family.TYPED_AREA,
                () -> AttackManager.areaAttack(player, KnockBacks.cancel.action, spec.ratio(), false, false, true)));
    }
}
