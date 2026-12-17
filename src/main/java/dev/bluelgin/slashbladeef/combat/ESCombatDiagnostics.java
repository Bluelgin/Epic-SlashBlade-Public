package dev.bluelgin.slashbladeef.combat;

import com.mojang.brigadier.CommandDispatcher;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.CombatOwnership;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Read-only, server-authoritative diagnostic for in-game comparison against
 * the native attack timeline. Does not create hits or mutate the blade.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESCombatDiagnostics {
    private ESCombatDiagnostics() {}

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("es_combat").executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            boolean managed = CombatOwnership.isManagedSword(player);
            ResourceLocation current = player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                    .map(state -> state.getComboSeq()).orElse(null);
            ESComboCatalog.Role role = ESComboCatalog.role(current);
            // A lease, not the registry prefix, proves that the add-on owns the
            // callbacks. Do not report our ordinary EF sweep or a zero-hit plan.
            boolean dangaku = managed && current != null && role == ESComboCatalog.Role.UNKNOWN
                    && ESTetraDangakuCompat.hasLease(player) && !ESArtsRuntime.isNativeArtActive(player);

            String hitOwner = !managed ? "Native / EF inactive"
                    : ESArtsRuntime.isNativeArtActive(player) ? "SlashBlade SA + EF visuals only"
                    : dangaku ? "Blade Tetra Dangaku + native SlashBlade callbacks (EF visuals only)"
                    : ESRapidSlashRuntime.visualOnly(player) ? "Epic Fight melee + detached slash VFX (no native hit)"
                    : ESComboPhaseRuntime.canRoute(player) ? "Epic Fight melee + SlashBlade combo timing and hit effects"
                    : ESComboFallbackRuntime.isActive(player) ? "SlashBlade complex combo + EF visuals only"
                    : "Epic Fight melee";

            ResourceLocation unsupported = ESNativeBasicRoute.managed(player)
                    ? ESNativeBasicRoute.unsupported(player) : null;
            var slots = ESComboPhasePlan.slots(current);
            String timeline = slots.isEmpty() ? "not tracked" : slots.toString();

            context.getSource().sendSuccess(() -> Component.literal(
                    "ES fusion=" + managed + ", combo=" + current + ", role=" + (dangaku ? "ADDON_DANGAKU" : role)
                    + ", hitOwner=" + hitOwner
                    + ", plannedNativeStrikes=" + (dangaku ? "add-on defined" : ESComboPhasePlan.expectedStrikes(current))
                    + ", slots=" + (dangaku ? "Blade Tetra" : timeline)
                    + (unsupported == null ? "" : ", lastUnsupportedBasic=" + unsupported
                            + " (no EF replacement; use mining mode for native controls)")), false);
            return 1;
        }));
    }
}
