package dev.bluelgin.slashbladeef.combat.ability.cut;

import dev.bluelgin.slashbladeef.CombatOwnership;
import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import dev.bluelgin.slashbladeef.combat.ability.*;
import dev.bluelgin.slashbladeef.config.ESCoreMotionConfig;
import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.capability.concentrationrank.ConcentrationRankCapabilityProvider;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.slasharts.JudgementCut;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;

/** Explicit opt-in composition. Native aim delegates to original factories.
 * Explicit fixed/target aim constructs the same native entity BEFORE insertion,
 * preserving native damage/lifetime and events; never edits blade lock-on. */
public final class CutEmission {
    public static final AbilityType<CutSpec> TYPE=new AbilityType<>(new ResourceLocation(
            SlashBladeEpicFightBridge.MOD_ID,"emit_cut"),CutSpec.class);
    private static final double MAX_DISTANCE_SQR=32*32;
    private CutEmission(){}
    private static List<Entity> exclusions(ServerLevel level,CutSpec spec){
        var resolved=new ArrayList<Entity>();
        for(var id:spec.superExclusions()){
            Entity e=level.getEntity(id);
            // Fail closed: never silently widen an exclusion list.
            if(e==null)return null;
            resolved.add(e);
        }
        return resolved;
    }
    private static Vec3 explicitPosition(ServerLevel level,ServerPlayer owner,CutSpec.Aim aim){
        Vec3 p;
        if(aim instanceof CutSpec.Fixed fixed)p=new Vec3(fixed.x(),fixed.y(),fixed.z());
        else if(aim instanceof CutSpec.Target target){
            Entity e=level.getEntity(target.entity());
            if(e==null||e==owner||!e.isAlive()||e.isSpectator()||!e.isPickable())return null;
            p=e.getEyePosition(1);
        }else return null;
        if(!Double.isFinite(p.lengthSqr())||owner.position().distanceToSqr(p)>MAX_DISTANCE_SQR)return null;
        BlockPos block=BlockPos.containing(p);
        return !level.isOutsideBuildHeight(block)&&level.getWorldBorder().isWithinBounds(block)
                &&level.hasChunkAt(block)?p:null;
    }
    private static EntityJudgementCut spawnExplicit(ServerLevel level,ServerPlayer owner,CutSpec spec,Vec3 p){
        // Pinned factory initialization: registry type, position, owner, blade color, rank, insertion.
        var cut=new EntityJudgementCut(SlashBlade.RegistryEvents.JudgementCut,level);
        cut.setPos(p.x,p.y,p.z);
        cut.setShooter(owner);
        owner.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .ifPresent(state->cut.setColor(state.getColorCode()));
        owner.getCapability(ConcentrationRankCapabilityProvider.RANK_POINT)
                .ifPresent(rank->cut.setRank(rank.getRankLevel(level.getGameTime())));
        // Typed opt-in parameters are finalized before EntityJoinLevelEvent.
        // Native factory calls and Super keep their original parameters.
        cut.setDamage(spec.parameters().damageRatio());
        cut.setLifetime(spec.parameters().lifetime());
        if(spec.parameters().color()!=null)cut.setColor(spec.parameters().color());
        // Explicit API initializes critical before insertion (not legacy Just's post-insertion setter).
        cut.setIsCritical(spec.variant()==CutSpec.Variant.JUST);
        if(!level.addFreshEntity(cut))throw new IllegalStateException("native cut insertion rejected");
        return cut;
    }
    public static void register(){
        AbilityDispatcher.register(TYPE,new AbilityExecutor<CutSpec>(){
            @Override public Decision preflight(ServerLevel level,CastContext cast,CutSpec spec){
                if(!ESCoreMotionConfig.reconstructCut())return Decision.UNSUPPORTED;
                ServerPlayer owner=level.getServer().getPlayerList().getPlayer(cast.owner());
                if(owner==null||owner.level()!=level||!owner.isAlive()||!CombatOwnership.isManagedSword(owner)
                        ||!CutRuntime.canAccept(level)||exclusions(level,spec)==null)return Decision.REJECT;
                if(!(spec.aim() instanceof CutSpec.NativeAim)&&explicitPosition(level,owner,spec.aim())==null)
                    return Decision.REJECT;
                return Decision.ACCEPT;
            }
            @Override public ActionLedger.Authority authority(){return ActionLedger.Authority.NATIVE;}
            @Override public void execute(ServerLevel level,AbilityAction action,CutSpec spec){
                ServerPlayer owner=level.getServer().getPlayerList().getPlayer(action.cast().owner());
                if(owner==null||owner.level()!=level)throw new IllegalStateException("cut owner gone");
                if(spec.variant()==CutSpec.Variant.SUPER){
                    if(spec.superExclusions().isEmpty())JudgementCut.doJudgementCutSuper(owner);
                    else{
                        var resolved=exclusions(level,spec);
                        if(resolved==null)throw new IllegalStateException("cut exclusions gone");
                        JudgementCut.doJudgementCutSuper(owner,resolved);
                    }
                    return;
                }
                EntityJudgementCut cut;
                if(spec.aim() instanceof CutSpec.NativeAim){
                    cut=spec.variant()==CutSpec.Variant.NORMAL?JudgementCut.doJudgementCut(owner)
                            :JudgementCut.doJudgementCutJust(owner);
                }else{
                    Vec3 p=explicitPosition(level,owner,spec.aim());
                    if(p==null)throw new IllegalStateException("cut position unavailable");
                    cut=spawnExplicit(level,owner,spec,p);
                }
                if(cut==null||!CutRuntime.hasPending(cut))
                    throw new IllegalStateException("native cut not observed; no retry");
            }
        });
    }
    public static AbilityDispatcher.Result submit(ServerLevel level,CastContext cast,AbilityAction parent,CutSpec spec,int delay){
        return AbilityDispatcher.submit(level,cast,parent,new AbilityRequest<>(TYPE,spec),delay,
                AbilityDispatcher.Lifetime.MANAGED_OWNER);
    }
}
