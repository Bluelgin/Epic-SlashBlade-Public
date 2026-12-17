package dev.bluelgin.slashbladeef.mixin;

import com.mojang.logging.LogUtils;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ESAirInputWindow;
import dev.bluelgin.slashbladeef.combat.ESAirMotions;
import dev.bluelgin.slashbladeef.combat.ESBasicSwordMotions;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import dev.bluelgin.slashbladeef.client.ESArtsKeyTicker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.client.KeyMapping;
import org.objectweb.asm.Opcodes;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import yesman.epicfight.client.events.engine.ControlEngine;
import yesman.epicfight.client.world.capabilites.entitypatch.player.LocalPlayerPatch;
import yesman.epicfight.skill.SkillSlot;
import yesman.epicfight.skill.SkillSlots;

@Mixin(value = ControlEngine.class, remap = false)
public abstract class ESBasicAttackInputMixin {
    @Shadow private LocalPlayer player;
    @Shadow private LocalPlayerPatch playerPatch;

    @Shadow private int reserveCounter;
    @Shadow private KeyMapping reservedKey;
    @Shadow private KeyMapping currentHoldingKey;
    @Shadow private SkillSlot reservedOrHoldingSkillSlot;
    @Shadow public abstract void releaseAllServedKeys();

    @Unique private ItemStack es$bufferedBlade;
    @Unique private boolean es$bufferedBranch;
    @Unique private ESAirInputWindow.Reservation es$a2Reservation;
    @Unique private static final Logger ES_A2_LOG = LogUtils.getLogger();
    @Unique private static final boolean ES_A2_TRACE = Boolean.getBoolean("esb.input.a2.trace");

    @Inject(method = "handleEpicFightKeyMappings", at = @At("HEAD"), remap = false)
    private void es$validateBufferedAttack(CallbackInfo ci) {
        ESArtsKeyTicker.syncBranchModifier();
        // Prune the earlier reservation before reading a genuinely new late press.
        es$pruneAirReservation();
        if (ESCoreMotionConfig.fullNativeActionsEnabled()) {
            es$bufferedBlade = null;
            return;
        }
        if (es$bufferedBlade == null) return;
        if (reservedOrHoldingSkillSlot != SkillSlots.BASIC_ATTACK) {
            es$bufferedBlade = null;
            return;
        }
        var mc = Minecraft.getInstance();
        if (player == null || mc.screen != null || !player.isAlive()
                || player.getMainHandItem() != es$bufferedBlade || !CombatOwnership.isManagedSword(player)
                || CombatOwnership.isGuardActive(playerPatch)
                || playerPatch.getEntityState().hurt() || playerPatch.isHoldingAny()
                || ESBasicSwordMotions.isTachiGround(playerPatch)
                || !ESBasicSwordMotions.isPlaying(playerPatch)
                || es$bufferedBranch != ESArtsKeyTicker.isBranchKeyDown()
) {
            es$bufferedBlade = null;
            releaseAllServedKeys();
        }
    }

    @Inject(method = "reserveKey(Lyesman/epicfight/skill/SkillSlot;Lnet/minecraft/client/KeyMapping;)V",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void es$limitEarlyBasicClick(SkillSlot slot, KeyMapping key, CallbackInfo ci) {
        if (player == null || !CombatOwnership.isManagedSword(player)) return;
        if (slot == SkillSlots.WEAPON_INNATE) ci.cancel();
        if (slot == SkillSlots.BASIC_ATTACK) {
            var frame = es$airA2Frame();
            if (frame != null) {
                if (!es$airInputAvailable() || frame.epoch() == 0
                        || !ESAirInputWindow.mayReserve(frame.age(), frame.recovery())
                        || es$a2Reservation != null || currentHoldingKey != null
                        || (reservedKey != null && reservedOrHoldingSkillSlot != SkillSlots.BASIC_ATTACK)) {
                    ci.cancel();
                    es$traceAir("not_reserved", frame);
                }
                return;
            }
        }
        if (slot != SkillSlots.BASIC_ATTACK || !ESCoreMotionConfig.basicSwordAChain()
                || ESBasicSwordMotions.isTachiGround(playerPatch)
                || !ESBasicSwordMotions.isPlaying(playerPatch)) return;
        int remaining = ESBasicSwordMotions.ticksToRecovery(playerPatch);
        if (remaining < 1 || remaining > ESBasicSwordMotions.inputBufferTicks() || es$bufferedBlade != null) ci.cancel();
    }

    @Inject(method = "reserveKey(Lyesman/epicfight/skill/SkillSlot;Lnet/minecraft/client/KeyMapping;)V",
            at = @At("RETURN"), remap = false)
    private void es$shortenBasicReservation(SkillSlot slot, KeyMapping key, CallbackInfo ci) {
        if (slot == SkillSlots.BASIC_ATTACK && key != null && key == reservedKey) {
            var frame = es$airA2Frame();
            if (frame != null && frame.epoch() > 0 && es$airInputAvailable()
                    && ESAirInputWindow.mayReserve(frame.age(), frame.recovery())) {
                // ControlEngine consumes a retry in this same call. Leave at
                // most the following two ticks for its normal EF readiness check.
                reserveCounter = ESAirInputWindow.RETRY_TICKS + 1;
                es$a2Reservation = new ESAirInputWindow.Reservation(player, player.level(), player.getMainHandItem(),
                        frame.playback(), key, new ESAirInputWindow.Epoch(frame.epoch(), player.tickCount, frame.age()));
                es$traceAir("reserved", frame);
                return;
            }
        }
        if (slot != SkillSlots.BASIC_ATTACK || player == null
                || !CombatOwnership.isManagedSword(player) || !ESCoreMotionConfig.basicSwordAChain()
                || ESBasicSwordMotions.isTachiGround(playerPatch)
                || !ESBasicSwordMotions.isPlaying(playerPatch)) return;
        reserveCounter = ESBasicSwordMotions.inputBufferTicks() + 1;
        es$bufferedBlade = player.getMainHandItem();
        es$bufferedBranch = ESArtsKeyTicker.isBranchKeyDown();
    }

    // The pinned EF method reads reservedKey exactly once: immediately before
    // issuing a retry, after this tick's other actions have taken their slots.
    @Inject(method = "handleEpicFightKeyMappings", at = @At(value = "FIELD",
            target = "Lyesman/epicfight/client/events/engine/ControlEngine;reservedKey:Lnet/minecraft/client/KeyMapping;",
            opcode = Opcodes.GETFIELD, remap = false), require = 1, allow = 1, remap = false)
    private void es$guardAirRetry(CallbackInfo ci) {
        es$pruneAirReservation();
    }

    @Unique
    private ESAirMotions.A2InputFrame es$airA2Frame() {
        return ESCoreMotionConfig.fullNativeActionsEnabled() && player != null
                && !player.onGround() && CombatOwnership.isManagedSword(player)
                ? ESAirMotions.a2InputFrame(playerPatch) : null;
    }

    @Unique
    private boolean es$airInputAvailable() {
        var mc = Minecraft.getInstance();
        return player != null && mc.player == player && player.isAlive() && !player.isSpectator()
                && !player.isPassenger() && mc.screen == null && !mc.isPaused() && mc.isWindowActive()
                && playerPatch != null && !playerPatch.isHoldingAny() && !CombatOwnership.isGuardActive(playerPatch)
                && !playerPatch.getEntityState().hurt() && !playerPatch.getEntityState().knockDown();
    }

    @Unique
    private void es$pruneAirReservation() {
        var reservation = es$a2Reservation;
        var frame = es$airA2Frame();
        boolean basicSlot = reservedOrHoldingSkillSlot == SkillSlots.BASIC_ATTACK;
        boolean holding = currentHoldingKey != null;
        if (reservation == null) {
            if (frame != null && basicSlot && !holding && reservedKey != null) {
                // A stock eight-tick request from a different action is not
                // a new A2 intent. It may not retry through the A2 -> B wait.
                es$clearReservedBasic();
                es$traceAir("discarded_inherited", frame);
            }
            return;
        }
        if (!reservation.owns(reservedKey, basicSlot, holding)) {
            es$a2Reservation = null; // An unrelated key owns the slot now.
            return;
        }
        if (frame != null && es$airInputAvailable()
                && reservation.matches(player, player.level(), player.getMainHandItem(), frame.playback(),
                        frame.epoch(), player.tickCount, frame.age())) return;
        es$clearReservedBasic();
        es$traceAir("expired", frame);
    }

    @Unique
    private void es$clearReservedBasic() {
        // Callers have confirmed a BASIC_ATTACK reservation, not an EF hold.
        // releaseAllServedKeys also clears shared holding state; do not call it here.
        reservedOrHoldingSkillSlot = null;
        reservedKey = null;
        reserveCounter = -1;
        es$a2Reservation = null;
    }

    @Unique
    private static void es$traceAir(String result, ESAirMotions.A2InputFrame frame) {
        if (ES_A2_TRACE) ES_A2_LOG.info("[ESB input] air_a2 {} epoch={} age={}", result,
                frame == null ? 0 : frame.epoch(), frame == null ? Float.NaN : frame.age());
    }
}

