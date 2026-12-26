package cn.kycraft.kuayue.overhead_line.pantograph.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.pantograph.entity.PantographIdentity;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Incremental sync message 2/6: contact state changed (contact, electrical state, selected wire).
 */
public record PantographContactStatePayload(PantographIdentity identity, boolean inContact,
                                            boolean energized, @Nullable String wireRef)
        implements CustomPacketPayload {
    public static final Type<PantographContactStatePayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "pantograph/contact_state"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PantographContactStatePayload> CODEC =
            new StreamCodec<>() {
                @Override
                public PantographContactStatePayload decode(RegistryFriendlyByteBuf buf) {
                    PantographIdentity identity = PantographNetCodecs.readIdentity(buf);
                    boolean inContact = buf.readBoolean();
                    boolean energized = buf.readBoolean();
                    String wireRef = PantographNetCodecs.readNullableString(buf);
                    return new PantographContactStatePayload(identity, inContact, energized, wireRef);
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, PantographContactStatePayload value) {
                    PantographNetCodecs.writeIdentity(buf, value.identity());
                    buf.writeBoolean(value.inContact());
                    buf.writeBoolean(value.energized());
                    PantographNetCodecs.writeNullableString(buf, value.wireRef());
                }
            };

    private static volatile Consumer<PantographContactStatePayload> clientHandler = ignored -> {
    };

    public static void setClientHandler(Consumer<PantographContactStatePayload> handler) {
        clientHandler = handler == null ? ignored -> {
        } : handler;
    }

    static void dispatch(PantographContactStatePayload payload) {
        clientHandler.accept(payload);
    }

    @Override
    public Type<PantographContactStatePayload> type() {
        return TYPE;
    }
}
