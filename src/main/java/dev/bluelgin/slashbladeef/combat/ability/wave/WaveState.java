package dev.bluelgin.slashbladeef.combat.ability.wave;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.Objects;

/** Detached projectile state. Native action is original provenance; reflection
 * creates an explicit new ownership phase, never a new paid player cast. */
public final class WaveState {
    public static final int MAX_HITS=512, MAX_REFLECTIONS=2;
    private final UUID cast,action,originalOwner;
    private UUID owner;
    private final int stage;
    private final long chargeSession;
    private final WaveDefinition definition;
    private int phase;
    private double pressure;
    private final Set<UUID> attempted=new LinkedHashSet<>();
    public WaveState(UUID cast,UUID action,UUID owner,int stage,double pressure){
        this(cast,action,owner,stage,pressure,0);
    }
    public WaveState(UUID cast,UUID action,UUID owner,int stage,double pressure,long chargeSession){
        this(cast,action,owner,owner,stage,0,pressure,Set.of(),chargeSession,WaveDefinition.DEFAULT);
    }
    public WaveState(UUID cast,UUID action,UUID originalOwner,UUID owner,int stage,int phase,double pressure,Set<UUID> hits){
        this(cast,action,originalOwner,owner,stage,phase,pressure,hits,0);
    }
    public WaveState(UUID cast,UUID action,UUID originalOwner,UUID owner,int stage,int phase,double pressure,Set<UUID> hits,long chargeSession){
        this(cast,action,originalOwner,owner,stage,phase,pressure,hits,chargeSession,WaveDefinition.DEFAULT);
    }
    public WaveState(UUID cast,UUID action,UUID originalOwner,UUID owner,int stage,int phase,double pressure,Set<UUID> hits,long chargeSession,WaveDefinition definition){
        this.definition=Objects.requireNonNull(definition);
        this.cast=Objects.requireNonNull(cast);this.action=Objects.requireNonNull(action);
        this.originalOwner=Objects.requireNonNull(originalOwner);this.owner=Objects.requireNonNull(owner);
        if(chargeSession<0||stage<0||stage>3||phase<0||phase>MAX_REFLECTIONS||!Double.isFinite(pressure)||pressure<=0||pressure>100
                ||hits.size()>MAX_HITS||hits.stream().anyMatch(Objects::isNull))throw new IllegalArgumentException("wave state");
        this.stage=stage;this.chargeSession=chargeSession;this.phase=phase;this.pressure=pressure;attempted.addAll(hits);
    }
    public static double initialPressure(double width,double velocity,int stage){
        if(!Double.isFinite(width)||!Double.isFinite(velocity))return 20;
        return Math.max(1,Math.min(100,10+10*width+8*Math.max(0,velocity)+5*stage));
    }
    public UUID cast(){return cast;} public UUID action(){return action;}
    public UUID originalOwner(){return originalOwner;} public UUID owner(){return owner;}
    public WaveDefinition definition(){return definition;}
    public long chargeSession(){return chargeSession;} public int stage(){return stage;} public int phase(){return phase;} public double pressure(){return pressure;}
    public Set<UUID> hits(){return Set.copyOf(attempted);}
    public boolean full(){return attempted.size()>=MAX_HITS;}
    public boolean canAttempt(UUID target){return target!=null&&!full()&&!attempted.contains(target);}
    public boolean attempt(UUID target){return canAttempt(target)&&attempted.add(target);}
    /** An explicit third-party native setShooter after adoption is not a paid cast or parry.
     * Retain hit history and reflection limit, but synchronize current provenance. */
    public boolean rebind(UUID current){
        if(current==null||current.equals(owner))return false;
        owner=current;return true;
    }
    public boolean reflect(UUID defender){
        if(!definition.reflect()||defender==null||defender.equals(owner)||phase>=MAX_REFLECTIONS||pressure<=1)return false;
        owner=defender;phase++;pressure*=.8;attempted.clear();return true;
    }
    /** Returns true if the wave retains energy. No change to damage ratio. */
    public boolean lose(double amount){
        if(!Double.isFinite(amount)||amount<0)throw new IllegalArgumentException("pressure loss");
        pressure=Math.max(0,pressure-amount);
        return pressure>1e-6;
    }
    public float guardMultiplier(){return (float)Math.max(.75,Math.min(4,pressure/20));}
}
