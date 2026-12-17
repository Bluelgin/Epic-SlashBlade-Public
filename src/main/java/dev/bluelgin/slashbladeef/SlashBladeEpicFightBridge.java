package dev.bluelgin.slashbladeef;

import dev.bluelgin.slashbladeef.geometry.BladeGeometryNetwork;
import dev.bluelgin.slashbladeef.combat.ESWeaponCategories;
import yesman.epicfight.world.capabilities.item.WeaponCategory;
import dev.bluelgin.slashbladeef.combat.ESArtsNetwork;
import dev.bluelgin.slashbladeef.config.ESLegacyTrailConfig;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import dev.bluelgin.slashbladeef.config.ESComboHitConfig;
import dev.bluelgin.slashbladeef.config.BladeMomentumConfig;
import net.minecraftforge.fml.common.Mod;

@Mod(SlashBladeEpicFightBridge.MOD_ID)
public final class SlashBladeEpicFightBridge {
    public static final String MOD_ID = "sb_ef_bridge";

    public SlashBladeEpicFightBridge() {
        dev.bluelgin.slashbladeef.config.ESWaveVisualConfig.register();
        // The category is loaded by EF's normal extendable-enum bootstrap.
        WeaponCategory.ENUM_MANAGER.registerEnumCls(MOD_ID, ESWeaponCategories.class);
        ESLegacyTrailConfig.register();
        dev.bluelgin.slashbladeef.combat.ESBasicContactSounds.register(
                net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus());
        ESCoreMotionConfig.register();
        ESComboHitConfig.register();
        BladeMomentumConfig.register();
        BladeGeometryNetwork.register();
        ESArtsNetwork.register();
        dev.bluelgin.slashbladeef.combat.ability.wave.WaveNetwork.register();
        dev.bluelgin.slashbladeef.combat.ability.wave.WaveEmission.register();
        dev.bluelgin.slashbladeef.combat.ability.cut.CutNetwork.register();
        dev.bluelgin.slashbladeef.combat.ability.cut.CutEmission.register();
        dev.bluelgin.slashbladeef.combat.ability.sword.SwordNetwork.register();
        dev.bluelgin.slashbladeef.combat.ability.sword.SwordEmission.register();
        dev.bluelgin.slashbladeef.combat.ability.local.LocalStrikeEmission.register();
        dev.bluelgin.slashbladeef.combat.ability.AbilitySequence.register();
    }
}
