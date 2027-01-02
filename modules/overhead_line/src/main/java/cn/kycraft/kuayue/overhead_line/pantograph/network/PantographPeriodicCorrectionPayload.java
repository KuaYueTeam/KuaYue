package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import cn.kycraft.kuayue.overhead_line.pantograph.mechanics.PantographControllerSnapshot;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.function.Consumer;

/**
 * Incremental sync message 5/6: periodic state correction (a small full mechanical state, no
 * config payload). Sent at a low fixed interval to bound drift, never per tick.
 */
public record PantographPeriodicCorrectionPayload(PantographIdentity identity,
                                                  PantographControllerSnapshot snapshot)
        implements CustomPacketPayload {
    public static final Type<PantographPeriodicCorrectionPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "pantograph/periodic_correction"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PantographPeriodicCorrectionPayload> CODEC =
            new StreamCodec<>() {
                @Override
                public PantographPeriodicCorrectionPayload decode(RegistryFriendlyByteBuf buf) {
                    return new PantographPeriodicCorrectionPayload(PantographNetCodecs.readIdentity(buf),
                            PantographNetCodecs.readSnapshot(buf));
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, PantographPeriodicCorrectionPayload value) {
                    PantographNetCodecs.writeIdentity(buf, value.identity());
                    PantographNetCodecs.writeSnapshot(buf, value.snapshot());
                }
            };

    private static volatile Consumer<PantographPeriodicCorrectionPayload> clientHandler = ignored -> {
    };

    public static void setClientHandler(Consumer<PantographPeriodicCorrectionPayload> handler) {
        clientHandler = handler == null ? ignored -> {
        } : handler;
    }

    static void dispatch(PantographPeriodicCorrectionPayload payload) {
        clientHandler.accept(payload);
    }

    @Override
    public Type<PantographPeriodicCorrectionPayload> type() {
        return TYPE;
    }
}
