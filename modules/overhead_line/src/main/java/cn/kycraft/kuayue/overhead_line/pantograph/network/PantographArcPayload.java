package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

/** One brief arc at the server's world-space sliding contact, shared by light and sound. */
public record PantographArcPayload(ResourceLocation dimension, Vec3 point, Vec3 direction, long seed) implements CustomPacketPayload {
    static final Type<PantographArcPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "pantograph/arc"));
    static final StreamCodec<RegistryFriendlyByteBuf, PantographArcPayload> CODEC = StreamCodec.of(
            (buf, arc) -> {
                buf.writeResourceLocation(arc.dimension());
                buf.writeVec3(arc.point());
                buf.writeVec3(arc.direction());
                buf.writeLong(arc.seed());
            },
            buf -> new PantographArcPayload(buf.readResourceLocation(), buf.readVec3(), buf.readVec3(), buf.readLong()));
    private static volatile Consumer<PantographArcPayload> client = arc -> {};

    /** Installs the client-thread playback callback during client bootstrap. */
    public static void setClientHandler(Consumer<PantographArcPayload> handler) {
        client = handler;
    }

    void dispatch() {
        client.accept(this);
    }

    @Override
    public Type<PantographArcPayload> type() {
        return TYPE;
    }
}
