package dev.bluelgin.slashbladeef.combat.ability.wave;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.entity.EntityDrive;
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

/** One server-authoritative adoption packet, then vanilla native entity tracking
 * handles motion, size, color, roll and lifetime. No mesh or per-tick particles sent. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class WaveNetwork {
    private static final String VERSION="5";
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID,"es_wave"),
            ()->VERSION,VERSION::equals,VERSION::equals);
    private WaveNetwork(){}
    public static void register(){
        CHANNEL.messageBuilder(Marker.class,0,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Marker::encode).decoder(Marker::decode)
                .consumerMainThread((msg,ctx)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        ()->()->dev.bluelgin.slashbladeef.client.ESWaveClient.receive(msg))).add();
        CHANNEL.messageBuilder(Impact.class,1,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Impact::encode).decoder(Impact::decode)
                .consumerMainThread((msg,ctx)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        ()->()->dev.bluelgin.slashbladeef.client.ESWaveClient.receiveImpact(msg))).add();
        CHANNEL.messageBuilder(Swing.class,2,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Swing::encode).decoder(Swing::decode)
                .consumerMainThread((msg,ctx)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        ()->()->dev.bluelgin.slashbladeef.client.ESWaveClient.receiveSwing(msg))).add();
    }
    /** Actual accepted native-art animation request; no synthetic hit timing. */
    public record Swing(ResourceLocation dimension,UUID owner,int entityId,long session,UUID cast,
                        ResourceLocation art,int stage,long tick){
        public void encode(FriendlyByteBuf b){b.writeResourceLocation(dimension);b.writeUUID(owner);b.writeVarInt(entityId);
            b.writeLong(session);b.writeUUID(cast);b.writeResourceLocation(art);b.writeVarInt(stage);b.writeLong(tick);}
        public static Swing decode(FriendlyByteBuf b){return new Swing(b.readResourceLocation(),b.readUUID(),b.readVarInt(),
                b.readLong(),b.readUUID(),b.readResourceLocation(),b.readVarInt(),b.readLong());}
    }
    public static void swing(ServerPlayer player,dev.bluelgin.slashbladeef.combat.ability.CastContext cast){
        if(cast.art()==null||cast.chargeSession()<=0)return;
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(()->player),new Swing(player.level().dimension().location(),
                player.getUUID(),player.getId(),cast.chargeSession(),cast.castId(),cast.art(),cast.chargeStage(),player.level().getGameTime()));
    }
    public enum Kind { EMIT, RESTORE, HIT, GUARD, GUARD_BREAK, PARRY, WALL, CLASH, EXPIRE }
    public record Impact(ResourceLocation dimension,UUID uuid,int entityId,Kind kind,double x,double y,double z,
                         int color,float pressure,int phase,int stage,UUID owner,UUID cast,UUID action,long tick,UUID originalOwner,long chargeSession){
        public void encode(FriendlyByteBuf b){b.writeResourceLocation(dimension);b.writeUUID(uuid);b.writeVarInt(entityId);
            b.writeEnum(kind);b.writeDouble(x);b.writeDouble(y);b.writeDouble(z);b.writeInt(color);b.writeFloat(pressure);b.writeVarInt(phase);b.writeVarInt(stage);b.writeUUID(owner);b.writeUUID(cast);b.writeUUID(action);b.writeLong(tick);b.writeUUID(originalOwner);b.writeLong(chargeSession);}
        public static Impact decode(FriendlyByteBuf b){return new Impact(b.readResourceLocation(),b.readUUID(),b.readVarInt(),
                b.readEnum(Kind.class),b.readDouble(),b.readDouble(),b.readDouble(),b.readInt(),b.readFloat(),b.readVarInt(),b.readVarInt(),b.readUUID(),b.readUUID(),b.readUUID(),b.readLong(),b.readUUID(),b.readLong());}
    }
    public static void impact(EntityDrive drive,Kind kind,net.minecraft.world.phys.Vec3 at){
        if(drive.level().isClientSide()||!((WaveAccess)(Object)drive).esb$isManagedWave())return;
        WaveState state=((WaveAccess)(Object)drive).esb$waveState();
        if(drive.level() instanceof net.minecraft.server.level.ServerLevel level)WaveDiagnostics.record(level,kind);
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(()->drive),new Impact(drive.level().dimension().location(),
                drive.getUUID(),drive.getId(),kind,at.x,at.y,at.z,drive.getColor(),(float)state.pressure(),state.phase(),state.stage(),state.owner(),state.cast(),state.action(),drive.level().getGameTime(),state.originalOwner(),state.chargeSession()));
    }
    public record Marker(ResourceLocation dimension,UUID uuid,int entityId,float pressure,int phase,int stage,UUID owner,UUID cast,UUID action,UUID originalOwner,long chargeSession,int serverAge,String material,double curvature,double thickness) {
        public void encode(FriendlyByteBuf buf){buf.writeResourceLocation(dimension);buf.writeUUID(uuid);buf.writeVarInt(entityId);buf.writeFloat(pressure);buf.writeVarInt(phase);buf.writeVarInt(stage);buf.writeUUID(owner);buf.writeUUID(cast);buf.writeUUID(action);buf.writeUUID(originalOwner);buf.writeLong(chargeSession);buf.writeVarInt(serverAge);buf.writeUtf(material,128);buf.writeDouble(curvature);buf.writeDouble(thickness);}
        public static Marker decode(FriendlyByteBuf buf){return new Marker(buf.readResourceLocation(),buf.readUUID(),buf.readVarInt(),buf.readFloat(),buf.readVarInt(),buf.readVarInt(),buf.readUUID(),buf.readUUID(),buf.readUUID(),buf.readUUID(),buf.readLong(),buf.readVarInt(),buf.readUtf(128),buf.readDouble(),buf.readDouble());}
    }
    private static Marker marker(EntityDrive drive){WaveState state=((WaveAccess)(Object)drive).esb$waveState();return new Marker(drive.level().dimension().location(),drive.getUUID(),drive.getId(),(float)state.pressure(),state.phase(),state.stage(),state.owner(),state.cast(),state.action(),state.originalOwner(),state.chargeSession(),drive.tickCount,state.definition().material(),state.definition().curvature(),state.definition().thickness());}
    public static void adopted(EntityDrive drive){
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(()->drive),marker(drive));
    }
    @SubscribeEvent public static void startTracking(PlayerEvent.StartTracking event){
        if(event.getEntity() instanceof ServerPlayer player&&event.getTarget().getClass()==EntityDrive.class
                &&event.getTarget() instanceof WaveAccess access&&access.esb$isManagedWave()){
            CHANNEL.send(PacketDistributor.PLAYER.with(()->player),marker((EntityDrive)event.getTarget()));
        }
    }
}
