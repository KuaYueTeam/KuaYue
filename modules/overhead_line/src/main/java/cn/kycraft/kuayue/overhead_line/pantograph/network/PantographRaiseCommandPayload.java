package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Consumer;

/**
 * Incremental sync message 1/6: the raise command changed. Sent only when the command actually
 * changes, never periodically.
 */
public record PantographRaiseCommandPayload(PantographIdentity identity, boolean raised)
        implements CustomPacketPayload {
    public static final Type<PantographRaiseCommandPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "pantograph/raise_command"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PantographRaiseCommandPayload> CODEC =
            new StreamCodec<>() {
                @Override
                public PantographRaiseCommandPayload decode(RegistryFriendlyByteBuf buf) {
                    return new PantographRaiseCommandPayload(PantographNetCodecs.readIdentity(buf), buf.readBoolean());
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, PantographRaiseCommandPayload value) {
                    PantographNetCodecs.writeIdentity(buf, value.identity());
                    buf.writeBoolean(value.raised());
                }
            };

    private static volatile Consumer<PantographRaiseCommandPayload> clientHandler = ignored -> {
    };

    /** Installed by the client bootstrap; the common class never references a client type. */
    public static void setClientHandler(Consumer<PantographRaiseCommandPayload> handler) {
        clientHandler = handler == null ? ignored -> {
        } : handler;
    }

    static void dispatch(PantographRaiseCommandPayload payload) {
        clientHandler.accept(payload);
    }

    @Override
    public Type<PantographRaiseCommandPayload> type() {
        return TYPE;
    }
}
