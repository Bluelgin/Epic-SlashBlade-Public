package dev.bluelgin.slashbladeef.combat.ability.defense;

import java.util.Objects;

/** Per-attack capability, never a weapon-name profile. EF remains the owner
 * of facing, stamina, guard penalty, parry timing and defense animations.
 * Reactions are applied by the ability which owns the actual native effect. */
public record DefensePolicy(boolean enhanced, Direction direction, Reaction reaction, float staminaScale) {
    public enum Direction { NATIVE, TRAVEL, RADIAL }
    public enum Reaction { PROJECTILE, LOCAL_PHASE }
    public DefensePolicy {
        Objects.requireNonNull(direction); Objects.requireNonNull(reaction);
        if(!Float.isFinite(staminaScale)||staminaScale<.25f||staminaScale>4f)
            throw new IllegalArgumentException("defense stamina scale");
    }
    public static DefensePolicy wave(boolean enhanced,float scale){
        return new DefensePolicy(enhanced,Direction.TRAVEL,Reaction.PROJECTILE,scale);
    }
    public static DefensePolicy cut(boolean critical){
        return new DefensePolicy(true,Direction.RADIAL,Reaction.LOCAL_PHASE,critical?1.25f:1f);
    }
    private static final DefensePolicy LOCAL_MELEE = new DefensePolicy(false,Direction.NATIVE,Reaction.LOCAL_PHASE,1f);
    public static DefensePolicy localMelee(){return LOCAL_MELEE;}
    public static DefensePolicy localIndirect(){
        return new DefensePolicy(true,Direction.RADIAL,Reaction.LOCAL_PHASE,1f);
    }
    public float cost(float nativeCost){
        if(!enhanced||!Float.isFinite(nativeCost)||nativeCost<0)return nativeCost;
        float scaled=nativeCost*staminaScale;
        return Float.isFinite(scaled)?scaled:nativeCost;
    }
}
