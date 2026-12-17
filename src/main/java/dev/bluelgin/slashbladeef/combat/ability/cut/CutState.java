package dev.bluelgin.slashbladeef.combat.ability.cut;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Persistent presentation provenance only. Native entity owns every attack,
 * effect, target query and lifetime. No stored action is reissued on restore. */
public record CutState(UUID owner, UUID cast, UUID action, long session, int stage) {
    private static final String KEY = "ESBSpatialCut";
    public CutState {
        Objects.requireNonNull(owner); Objects.requireNonNull(cast); Objects.requireNonNull(action);
        if (session < 0 || stage < 0 || stage > 3) throw new IllegalArgumentException("cut provenance");
    }
    public record Saved(CutState state,int age) {
        public Saved { Objects.requireNonNull(state); if(age<0||age>1001)throw new IllegalArgumentException("cut age"); }
    }
    public void save(CompoundTag root,int age) {
        CompoundTag data = new CompoundTag();
        data.putInt("Version", 2);data.putInt("Age",Math.max(0,Math.min(1001,age)));
        data.putUUID("Owner", owner); data.putUUID("Cast", cast); data.putUUID("Action", action);
        data.putLong("Session", session); data.putInt("Stage", stage);
        root.put(KEY, data);
    }
    public static Saved read(CompoundTag root) {
        if (!root.contains(KEY, 10)) return null;
        CompoundTag data = root.getCompound(KEY);
        int version=data.getInt("Version");
        if ((version!=1&&version!=2) || !data.hasUUID("Owner") || !data.hasUUID("Cast")
                || !data.hasUUID("Action")) return null;
        try { return new Saved(new CutState(data.getUUID("Owner"), data.getUUID("Cast"),
                data.getUUID("Action"), data.getLong("Session"), data.getInt("Stage")),
                version==1?0:data.getInt("Age")); }
        catch (IllegalArgumentException invalid) { return null; }
    }
}
