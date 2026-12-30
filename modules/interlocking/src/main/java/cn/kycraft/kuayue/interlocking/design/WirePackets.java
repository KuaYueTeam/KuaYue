package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.spi.ModuleService;

import static cn.kycraft.kuayue.interlocking.design.RelayEquipment.id;

import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Inspection is read-only. Only a normal, server-accepted item use may cut a connection. */
final class WirePackets {
    static final UUID NONE = new UUID(0, 0);
    static final UUID UNLOCK = new UUID(0, 1);
    static final ModuleService<Consumer<View>> display =
            new ModuleService<>("对端定位");
    static final ModuleService<BooleanSupplier> lock =
            new ModuleService<>("对端选择");

    record Inspect(BlockPos hit, UUID source, UUID target, boolean pinned)
            implements CustomPacketPayload {
        static final Type<Inspect> TYPE = new Type<>(id("wire_inspect"));

        public Type<Inspect> type() {
            return TYPE;
        }
    }

    record View(BlockPos hit, WirePoint source, List<WirePoint> peers)
            implements CustomPacketPayload {
        static final Type<View> TYPE = new Type<>(id("wire_view"));

        public Type<View> type() {
            return TYPE;
        }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1")
                .playToServer(
                        Inspect.TYPE,
                        StreamCodec.of(
                                (b, r) -> {
                                    b.writeBlockPos(r.hit);
                                    b.writeUUID(r.source);
                                    b.writeUUID(r.target);
                                    b.writeBoolean(r.pinned);
                                },
                                b ->
                                        new Inspect(
                                                b.readBlockPos(),
                                                b.readUUID(),
                                                b.readUUID(),
                                                b.readBoolean())),
                        (r, c) ->
                                c.enqueueWork(
                                        () -> {
                                            if (c.player() instanceof ServerPlayer player)
                                                inspect(player, r);
                                        }))
                .playToClient(
                        View.TYPE,
                        StreamCodec.of(
                                (b, v) -> {
                                    b.writeBlockPos(v.hit);
                                    v.source.write(b);
                                    b.writeCollection(v.peers, (buf, p) -> p.write(buf));
                                },
                                b ->
                                        new View(
                                                b.readBlockPos(),
                                                WirePoint.read(b),
                                                b.readList(WirePoint::read))),
                        (v, c) -> c.enqueueWork(() -> display.require().accept(v)));
    }

    record Focus(
            ResourceKey<Level> dimension,
            BlockPos hit,
            UUID source,
            UUID target,
            boolean pinned,
            long expires) {}

    record SourceView(UUID id, WirePoint point, List<WirePoint> peers) {}

    static final class FocusStore<K> {
        private final Map<K, Focus> focuses;

        FocusStore(Map<K, Focus> backing) {
            this.focuses = backing;
        }

        Focus get(K player) {
            return focuses.get(player);
        }

        void clear(K player) {
            focuses.remove(player);
        }

        boolean canLock(K player, ResourceKey<Level> dimension, long gameTime) {
            var selected = focuses.get(player);
            if (selected == null
                    || !Objects.equals(selected.dimension(), dimension)
                    || selected.target().equals(NONE)) {
                return false;
            }
            if (selected.pinned()) {
                return true;
            }
            return selected.expires() >= gameTime;
        }

        View inspect(
                K player,
                ResourceKey<Level> dimension,
                long gameTime,
                boolean holdingTool,
                boolean spectator,
                boolean canInteract,
                Inspect request,
                java.util.function.Supplier<SourceView> sourceLookup) {
            // A hotbar change can arrive before the client clears its own pinned selection.
            if (!request.pinned && UNLOCK.equals(request.source) && UNLOCK.equals(request.target)) {
                focuses.remove(player);
                return null;
            }
            if (!holdingTool || spectator) return null;
            var previous = focuses.get(player);
            if (previous != null && !Objects.equals(previous.dimension(), dimension)) {
                focuses.remove(player);
                previous = null;
            }
            if (request.pinned) {
                // Following an already inspected connection gives no access to arbitrary remote blocks.
                if (previous == null
                        || !Objects.equals(previous.dimension(), dimension)
                        || !previous.hit().equals(request.hit)
                        || !previous.source().equals(request.source)
                        || !previous.target().equals(NONE) && !previous.target().equals(request.target))
                    return null;
            } else {
                if (previous != null && previous.pinned()) {
                    focuses.remove(player);
                }
                if (!canInteract) return null;
            }
            var source = sourceLookup.get();
            if (source == null || request.pinned && !source.id().equals(request.source)) {
                focuses.remove(player);
                if (!request.pinned) return null;
                return new View(request.hit, new WirePoint(request.source, request.hit, request.hit,
                        "", false, false), List.of());
            }
            var peers = source.peers();
            boolean known =
                    source.id().equals(request.source)
                            && peers.stream().anyMatch(p -> p.id().equals(request.target));
            UUID target =
                    known
                            ? request.target
                            : !request.pinned && request.target.equals(NONE) && !peers.isEmpty()
                                    ? peers.getFirst().id()
                                    : NONE;
            if (request.pinned && !known) {
                focuses.remove(player);
                return new View(request.hit, source.point(), List.of());
            }
            focuses.put(
                    player,
                    new Focus(
                            dimension,
                            request.hit,
                            source.id(),
                            target,
                            request.pinned,
                            gameTime + 30));
            return new View(request.hit, source.point(), peers);
        }
    }

    private static final FocusStore<ServerPlayer> focus = new FocusStore<>(new WeakHashMap<>());

    static void clear(ServerPlayer player) {
        focus.clear(player);
    }

    static boolean canLock(ServerPlayer player) {
        return focus.canLock(player, player.level().dimension(), player.level().getGameTime());
    }

    private static void inspect(ServerPlayer player, Inspect request) {
        var level = player.serverLevel();
        // No lookup and no invalidation while the source chunk is unavailable.
        if (request.pinned && !level.hasChunkAt(request.hit)) return;
        var view =
                focus.inspect(
                        player,
                        level.dimension(),
                        level.getGameTime(),
                        SignalTool.holding(player),
                        player.isSpectator(),
                        player.canInteractWithBlock(request.hit, 0),
                        request,
                        () -> {
                            var source = SignalWiring.at(level, request.hit);
                            if (source == null) return null;
                            return new SourceView(
                                    source.id(),
                                    source.point(false),
                                    new SignalWiring(level, source).connections());
                        });
        if (view != null) {
            PacketDistributor.sendToPlayer(player, view);
        }
    }

    static String cut(ServerPlayer player, BlockPos hit, SignalWiring.End source) {
        var selected = focus.get(player);
        var level = player.serverLevel();
        if (selected == null
                || selected.dimension != level.dimension()
                || selected.expires < level.getGameTime()
                || !selected.source.equals(source.id())
                || !player.canInteractWithBlock(hit, 0)) return "请对准设备，选定要剪断的信号线";
        var wiring = new SignalWiring(level, source);
        for (var peer : wiring.connections()) {
            if (!selected.target.equals(peer.id())) continue;
            if (!peer.manual()) return "相邻自动接通，无需信号线";
            if (!level.mayInteract(player, peer.pos())) return "无法操作此处设备";
            // Only load the selected, server-resolved wire end. Old links may have no cached
            // UUID. Validate the actual manual link again after loading before mutating either end.
            var target = SignalWiring.loadForEdit(level, peer.pos());
            if (source.tile().isRemoved()
                    || player.serverLevel() != level
                    || !player.canInteractWithBlock(hit, 0)) {
                return "连接已变化，请重新选择";
            }
            boolean positional = !peer.loaded() && peer.id().equals(new UUID(0, peer.pos().asLong()));
            String message;
            if (target != null
                    && (positional || target.id().equals(peer.id()))
                    && wiring.connections().stream()
                            .anyMatch(p -> p.manual() && p.loaded() && p.id().equals(target.id()))) {
                message = wiring.change(target, true);
            } else {
                message = wiring.cutDangling(peer);
            }
            if (message != null) {
                PacketDistributor.sendToPlayer(
                        player, new View(selected.hit, source.point(false), wiring.connections()));
                return message;
            }
        }
        return "连接已变化，请重新选择";
    }
}
