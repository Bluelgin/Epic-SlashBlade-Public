package dev.bluelgin.slashbladeef.combat.ability.sword;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import mods.flammpfeil.slashblade.entity.EntityAbstractSummonedSword;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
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

/** Server -> tracking clients only. Native entities remain motion authority. */
@Mod.EventBusSubscriber(modid=SlashBladeEpicFightBridge.MOD_ID,bus=Mod.EventBusSubscriber.Bus.FORGE)
public final class SwordNetwork {
    private static final String VERSION="3";
    private static final SimpleChannel CHANNEL=NetworkRegistry.newSimpleChannel(
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID,"es_sword"),()->VERSION,VERSION::equals,VERSION::equals);
    public enum Event { SPAWN, RESTORE, TRACK, STANDBY, ARM, LAUNCH, EMBED, HIT, WALL, BURST, END, GUARD, PARRY, GUARD_BREAK, GROUND, REFLECT }
    private SwordNetwork(){}
    public static void register(){
        CHANNEL.messageBuilder(Marker.class,0,NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Marker::encode).decoder(Marker::decode)
                .consumerMainThread((msg,ctx)->DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        ()->()->dev.bluelgin.slashbladeef.client.ESSwordClient.receive(msg))).add();
    }
    public record Marker(ResourceLocation dimension,UUID entity,int entityId,SwordState state,SwordKind.Phase phase,
                         Event event,UUID carrier,UUID target,int color,float roll,int delay,String model,
                         boolean critical,Vec3 position,Vec3 velocity,long tick){
        public void encode(FriendlyByteBuf b){
            b.writeResourceLocation(dimension);b.writeUUID(entity);b.writeVarInt(entityId);
            b.writeEnum(state.kind());b.writeUUID(state.owner());b.writeUUID(state.originalOwner());b.writeUUID(state.cast());b.writeUUID(state.action());
            b.writeBoolean(state.paid());b.writeVarInt(state.index());b.writeVarInt(state.reflections());b.writeEnum(phase);b.writeEnum(event);
            writeUuid(b,carrier);writeUuid(b,target);b.writeInt(color);b.writeFloat(roll);b.writeVarInt(delay);
            b.writeUtf(model,256);b.writeBoolean(critical);writeVec(b,position);writeVec(b,velocity);b.writeLong(tick);
        }
        public static Marker decode(FriendlyByteBuf b){
            var dim=b.readResourceLocation();UUID entity=b.readUUID();int id=b.readVarInt();
            var state=new SwordState(b.readEnum(SwordKind.class),b.readUUID(),b.readUUID(),b.readUUID(),b.readUUID(),b.readBoolean(),b.readVarInt(),b.readVarInt());
            return new Marker(dim,entity,id,state,b.readEnum(SwordKind.Phase.class),b.readEnum(Event.class),
                    readUuid(b),readUuid(b),b.readInt(),b.readFloat(),b.readVarInt(),b.readUtf(256),b.readBoolean(),readVec(b),readVec(b),b.readLong());
        }
    }
    private static void writeUuid(FriendlyByteBuf b,UUID id){b.writeBoolean(id!=null);if(id!=null)b.writeUUID(id);}
    private static UUID readUuid(FriendlyByteBuf b){return b.readBoolean()?b.readUUID():null;}
    private static void writeVec(FriendlyByteBuf b,Vec3 p){b.writeDouble(p.x);b.writeDouble(p.y);b.writeDouble(p.z);}
    private static Vec3 readVec(FriendlyByteBuf b){return new Vec3(b.readDouble(),b.readDouble(),b.readDouble());}
    private static Marker marker(EntityAbstractSummonedSword sword,SwordState state,SwordKind.Phase phase,
                                 Event event,Entity target,Vec3 position){
        Entity carrier=sword.getVehicle();String model=sword.getModelName();
        if(model==null||model.length()>256)model="";
        return new Marker(sword.level().dimension().location(),sword.getUUID(),sword.getId(),state,phase,event,
                carrier==null?null:carrier.getUUID(),target==null?null:target.getUUID(),sword.getColor(),sword.getRoll(),
                sword.getDelay(),model,sword.getIsCritical(),position,sword.getDeltaMovement(),sword.level().getGameTime());
    }
    public static void publish(EntityAbstractSummonedSword sword,SwordState state,SwordKind.Phase phase,
                               Event event,Entity target,Vec3 position){
        if(sword.level().isClientSide())return;
        var msg=marker(sword,state,phase,event,target,position);
        if(target instanceof ServerPlayer defender&&(event==Event.GUARD||event==Event.PARRY||event==Event.GUARD_BREAK||event==Event.REFLECT))
            CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(()->defender),msg);
        else CHANNEL.send(PacketDistributor.TRACKING_ENTITY.with(()->sword),msg);
    }
    @SubscribeEvent public static void track(PlayerEvent.StartTracking event){
        if(event.getEntity() instanceof ServerPlayer player&&event.getTarget() instanceof EntityAbstractSummonedSword sword){
            SwordState state=SwordRuntime.observed(sword);
            if(state!=null)CHANNEL.send(PacketDistributor.PLAYER.with(()->player),
                    marker(sword,state,SwordKind.phase(sword),Event.TRACK,null,sword.position()));
        }
    }
}
