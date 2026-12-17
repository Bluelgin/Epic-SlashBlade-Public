package dev.bluelgin.slashbladeef.combat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.world.capabilities.EpicFightCapabilities;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;

/**
 * Operator-only, session-local visual testing. No item/NBT changes and no
 * global re-registration of EF animations.
 *
 * /es_animation list
 * /es_animation status <combo>
 * /es_animation preview <safe-move>
 * /es_animation core_preview <sakura_end|circle_slash|piercing> (no SA/cost)
 * /es_animation inspect <ef-motion> (read-only attack phases)
 * /es_animation basic_preview <a3|a4> (no Combo or damage)
 * /es_animation set <combo> <whitelisted-move>
 * /es_animation clear <combo>
 * /es_animation tune <rapid_slash|rising_star> <roll-degrees> <yaw-degrees>
 * /es_animation reset
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESAnimationCommands {
    private ESAnimationCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("es_animation")
            .requires(source -> source.hasPermission(2))
            .then(Commands.literal("list").executes(ctx -> {
                ctx.getSource().sendSuccess(() -> Component.literal(
                    "ES combo targets: " + String.join(", ", ESAnimationProfiles.targets())
                    + "\nEF motion pool: " + String.join(", ", ESAnimationProfiles.names())
                    + "\nPreview uses only safe basic motions; overrides are session-local."), false);
                return 1;
            }))
            .then(Commands.literal("status")
                .then(Commands.argument("combo", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ESAnimationProfiles.targets(), builder))
                    .executes(ctx -> {
                        ServerPlayer player = ctx.getSource().getPlayerOrException();
                        String combo = StringArgumentType.getString(ctx, "combo");
                        if (!ESAnimationProfiles.isTarget(combo)) return 0;
                        String motion = ESAnimationProfiles.motionName(player,
                            new ResourceLocation("slashblade", combo));
                        var v = ESAnimationProfiles.tuning(player, new ResourceLocation("slashblade", combo));
                        ctx.getSource().sendSuccess(() -> Component.literal(
                            "ES " + combo + " -> " + motion + ", visual roll=" + v.roll()
                            + ", yaw=" + v.yaw()), false);
                        return 1;
                    })))
            .then(Commands.literal("preview")
                .then(Commands.argument("motion", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ESAnimationProfiles.previewSafe(), builder))
                    .executes(ctx -> {
                        ServerPlayer player = ctx.getSource().getPlayerOrException();
                        String motion = StringArgumentType.getString(ctx, "motion");
                        if (!CombatOwnership.isManagedSword(player) || !ESAnimationProfiles.canPreview(motion)) return 0;
                        ServerPlayerPatch patch = (ServerPlayerPatch)EpicFightCapabilities.getPlayerPatch(player);
                        if (patch == null || patch.getEntityState().inaction()) return 0;
                        ESAnimationProfiles.beginPreview(player, motion);
                        patch.playAnimationSynchronized(ESAnimationProfiles.asset(motion), 0.0F);
                        ctx.getSource().sendSuccess(() -> Component.literal(
                            "ES preview: " + motion + " (damage suppressed, no Combo change)"), false);
                        return 1;
                    })))
            .then(Commands.literal("inspect")
                .then(Commands.argument("motion", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ESAnimationProfiles.names(), builder))
                    .executes(ctx -> {
                        String name = StringArgumentType.getString(ctx, "motion");
                        var accessor = ESAnimationProfiles.asset(name);
                        if (accessor == null) return 0;
                        var animation = accessor.get();
                        StringBuilder report = new StringBuilder("EF source " + name)
                                .append(", clip=").append(animation.getAnimationClip().getClipTime())
                                .append("s, phases=").append(animation.phases.length);
                        for (int i = 0; i < Math.min(8, animation.phases.length); i++) {
                            var phase = animation.phases[i];
                            report.append("\n#").append(i)
                                  .append(" pre=").append(phase.preDelay)
                                  .append(" contact=").append(phase.contact)
                                  .append(" jointColliders=").append(phase.colliders.length);
                        }
                        ctx.getSource().sendSuccess(() -> Component.literal(report.toString()), false);
                        return 1;
                    })))
            .then(Commands.literal("core_preview")
                .then(Commands.argument("art", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                            java.util.List.of("sakura_end", "circle_slash", "piercing"), builder))
                    .executes(ctx -> {
                        ServerPlayer player = ctx.getSource().getPlayerOrException();
                        if (!CombatOwnership.isManagedSword(player)) return 0;
                        String name = StringArgumentType.getString(ctx, "art");
                        var visual = ESCoreArtMotions.forArt(new ResourceLocation("slashblade", name));
                        if (visual == null) return 0;
                        ServerPlayerPatch patch = (ServerPlayerPatch) EpicFightCapabilities.getPlayerPatch(player);
                        if (patch == null || patch.getEntityState().inaction()) return 0;
                        // Preview is visual-only even when the experimental config is OFF.
                        ESAnimationProfiles.beginCoreArtPreview(player, visual);
                        patch.playAnimationSynchronized(visual, 0.0F);
                        ctx.getSource().sendSuccess(() -> Component.literal(
                            "ES core preview: " + name + " (no native SA, item cost or EF damage)"), false);
                        return 1;
                    })))
            .then(Commands.literal("basic_preview")
                .then(Commands.argument("motion", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                            java.util.List.of("a3", "a4"), builder))
                    .executes(ctx -> {
                        ServerPlayer player = ctx.getSource().getPlayerOrException();
                        if (!CombatOwnership.isManagedSword(player)) return 0;
                        String motion = StringArgumentType.getString(ctx, "motion");
                        var visual = ESBasicSwordMotions.forCombo(
                                new ResourceLocation("slashblade", "combo_" + motion));
                        if (visual == null) return 0;
                        ServerPlayerPatch patch = (ServerPlayerPatch) EpicFightCapabilities.getPlayerPatch(player);
                        if (patch == null || patch.getEntityState().inaction()) return 0;
                        ESAnimationProfiles.beginCoreArtPreview(player, visual);
                        patch.playAnimationSynchronized(visual, 0.0F);
                        ctx.getSource().sendSuccess(() -> Component.literal(
                            "ES basic " + motion + " preview (no native Combo, cost or extra hit)"), false);
                        return 1;
                    })))
            .then(Commands.literal("set")
                .then(Commands.argument("combo", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ESAnimationProfiles.targets(), builder))
                    .then(Commands.argument("motion", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ESAnimationProfiles.names(), builder))
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            String combo = StringArgumentType.getString(ctx, "combo");
                            String motion = StringArgumentType.getString(ctx, "motion");
                            if (!ESAnimationProfiles.assign(player, combo, motion)) return 0;
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                "ES motion override " + combo + " -> " + motion
                                + " (session only; original damage properties still apply)"), false);
                            return 1;
                        }))))
            .then(Commands.literal("clear")
                .then(Commands.argument("combo", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ESAnimationProfiles.targets(), builder))
                    .executes(ctx -> {
                        ServerPlayer player = ctx.getSource().getPlayerOrException();
                        String combo = StringArgumentType.getString(ctx, "combo");
                        if (!ESAnimationProfiles.isTarget(combo)) return 0;
                        ESAnimationProfiles.clear(player, combo);
                        ctx.getSource().sendSuccess(() -> Component.literal(
                            "ES reset " + combo + " to its default animation"), false);
                        return 1;
                    })))
            .then(Commands.literal("tune")
                .then(Commands.argument("combo", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                        java.util.List.of("rapid_slash", "rising_star"), builder))
                    .then(Commands.argument("roll", IntegerArgumentType.integer(-180, 180))
                        .then(Commands.argument("yaw", IntegerArgumentType.integer(-180, 180))
                            .executes(ctx -> {
                                ServerPlayer player = ctx.getSource().getPlayerOrException();
                                String combo = StringArgumentType.getString(ctx, "combo");
                                int roll = IntegerArgumentType.getInteger(ctx, "roll");
                                int yaw = IntegerArgumentType.getInteger(ctx, "yaw");
                                if (!ESAnimationProfiles.tune(player, combo, roll, yaw)) return 0;
                                ctx.getSource().sendSuccess(() -> Component.literal(
                                    "ES slash VFX " + combo + " roll=" + roll + ", yaw=" + yaw
                                    + " (session only, visual only)"), false);
                                return 1;
                            })))))
            .then(Commands.literal("reset").executes(ctx -> {
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                ESAnimationProfiles.reset(player);
                ctx.getSource().sendSuccess(() -> Component.literal(
                    "ES motion overrides, visual tuning and previews cleared"), false);
                return 1;
            }))
        );
    }
}
