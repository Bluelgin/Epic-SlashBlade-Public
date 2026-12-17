package dev.bluelgin.slashbladeef.combat.ability;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseDiagnostics;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class AbilityCommands {
    private AbilityCommands() {}
    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("es_ability")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("status").executes(ctx -> {
                    var source = ctx.getSource();
                    source.sendSuccess(() -> Component.literal(AbilityDispatcher.status(source.getLevel())), false);
                    return 1;
                }))
                .then(Commands.literal("charge_status")
                        .then(Commands.argument("player",net.minecraft.commands.arguments.EntityArgument.player())
                                .executes(ctx->{
                                    var player=net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx,"player");
                                    ctx.getSource().sendSuccess(()->Component.literal(
                                            dev.bluelgin.slashbladeef.combat.ESArtsRuntime.chargeAdmission(player)),false);
                                    return 1;
                                })))
                .then(Commands.literal("defense_recent").executes(ctx->{
                    var source=ctx.getSource();
                    var lines=DefenseDiagnostics.recent(source.getLevel());
                    for(int i=Math.max(0,lines.size()-12);i<lines.size();i++){
                        String line=lines.get(i);
                        source.sendSuccess(()->Component.literal(line),false);
                    }
                    if(lines.isEmpty())source.sendSuccess(()->Component.literal("defense_recent: no player attempts"),false);
                    return lines.size();
                }).then(Commands.literal("after")
                        .then(Commands.argument("cursor",LongArgumentType.longArg(0)).executes(ctx->{
                            var source=ctx.getSource();
                            var batch=DefenseDiagnostics.after(source.getLevel(),LongArgumentType.getLong(ctx,"cursor"));
                            if(batch.cursorAhead()){
                                source.sendFailure(Component.literal("defense_recent: cursor is ahead; take a new checkpoint in this level"));
                                return 0;
                            }
                            for(String line:batch.lines())source.sendSuccess(()->Component.literal(line),false);
                            source.sendSuccess(()->Component.literal("defense_recent: cursor="+batch.cursor()
                                    +" count="+batch.lines().size()+" lost="+batch.lost()),false);
                            return batch.lines().size();
                        }))))
                .then(Commands.literal("defense_cursor").executes(ctx->{
                    var source=ctx.getSource();
                    source.sendSuccess(()->Component.literal("defense_cursor: "+DefenseDiagnostics.cursor(source.getLevel())),false);
                    return 1;
                }))
                .then(Commands.literal("sword_payment")
                        .then(Commands.argument("player",net.minecraft.commands.arguments.EntityArgument.player()).executes(ctx->{
                            var player=net.minecraft.commands.arguments.EntityArgument.getPlayer(ctx,"player");
                            ctx.getSource().sendSuccess(()->Component.literal(
                                    dev.bluelgin.slashbladeef.combat.MomentumSummonedSwords.status(player)),false);
                            return 1;
                        })))
                .then(Commands.literal("sword_status").executes(ctx->{
                    var source=ctx.getSource();
                    source.sendSuccess(()->Component.literal(dev.bluelgin.slashbladeef.combat.ability.sword.SwordRuntime.status(source.getLevel())),false);
                    return 1;
                }))
                .then(Commands.literal("local_recent").executes(ctx -> {
                    var source = ctx.getSource();
                    var entries = dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeRuntime.recent(source.getLevel());
                    if (entries.isEmpty()) source.sendSuccess(() -> Component.literal("local_recent: no native strike observations"), false);
                    for (String line : entries.subList(Math.max(0, entries.size() - 12), entries.size()))
                        source.sendSuccess(() -> Component.literal(line), false);
                    return entries.size();
                }))
                .then(Commands.literal("cut_status").executes(ctx -> {
                    var source=ctx.getSource();
                    source.sendSuccess(() -> Component.literal(dev.bluelgin.slashbladeef.combat.ability.cut.CutRuntime.status(source.getLevel())),false);
                    return 1;
                }))
                .then(Commands.literal("wave_profiles").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(dev.bluelgin.slashbladeef.combat.ability.wave.WaveProfiles.status()),false);
                    return 1;
                }))
                .then(Commands.literal("wave_status").executes(ctx -> {
                    var source = ctx.getSource();
                    source.sendSuccess(() -> Component.literal(dev.bluelgin.slashbladeef.combat.ability.wave.WaveDiagnostics.status(source.getLevel())), false);
                    return 1;
                }))
                .then(Commands.literal("cast").then(Commands.argument("uuid", StringArgumentType.word())
                        .executes(ctx -> {
                            var source = ctx.getSource();
                            UUID cast;
                            try { cast = UUID.fromString(StringArgumentType.getString(ctx, "uuid")); }
                            catch (IllegalArgumentException ex) {
                                source.sendFailure(Component.literal("Invalid cast UUID"));
                                return 0;
                            }
                            var lines = AbilityDispatcher.report(source.getLevel(), cast);
                            for (String line : lines) source.sendSuccess(() -> Component.literal(line), false);
                            return lines.size();
                        })))
                .then(Commands.literal("recent").executes(ctx -> {
                    var source = ctx.getSource();
                    var lines = AbilityDispatcher.report(source.getLevel(), null);
                    for (int i = Math.max(0, lines.size() - 12); i < lines.size(); i++) {
                        String line = lines.get(i);
                        source.sendSuccess(() -> Component.literal(line), false);
                    }
                    return lines.size();
                })));
    }
}
