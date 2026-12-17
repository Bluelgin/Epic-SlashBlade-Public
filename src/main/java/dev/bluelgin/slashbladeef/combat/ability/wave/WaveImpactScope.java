package dev.bluelgin.slashbladeef.combat.ability.wave;

import dev.bluelgin.slashbladeef.combat.ability.defense.DefensePolicy;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseDiagnostics;
import dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope;
import mods.flammpfeil.slashblade.entity.EntityDrive;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;

/** Compatibility facade for the wave-specific reaction code. All EF guard
 * hooks now share DefenseScope with spatial cuts and future capabilities. */
public final class WaveImpactScope {
    public enum Outcome { NONE, GUARD, GUARD_BREAK, PARRY }
    private WaveImpactScope(){}
    public static final class Attempt implements AutoCloseable {
        private final DefenseScope scope;
        private Attempt(DefenseScope scope){this.scope=scope;}
        public Outcome outcome(){return Outcome.valueOf(scope.outcome().name());}
        public void hurtResult(DamageSource source,Entity target,boolean accepted){
            DefenseScope.hurtResult(source,target,accepted);
            DefenseDiagnostics.record(source,target,scope);
        }
        @Override public void close(){scope.close();}
    }
    public static Attempt open(EntityDrive drive,Entity target,DamageSource source,WaveState state){
        return new Attempt(DefenseScope.open(drive,target,source,
                DefensePolicy.wave(state.definition().enhancedGuard(),state.guardMultiplier()),
                drive.getDeltaMovement()));
    }
}
