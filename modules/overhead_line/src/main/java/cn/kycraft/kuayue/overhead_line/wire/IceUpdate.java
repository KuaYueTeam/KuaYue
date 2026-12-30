package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** One chunk's changed contact spans. Broken bits trigger particles only on the live update. */
public record IceUpdate(ResourceLocation dimension, long chunk, List<Entry> entries) implements CustomPacketPayload {
    /** One complete 32-bit state plus the optional transient mask of swept slots. */
    public record Entry(UUID span, int word, int broken) {}

    static final Type<IceUpdate> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "contact_ice"));
    static final StreamCodec<RegistryFriendlyByteBuf, IceUpdate> CODEC = StreamCodec.of((buf, packet) -> {
        buf.writeResourceLocation(packet.dimension);
        buf.writeLong(packet.chunk);
        buf.writeCollection(packet.entries, (b, entry) -> {
            b.writeUUID(entry.span);
            b.writeInt(entry.word);
            b.writeVarInt(entry.broken);
        });
    }, buf -> new IceUpdate(buf.readResourceLocation(), buf.readLong(),
            buf.readList(b -> new Entry(b.readUUID(), b.readInt(), b.readVarInt()))));

    private static Consumer<IceUpdate> receive = ignored -> {};

    /** Registers the client game-thread listener during client setup. */
    public static void onUpdate(Consumer<IceUpdate> listener) {
        receive = listener;
    }

    static void apply(IceUpdate packet) {
        receive.accept(packet);
    }

    @Override
    public Type<IceUpdate> type() {
        return TYPE;
    }
}
