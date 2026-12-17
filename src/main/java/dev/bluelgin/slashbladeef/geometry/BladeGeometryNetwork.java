package dev.bluelgin.slashbladeef.geometry;

import dev.bluelgin.slashbladeef.SlashBladeEpicFightBridge;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the client EF debug collider overlay equal to server authority.
 * Only the server can select geometry; a client cannot send hitbox sizes.
 */
public final class BladeGeometryNetwork {
    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(SlashBladeEpicFightBridge.MOD_ID, "blade_geometry"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private BladeGeometryNetwork() {}

    public static void register() {
        CHANNEL.messageBuilder(Sync.class, 0, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(Sync::encode).decoder(Sync::decode)
                .consumerMainThread((msg, context) -> BladeGeometryProfiles.installWire(msg.entries()))
                .add();
    }

    public record Sync(List<BladeGeometryProfiles.WireEntry> entries) {
        public void encode(FriendlyByteBuf buffer) {
            buffer.writeVarInt(entries.size());
            for (BladeGeometryProfiles.WireEntry entry : entries) {
                buffer.writeResourceLocation(entry.id());
                buffer.writeUtf(entry.json(), 8192);
            }
        }

        public static Sync decode(FriendlyByteBuf buffer) {
            int count = buffer.readVarInt();
            if (count < 0 || count > 512) throw new IllegalArgumentException("Too many blade collider profiles");
            List<BladeGeometryProfiles.WireEntry> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                list.add(new BladeGeometryProfiles.WireEntry(
                        buffer.readResourceLocation(), buffer.readUtf(8192)));
            }
            return new Sync(List.copyOf(list));
        }
    }
}
