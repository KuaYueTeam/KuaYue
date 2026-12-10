package cn.kycraft.kuayue.content.booking;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Map;
import java.util.WeakHashMap;

final class KynNetwork {
    private static final Map<Connection, CompoundTag> INBOX = new WeakHashMap<>();

    record Request(String message) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_request"));
        @Override public Type<Request> type() { return TYPE; }
    }

    record PostRequest(String message) implements CustomPacketPayload {
        static final Type<PostRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_post"));
        @Override public Type<PostRequest> type() { return TYPE; }
    }

    record Snapshot(CompoundTag data) implements CustomPacketPayload {
        static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_snapshot"));
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registry = event.registrar("kyn-1").optional();
        registry.playToServer(Request.TYPE, StreamCodec.composite(ByteBufCodecs.stringUtf8(220), Request::message, Request::new),
                (request, context) -> {
                    if (context.player() instanceof ServerPlayer player) {
                        var response = KynServer.request(player, request.message());
                        if (response != null) context.reply(new Snapshot(response));
                    }
                });
        registry.playToServer(PostRequest.TYPE,
                StreamCodec.composite(ByteBufCodecs.stringUtf8(240), PostRequest::message, PostRequest::new),
                (request, context) -> {
                    if (context.player() instanceof ServerPlayer player && !request.message().isEmpty()) {
                        context.reply(new Snapshot(KynServer.request(player, request.message(), true)));
                    }
                });
        registry.playToClient(Snapshot.TYPE, StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, Snapshot::data, Snapshot::new),
                (snapshot, context) -> receive(context.connection(), snapshot.data()));
    }

    private static synchronized void receive(Connection connection, CompoundTag data) {
        INBOX.put(connection, data);
    }

    static synchronized CompoundTag snapshot(Connection connection) {
        return INBOX.get(connection);
    }
}
