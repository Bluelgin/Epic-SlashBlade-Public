package dev.bluelgin.slashbladeef.combat.ability.sword;

import mods.flammpfeil.slashblade.entity.*;

/** Native entity semantics, not blade names or weapon schools. */
public enum SwordKind {
    BASIC, SPIRAL, STORM, BLISTERING, HEAVY_RAIN;
    public static SwordKind of(EntityAbstractSummonedSword sword){
        Class<?> type=sword.getClass();
        if(type==EntityAbstractSummonedSword.class)return BASIC;
        if(type==EntitySpiralSwords.class)return SPIRAL;
        if(type==EntityStormSwords.class)return STORM;
        if(type==EntityBlisteringSwords.class)return BLISTERING;
        if(type==EntityHeavyRainSwords.class)return HEAVY_RAIN;
        return null;
    }
    public static boolean armed(EntityAbstractSummonedSword sword){
        return switch(of(sword)){
            case BASIC -> true;
            case SPIRAL -> ((EntitySpiralSwords)sword).itFired();
            case STORM -> ((EntityStormSwords)sword).itFired();
            case BLISTERING -> ((EntityBlisteringSwords)sword).itFired();
            case HEAVY_RAIN -> ((EntityHeavyRainSwords)sword).itFired();
        };
    }
    public enum Phase { STANDBY, ARMED, FLIGHT, EMBEDDED, GROUNDED }
    public static Phase phase(EntityAbstractSummonedSword sword){
        if(sword.getHitEntity()!=null)return Phase.EMBEDDED;
        if(sword instanceof SwordHitAccess access&&access.esb$grounded())return Phase.GROUNDED;
        if(of(sword)==BASIC)return Phase.FLIGHT;
        if(!armed(sword))return Phase.STANDBY;
        return sword.isPassenger()?Phase.ARMED:Phase.FLIGHT;
    }
}
