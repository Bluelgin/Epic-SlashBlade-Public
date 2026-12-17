package dev.bluelgin.slashbladeef.combat.ability.cut;

/** Attached to the exact native entity. Null means untouched native rendering. */
public interface CutAccess {
    CutState esb$cutState();
    boolean esb$isSuperCut();
    void esb$markSuperCut();
}
