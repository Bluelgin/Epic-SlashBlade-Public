package dev.bluelgin.slashbladeef.combat.ability.demo;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.*;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutEmission;
import dev.bluelgin.slashbladeef.combat.ability.cut.CutSpec;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordEmission;
import dev.bluelgin.slashbladeef.combat.ability.sword.SwordSpec;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveDefinition;
import dev.bluelgin.slashbladeef.combat.ability.wave.WaveEmission;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.util.KnockBacks;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Administrator-only development samples. No implicit classification of named or add-on blades. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DemoBlades {
    private static final ResourceLocation SLASHBLADE = new ResourceLocation("slashblade", "slashblade");
    private static final int MAX_DEMO_AGE = 80;
    private static final Map<UUID, CastContext> PENDING = new HashMap<>();

    public enum Profile {
        WAVE("wave", "drive_horizontal"),
        MIXED("mixed", "judgement_cut");

        private final String name;
        private final ResourceLocation art;
        Profile(String name, String art) {
            this.name = name;
            this.art = new ResourceLocation("slashblade", art);
        }
        public boolean matchesArt(ResourceLocation nativeArt) { return art.equals(nativeArt); }
    }

    private DemoBlades() {}

    public static Profile configuredProfile(ServerPlayer player, ItemStack blade) {
        if (!player.hasPermissions(2) || !ESCoreMotionConfig.demoBlades()
                || !(blade.getItem() instanceof ItemSlashBlade) || blade.getTag() == null) return null;
        String mark = blade.getTag().getString(DemoBladeStack.MARKER);
        if (Profile.WAVE.name.equals(mark)
                && ESCoreMotionConfig.reconstructDrive()) return Profile.WAVE;
        if (Profile.MIXED.name.equals(mark)
                && ESCoreMotionConfig.reconstructCut() && ESCoreMotionConfig.reconstructSummoned()) return Profile.MIXED;
        return null;
    }

    public static AbilitySequence.PaidStart startPaid(ServerPlayer player, CastContext cast, Profile profile, boolean just) {
        AbilitySequence.Plan plan = switch (profile) {
            case WAVE -> {
                int stage = Math.max(1, Math.min(3, cast.chargeStage()));
                var wave = new WaveEmission.Spec(WaveDefinition.DEFAULT, 0, 0, 20 + stage * 4, Vec3.ZERO,
                        just, .7 + stage * .15, KnockBacks.cancel, .8f + stage * .2f,
                        .85f + stage * .25f, 0, false, null);
                yield new AbilitySequence.Plan(List.of(new AbilitySequence.Step(0, new AbilityRequest<>(WaveEmission.TYPE, wave))));
            }
            case MIXED -> {
                var sword = SwordSpec.basic(Vec3.ZERO, player.getViewVector(1f), 2.2f, .6, null);
                var cut = new CutSpec(just ? CutSpec.Variant.JUST : CutSpec.Variant.NORMAL);
                yield AbilitySequence.parallel(List.of(
                        new AbilitySequence.Branch(0, one(new AbilityRequest<>(SwordEmission.TYPE, sword))),
                        new AbilitySequence.Branch(6, one(new AbilityRequest<>(CutEmission.TYPE, cut)))));
            }
        };
        // The release already ran next tick. Tie settlement to actual first
        // execution, not merely acceptance of another queue admission.
        var started = AbilitySequence.startPaid(player.serverLevel(), cast, plan);
        if (started.visiblyStarted()) {
            interrupt(player);
            PENDING.put(player.getUUID(), cast);
        } else {
            AbilityDispatcher.rejectCast(player.serverLevel(), cast);
        }
        return started;
    }

    private static AbilitySequence.Plan one(AbilityRequest<?> request) {
        return new AbilitySequence.Plan(List.of(new AbilitySequence.Step(0, request)));
    }

    public static void interrupt(ServerPlayer player) {
        var cast = PENDING.remove(player.getUUID());
        if (cast != null) AbilityDispatcher.rejectCast(player.serverLevel(), cast);
    }

    public static void cleanup(ServerPlayer player) {
        var cast = PENDING.get(player.getUUID());
        if (cast != null && (!ESCoreMotionConfig.demoBlades() || !player.hasPermissions(2)
                || !cast.dimension().equals(player.level().dimension().location())
                || player.level().getGameTime() - cast.startTick() > MAX_DEMO_AGE)) interrupt(player);
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        PENDING.clear();
    }

    @Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class CreativeEntries {
        private CreativeEntries() {}
        @SubscribeEvent
        public static void add(BuildCreativeModeTabContentsEvent event) {
            if (!event.hasPermissions() || !CreativeModeTabs.OP_BLOCKS.equals(event.getTabKey())) return;
            var item = ForgeRegistries.ITEMS.getValue(SLASHBLADE);
            if (!(item instanceof ItemSlashBlade slashBlade)) return;
            for (Profile profile : Profile.values()) {
                var stack = DemoBladeStack.create(slashBlade, profile.name, profile.art);
                if (!stack.isEmpty()) event.accept(stack);
            }
        }
    }
}
