package dev.bluelgin.slashbladeef.combat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Operator-only, per-player, session-local audit. No files, NBT, gamerule
 * mutations or combat modifications. Default disabled after every restart.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESDamageAuditCommands {
    private ESDamageAuditCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> commands = event.getDispatcher();
        commands.register(Commands.literal("es_damage_audit")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("start").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ESDamageAuditRuntime.start(player);
                    send(ctx.getSource(), "Started ES damage audit for your attacks; ring buffer 128, default-off.");
                    return 1;
                }))
                .then(Commands.literal("stop").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ESDamageAuditRuntime.stop(player);
                    send(ctx.getSource(), "Stopped ES audit; use report to inspect retained hits.");
                    return 1;
                }))
                .then(Commands.literal("clear").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ESDamageAuditRuntime.clear(player);
                    send(ctx.getSource(), "Cleared your ES damage audit session.");
                    return 1;
                }))
                .then(Commands.literal("status").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    send(ctx.getSource(), ESDamageAuditRuntime.status(player));
                    return 1;
                }))
                .then(Commands.literal("report")
                    .executes(ctx -> show(ctx.getSource(), 12))
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 40))
                        .executes(ctx -> show(ctx.getSource(),
                                IntegerArgumentType.getInteger(ctx, "count"))))));
    }

    private static int show(CommandSourceStack source, int count)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        send(source, ESDamageAuditRuntime.status(player));
        for (String line : ESDamageAuditRuntime.report(player, count))
            send(source, line);
        return 1;
    }

    private static void send(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal(message), false);
    }
}
