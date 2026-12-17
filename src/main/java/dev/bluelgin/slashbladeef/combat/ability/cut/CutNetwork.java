package dev.bluelgin.slashbladeef.combat.ability.cut;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.entity.EntityJudgementCut;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import java.util.UUID;

/** Tracking-only presentation lifecycle. No client-to-server messages;
 * START/RESTORE/TRACK do not assert a damage phase, END is not a hit. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class CutNetwork {
    private static final String VERSION="4";
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID,"es_cut"),
            ()->VERSION,VERSION::equals,VERSION::equals);
    public enum Kind { START,RESTORE,TRACK,END,PULSE,BURST,CHILD }
    private CutNetwork(){}
    public static void register(){
        CHANNEL.messageBuilder(Marker.class,0,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Marker::encode).decoder(Marker::decode)
                .consumerMainThread((msg,ctx)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        ()->()->dev.bluelgin.slashbladeef.client.ESCutClient.receive(msg))).add();
        CHANNEL.messageBuilder(Swing.class,1,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Swing::encode).decoder(Swing::decode)
                .consumerMainThread((msg,ctx)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        ()->()->dev.bluelgin.slashbladeef.client.ESCutClient.receiveSwing(msg))).add();
        CHANNEL.messageBuilder(Defense.class,2,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Defense::encode).decoder(Defense::decode)
                .consumerMainThread((msg,ctx)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        ()->()->dev.bluelgin.slashbladeef.client.ESCutClient.receiveDefense(msg))).add();
    }
    /** Accepted native combo, after resource commit and animation request.
     * Registry IDs, not held duration, determine Just/Super presentation. */
    public record Swing(ResourceLocation dimension,UUID owner,int entityId,UUID cast,long session,
                        ResourceLocation combo,CutSpec.Variant variant,int stage,long tick){
        public void encode(FriendlyByteBuf b){
            b.writeResourceLocation(dimension);b.writeUUID(owner);b.writeVarInt(entityId);b.writeUUID(cast);
            b.writeLong(session);b.writeResourceLocation(combo);b.writeEnum(variant);b.writeVarInt(stage);b.writeLong(tick);
        }
        public static Swing decode(FriendlyByteBuf b){
            return new Swing(b.readResourceLocation(),b.readUUID(),b.readVarInt(),b.readUUID(),b.readLong(),
                    b.readResourceLocation(),b.readEnum(CutSpec.Variant.class),b.readVarInt(),b.readLong());
        }
    }
    public static void swing(ServerPlayer owner,dev.bluelgin.slashbladeef.combat.ability.CastContext cast,ResourceLocation combo){
        if(!dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.reconstructCut()||combo==null||cast.chargeSession()<=0)return;
        CutSpec.Variant variant;
        if(combo.equals(mods.flammpfeil.slashblade.registry.ComboStateRegistry.JUDGEMENT_CUT_SLASH_JUST.getId())
                ||combo.equals(mods.flammpfeil.slashblade.registry.ComboStateRegistry.JUDGEMENT_CUT_SLASH_JUST2.getId()))
            variant=CutSpec.Variant.JUST;
        else if(combo.equals(mods.flammpfeil.slashblade.registry.ComboStateRegistry.JUDGEMENT_CUT_END.getId()))
            variant=CutSpec.Variant.SUPER;
        else if(combo.equals(mods.flammpfeil.slashblade.registry.ComboStateRegistry.JUDGEMENT_CUT.getId())
                ||combo.equals(mods.flammpfeil.slashblade.registry.ComboStateRegistry.JUDGEMENT_CUT_SLASH.getId())
                ||combo.equals(mods.flammpfeil.slashblade.registry.ComboStateRegistry.JUDGEMENT_CUT_SLASH_AIR.getId()))
            variant=CutSpec.Variant.NORMAL;
        else return;
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(()->owner),new Swing(owner.level().dimension().location(),
                owner.getUUID(),owner.getId(),cast.castId(),cast.chargeSession(),combo,variant,cast.chargeStage(),owner.level().getGameTime()));
    }
    /** A confirmed EF-canceled native hurt attempt, local to one defender.
     * Child uses actual native source UUID and original cut provenance. No
     * marker removal or global cut cancellation is implied. */
    public record Defense(ResourceLocation dimension,UUID cut,UUID source,int sourceId,UUID target,int targetId,
                          UUID owner,UUID cast,UUID cutAction,boolean child,int age,
                          dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope.Outcome outcome,
                          double x,double y,double z,long tick){
        public void encode(FriendlyByteBuf b){
            b.writeResourceLocation(dimension);b.writeUUID(cut);b.writeUUID(source);b.writeVarInt(sourceId);
            b.writeUUID(target);b.writeVarInt(targetId);b.writeUUID(owner);b.writeUUID(cast);b.writeUUID(cutAction);
            b.writeBoolean(child);b.writeVarInt(age);b.writeEnum(outcome);b.writeDouble(x);b.writeDouble(y);b.writeDouble(z);b.writeLong(tick);
        }
        public static Defense decode(FriendlyByteBuf b){
            return new Defense(b.readResourceLocation(),b.readUUID(),b.readUUID(),b.readVarInt(),
                    b.readUUID(),b.readVarInt(),b.readUUID(),b.readUUID(),b.readUUID(),b.readBoolean(),b.readVarInt(),
                    b.readEnum(dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope.Outcome.class),
                    b.readDouble(),b.readDouble(),b.readDouble(),b.readLong());
        }
    }
    public static void defense(CutDefense.Origin origin,net.minecraft.world.entity.Entity source,ServerPlayer target,
            dev.bluelgin.slashbladeef.combat.ability.defense.DefenseScope.Outcome outcome){
        if(!CutRuntime.allowDefensePacket(target.serverLevel()))return;
        var state=origin.state();var p=target.getEyePosition(1);
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(()->target),new Defense(
                target.level().dimension().location(),origin.cut(),source.getUUID(),source.getId(),
                target.getUUID(),target.getId(),state.owner(),state.cast(),state.action(),origin.child(),source.tickCount,
                outcome,p.x,p.y,p.z,target.level().getGameTime()));
    }
    public record Marker(ResourceLocation dimension,UUID entity,int entityId,Kind kind,
                         UUID owner,UUID cast,UUID action,long session,int stage,
                         int age,int lifetime,int color,boolean critical,double x,double y,double z,long tick){
        public void encode(FriendlyByteBuf b){
            b.writeResourceLocation(dimension);b.writeUUID(entity);b.writeVarInt(entityId);b.writeEnum(kind);
            b.writeUUID(owner);b.writeUUID(cast);b.writeUUID(action);b.writeLong(session);b.writeVarInt(stage);
            b.writeVarInt(age);b.writeVarInt(lifetime);b.writeInt(color);b.writeBoolean(critical);
            b.writeDouble(x);b.writeDouble(y);b.writeDouble(z);b.writeLong(tick);
        }
        public static Marker decode(FriendlyByteBuf b){
            return new Marker(b.readResourceLocation(),b.readUUID(),b.readVarInt(),b.readEnum(Kind.class),
                    b.readUUID(),b.readUUID(),b.readUUID(),b.readLong(),b.readVarInt(),
                    b.readVarInt(),b.readVarInt(),b.readInt(),b.readBoolean(),b.readDouble(),b.readDouble(),b.readDouble(),b.readLong());
        }
    }
    private static Marker marker(EntityJudgementCut cut,Kind kind){
        CutState s=((CutAccess)(Object)cut).esb$cutState();
        return new Marker(cut.level().dimension().location(),cut.getUUID(),cut.getId(),kind,
                s.owner(),s.cast(),s.action(),s.session(),s.stage(),cut.tickCount,
                cut.getLifetime(),cut.getColor(),cut.getIsCritical(),cut.getX(),cut.getY(),cut.getZ(),cut.level().getGameTime());
    }
    public static void publish(EntityJudgementCut cut,Kind kind){
        if(cut.level().isClientSide()||((CutAccess)(Object)cut).esb$cutState()==null)return;
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(()->cut),marker(cut,kind));
    }
    @SubscribeEvent public static void tracking(PlayerEvent.StartTracking event){
        if(event.getEntity() instanceof ServerPlayer player
                &&event.getTarget().getClass()==EntityJudgementCut.class
                &&event.getTarget() instanceof CutAccess access&&access.esb$cutState()!=null)
            CHANNEL.send(PacketDistributor.PLAYER.with(()->player),marker((EntityJudgementCut)event.getTarget(),Kind.TRACK));
    }
}
