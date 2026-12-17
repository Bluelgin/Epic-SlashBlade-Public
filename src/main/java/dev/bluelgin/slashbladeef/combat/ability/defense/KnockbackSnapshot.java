package dev.bluelgin.slashbladeef.combat.ability.defense;

import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.LivingEntity;

/** Exact transient native pre-hit tag, isolated only for a confirmed
 * defense or immediately before EF's own guard knockback. Never remove
 * a newer replacement written by another callback. */
public final class KnockbackSnapshot {
    public static final String KEY="knockback_factor";
    private final LivingEntity target;
    private final Tag prior,created;
    private boolean detached;
    private KnockbackSnapshot(LivingEntity target,Tag prior,Tag created){
        this.target=target;this.prior=prior;this.created=created;
    }
    public static KnockbackSnapshot capture(LivingEntity target,Runnable callback){
        Tag before=target.getPersistentData().get(KEY);
        Tag prior=before==null?null:before.copy();
        callback.run();
        Tag after=target.getPersistentData().get(KEY);
        return after!=null&&after!=before?new KnockbackSnapshot(target,prior,after):null;
    }
    public boolean matches(LivingEntity target){return this.target==target;}
    public void detach(){
        if(!detached&&target.getPersistentData().get(KEY)==created){
            target.getPersistentData().remove(KEY);detached=true;
        }
    }
    public void finish(boolean canceled){
        if(canceled)detach();
        if(detached&&target.getPersistentData().get(KEY)==null&&prior!=null)
            target.getPersistentData().put(KEY,prior);
    }
}
