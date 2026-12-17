package dev.bluelgin.slashbladeef.combat.ability.defense;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.phys.Vec3;
import yesman.epicfight.world.damagesource.EpicFightDamageTypeTags;
import java.util.ArrayDeque;
import java.util.Objects;

/** One synchronous native damage attempt, no extra damage or resource charge.
 * Exact source object AND victim for every victim-aware hook. The source-only
 * EF isBlockableSource hook additionally requires the real facing callback
 * for this same attempt. Never carry a scope between ticks. */
public final class DefenseScope implements AutoCloseable {
    public enum Outcome { NONE, GUARD, GUARD_BREAK, PARRY }
    private static final ThreadLocal<ArrayDeque<DefenseScope>> STACK=new ThreadLocal<>();
    private final Entity direct,target;
    private final DamageSource source;
    private final DefensePolicy policy;
    private final Vec3 incoming;
    private final Runnable beforeGuardKnockback;
    private boolean facingSeen,paymentSeen,guardBreak,hurtSeen,hurtAccepted,closed,debitAccepted;
    private int paymentCalls,hurtCalls;
    private float originalCost,requestedCost;
    private Outcome outcome=Outcome.NONE;
    private DefenseScope(Entity direct,Entity target,DamageSource source,DefensePolicy policy,Vec3 incoming,Runnable beforeGuardKnockback){
        this.direct=Objects.requireNonNull(direct);this.target=Objects.requireNonNull(target);
        this.source=Objects.requireNonNull(source);this.policy=Objects.requireNonNull(policy);
        this.incoming=incoming;this.beforeGuardKnockback=beforeGuardKnockback;
        if(source.getDirectEntity()!=direct)throw new IllegalArgumentException("wrong defense source");
    }
    public static DefenseScope open(Entity direct,Entity target,DamageSource source,DefensePolicy policy,Vec3 incoming){
        return open(direct,target,source,policy,incoming,null);
    }
    public static DefenseScope open(Entity direct,Entity target,DamageSource source,DefensePolicy policy,Vec3 incoming,Runnable beforeGuardKnockback){
        DefenseScope scope=new DefenseScope(direct,target,source,policy,incoming,beforeGuardKnockback);
        var stack=STACK.get();
        if(stack==null){stack=new ArrayDeque<>();STACK.set(stack);}
        stack.push(scope);return scope;
    }
    /** An unrelated nested native AttackManager invocation must not inherit
     * the enclosing attempt even if an add-on reused its DamageSource. */
    public static void withoutScope(Runnable action){
        var saved=STACK.get();
        if(saved==null){action.run();return;}
        STACK.remove();
        try{action.run();}finally{STACK.set(saved);}
    }
    private static DefenseScope current(){var s=STACK.get();return s==null?null:s.peek();}
    private boolean matches(DamageSource candidate){return candidate==source&&candidate.getDirectEntity()==direct;}
    private boolean matches(DamageSource candidate,Entity victim){return victim==target&&matches(candidate);}
    @Override public void close(){
        var stack=STACK.get();
        if(closed||stack==null||stack.peek()!=this)throw new IllegalStateException("defense scope order");
        closed=true;stack.pop();if(stack.isEmpty())STACK.remove();
    }
    public Outcome outcome(){return outcome;}
    public record Trace(DefensePolicy.Reaction reaction,boolean facing,int payments,float originalCost,float requestedCost,
                        boolean debitAccepted,int hurts,boolean hurtAccepted,Outcome outcome){}
    public Trace trace(){return new Trace(policy.reaction(),facingSeen,paymentCalls,originalCost,requestedCost,
            debitAccepted,hurtCalls,hurtAccepted,outcome);}
    public boolean canceledHit(){return hurtSeen&&!hurtAccepted&&outcome!=Outcome.NONE;}
    /** Exact native hurt result, not a guess from a damage event or animation. */
    public static void hurtResult(DamageSource source,Entity target,boolean accepted){
        var a=current();
        if(a!=null&&a.matches(source,target)){a.hurtSeen=true;a.hurtCalls++;a.hurtAccepted|=accepted;}
    }
    public static boolean supports(DamageSource source){
        return source.is(DamageTypes.INDIRECT_MAGIC)&&ordinary(source);
    }
    private static boolean ordinary(DamageSource source){
        return !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                &&!source.is(EpicFightDamageTypeTags.UNBLOCKALBE)
                &&!source.is(EpicFightDamageTypeTags.GUARD_PUNCTURE);
    }
    private boolean supportsHooks(DamageSource source){
        return supports(source) || (policy==DefensePolicy.localMelee()
                && source.getEntity()==direct && source.is(DamageTypes.PLAYER_ATTACK) && ordinary(source));
    }
    public static boolean blockable(DamageSource source){
        var a=current();
        return a!=null&&a.facingSeen&&a.policy.enhanced()&&a.matches(source)&&supports(source);
    }
    private static Vec3 planar(Vec3 v){
        if(v==null)return null;
        Vec3 p=new Vec3(v.x,0,v.z);double sq=p.lengthSqr();
        return Double.isFinite(sq)&&sq>1e-10?p.normalize():null;
    }
    /** Radial cuts point from defender toward the actual cut center. At the
     * center, fall back to real caster position, never to the defender's look. */
    private Vec3 position(){
        Vec3 toward=switch(policy.direction()){
            case NATIVE -> null;
            case TRAVEL -> planar(incoming==null?null:incoming.scale(-1));
            case RADIAL -> {
                Vec3 radial=planar(direct.position().subtract(target.position()));
                Entity owner=source.getEntity();
                if(radial==null&&owner!=null&&owner!=target)radial=planar(owner.position().subtract(target.position()));
                yield radial;
            }
        };
        return toward==null?source.getSourcePosition():target.position().add(toward);
    }
    public static Vec3 guardSourcePosition(DamageSource source,Entity target){
        var a=current();
        if(a==null||!a.matches(source,target))return source.getSourcePosition();
        if(!a.supportsHooks(source))return source.getSourcePosition();
        a.facingSeen=true;
        // Preserve the existing travel-facing behavior even for native-only waves.
        return a.position();
    }
    /** Only redirect knockback for opted-in radial cuts. Wave knockback and
     * all other EF weapons keep their established native position. */
    public static Vec3 guardKnockbackPosition(DamageSource source,Entity target,Vec3 original){
        var a=current();
        if(a==null||!a.matches(source,target)||!a.policy.enhanced()
                ||!a.supportsHooks(source))return original;
        if(a.beforeGuardKnockback!=null)a.beforeGuardKnockback.run();
        if(a.policy.direction()!=DefensePolicy.Direction.RADIAL)return original;
        Vec3 p=a.position();return p==null?original:p;
    }
    public static float guardCost(DamageSource source,Entity target,float original){
        var a=current();
        if(a==null||!a.matches(source,target)||!a.supportsHooks(source))return original;
        return a.policy.cost(original);
    }
    /** Observe the result of the actual single EF consumeForSkill invocation.
     * The requested cost is not a measured stamina delta. */
    public static void paymentResult(DamageSource source,Entity target,float original,float requested,boolean paid){
        var a=current();
        if(a==null||!a.matches(source,target)||!a.supportsHooks(source))return;
        a.paymentSeen=true;a.paymentCalls++;a.originalCost=original;a.requestedCost=requested;a.debitAccepted=paid;
    }
    public static void guardMotion(Entity target,boolean broken){
        var a=current();
        if(a!=null&&a.target==target&&a.paymentSeen&&broken)a.guardBreak=true;
    }
    public static void confirmed(DamageSource source,Entity target,boolean parried){
        var a=current();
        if(a==null||!a.matches(source,target)||!a.paymentSeen)return;
        a.outcome=parried?Outcome.PARRY:a.guardBreak?Outcome.GUARD_BREAK:Outcome.GUARD;
    }
}
