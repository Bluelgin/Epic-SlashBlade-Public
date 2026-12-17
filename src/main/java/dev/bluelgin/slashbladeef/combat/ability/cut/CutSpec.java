package dev.bluelgin.slashbladeef.combat.ability.cut;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Explicit targeting is a separate opt-in API, not native lock-on mutation.
 * The pinned Super factory accepts EXCLUSIONS, never an inclusion list. */
public record CutSpec(Variant variant,Aim aim,List<UUID> superExclusions,Parameters parameters) {
    public enum Variant { NORMAL, JUST, SUPER }
    public sealed interface Aim permits NativeAim,Fixed,Target {}
    public record NativeAim() implements Aim {}
    public record Fixed(double x,double y,double z) implements Aim {
        public Fixed {
            if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))
                throw new IllegalArgumentException("nonfinite cut position");
        }
    }
    public record Target(UUID entity) implements Aim {
        public Target { Objects.requireNonNull(entity); }
    }
    /** Native raw damage ratio, not final HP damage. Native reach, repeated
     * pulses and potion burst remain unchanged. Explicit fixed/target API only. */
    public record Parameters(double damageRatio,int lifetime,Integer color){
        public static final Parameters DEFAULT=new Parameters(1.0,10,null);
        public Parameters {
            if(!Double.isFinite(damageRatio)||damageRatio<0||damageRatio>8||lifetime<2||lifetime>80)
                throw new IllegalArgumentException("cut parameters out of bounds");
        }
    }
    public CutSpec {
        Objects.requireNonNull(variant);Objects.requireNonNull(aim);Objects.requireNonNull(parameters);
        superExclusions=List.copyOf(superExclusions);
        if(superExclusions.size()>16||new HashSet<>(superExclusions).size()!=superExclusions.size()
                ||(variant!=Variant.SUPER&&!superExclusions.isEmpty())
                ||(variant==Variant.SUPER&&!(aim instanceof NativeAim))
                ||(aim instanceof NativeAim&&!parameters.equals(Parameters.DEFAULT)))
            throw new IllegalArgumentException("cut target policy");
    }
    public CutSpec(Variant variant,Aim aim,List<UUID> exclusions){this(variant,aim,exclusions,Parameters.DEFAULT);}
    public CutSpec(Variant variant){this(variant,new NativeAim(),List.of());}
    public CutSpec(Variant variant,Aim aim){this(variant,aim,List.of());}
    public CutSpec(Variant variant,Aim aim,Parameters parameters){this(variant,aim,List.of(),parameters);}
}
