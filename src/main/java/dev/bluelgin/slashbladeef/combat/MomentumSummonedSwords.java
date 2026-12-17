package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.BladeMomentumConfig;
import dev.bluelgin.slashbladeef.combat.ability.CastScope;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordRuntime;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import mods.flammpfeil.slashblade.entity.EntitySpiralSwords;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.item.SwordType;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.IntSupplier;

@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MomentumSummonedSwords {
    // At zero standby upkeep the paid ring is still finite; launched swords
    // are already effects of the original cast and keep their own lifetime.
    private static final int SPIRAL_STANDBY_TICKS = 200;
    private static final int SPIRAL_UPKEEP_INTERVAL_TICKS = 20;
    // A paid cast includes time to use the same gesture again to launch,
    // even when a full skill-point bank has cleared the progress meter.
    private static final int PAID_SPIRAL_INCLUDED_TICKS = 60;
    private static final String MANAGED_SPIRAL = "sb_ef_bridge:paid_spiral";
    private static final Map<ServerPlayer, Press> PRESSES = new HashMap<>();
    private static final Map<ServerPlayer, Spiral> SPIRALS = new HashMap<>();
    private static final Map<ServerPlayer, Batch> LAST_BATCH = new HashMap<>();
    private record Batch(Kind kind, String paymentUnit, int requested, boolean attempted,
                         boolean committed, int spawned, double before, double after,
                         int pointsBefore, int pointsAfter) {}
    private static final ThreadLocal<Cast> CAST = new ThreadLocal<>();

    public enum Kind {
        BASIC(BladeMomentumConfig.POINT_SUMMONED::get), SPIRAL(BladeMomentumConfig.POINT_SPIRAL::get),
        STORM(BladeMomentumConfig.POINT_STORM::get), BLISTERING(BladeMomentumConfig.POINT_BLISTERING::get),
        HEAVY_RAIN(BladeMomentumConfig.POINT_HEAVY_RAIN::get);

        final IntSupplier cost;

        Kind(IntSupplier cost) { this.cost = cost; }
    }

    private record Press(long time, long until, ItemStack blade, boolean managed) {}

    private static final class Spiral {
        final Set<EntitySpiralSwords> swords = new LinkedHashSet<>();
        long nextPayment;
        final long expiry;
        final ItemStack blade;
        final net.minecraft.world.level.Level level;

        Spiral(ServerPlayer player, boolean paid) {
            long now = BladeMomentum.clock(player);
            nextPayment = now + (paid ? PAID_SPIRAL_INCLUDED_TICKS : SPIRAL_UPKEEP_INTERVAL_TICKS);
            expiry = now + SPIRAL_STANDBY_TICKS;
            blade = player.getMainHandItem();
            level = player.level();
        }
    }

    private static final class Cast {
        final ServerPlayer player;
        final Kind kind;
        BladeMomentum.Payment payment;
        boolean attempted,committed;
        int requested,spawned;
        final double before;
        final int pointsBefore;
        dev.bluelgin.slashbladeef.combat.ability.CastContext swordCast;
        int swordIndex;

        Cast(ServerPlayer player, Kind kind) {
            this.player = player;
            this.kind = kind;
            this.before = BladeMomentum.current(player);
            this.pointsBefore = BladeMomentum.currentPoints(player);
        }
    }

    private MomentumSummonedSwords() {}

    public static void beginInput(InputCommandEvent event) {
        ServerPlayer player = event.getEntity();
        if (event.getCurrent().contains(InputCommand.M_DOWN) && !event.getOld().contains(InputCommand.M_DOWN)) {
            boolean managed = CombatOwnership.isManagedSword(player);
            PRESSES.put(player, new Press(event.getState().getLastPressTime(InputCommand.M_DOWN),
                    BladeMomentum.clock(player) + 20, player.getMainHandItem(), managed));
        }
    }

    /** Return false for deferred callbacks started under a different ownership or weapon. */
    public static boolean beginSpecial(LivingEntity entity, Long time, Kind kind) {
        if (!(entity instanceof ServerPlayer player)) return true;
        if (!player.isAlive()) return false;
        Press press = PRESSES.get(player);
        boolean managed = CombatOwnership.isManagedSword(player);
        if (press == null) return !managed;
        if (press.time() != time || press.managed() != managed) return false;
        if (!managed) return true;
        if (BladeMomentum.clock(player) > press.until()
                || press.blade() != player.getMainHandItem()
                || !validBlade(player, press.blade())) return false;
        if (kind == Kind.SPIRAL) {
            // The native release branch precedes the capability callback, so
            // dismiss expired/foreign riders here as well as on the player tick.
            removeUnpaidStandby(player);
            Spiral spiral = SPIRALS.get(player);
            if (spiral != null && !ownsStandby(player, spiral, BladeMomentum.clock(player))) clearSpiral(player);
        }
        // Resharped's heavy rain and blistering tests overlap for back presses
        // 21–29 ticks ago. In EF mode a directional input selects one special.
        if (kind == Kind.BLISTERING && player.getCapability(CapabilityInputState.INPUT_STATE)
                .map(input -> input.getLastPressTime(InputCommand.BACK) + 30 > player.level().getGameTime())
                .orElse(false)) return false;
        return true;
    }

    private static boolean validBlade(ServerPlayer player, ItemStack blade) {
        return player.isAlive() && blade.getEnchantmentLevel(Enchantments.POWER_ARROWS) > 0
                && SwordType.from(blade).contains(SwordType.BEWITCHED)
                && blade.getCapability(ItemSlashBlade.BLADESTATE)
                        .map(state -> !state.isBroken() && !state.isSealed()).orElse(false);
    }

    /** Native routines reach this only after passing their own input and target checks. */
    public static int substituteBalance(int original) {
        Cast cast = CAST.get();
        if (cast == null) return original;
        if (!cast.attempted) {
            cast.attempted = true;
            cast.requested = cast.kind.cost.getAsInt();
            cast.payment = cast.kind == Kind.BASIC
                    ? BladeMomentum.reserve(cast.player, cast.requested)
                    : BladeMomentum.reservePoints(cast.player, cast.requested);
        }
        // Native compares its own nonnegative cost before calling the setter.
        return cast.payment == null ? -1 : Integer.MAX_VALUE;
    }

    public static Entity target(Entity nativeTarget) {
        Cast cast = CAST.get();
        if (cast == null) return nativeTarget;
        var patch = EpicFightCapabilities.getPlayerPatch(cast.player);
        if (patch == null) return nativeTarget;
        LivingEntity lock = patch.getTarget();
        return lock != null && lock.isAlive() && lock.level() == cast.player.level()
                && !lock.isAlliedTo(cast.player) ? lock : nativeTarget;
    }

    public static boolean replacesSoulCost() {
        return CAST.get() != null;
    }

    public static void spawned(Entity entity) {
        Cast cast = CAST.get();
        if (cast == null || cast.payment == null || !(entity instanceof EntityAbstractSummonedSword sword)
                || sword.getOwner() != cast.player) return;
        if(!cast.committed){cast.payment.commit();cast.committed=true;}
        cast.spawned++;
        if(dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.reconstructSummoned()){
            if(cast.swordCast==null)cast.swordCast=dev.bluelgin.slashbladeef.combat.ability.CastContext.active(cast.player,0,null,0,false);
            dev.bluelgin.slashbladeef.combat.ability.sword.SwordRuntime.paid(sword,cast.swordCast,cast.swordIndex++);
        }
        if (cast.kind == Kind.SPIRAL && sword instanceof EntitySpiralSwords spiral) {
            spiral.addTag(MANAGED_SPIRAL);
            SPIRALS.computeIfAbsent(cast.player, player -> new Spiral(player, cast.requested > 0)).swords.add(spiral);
        }
    }

    /** The exact native capability callback owns one transaction; unrelated
     * nested callbacks are masked and exceptions always close the reservation. */
    public static void withCast(LivingEntity entity,Kind kind,Runnable callback) {
        Cast prior=CAST.get();
        // An explicit/derived ability already has its own resource owner;
        // only this native input callback may initiate a new player debit.
        Cast cast = entity instanceof ServerPlayer player && CombatOwnership.isManagedSword(player)
                && CastScope.current() == null
                ? new Cast(player, kind) : null;
        if(cast==null)CAST.remove();else CAST.set(cast);
        try{callback.run();}
        finally{
            try{
                if(cast!=null){
                    if(cast.payment!=null)cast.payment.close();
                    LAST_BATCH.put(cast.player, new Batch(cast.kind,
                            cast.kind == Kind.BASIC ? "progress_percent" : "skill_points",
                            cast.requested, cast.attempted, cast.committed, cast.spawned,
                            cast.before, BladeMomentum.current(cast.player), cast.pointsBefore,
                            BladeMomentum.currentPoints(cast.player)));
                }
            }
            finally{if(prior==null)CAST.remove();else CAST.set(prior);}
        }
    }

    @SubscribeEvent
    public static void onEntityLoad(EntityJoinLevelEvent event) {
        // Momentum is transient. A persisted, unfired rider has no paid session after restart.
        if (!event.getLevel().isClientSide() && event.loadedFromDisk()
                && event.getEntity() instanceof EntitySpiralSwords spiral && !spiral.itFired()
                && spiral.getTags().contains(MANAGED_SPIRAL)) spiral.discard();
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        long now = BladeMomentum.clock(player);
        Press press = PRESSES.get(player);
        if (press != null && now > press.until()) PRESSES.remove(player);
        boolean managed = CombatOwnership.isManagedSword(player);
        if (managed) removeUnpaidStandby(player);
        Spiral spiral = SPIRALS.get(player);
        if (spiral == null) return;
        if (!managed || !ownsStandby(player, spiral, now)) {
            clearSpiral(player);
            return;
        }
        spiral.swords.removeIf(sword -> sword.isRemoved() || !sword.isAlive() || sword.itFired());
        if (spiral.swords.isEmpty()) {
            SPIRALS.remove(player);
            return;
        }
        if (now < spiral.nextPayment) return;
        spiral.nextPayment = now + SPIRAL_UPKEEP_INTERVAL_TICKS;
        double fee = spiral.swords.size() * BladeMomentumConfig.POINT_SPIRAL_UPKEEP.get();
        if (!BladeMomentum.upkeep(player, fee)) clearSpiral(player);
    }

    private static boolean ownsStandby(ServerPlayer player, Spiral spiral, long now) {
        return spiral.blade == player.getMainHandItem() && spiral.level == player.level()
                && now < spiral.expiry && validBlade(player, spiral.blade);
    }

    private static void removeUnpaidStandby(ServerPlayer player) {
        // Native-mode riders never become a free ESB ring after a mode switch.
        for (Entity rider : player.getPassengers()) {
            if (rider instanceof EntitySpiralSwords sword && !sword.itFired()
                    && !sword.getTags().contains(MANAGED_SPIRAL) && !SwordRuntime.ownsFiniteStandby(sword)) {
                sword.discard();
            }
        }
    }

    static void onDimensionChange(ServerPlayer player) {
        Press press = PRESSES.get(player);
        if (press != null && press.managed()) {
            PRESSES.put(player, new Press(press.time(), press.until(), ItemStack.EMPTY, true));
        }
        clearSpiral(player);
    }

    static void clear(ServerPlayer player) {
        LAST_BATCH.remove(player);
        PRESSES.remove(player);
        clearSpiral(player);
    }

    public static String status(ServerPlayer player){
        var batch=LAST_BATCH.get(player);var spiral=SPIRALS.get(player);
        long live=spiral==null?0:spiral.swords.stream().filter(s->s.isAlive()&&!s.isRemoved()&&!s.itFired()).count();
        return "sword_payment balance="+BladeMomentum.current(player)
                +" points="+BladeMomentum.currentPoints(player)+" unfired_paid="+live
                +" standby_remaining="+(spiral==null?-1:Math.max(0,spiral.expiry-BladeMomentum.clock(player)))
                +" next_upkeep="+(spiral==null?-1:Math.max(0,spiral.nextPayment-BladeMomentum.clock(player)))
                +" upkeep_cost="+(live*BladeMomentumConfig.POINT_SPIRAL_UPKEEP.get())
                +" last="+(batch==null?"none":batch);
    }

    private static void clearSpiral(ServerPlayer player) {
        Spiral spiral = SPIRALS.remove(player);
        if (spiral != null) {
            for (EntitySpiralSwords sword : spiral.swords) {
                if (!sword.itFired()) sword.discard();
            }
        }
    }
}
