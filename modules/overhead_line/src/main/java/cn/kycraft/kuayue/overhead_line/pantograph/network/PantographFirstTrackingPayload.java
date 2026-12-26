package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Incremental sync message 4/6: first tracking. A player that starts tracking this pantograph
 * receives the full initial state once. This is the network
 * counterpart of the block entity's {@code getUpdateTag} initial full update.
 */
public record PantographFirstTrackingPayload(PantographIdentity identity,
                                             PantographControllerSnapshot snapshot,
                                             @Nullable String wireRef) implements CustomPacketPayload {
    public static final Type<PantographFirstTrackingPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "pantograph/first_tracking"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PantographFirstTrackingPayload> CODEC =
            new StreamCodec<>() {
                @Override
                public PantographFirstTrackingPayload decode(RegistryFriendlyByteBuf buf) {
                    PantographIdentity identity = PantographNetCodecs.readIdentity(buf);
                    PantographControllerSnapshot snapshot = PantographNetCodecs.readSnapshot(buf);
                    String wireRef = PantographNetCodecs.readNullableString(buf);
                    return new PantographFirstTrackingPayload(identity, snapshot, wireRef);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, PantographFirstTrackingPayload value) {
                    PantographNetCodecs.writeIdentity(buf, value.identity());
                    PantographNetCodecs.writeSnapshot(buf, value.snapshot());
                    PantographNetCodecs.writeNullableString(buf, value.wireRef());
                }
            };

    private static volatile Consumer<PantographFirstTrackingPayload> clientHandler = ignored -> {
    };

    public static void setClientHandler(Consumer<PantographFirstTrackingPayload> handler) {
        clientHandler = handler == null ? ignored -> {
        } : handler;
    }

    static void dispatch(PantographFirstTrackingPayload payload) {
        clientHandler.accept(payload);
    }

    @Override
    public Type<PantographFirstTrackingPayload> type() {
        return TYPE;
    }
}
