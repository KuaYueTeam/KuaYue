package cn.kycraft.kuayue.content.booking;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.Connection;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Map;
import java.util.List;
import java.util.ArrayDeque;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import java.util.WeakHashMap;

public final class KynNetwork {
    private static final Map<Connection, CompoundTag> INBOX = new WeakHashMap<>();

    public record Request(String message) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_request"));
        @Override public Type<Request> type() { return TYPE; }
    }

    public record PostRequest(String message) implements CustomPacketPayload {
        public static final Type<PostRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_post"));
        @Override public Type<PostRequest> type() { return TYPE; }
    }

    public record Snapshot(CompoundTag data) implements CustomPacketPayload {
        public static final Type<Snapshot> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_snapshot"));
        @Override public Type<Snapshot> type() { return TYPE; }
    }

    public record MailRequest(String action, String target, String subject, String body) implements CustomPacketPayload {
        public static final Type<MailRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_mail"));
        @Override public Type<MailRequest> type() { return TYPE; }
    }

    public record MailReply(CompoundTag data) implements CustomPacketPayload {
        public static final Type<MailReply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_mail_reply"));
        @Override public Type<MailReply> type() { return TYPE; }
    }

    public record MessengerRequest(String target, String message) implements CustomPacketPayload {
        public static final Type<MessengerRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_messenger"));
        @Override public Type<MessengerRequest> type() { return TYPE; }
    }

    public record MessengerReply(CompoundTag data) implements CustomPacketPayload {
        public static final Type<MessengerReply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("kuayue", "kyn_messenger_reply"));
        @Override public Type<MessengerReply> type() { return TYPE; }
    }

    private static final Map<Connection, CompoundTag> MAIL = new WeakHashMap<>();
    private static final Map<Connection, ArrayDeque<CompoundTag>> MESSAGES = new WeakHashMap<>();
    private static final Map<ServerPlayer, Integer> PRESENCE = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> LAST_MESSAGE = new WeakHashMap<>();

    public static synchronized CompoundTag takeMail(Connection connection) { return MAIL.remove(connection); }

    private static synchronized void receiveMail(Connection connection, CompoundTag data) {
        var previous = MAIL.get(connection);
        if (previous != null && previous.contains("send") && !data.contains("send")) {
            data.putString("send", previous.getString("send"));
        }
        MAIL.put(connection, data);
    }

    public static synchronized List<CompoundTag> drainMessages(Connection connection) {
        var queue = MESSAGES.remove(connection);
        return queue == null ? List.of() : List.copyOf(queue);
    }

    private static synchronized void receiveMessage(Connection connection, CompoundTag data) {
        var queue = MESSAGES.computeIfAbsent(connection, ignored -> new ArrayDeque<>());
        if (queue.size() >= 96) queue.removeFirst();
        queue.addLast(data);
    }

    private static CompoundTag messenger(ServerPlayer player, MessengerRequest request) {
        var reply = new CompoundTag();
        if (request.target().equals("@status")) {
            PRESENCE.put(player, switch (request.message()) {
                case "away" -> 1;
                case "busy" -> 2;
                default -> 0;
            });
        } else if (request.target().isEmpty()) {
            var contacts = new ListTag();
            var presence = new CompoundTag();
            for (var peer : player.server.getPlayerList().getPlayers()) {
                if (peer == player) continue;
                String name = peer.getGameProfile().getName();
                contacts.add(StringTag.valueOf(name));
                presence.putInt(name, PRESENCE.getOrDefault(peer, 0));
            }
            reply.put("contacts", contacts);
            reply.put("presence", presence);
        } else {
            var peer = player.server.getPlayerList().getPlayerByName(request.target());
            String message = KynFeed.clean(request.message(), 180);
            long now = System.nanoTime();
            Long last = LAST_MESSAGE.get(player);
            if (peer == null || peer == player || !NetworkRegistry.hasChannel(peer.connection, MessengerReply.TYPE.id())) {
                reply.putString("error", "联系人离线或未安装 KYN Messenger。");
            } else if (message.isEmpty()) {
                reply.putString("error", "消息为空。");
            } else if (last != null && now - last < 750_000_000L) {
                reply.putString("error", "发送太快，请稍后重试。");
            } else {
                LAST_MESSAGE.put(player, now);
                var incoming = new CompoundTag();
                String name = player.getGameProfile().getName();
                incoming.putString("peer", name);
                incoming.putString("from", name);
                incoming.putString("message", message);
                PacketDistributor.sendToPlayer(peer, new MessengerReply(incoming));
                reply.putString("peer", peer.getGameProfile().getName());
                reply.putString("from", name);
                reply.putString("message", message);
            }
        }
        return reply;
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registry = event.registrar("kyn-1").optional();
        registry.playToServer(MailRequest.TYPE, StreamCodec.composite(
                ByteBufCodecs.stringUtf8(8), MailRequest::action, ByteBufCodecs.stringUtf8(36), MailRequest::target,
                ByteBufCodecs.stringUtf8(160), MailRequest::subject, ByteBufCodecs.stringUtf8(1200), MailRequest::body, MailRequest::new),
                (request, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) context.reply(new MailReply(KynMailbox.handle(player, request)));
                }));
        registry.playToClient(MailReply.TYPE,
                StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, MailReply::data, MailReply::new),
                (reply, context) -> receiveMail(context.connection(), reply.data()));
        registry.playToServer(MessengerRequest.TYPE,
                StreamCodec.composite(ByteBufCodecs.stringUtf8(32), MessengerRequest::target,
                        ByteBufCodecs.stringUtf8(440), MessengerRequest::message, MessengerRequest::new),
                (request, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) context.reply(new MessengerReply(messenger(player, request)));
                }));
        registry.playToClient(MessengerReply.TYPE,
                StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, MessengerReply::data, MessengerReply::new),
                (reply, context) -> receiveMessage(context.connection(), reply.data()));
        registry.playToServer(Request.TYPE, StreamCodec.composite(ByteBufCodecs.stringUtf8(220), Request::message, Request::new),
                (request, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        var response = KynServer.request(player, request.message());
                        if (response != null) context.reply(new Snapshot(response));
                    }
                }));
        registry.playToServer(PostRequest.TYPE,
                StreamCodec.composite(ByteBufCodecs.stringUtf8(240), PostRequest::message, PostRequest::new),
                (request, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player && !request.message().isEmpty()) {
                        context.reply(new Snapshot(KynServer.request(player, request.message(), true)));
                    }
                }));
        registry.playToClient(Snapshot.TYPE, StreamCodec.composite(ByteBufCodecs.COMPOUND_TAG, Snapshot::data, Snapshot::new),
                (snapshot, context) -> receive(context.connection(), snapshot.data()));
    }

    private static synchronized void receive(Connection connection, CompoundTag data) {
        INBOX.put(connection, data);
    }

    public static synchronized CompoundTag snapshot(Connection connection) {
        return INBOX.get(connection);
    }
}
