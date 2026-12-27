package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/** Server-authoritative first wire anchor selection echoed to the owning client for the yellow box. */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class WirePreviewNetwork {
    private WirePreviewNetwork() {}

    private static volatile Update clientSelection;

    public record Update(@Nullable OverheadLineEndpoint endpoint,
                         @Nullable OverheadLineWireKind kind) implements CustomPacketPayload {
        public static final Type<Update> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "wire_preview_selection"));

        public Update {
            if ((endpoint == null) != (kind == null))
                throw new IllegalArgumentException("Wire preview selection needs both endpoint and kind or neither");
        }

        public static Update clear() { return new Update(null, null); }

        public static final StreamCodec<RegistryFriendlyByteBuf, Update> CODEC = new StreamCodec<>() {
            @Override
            public Update decode(RegistryFriendlyByteBuf buffer) {
                if (!buffer.readBoolean()) return clear();
                var kind = buffer.readEnum(OverheadLineWireKind.class);
                var dimension = ResourceKey.create(Registries.DIMENSION, buffer.readResourceLocation());
                var pos = buffer.readBlockPos();
                OverheadLineEndpoint endpoint;
                if (buffer.readBoolean()) {
                    String bone = buffer.readUtf(OverheadLineEndpoint.MAX_BONE_NAME);
                    String contactBone = buffer.readBoolean()
                            ? buffer.readUtf(OverheadLineEndpoint.MAX_BONE_NAME) : null;
                    endpoint = new OverheadLineEndpoint(dimension, pos, bone, contactBone);
                } else {
                    endpoint = new OverheadLineEndpoint(dimension, pos, buffer.readVarInt());
                }
                return new Update(endpoint, kind);
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, Update value) {
                buffer.writeBoolean(value.endpoint() != null);
                if (value.endpoint() == null) return;
                buffer.writeEnum(value.kind());
                var endpoint = value.endpoint();
                buffer.writeResourceLocation(endpoint.dimension().location());
                buffer.writeBlockPos(endpoint.blockPos());
                buffer.writeBoolean(endpoint.bone() != null);
                if (endpoint.bone() != null) {
                    buffer.writeUtf(endpoint.bone(), OverheadLineEndpoint.MAX_BONE_NAME);
                    buffer.writeBoolean(endpoint.contactBone() != null);
                    if (endpoint.contactBone() != null)
                        buffer.writeUtf(endpoint.contactBone(), OverheadLineEndpoint.MAX_BONE_NAME);
                } else {
                    buffer.writeVarInt(endpoint.pointIndex());
                }
            }
        };

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(Update.TYPE, Update.CODEC,
                (data, context) -> context.enqueueWork(() -> applyClient(data)));
    }

    public static void send(ServerPlayer player, @Nullable WireSelectionService.Selection selection) {
        PacketDistributor.sendToPlayer(player, selection == null ? Update.clear()
                : new Update(selection.endpoint(), selection.kind()));
    }

    @Nullable
    public static Update clientSelection() { return clientSelection; }

    public static void applyClient(Update update) {
        clientSelection = update.endpoint() == null ? null : update;
    }

    public static void clearClient() { clientSelection = null; }
}
