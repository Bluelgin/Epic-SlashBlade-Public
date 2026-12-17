package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;
import net.minecraft.world.entity.LivingEntity;
import yesman.epicfight.gameasset.Animations;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * ES 0.5.3 — Safe BIPED/toolR motion pool.
 *
 * All entries are actual registered EF 1.20.1 attack animation accessors.
 * Whitelist excludes off-hand dual attacks, body-grapple phases, and skill
 * animations with their own complex effects or knockback. No change to item
 * weapon category, item NBT, damage owner, collider profile or render rig.
 *
 * Overrides are PER PLAYER and TRANSIENT, for in-game comparison only.
 */
@Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ESAnimationProfiles {
    private static final Map<String, Supplier<AnimationAccessor<? extends AttackAnimation>>> MOTIONS = Map.ofEntries(
        Map.entry("uchigatana_auto1", () -> Animations.UCHIGATANA_AUTO1),
        Map.entry("uchigatana_auto2", () -> Animations.UCHIGATANA_AUTO2),
        Map.entry("uchigatana_auto3", () -> Animations.UCHIGATANA_AUTO3),
        Map.entry("uchigatana_air", () -> Animations.UCHIGATANA_AIR_SLASH),
        Map.entry("sword_air", () -> Animations.SWORD_AIR_SLASH),
        Map.entry("longsword_air", () -> Animations.LONGSWORD_AIR_SLASH),
        Map.entry("greatsword_air", () -> Animations.GREATSWORD_AIR_SLASH),
        Map.entry("dagger_air", () -> Animations.DAGGER_AIR_SLASH),
        Map.entry("spear_onehand_air", () -> Animations.SPEAR_ONEHAND_AIR_SLASH),
        Map.entry("uchigatana_sheath_dash", () -> Animations.UCHIGATANA_SHEATHING_DASH),
        Map.entry("battojutsu_dash", () -> Animations.BATTOJUTSU_DASH),
        Map.entry("tachi_auto1", () -> Animations.TACHI_AUTO1),
        Map.entry("tachi_auto2", () -> Animations.TACHI_AUTO2),
        Map.entry("tachi_auto3", () -> Animations.TACHI_AUTO3),
        Map.entry("tachi_dash", () -> Animations.TACHI_DASH),
        Map.entry("longsword_auto1", () -> Animations.LONGSWORD_AUTO1),
        Map.entry("longsword_auto2", () -> Animations.LONGSWORD_AUTO2),
        Map.entry("longsword_auto3", () -> Animations.LONGSWORD_AUTO3),
        Map.entry("longsword_dash", () -> Animations.LONGSWORD_DASH),
        Map.entry("sword_auto1", () -> Animations.SWORD_AUTO1),
        Map.entry("sword_auto2", () -> Animations.SWORD_AUTO2),
        Map.entry("sword_auto3", () -> Animations.SWORD_AUTO3),
        Map.entry("dagger_auto1", () -> Animations.DAGGER_AUTO1),
        Map.entry("dagger_auto2", () -> Animations.DAGGER_AUTO2),
        Map.entry("dagger_auto3", () -> Animations.DAGGER_AUTO3),
        Map.entry("greatsword_auto1", () -> Animations.GREATSWORD_AUTO1),
        Map.entry("greatsword_auto2", () -> Animations.GREATSWORD_AUTO2),
        Map.entry("spear_onehand_auto", () -> Animations.SPEAR_ONEHAND_AUTO),
        // Native EF BIPED candidates for diagnostic use, not new defaults.
        Map.entry("sword_dash", () -> Animations.SWORD_DASH),
        Map.entry("dagger_dash", () -> Animations.DAGGER_DASH),
        Map.entry("greatsword_dash", () -> Animations.GREATSWORD_DASH),
        Map.entry("spear_dash", () -> Animations.SPEAR_DASH),
        Map.entry("longsword_liechtenauer_auto1", () -> Animations.LONGSWORD_LIECHTENAUER_AUTO1),
        Map.entry("longsword_liechtenauer_auto2", () -> Animations.LONGSWORD_LIECHTENAUER_AUTO2),
        Map.entry("longsword_liechtenauer_auto3", () -> Animations.LONGSWORD_LIECHTENAUER_AUTO3),
        Map.entry("spear_twohand_auto1", () -> Animations.SPEAR_TWOHAND_AUTO1),
        Map.entry("spear_twohand_auto2", () -> Animations.SPEAR_TWOHAND_AUTO2),
        // Additional EF Core BIPED, Tool_R candidates for operator comparison.
        Map.entry("sword_auto4", () -> Animations.TOOL_AUTO2),
        Map.entry("mob_uchigatana1", () -> Animations.BIPED_MOB_UCHIGATANA1),
        Map.entry("mob_uchigatana2", () -> Animations.BIPED_MOB_UCHIGATANA2),
        Map.entry("mob_uchigatana3", () -> Animations.BIPED_MOB_UCHIGATANA3),
        Map.entry("mob_onehand1", () -> Animations.BIPED_MOB_ONEHAND1),
        Map.entry("mob_onehand2", () -> Animations.BIPED_MOB_ONEHAND2),
        Map.entry("mob_tachi_special", () -> Animations.BIPED_MOB_TACHI),
        Map.entry("mob_longsword1", () -> Animations.BIPED_MOB_LONGSWORD1),
        Map.entry("mob_longsword2", () -> Animations.BIPED_MOB_LONGSWORD2),
        Map.entry("trident_auto1", () -> Animations.TRIDENT_AUTO1),
        Map.entry("trident_auto2", () -> Animations.TRIDENT_AUTO2),
        Map.entry("trident_auto3", () -> Animations.TRIDENT_AUTO3),
        Map.entry("axe_auto1", () -> Animations.AXE_AUTO1),
        Map.entry("axe_auto2", () -> Animations.AXE_AUTO2),
        Map.entry("es_basic_a3", () -> ESBasicSwordMotions.forCombo(new ResourceLocation("slashblade", "combo_a3"))),
        Map.entry("es_basic_a4", () -> ESBasicSwordMotions.forCombo(new ResourceLocation("slashblade", "combo_a4"))),
        Map.entry("es_upperslash", () -> ESBladeMotions.Motion.UPPERSLASH.animation),
        Map.entry("es_upperslash_jump", () -> ESBladeMotions.Motion.UPPERSLASH_JUMP.animation),
        Map.entry("es_aerial_cleave", () -> ESBladeMotions.Motion.AERIAL_CLEAVE.animation)
    );

    // Full-body/non-dash/Tool_R basic motions only. /preview MUST NOT execute
    // the effects or coordinate motion of a special art or a dash.
    private static final Set<String> PREVIEW_SAFE = Set.of(
        "uchigatana_auto1", "uchigatana_auto2", "uchigatana_auto3",
        "tachi_auto1", "tachi_auto2", "tachi_auto3",
        "longsword_auto1", "longsword_auto2", "longsword_auto3",
        "sword_auto1", "sword_auto2", "sword_auto3",
        "dagger_auto1", "dagger_auto2", "dagger_auto3",
        "greatsword_auto1", "greatsword_auto2", "spear_onehand_auto",
        "sword_auto4", "mob_uchigatana1", "mob_uchigatana2",
        "mob_uchigatana3", "mob_onehand1", "mob_onehand2",
        "mob_tachi_special", "mob_longsword1", "mob_longsword2",
        "trident_auto1", "trident_auto2", "trident_auto3",
        "axe_auto1", "axe_auto2"
    );

    // Deliberately narrow: only states whose motion routing has been inspected.
    private static final Set<String> TARGETS = Set.of(
        "combo_a1", "combo_a2", "combo_a3", "combo_a4", "combo_a4_ex", "combo_a5ex",
        "combo_c", "combo_b1", "combo_b2", "combo_b3", "combo_b4", "combo_b5",
        "combo_b6", "combo_b7", "upperslash", "upperslash_jump",
        "aerial_rave_a1", "aerial_rave_a2", "aerial_rave_a3",
        "aerial_rave_b3", "aerial_rave_b4", "aerial_cleave",
        "rapid_slash", "rising_star", "combo_b1_end", "combo_b_end", "combo_b7_end"
    );

    // Profiles combine EF weapon animations with dedicated SlashBlade motions.
    private static final Map<String,String> DEFAULTS = Map.ofEntries(
        Map.entry("combo_a1", "uchigatana_auto1"),
        Map.entry("combo_a2", "uchigatana_auto2"),
        Map.entry("combo_a3", "tachi_auto2"),
        Map.entry("combo_a4", "longsword_auto3"),
        Map.entry("combo_a4_ex", "longsword_auto3"),
        Map.entry("combo_a5ex", "tachi_auto3"),
        Map.entry("combo_c", "tachi_auto3"),
        Map.entry("combo_b1", "dagger_auto1"),
        Map.entry("combo_b2", "dagger_auto2"),
        Map.entry("combo_b3", "dagger_auto3"),
        Map.entry("combo_b4", "dagger_auto1"),
        Map.entry("combo_b5", "dagger_auto2"),
        Map.entry("combo_b6", "dagger_auto3"),
        Map.entry("combo_b7", "tachi_auto1"),
        Map.entry("combo_b1_end", "uchigatana_auto3"),
        Map.entry("combo_b_end", "uchigatana_auto3"),
        Map.entry("combo_b7_end", "uchigatana_auto3"),
        Map.entry("aerial_rave_a1", "uchigatana_air"),
        Map.entry("aerial_rave_a2", "uchigatana_air"),
        Map.entry("aerial_rave_a3", "uchigatana_air"),
        Map.entry("aerial_rave_b3", "uchigatana_air"),
        Map.entry("aerial_rave_b4", "uchigatana_air"),
        Map.entry("aerial_cleave", "es_aerial_cleave"),
        Map.entry("upperslash", "es_upperslash"),
        Map.entry("upperslash_jump", "es_upperslash_jump"),
        Map.entry("rapid_slash", "uchigatana_sheath_dash"),
        Map.entry("rising_star", "uchigatana_auto3")
    );

    // Only these four NORMAL attacks change with the experimental config.
    private static final Map<String,String> BASIC_A_DEFAULTS = Map.of(
            "combo_a1", "uchigatana_auto1",
            "combo_a2", "sword_auto2",
            "combo_a3", "es_basic_a3",
            "combo_a4", "es_basic_a4");

    public static boolean isBasicA(ResourceLocation combo) {
        return combo != null && "slashblade".equals(combo.getNamespace())
                && BASIC_A_DEFAULTS.containsKey(combo.getPath());
    }

    public static String defaultFor(ResourceLocation combo) {
        if (combo == null || !"slashblade".equals(combo.getNamespace())) return null;
        if (ESCoreMotionConfig.basicSwordAChain()) {
            String mapped = BASIC_A_DEFAULTS.get(combo.getPath());
            if (mapped != null) return mapped;
        }
        if (ESCoreMotionConfig.tachiSheathFusion() && "rapid_slash".equals(combo.getPath()))
            return "battojutsu_dash";
        if (ESCoreMotionConfig.fullNativeActionsEnabled()) {
            if ("rapid_slash".equals(combo.getPath())) return "es_rapid_dash";
            if ("rising_star".equals(combo.getPath())) return "es_rapid_rise";
            String ground = ESGroundMotions.motionName(combo);
            if (ground != null) return ground;
            String air = ESAirMotions.motionName(combo);
            if (air != null) return air;
        }
        return DEFAULTS.get(combo.getPath());
    }

    public record VisualTuning(int roll, int yaw) {}
    private record Preview(ItemStack sword, long untilTick, AttackAnimation animation) {}
    private static final Map<UUID, Map<String,String>> OVERRIDES = new ConcurrentHashMap<>();
    private static final Map<UUID, Map<String,VisualTuning>> VFX_TUNING = new ConcurrentHashMap<>();
    private static final Map<UUID, Preview> PREVIEWS = new ConcurrentHashMap<>();

    private ESAnimationProfiles() {}

    public static Set<String> names() { return Collections.unmodifiableSet(new TreeSet<>(MOTIONS.keySet())); }
    public static Set<String> targets() { return Collections.unmodifiableSet(new TreeSet<>(TARGETS)); }
    public static Set<String> previewSafe() { return Collections.unmodifiableSet(new TreeSet<>(PREVIEW_SAFE)); }

    public static boolean isTarget(String combo) { return TARGETS.contains(combo); }
    public static boolean isKnown(String motion) { return MOTIONS.containsKey(motion); }
    public static boolean canPreview(String motion) { return PREVIEW_SAFE.contains(motion); }

    /** Never put an aerial or dash animation in a standing Combo. */
    public static boolean isCompatible(String combo, String motion) {
        if (!TARGETS.contains(combo) || !MOTIONS.containsKey(motion)) return false;
        if (motion.startsWith("es_basic_"))
            return ("combo_a3".equals(combo) || "combo_a4".equals(combo))
                    && motion.equals("es_basic_" + combo.substring("combo_".length()));
        if (motion.startsWith("es_")) return motion.equals("es_" + combo);
        boolean aerial = combo.startsWith("aerial_");
        if (aerial) return motion.endsWith("_air");
        if ("rapid_slash".equals(combo))
            return "battojutsu_dash".equals(motion) || "uchigatana_sheath_dash".equals(motion)
                    || "tachi_dash".equals(motion) || "longsword_dash".equals(motion);
        return !motion.endsWith("_air") && !motion.endsWith("_dash");
    }

    public static AnimationAccessor<? extends AttackAnimation> asset(String motion) {
        if (motion == null) return null;
        // Internal state clips are not assignable or preview-safe command assets.
        if ("es_rapid_dash".equals(motion)) return ESRapidMotions.Beat.DASH.strike();
        if ("es_rapid_rise".equals(motion)) return ESRapidMotions.Beat.RISE.strike();
        if (motion.startsWith("es_ground_")) return ESGroundMotions.asset(motion);
        if (motion.startsWith("es_air_")) return ESAirMotions.asset(motion);
        Supplier<AnimationAccessor<? extends AttackAnimation>> getter = MOTIONS.get(motion);
        return getter == null ? null : getter.get();
    }

    static boolean hasOverride(ServerPlayer player, ResourceLocation combo) {
        if (combo == null || !"slashblade".equals(combo.getNamespace())) return false;
        var custom = OVERRIDES.get(player.getUUID());
        return custom != null && custom.containsKey(combo.getPath());
    }

    public static String motionName(ServerPlayer player, ResourceLocation combo) {
        if (combo == null || !"slashblade".equals(combo.getNamespace())) return null;
        Map<String,String> custom = OVERRIDES.get(player.getUUID());
        return custom == null ? defaultFor(combo)
                : custom.getOrDefault(combo.getPath(), defaultFor(combo));
    }

    public static AnimationAccessor<? extends AttackAnimation> resolve(ServerPlayer player, ResourceLocation combo) {
        String name = motionName(player, combo);
        if (name != null && ESCoreMotionConfig.basicSwordAChain() && isBasicA(combo)
                && name.equals(BASIC_A_DEFAULTS.get(combo.getPath()))) {
            return ESBasicSwordMotions.forCombo(combo, ESBladeTempo.forBlade(player.getMainHandItem()));
        }
        return name == null ? null : asset(name);
    }

    public static AnimationAccessor<? extends AttackAnimation> defaultMotion(ResourceLocation combo) {
        if (combo == null || !"slashblade".equals(combo.getNamespace())) return null;
        String name = defaultFor(combo);
        return name == null ? null : asset(name);
    }

    public static boolean assign(ServerPlayer player, String combo, String motion) {
        if (!isCompatible(combo, motion)) return false;
        OVERRIDES.computeIfAbsent(player.getUUID(), id -> new ConcurrentHashMap<>()).put(combo, motion);
        return true;
    }

    public static void clear(ServerPlayer player, String combo) {
        Map<String,String> current = OVERRIDES.get(player.getUUID());
        if (current != null) current.remove(combo);
    }

    public static VisualTuning tuning(ServerPlayer player, ResourceLocation combo) {
        Map<String,VisualTuning> current = VFX_TUNING.get(player.getUUID());
        if (current == null || combo == null) return new VisualTuning(0, 0);
        return current.getOrDefault(combo.getPath(), new VisualTuning(0, 0));
    }

    public static boolean tune(ServerPlayer player, String combo, int roll, int yaw) {
        if (!"rapid_slash".equals(combo) && !"rising_star".equals(combo)
                && !"combo_a1".equals(combo) && !"combo_a2".equals(combo)) return false;
        if (Math.abs(roll) > 180 || Math.abs(yaw) > 180) return false;
        VFX_TUNING.computeIfAbsent(player.getUUID(), id -> new ConcurrentHashMap<>())
            .put(combo, new VisualTuning(roll, yaw));
        return true;
    }

    public static void beginPreview(ServerPlayer player, String motion) {
        AnimationAccessor<? extends AttackAnimation> selected = asset(motion);
        if (selected != null && canPreview(motion)) beginCoreArtPreview(player, selected);
    }

    /** For the operator-only, explicitly allowlisted EF Core art preview command. */
    public static void beginCoreArtPreview(ServerPlayer player,
            AnimationAccessor<? extends AttackAnimation> selected) {
        if (selected != null)
            PREVIEWS.put(player.getUUID(), new Preview(player.getMainHandItem(),
                    player.level().getGameTime() + 45, selected.get()));
    }

    /**
     * Only the exact animation being previewed is hit-disabled. Starting an
     * unrelated EF skill must never inherit a temporary preview's hit veto.
     */
    public static boolean isPreviewAnimation(LivingEntity entity, AttackAnimation animation) {
        if (!isPreviewActive(entity) || !(entity instanceof ServerPlayer player)) return false;
        Preview preview = PREVIEWS.get(player.getUUID());
        return preview != null && preview.animation() == animation;
    }

    public static void endPreview(ServerPlayer player) {
        PREVIEWS.remove(player.getUUID());
    }

    public static boolean isPreviewActive(net.minecraft.world.entity.LivingEntity entity) {
        if (!(entity instanceof ServerPlayer player) || !CombatOwnership.isManagedSword(player)) return false;
        Preview preview = PREVIEWS.get(player.getUUID());
        return preview != null && preview.sword() == player.getMainHandItem()
                && preview.untilTick() >= player.level().getGameTime();
    }

    public static void reset(ServerPlayer player) {
        OVERRIDES.remove(player.getUUID());
        VFX_TUNING.remove(player.getUUID());
        PREVIEWS.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player.level().isClientSide()
                || !(event.player instanceof ServerPlayer player)) return;
        if (PREVIEWS.containsKey(player.getUUID()) && !isPreviewActive(player)) endPreview(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) reset(player);
    }
}
