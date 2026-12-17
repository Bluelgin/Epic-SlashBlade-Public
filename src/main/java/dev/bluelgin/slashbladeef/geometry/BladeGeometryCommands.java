package dev.bluelgin.slashbladeef.geometry;

import com.mojang.brigadier.CommandDispatcher;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Read-only diagnostic: selected profile on the server, or safe EF fallback. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BladeGeometryCommands {
    private BladeGeometryCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("sbef_geometry")
                .executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrException();
                    ResourceLocation id = BladeGeometryProfiles.matchedProfileId(player.getMainHandItem());
                    String result = id == null ? "EF default / no matching blade geometry profile"
                            : "Active blade geometry: " + id;
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            result + " (" + BladeGeometryProfiles.count() + " profiles loaded)"), false);
                    return 1;
                }));
    }
}
