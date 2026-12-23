package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographMechanicalState;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Consumer;

/**
 * Incremental sync message 3/6: mechanical height correction when the client's height estimate
 * drifted beyond the threshold (or the mechanical phase changed). Not sent every tick.
 */
public record PantographHeightPayload(PantographIdentity identity, double previousHeight,
                                      double currentHeight, double targetHeight, double verticalVelocity,
                                      PantographMechanicalState mechanicalState, long tickCounter)
        implements CustomPacketPayload {
    public static final Type<PantographHeightPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "pantograph/height_correction"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PantographHeightPayload> CODEC =
            new StreamCodec<>() {
                @Override
                public PantographHeightPayload decode(RegistryFriendlyByteBuf buf) {
                    PantographIdentity identity = PantographNetCodecs.readIdentity(buf);
                    double previousHeight = buf.readDouble();
                    double currentHeight = buf.readDouble();
                    double targetHeight = buf.readDouble();
                    double verticalVelocity = buf.readDouble();
                    int ordinal = buf.readVarInt();
                    PantographMechanicalState state = ordinal >= 0
                            && ordinal < PantographMechanicalState.values().length
                            ? PantographMechanicalState.values()[ordinal] : null;
                    long tickCounter = buf.readVarLong();
                    return new PantographHeightPayload(identity, previousHeight, currentHeight, targetHeight,
                            verticalVelocity, state, tickCounter);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, PantographHeightPayload value) {
                    PantographNetCodecs.writeIdentity(buf, value.identity());
                    buf.writeDouble(value.previousHeight());
                    buf.writeDouble(value.currentHeight());
                    buf.writeDouble(value.targetHeight());
                    buf.writeDouble(value.verticalVelocity());
                    buf.writeVarInt(value.mechanicalState() == null ? -1 : value.mechanicalState().ordinal());
                    buf.writeVarLong(value.tickCounter());
                }
            };

    private static volatile Consumer<PantographHeightPayload> clientHandler = ignored -> {
    };

    public static void setClientHandler(Consumer<PantographHeightPayload> handler) {
        clientHandler = handler == null ? ignored -> {
        } : handler;
    }

    static void dispatch(PantographHeightPayload payload) {
        clientHandler.accept(payload);
    }

    @Override
    public Type<PantographHeightPayload> type() {
        return TYPE;
    }
}
