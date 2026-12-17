package dev.bluelgin.slashbladeef.combat;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import dev.bluelgin.slashbladeef.client.ESVisualSlashClient;
import dev.bluelgin.slashbladeef.client.ESArtsChargeClient;
import dev.bluelgin.slashbladeef.client.BladeMomentumHud;

/** Combat visuals and the owner-only authoritative momentum snapshot. */
public final class ESArtsNetwork {
    // Removing retired animation registrations requires identical client/server builds.
    private static final String PROTOCOL = "14";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "es_arts"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private ESArtsNetwork() {}

    public static void register() {
        CHANNEL.messageBuilder(TachiSheath.class, 7, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(TachiSheath::encode).decoder(TachiSheath::decode)
                .consumerMainThread((msg, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> dev.bluelgin.slashbladeef.client.ESTachiSheathClient.receive(msg))).add();
        CHANNEL.messageBuilder(ForgedContact.class, 6, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ForgedContact::encode).decoder(ForgedContact::decode)
                .consumerMainThread((msg, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> dev.bluelgin.slashbladeef.client.basic.ESForgedContactVfx.receive(msg))).add();
        CHANNEL.messageBuilder(Impact.class, 5, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Impact::encode).decoder(Impact::decode)
                .consumerMainThread((msg, context) -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                        () -> () -> dev.bluelgin.slashbladeef.client.ESImpactFeedback.receive(msg))).add();
        CHANNEL.messageBuilder(VisualSlash.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(VisualSlash::encode).decoder(VisualSlash::decode)
                .consumerMainThread((msg, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ESVisualSlashClient.receive(msg)))
                .add();
        CHANNEL.messageBuilder(ChargeState.class, 2, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ChargeState::encode).decoder(ChargeState::decode)
                .consumerMainThread((msg, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ESArtsChargeClient.receive(msg)))
                .add();
        CHANNEL.messageBuilder(BranchModifier.class, 3, NetworkDirection.PLAY_TO_SERVER)
                .encoder(BranchModifier::encode).decoder(BranchModifier::decode)
                .consumerMainThread((msg, context) -> {
                    ServerPlayer player = context.get().getSender();
                    if (player != null) ESBranchRuntime.setModifier(player, msg.held());
                }).add();
        CHANNEL.messageBuilder(MomentumState.class, 4, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MomentumState::encode).decoder(MomentumState::decode)
                .consumerMainThread((msg, context) ->
                        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> BladeMomentumHud.receive(msg)))
                .add();
    }

    /**
     * The source slash was canceled before world insertion: broadcast its
     * original appearance fields only, never an entity id or damage amount.
     */
    public static VisualSlash snapshotVisualSlash(EntitySlashEffect slash, ResourceLocation combo) {
        return new VisualSlash(combo, slash.getX(), slash.getY(), slash.getZ(),
                slash.getYRot(), slash.getXRot(), slash.getRotationRoll(),
                slash.getRotationOffset(), slash.getColor(), slash.getRank(),
                slash.getBaseSize(), slash.getLifetime(), slash.getMute(),
                slash.getIsCritical());
    }

    public static void broadcastVisualSlash(ServerPlayer owner, VisualSlash visual) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> owner), visual);
    }

    static void broadcastTachiSheath(ServerPlayer owner, boolean sheathed) {
        broadcastTachiSheath(owner, sheathed, false);
    }

    static void broadcastTachiSheath(ServerPlayer owner, boolean sheathed, boolean alreadySeated) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> owner),
                new TachiSheath(owner.getUUID(), sheathed, alreadySeated));
    }

    public record TachiSheath(java.util.UUID owner, boolean sheathed, boolean alreadySeated) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeUUID(owner); buf.writeBoolean(sheathed); buf.writeBoolean(alreadySeated);
        }
        public static TachiSheath decode(FriendlyByteBuf buf) {
            return new TachiSheath(buf.readUUID(), buf.readBoolean(), buf.readBoolean());
        }
    }

    @net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = SlashBladeEpicFightBridge.MOD_ID)
    public static final class SheathTracking {
        @net.minecraftforge.eventbus.api.SubscribeEvent
        public static void onTrack(net.minecraftforge.event.entity.player.PlayerEvent.StartTracking event) {
            if (event.getEntity() instanceof ServerPlayer watcher && event.getTarget() instanceof ServerPlayer owner
                    && dev.bluelgin.slashbladeef.config.ESCoreMotionConfig.sheathPresentationEnabled()) {
                var patch = yesman.epicfight.world.capabilities.EpicFightCapabilities.getPlayerPatch(owner);
                if (patch != null && ESBladeSkills.fusionSheathed(patch)) {
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> watcher),
                            new TachiSheath(owner.getUUID(), true, true));
                }
            }
        }
    }

    static void sendImpact(ServerPlayer player, Impact msg) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), msg);
    }

    static void broadcastForgedContact(ServerPlayer owner, ForgedContact msg) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> owner), msg);
    }

    public record ForgedContact(long action, long tick, int stage, double x, double y, double z, float dx, float dz) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeLong(action); buf.writeLong(tick); buf.writeByte(stage);
            buf.writeDouble(x); buf.writeDouble(y); buf.writeDouble(z);
            buf.writeFloat(dx); buf.writeFloat(dz);
        }
        public static ForgedContact decode(FriendlyByteBuf buf) {
            return new ForgedContact(buf.readLong(), buf.readLong(), buf.readUnsignedByte(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat());
        }
    }

    public record Impact(long action, long tick, int animation, boolean finisher, boolean forged,
                         double x, double y, double z) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeLong(action); buf.writeLong(tick); buf.writeVarInt(animation); buf.writeBoolean(finisher); buf.writeBoolean(forged);
            buf.writeDouble(x); buf.writeDouble(y); buf.writeDouble(z);
        }
        public static Impact decode(FriendlyByteBuf buf) {
            return new Impact(buf.readLong(), buf.readLong(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble());
        }
    }

    public record VisualSlash(ResourceLocation combo, double x, double y, double z, float yaw, float pitch,
                              float roll, float offset, int color, float rank,
                              float baseSize, int lifetime, boolean mute, boolean critical) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeResourceLocation(combo);
            buf.writeDouble(x);
            buf.writeDouble(y);
            buf.writeDouble(z);
            buf.writeFloat(yaw);
            buf.writeFloat(pitch);
            buf.writeFloat(roll);
            buf.writeFloat(offset);
            buf.writeInt(color);
            buf.writeFloat(rank);
            buf.writeFloat(baseSize);
            buf.writeVarInt(lifetime);
            buf.writeBoolean(mute);
            buf.writeBoolean(critical);
        }
        public static VisualSlash decode(FriendlyByteBuf buf) {
            return new VisualSlash(buf.readResourceLocation(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                    buf.readInt(), buf.readFloat(), buf.readFloat(), buf.readVarInt(),
                    buf.readBoolean(), buf.readBoolean());
        }
    }

    public static void sendBranchModifier(boolean held) {
        CHANNEL.sendToServer(new BranchModifier(held));
    }

    public record BranchModifier(boolean held) {
        public void encode(FriendlyByteBuf buf) { buf.writeBoolean(held); }
        public static BranchModifier decode(FriendlyByteBuf buf) {
            return new BranchModifier(buf.readBoolean());
        }
    }

    static void broadcastCharge(ServerPlayer owner, ChargeState state) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> owner), state);
    }

    static void sendCharge(ServerPlayer viewer, ChargeState state) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> viewer), state);
    }

    public record ChargeState(int entityId, long session, int age, int fullChargeTicks, int justTicks,
                              int stage, ESArtsRuntime.ChargePhase phase, boolean drive, boolean extendedDrive) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeVarInt(entityId);
            buf.writeLong(session);
            buf.writeVarInt(age);
            buf.writeVarInt(fullChargeTicks);
            buf.writeVarInt(justTicks);
            buf.writeVarInt(stage);
            buf.writeEnum(phase);
            buf.writeBoolean(drive);
            buf.writeBoolean(extendedDrive);
        }

        public static ChargeState decode(FriendlyByteBuf buf) {
            return new ChargeState(buf.readVarInt(), buf.readLong(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt(), buf.readEnum(ESArtsRuntime.ChargePhase.class), buf.readBoolean(), buf.readBoolean());
        }
    }

    static void sendMomentum(ServerPlayer owner, MomentumState snapshot) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> owner), snapshot);
    }

    public record MomentumState(long session, long revision, int progress, int points, int maximum,
                                int reservedProgress, int reservedPoints, boolean enabled, boolean sss,
                                int artCost, int stage, int nextStageCost, long earned, long spent, long denied) {
        public MomentumState withRevision(long value) {
            return new MomentumState(session, value, progress, points, maximum, reservedProgress, reservedPoints,
                    enabled, sss, artCost, stage, nextStageCost, earned, spent, denied);
        }

        public void encode(FriendlyByteBuf buf) {
            buf.writeVarLong(session);
            buf.writeVarLong(revision);
            buf.writeVarInt(progress);
            buf.writeVarInt(points);
            buf.writeVarInt(maximum);
            buf.writeVarInt(reservedProgress);
            buf.writeVarInt(reservedPoints);
            buf.writeBoolean(enabled);
            buf.writeBoolean(sss);
            buf.writeVarInt(artCost);
            buf.writeVarInt(stage);
            buf.writeVarInt(nextStageCost);
            buf.writeVarLong(earned);
            buf.writeVarLong(spent);
            buf.writeVarLong(denied);
        }

        public static MomentumState decode(FriendlyByteBuf buf) {
            return new MomentumState(buf.readVarLong(), buf.readVarLong(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readBoolean(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarLong(), buf.readVarLong(), buf.readVarLong());
        }
    }
}
