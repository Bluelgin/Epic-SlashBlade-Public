package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.item.SwordType;
import net.minecraft.world.item.ItemStack;
import java.util.Map;
import java.util.WeakHashMap;
import yesman.epicfight.skill.SkillDataKeys;
import yesman.epicfight.skill.SkillSlots;
import yesman.epicfight.world.capabilities.entitypatch.player.PlayerPatch;
import yesman.epicfight.world.capabilities.entitypatch.player.ServerPlayerPatch;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.api.forgeevent.SkillBuildEvent;
import yesman.epicfight.gameasset.Animations;
import yesman.epicfight.skill.Skill;
import yesman.epicfight.skill.SkillBuilder;
import yesman.epicfight.skill.SkillCategories;
import yesman.epicfight.skill.SkillContainer;
import yesman.epicfight.skill.weaponinnate.WeaponInnateSkill;
import yesman.epicfight.skill.dodge.DodgeSkill;

/**
 * Registered through EF's learnable skill registry; use EF's existing
 * skillbook (skill NBT = "sb_ef_bridge:blade_step") and DODGE slot.
 * No extra item or independent stamina/iframes system.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ESBladeSkills {
    public static Skill BLADE_STEP;
    public static Skill BLADE_PASSIVE;
    public static Skill SLASH_ART;

    private ESBladeSkills() {}

    @SubscribeEvent
    public static void build(SkillBuildEvent event) {
        var registry = event.createRegistryWorker(SlashBladeEpicFightBridge.MOD_ID);
        BLADE_PASSIVE = registry.build("blade_momentum", BladeMomentumPassive::new,
                new SkillBuilder<BladeMomentumPassive>().setCategory(SkillCategories.WEAPON_PASSIVE)
                        .setResource(Skill.Resource.NONE));
        SLASH_ART = registry.build("slash_art", ESSlashArtSkill::new,
                WeaponInnateSkill.createWeaponInnateBuilder().setResource(Skill.Resource.NONE)
                        .setActivateType(Skill.ActivateType.HELD));
        BLADE_STEP = registry.build("blade_step", ESBladeStepSkill::new,
                        DodgeSkill.createDodgeBuilder().setAnimations(
                                Animations.BIPED_STEP_FORWARD,
                                Animations.BIPED_STEP_BACKWARD,
                                Animations.BIPED_STEP_LEFT,
                                Animations.BIPED_STEP_RIGHT));
    }
    public static boolean fusionSheathed(PlayerPatch<?> patch) {
        var passive = patch.getSkill(SkillSlots.WEAPON_PASSIVE);
        return passive != null && passive.getSkill() == BLADE_PASSIVE
                && passive.getDataManager().getDataValueOptional(SkillDataKeys.SHEATH.get()).orElse(false);
    }

    /** A projected HELD flag alone can outlive a same-tick equipment or stance change. */
    static boolean confirmedFusionSheathed(PlayerPatch<?> patch) {
        if (!(patch.getOriginal() instanceof ServerPlayer player)
                || !BladeMomentumPassive.canKeepSheath(patch, player)
                || !fusionSheathed(patch)) return false;
        var passive = patch.getSkill(SkillSlots.WEAPON_PASSIVE);
        if (!(passive.getSkill() instanceof BladeMomentumPassive blade)) return false;
        var idle = blade.resting.get(player);
        // Do not require onGround or the idle countdown: a jump after seating
        // intentionally carries the original sheath state into the air opener.
        return idle != null && idle.blade == player.getMainHandItem();
    }

    static void onAcceptedBasic(PlayerPatch<?> patch) {
        var passive = patch.getSkill(SkillSlots.WEAPON_PASSIVE);
        if (passive != null && passive.getSkill() instanceof BladeMomentumPassive blade
                && patch.getOriginal() instanceof ServerPlayer player) {
            blade.resetSheath(passive, player);
        }
    }

    private static final class BladeMomentumPassive extends Skill {
        // The pinned EF Battojutsu passive has a five-second idle cooldown.
        private static final int SHEATH_IDLE_TICKS = 100;
        private final Map<ServerPlayer, Idle> resting = new WeakHashMap<>();
        private static final class Idle {
            final ItemStack blade;
            int ticks;
            Idle(ItemStack blade) { this.blade = blade; }
        }

        private static void registerSheath(SkillContainer container) {
            var key = SkillDataKeys.SHEATH.get();
            if (!container.getDataManager().hasData(key)) container.getDataManager().registerData(key);
        }

        @Override
        public void onInitiate(SkillContainer container) {
            super.onInitiate(container);
            registerSheath(container);
        }

        @Override
        public void onInitiateClient(SkillContainer container) {
            super.onInitiateClient(container);
            registerSheath(container);
        }

        private static void sheath(SkillContainer container, boolean value) {
            sheath(container, value, false);
        }

        private static void sheath(SkillContainer container, boolean value, boolean alreadySeated) {
            var key = SkillDataKeys.SHEATH.get();
            if (container.getDataManager().getDataValueOptional(key).orElse(false) == value) return;
            container.getDataManager().setDataSync(key, value);
            ESArtsNetwork.broadcastTachiSheath(container.getServerExecutor().getOriginal(), value, alreadySeated);
            // Both source styles already share their fitted rest. Resending
            // EF living motions here can interrupt a real native final tail.
            if (ESCoreMotionConfig.nativeSourceMotion() && ESNativePlayback.prepare(ESNativeStanding.accessor())) return;
            container.getServerExecutor().modifyLivingMotionByCurrentItem(false);
            if (value && !alreadySeated) container.getServerExecutor().playAnimationInClientSide(Animations.BIPED_UCHIGATANA_SCRAP, 0);
        }

        private void resetSheath(SkillContainer container, ServerPlayer player) {
            resting.remove(player);
            sheath(container, false);
        }

        private static boolean canKeepSheath(PlayerPatch<?> patch, ServerPlayer player) {
            return ESCoreMotionConfig.sheathPresentationEnabled() && player.isAlive()
                    && CombatOwnership.isManagedSword(player)
                    && !SwordType.from(player.getMainHandItem()).contains(SwordType.NOSCABBARD)
                    && !CombatOwnership.isGuardActive(patch) && !patch.isHoldingAny() && !player.isUsingItem()
                    && !ESArtsRuntime.isCharging(player) && !ESArtsRuntime.isNativeArtActive(player)
                    && !patch.getEntityState().hurt() && !player.isPassenger();
        }

        @Override
        public void updateContainer(SkillContainer container) {
            super.updateContainer(container);
            var patch = container.getExecutor();
            if (!(patch.getOriginal() instanceof ServerPlayer player)) return;
            if (!canKeepSheath(patch, player)) {
                resetSheath(container, player);
                return;
            }
            ItemStack stack = player.getMainHandItem();
            Idle idle = resting.get(player);
            if (idle == null || idle.blade != stack) {
                resetSheath(container, player);
                idle = new Idle(stack);
                resting.put(player, idle);
            }
            if (ESCoreMotionConfig.fullNativeActionsEnabled() && player.onGround()
                    && patch instanceof ServerPlayerPatch server
                    && ESComboFallbackRuntime.ownsGroundExit(player, server)
                    && ESGroundMotions.sheathAge(server, 1F) >= .45F) {
                // This synchronized tail already performed the insertion.
                // Retain its seated pose without a second SCRAP animation.
                sheath(container, true, true);
                return;
            }
            if (patch.getEntityState().inaction() || !player.onGround()
                    || (ESCoreMotionConfig.fullNativeActionsEnabled()
                        && (ESBladeMotions.isPlaying(patch) || ESCoreArtMotions.isPlaying(patch)))) {
                idle.ticks = 0;
                return;
            }
            int delay = ESCoreMotionConfig.fullNativeActionsEnabled() ? 40 : SHEATH_IDLE_TICKS;
            if (idle.ticks < delay && ++idle.ticks == delay) sheath(container, true);
        }

        BladeMomentumPassive(SkillBuilder<? extends BladeMomentumPassive> builder) {
            super(builder);
        }

        @Override
        public void onRemoved(SkillContainer container) {
            super.onRemoved(container);
            if (container.getExecutor().getOriginal() instanceof ServerPlayer player) {
                if (resting.remove(player) != null || fusionSheathed(container.getExecutor())) {
                    ESArtsNetwork.broadcastTachiSheath(player, false);
                }
                ESArtsRuntime.cancelCharge(player);
            }
        }
    }
}
