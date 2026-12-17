package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.combat.ESBladeTempo.Tier;
import yesman.epicfight.api.animation.types.EntityState;
import yesman.epicfight.api.animation.AnimationManager.AnimationAccessor;
import yesman.epicfight.api.animation.AnimationManager.AnimationBuilder;
import yesman.epicfight.api.animation.property.AnimationProperty.AttackPhaseProperty;
import yesman.epicfight.api.animation.property.AnimationProperty.AttackAnimationProperty;
import yesman.epicfight.api.asset.AssetAccessor;
import yesman.epicfight.api.animation.types.AttackAnimation;
import yesman.epicfight.api.animation.types.DynamicAnimation;
import yesman.epicfight.api.utils.math.ValueModifier;
import yesman.epicfight.gameasset.Armatures;
import yesman.epicfight.world.capabilities.entitypatch.LivingEntityPatch;

import java.util.EnumMap;
import java.util.Locale;

/**
 * EF Core animation-only sources: reference installed EF animation JSON,
 * never execute original skills, movement or extra attacks. ESB's one
 * AttackAnimation phase alone owns each strike's EF collider damage.
 */
public final class ESBranchMotions {
    public enum Branch { SWEEP }

    private static final EnumMap<Branch, EnumMap<Tier, AnimationAccessor<AttackAnimation>>> REGISTERED =
            new EnumMap<>(Branch.class);

    private ESBranchMotions() {}

    static void registerInto(AnimationBuilder builder) {
        for (Branch branch : Branch.values()) {
            EnumMap<Tier, AnimationAccessor<AttackAnimation>> tiers = new EnumMap<>(Tier.class);
            for (Tier tier : Tier.values()) {
                String path = "biped/combat/branch_" + branch.name().toLowerCase(Locale.ROOT)
                        + "_" + tier.name().toLowerCase(Locale.ROOT);
                tiers.put(tier, builder.nextAccessor(path,
                        accessor -> new BranchAttack(tier, accessor)));
            }
            REGISTERED.put(branch, tiers);
        }
    }

    public static AnimationAccessor<AttackAnimation> forBranch(Branch branch, Tier tier) {
        var tiers = REGISTERED.get(branch);
        return tiers == null ? null : tiers.get(tier);
    }

    static boolean isBranch(AssetAccessor<?> accessor) {
        return REGISTERED.values().stream().anyMatch(tiers -> tiers.containsValue(accessor));
    }

    public static boolean isPlaying(LivingEntityPatch<?> patch) {
        if (patch == null) return false;
        for (var tiers : REGISTERED.values()) {
            for (var accessor : tiers.values()) {
                var playback = patch.getAnimator().getPlayer(accessor).orElse(null);
                if (playback != null && accessor.equals(playback.getRealAnimation())) return true;
            }
        }
        return false;
    }

    private static final class BranchAttack extends AttackAnimation {
        private final Tier tier;

        BranchAttack(Tier tier, AnimationAccessor<AttackAnimation> accessor) {
            // Rotation is visually complete at about 0.35 seconds. Keep the
            // admitted sweep's contact, recovery, damage and motion unchanged.
            super(0.07F, accessor, Armatures.BIPED,
                    new Phase(0.0F, 0.08F, 0.15F, 0.30F, 0.43F, 1.0F,
                            Armatures.BIPED.get().toolR, null));
            this.tier = tier;
            setResourceLocation("epicfight", "biped/skill/sweeping_edge");
            addProperty(AttackAnimationProperty.BASIS_ATTACK_SPEED, 1.6F);
            addProperty(AttackAnimationProperty.ATTACK_SPEED_FACTOR, 0.45F);
            addProperty(AttackPhaseProperty.DAMAGE_MODIFIER, ValueModifier.multiplier(0.80F));
            addProperty(AttackPhaseProperty.MAX_STRIKES_MODIFIER, ValueModifier.setter(3));
            float contact = phases[0].contact;
            stateSpectrumBlueprint.removeState(EntityState.MOVEMENT_LOCKED)
                    .newTimePair(0.0F, contact)
                    .addState(EntityState.MOVEMENT_LOCKED, true);
        }

        @Override
        protected boolean shouldMove(float elapsed) {
            return false;
        }

        @Override
        public float getPlaySpeed(LivingEntityPatch<?> patch, DynamicAnimation animation) {
            return super.getPlaySpeed(patch, animation) * tier.rate;
        }
    }
}
