package dev.bluelgin.slashbladeef.combat.ability.sword;

import dev.bluelgin.slashbladeef.combat.ability.defense.KnockbackSnapshot;

public interface SwordHitAccess {
    void esb$prepareKnockback(KnockbackSnapshot snapshot);
    boolean esb$intercepted();
    boolean esb$grounded();
}
