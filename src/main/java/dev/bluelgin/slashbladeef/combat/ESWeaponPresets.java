package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;
import yesman.epicfight.world.entity.eventlistener.ComboCounterHandleEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.api.forgeevent.WeaponCapabilityPresetRegistryEvent;
import yesman.epicfight.world.capabilities.item.CapabilityItem;
import yesman.epicfight.world.capabilities.item.WeaponCapability;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.LivingMotion;
import yesman.epicfight.api.animation.LivingMotions;
import yesman.epicfight.api.animation.types.StaticAnimation;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.gameasset.ColliderPreset;
import yesman.epicfight.gameasset.EpicFightSounds;
import yesman.epicfight.world.capabilities.item.CapabilityItem.Styles;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.HashMap;
import java.util.Map;

/** ESB capability with EF's compatible two-handed motions and scabbard renderer. */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ESWeaponPresets {
    private static final ResourceLocation TYPE =
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "slashblade");
    private static final ResourceLocation TAG =
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "slashblade");

    private ESWeaponPresets() {}

    @SubscribeEvent
    public static void register(WeaponCapabilityPresetRegistryEvent event) {
        event.getTypeEntry().put(TYPE, ESWeaponPresets::create);
    }

    public static CapabilityItem.Builder create(Item item) {
        return WeaponCapability.builder()
                .category(ESWeaponCategories.SLASHBLADE)
                .styleProvider(patch -> ESCoreMotionConfig.sheathPresentationEnabled()
                        && patch instanceof PlayerPatch<?> player && ESBladeSkills.fusionSheathed(player)
                        ? Styles.SHEATH : Styles.TWO_HAND)
                .comboCounterHandler((cap, cause, player, motion, counter) -> {
                    // EF's default handler only sees the static Uchi capability
                    // list, not the actual routed Tachi slots. Keep its counter
                    // for these admitted clips, retaining every other reset.
                    if (cause == ComboCounterHandleEvent.Causal.ANOTHER_ACTION_ANIMATION
                            && ESBasicSwordMotions.matchesTachiGroundAsset(player, motion)) return counter;
                    return ComboCounterHandleEvent.ComboCounterHandler.DEFAULT_COMBO_HANDLER
                            .handleComboCounter(cap, cause, player, motion, counter);
                })
                .passiveSkill(ESBladeSkills.BLADE_PASSIVE)
                .innateSkill(Styles.TWO_HAND, blade -> ESBladeSkills.SLASH_ART)
                .innateSkill(Styles.SHEATH, blade -> ESBladeSkills.SLASH_ART)
                .hitSound(EpicFightSounds.BLADE_HIT.get())
                .collider(ColliderPreset.UCHIGATANA)
                .canBePlacedOffhand(false)
                .newStyleCombo(Styles.TWO_HAND, Animations.UCHIGATANA_AUTO1, Animations.UCHIGATANA_AUTO2,
                        Animations.UCHIGATANA_AUTO3, Animations.UCHIGATANA_DASH, Animations.UCHIGATANA_AIR_SLASH)
                // Keep the same EF slot layout, including the dash/air tail, in both states.
                .newStyleCombo(Styles.SHEATH, Animations.UCHIGATANA_AUTO1, Animations.UCHIGATANA_AUTO2,
                        Animations.UCHIGATANA_AUTO3, Animations.UCHIGATANA_DASH, Animations.UCHIGATANA_AIR_SLASH)
                .newStyleCombo(Styles.MOUNT, Animations.SWORD_MOUNT_ATTACK)
                .livingMotionModifier(Styles.SHEATH, LivingMotions.IDLE, Animations.BIPED_HOLD_UCHIGATANA_SHEATHING)
                .livingMotionModifier(Styles.SHEATH, LivingMotions.WALK, Animations.BIPED_WALK_UCHIGATANA_SHEATHING)
                .livingMotionModifier(Styles.SHEATH, LivingMotions.RUN, Animations.BIPED_RUN_UCHIGATANA_SHEATHING)
                .livingMotionModifier(Styles.SHEATH, LivingMotions.SNEAK, Animations.BIPED_HOLD_UCHIGATANA_SHEATHING)
                .livingMotionModifier(Styles.SHEATH, LivingMotions.BLOCK, Animations.UCHIGATANA_GUARD)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.IDLE, Animations.BIPED_HOLD_UCHIGATANA)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.KNEEL, Animations.BIPED_HOLD_UCHIGATANA)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.WALK, Animations.BIPED_WALK_UCHIGATANA)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.CHASE, Animations.BIPED_WALK_UCHIGATANA)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.RUN, Animations.BIPED_RUN_UCHIGATANA)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.SNEAK, Animations.BIPED_WALK_UCHIGATANA)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.SWIM, Animations.BIPED_HOLD_UCHIGATANA)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.FLOAT, Animations.BIPED_HOLD_UCHIGATANA)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.FALL, Animations.BIPED_HOLD_UCHIGATANA)
                .livingMotionModifier(Styles.TWO_HAND, LivingMotions.BLOCK, Animations.UCHIGATANA_GUARD)
                .addTag(TAG)
                .constructor(ESBladeCapability::new);
    }

    /** Guard presentation gate, not a different EF weapon category or ruleset. */
    public static boolean usesTachiGuard(PlayerPatch<?> patch) {
        return patch != null && tachiGuardReady() && CombatOwnership.isManagedSword(patch.getOriginal());
    }

    private static boolean tachiGuardReady() {
        return ESCoreMotionConfig.sheathPresentationEnabled() && Animations.LONGSWORD_GUARD != null
                && Animations.LONGSWORD_GUARD.isPresent();
    }

    private static final class ESBladeCapability extends WeaponCapability {
        private ESBladeCapability(CapabilityItem.Builder builder) {
            super(builder);
        }

        @Override
        public Map<LivingMotion, AnimationAccessor<? extends StaticAnimation>> getLivingMotionModifier(
                LivingEntityPatch<?> patch, InteractionHand hand) {
            var original = super.getLivingMotionModifier(patch, hand);
            if (hand == InteractionHand.MAIN_HAND && original != null
                    && patch instanceof PlayerPatch<?>
                    && patch.getOriginal().getMainHandItem().getItem() instanceof ItemSlashBlade
                    && ESCoreMotionConfig.nativeSourceMotion() && ESNativePlayback.prepare(ESNativeStanding.accessor())) {
                var source = new HashMap<>(original);
                source.put(LivingMotions.IDLE, ESNativeStanding.accessor());
                // Do not reintroduce the old fixed Uchigatana stance on walk/run.
                // Guard and other real EF state transitions still own their poses.
                source.put(LivingMotions.WALK, Animations.BIPED_WALK);
                source.put(LivingMotions.RUN, Animations.BIPED_RUN);
                source.put(LivingMotions.CHASE, Animations.BIPED_WALK);
                source.put(LivingMotions.SNEAK, Animations.BIPED_SNEAK);
                source.put(LivingMotions.KNEEL, Animations.BIPED_KNEEL);
                original = source;
            }
            // EF synchronizes living motion on equipment updates, even in
            // mining mode. Its Guard skill only enters BLOCK in battle mode.
            if (hand != InteractionHand.MAIN_HAND || !(patch instanceof PlayerPatch<?>)
                    || !(patch.getOriginal().getMainHandItem().getItem() instanceof ItemSlashBlade)
                    || original == null || !tachiGuardReady()
                    || !Animations.UCHIGATANA_GUARD.equals(original.get(LivingMotions.BLOCK))) return original;
            var guard = new HashMap<>(original);
            guard.put(LivingMotions.BLOCK, Animations.LONGSWORD_GUARD);
            return guard;
        }
    }

    public static boolean owns(CapabilityItem capability) {
        return capability instanceof WeaponCapability weapon && weapon.getTags().contains(TAG);
    }
}
