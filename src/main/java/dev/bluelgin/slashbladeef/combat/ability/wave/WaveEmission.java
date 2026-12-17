package dev.bluelgin.slashbladeef.combat.ability.wave;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.combat.ability.*;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.slasharts.Drive;
import mods.flammpfeil.slashblade.util.KnockBacks;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import java.util.Objects;

/** A typed, native-authority primitive. An explicitly requested child is one
 * native emission; root/cast lifetime and queue budgets are provided by M01.
 * No implicit on-hit fan-out, no new damage executor, no extra cost. */
public final class WaveEmission {
    public static final AbilityType<Spec> TYPE=new AbilityType<>(new ResourceLocation("sb_ef_bridge","emit_wave"),Spec.class);
    private WaveEmission(){}
    public record Spec(WaveDefinition definition,float roll,float yawRadians,int lifetime,Vec3 offset,
                       boolean critical,double damageRatio,KnockBacks knockback,float speed,float baseSize,
                       int pierce,boolean noClip,Integer color, AbilityDispatcher.HitFollowUp onHit) {
        public Spec(WaveDefinition definition,float roll,float yawRadians,int lifetime,Vec3 offset,
                    boolean critical,double damageRatio,KnockBacks knockback,float speed,float baseSize,
                    int pierce,boolean noClip,Integer color) {
            this(definition,roll,yawRadians,lifetime,offset,critical,damageRatio,knockback,speed,baseSize,
                    pierce,noClip,color,null);
        }
        public Spec{
            Objects.requireNonNull(definition);Objects.requireNonNull(offset);Objects.requireNonNull(knockback);
            if(!Float.isFinite(roll)||!Float.isFinite(yawRadians)||Math.abs(yawRadians)>Math.PI*2
                    ||lifetime<1||lifetime>100||!Double.isFinite(offset.lengthSqr())||offset.lengthSqr()>16
                    ||!Double.isFinite(damageRatio)||damageRatio<0||damageRatio>32
                    ||!Float.isFinite(speed)||speed<.05f||speed>8
                    ||!Float.isFinite(baseSize)||baseSize<.1f||baseSize>4||pierce<0||pierce>8)
                throw new IllegalArgumentException("wave emission bounds");
        }
    }
    public static void register(){
        AbilityDispatcher.register(TYPE,new AbilityExecutor<Spec>(){
            @Override public Decision preflight(ServerLevel level,CastContext cast,Spec spec){
                if(!ESCoreMotionConfig.reconstructDrive())return Decision.UNSUPPORTED;
                if(spec.onHit()!=null&&!AbilityDispatcher.supportsHitFollowUp(spec.onHit()))return Decision.REJECT;
                ServerPlayer owner=level.getServer().getPlayerList().getPlayer(cast.owner());
                return owner!=null&&owner.level()==level&&owner.isAlive()&&CombatOwnership.isManagedSword(owner)
                        &&AbilityRuntime.canAcceptWave(level)?Decision.ACCEPT:Decision.REJECT;
            }
            @Override public ActionLedger.Authority authority(){return ActionLedger.Authority.NATIVE;}
            @Override public void execute(ServerLevel level,AbilityAction action,Spec s){
                ServerPlayer owner=level.getServer().getPlayerList().getPlayer(action.cast().owner());
                if(owner==null||owner.level()!=level)throw new IllegalStateException("owner gone");
                int color=s.color()!=null?s.color():action.cast().bladeSnapshot().getCapability(ItemSlashBlade.BLADESTATE)
                        .map(ISlashBladeState::getColorCode).orElse(0xff3333ff);
                var drive=WaveProfiles.withDefinition(s.definition(),false,()->Drive.doSlash(owner,s.roll(),s.yawRadians(),
                        s.lifetime(),color,s.offset(),s.critical(),s.damageRatio(),s.knockback(),s.speed()));
                if(drive==null||!AbilityRuntime.hasPendingWave(drive))throw new IllegalStateException("native emission not adopted; no retry");
                if(s.onHit()!=null) AbilityRuntime.setWaveHitFollowUp(drive,s.onHit());
                drive.setBaseSize(s.baseSize());drive.setPierce((byte)s.pierce());drive.setNoClip(s.noClip());
            }
        });
    }
    /** Same accepted cast and explicit parent, including delayed children.
     * MANAGED_OWNER cancels on swap, death, logout, or leaving combat.
     * The owner's actual release-time pose/aim is used by the native factory. */
    public static AbilityDispatcher.Result submit(ServerLevel level,CastContext cast,AbilityAction parent,Spec spec,int delay){
        return AbilityDispatcher.submit(level,cast,parent,new AbilityRequest<>(TYPE,spec),delay,AbilityDispatcher.Lifetime.MANAGED_OWNER);
    }
}
