package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult;
import cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.RemovedConnection;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineBatch.Action;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineRecalculator.Replacement;
import cn.kycraft.lattice.content.line.LineNetwork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.STORAGE;

@EventBusSubscriber(modid = KuaYue.MODID)
public class OverheadLineSync {
    private static final Set<OverheadLineConnection> CONNECTIONS = new HashSet<>();
    private static long clientRevision;
    private static WireConnectionRules.Index clientIndex;
    private static long clientIndexRevision = -1;
    private static Consumer<OverheadLineConnection> replacementListener = ignored -> {};

    /** Client hook that drops cached simulation/meshes for a connection replaced by the server. */
    public static void onReplaced(Consumer<OverheadLineConnection> listener) {
        replacementListener = Objects.requireNonNull(listener);
    }

    @SubscribeEvent
    public static void onServerStarting(ServerAboutToStartEvent event) {
        STORAGE.onLoad(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STORAGE.onUnload();
    }

    @SubscribeEvent
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        event.registrar("6")
                .playToClient(IceUpdate.TYPE, IceUpdate.CODEC, (update, context) -> IceUpdate.apply(update))
                .playToClient(OverheadLineConnection.TYPE, OverheadLineConnection.STREAM_CODEC,
                        (link, context) -> upsertClient(link))
                .playToClient(OverheadLineBatch.TYPE, OverheadLineBatch.STREAM_CODEC,
                        (batch, context) -> applyBatch(batch));
    }

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sendSnapshot(player);
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sendSnapshot(player);
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sendSnapshot(player);
    }

    private static void sendSnapshot(ServerPlayer player) {
        var dimension = player.serverLevel().dimension();
        var links = STORAGE.get(dimension).connections(dimension).iterator();
        PacketDistributor.sendToPlayer(player, new OverheadLineBatch(Action.RESET, List.of()));
        sendBatches(Action.APPEND, links, packet -> PacketDistributor.sendToPlayer(player, packet));
    }

    public static AddResult add(ServerLevel level, OverheadLineConnection link, int fromMax, int toMax) {
        return add(level, link, ItemStack.EMPTY, fromMax, toMax);
    }

    /**
     * Stores {@code link} with the exact item stack that installed it. The refund snapshot stays
     * server-side; it is never part of the client connection payload.
     */
    public static AddResult add(ServerLevel level, OverheadLineConnection link, ItemStack refundStack,
                                int fromMax, int toMax) {
        return add(level, link, refundStack, refundStack, fromMax, toMax);
    }

    static AddResult add(ServerLevel level, OverheadLineConnection link, ItemStack refundStack, ItemStack used,
                         int fromMax, int toMax) {
        boolean electronic = link.kind().usesElectronicSlots();
        boolean fromExclusive = electronic && OverheadLineAnchors.exclusiveElectronicSlots(level, link.from().blockPos());
        boolean toExclusive = electronic && OverheadLineAnchors.exclusiveElectronicSlots(level, link.to().blockPos());
        AddResult result;
        try {
            result = STORAGE.get(level.dimension()).add(link, refundStack, fromMax, toMax, fromExclusive, toExclusive,
                    () -> ContactLines.install(level, link, used));
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            com.mojang.logging.LogUtils.getLogger().warn("Unable to install contact span {}", link, invalid);
            return AddResult.STORAGE_UNAVAILABLE;
        }
        if (result == AddResult.ADDED) PacketDistributor.sendToPlayersInDimension(level, link);
        return result;
    }

    /**
     * Server-authoritative removal of every connection attached to {@code pos}. Used when a support
     * is destroyed or replaced; it never returns items.
     */
    public static void removeAt(ServerLevel level, BlockPos pos) {
        var removed = STORAGE.get(level.dimension()).removeAt(level.dimension(), pos);
        for (var span : removed) ContactLines.dismantle(LineNetwork.get(level), span);
        sendBatches(Action.REMOVE, removed.iterator(), packet -> PacketDistributor.sendToPlayersInDimension(level, packet));
    }

    /**
     * Server-authoritative removal of the oldest single connection attached to {@code pos}. Only the
     * record that was actually removed is broadcast, so a client can never drop an unrelated span.
     */
    public static Optional<RemovedConnection> removeOldestAt(ServerLevel level, BlockPos pos) {
        return removeOldestAt(level, pos, false);
    }

    /** Survival wrench removal drops each installed insulator at the support, along with the normal wire refund. */
    public static Optional<RemovedConnection> removeOldestAt(ServerLevel level, BlockPos pos, boolean dropFittings) {
        var removed = STORAGE.get(level.dimension()).removeOldestAt(level.dimension(), pos);
        removed.ifPresent(record -> {
            var carrier = ContactLines.dismantle(LineNetwork.get(level), record.connection());
            if (dropFittings && carrier.isPresent()) {
                for (var fitting : carrier.get().attachments()) {
                    if (fitting.type().equals(PhaseInsulator.TYPE))
                        Block.popResource(level, pos,
                                new ItemStack(BuiltInRegistries.ITEM.get(PhaseInsulator.TYPE)));
                }
            }
        });
        removed.ifPresent(connection -> PacketDistributor.sendToPlayersInDimension(level,
                new OverheadLineBatch(Action.REMOVE, List.of(connection.connection()))));
        return removed;
    }

    /**
     * Persists recalculated installations and broadcasts each previous/replacement pair to every
     * player in the dimension. Storage validates the whole batch before marking dirty, so a failed
     * write leaves both the save and the clients untouched.
     */
    public static boolean replaceAll(ServerLevel level, List<Replacement> replacements) {
        if (replacements.isEmpty()) return true;
        var next = replacements.stream().map(Replacement::replacement).toList();
        try {
            if (!STORAGE.get(level.dimension()).replaceInstallations(next, () -> ContactLines.reshape(level, next)))
                return false;
        } catch (IllegalArgumentException | IllegalStateException invalid) {
            com.mojang.logging.LogUtils.getLogger().warn("Unable to update contact spans", invalid);
            return false;
        }
        broadcastReplacements(level, replacements);
        return true;
    }

    public static void broadcastReplacements(ServerLevel level, List<Replacement> replacements) {
        int perBatch = OverheadLineBatch.MAX_LINKS / 2;
        for (int start = 0; start < replacements.size(); start += perBatch) {
            var batch = new ArrayList<OverheadLineConnection>(OverheadLineBatch.MAX_LINKS);
            int end = Math.min(replacements.size(), start + perBatch);
            for (int i = start; i < end; i++) {
                var replacement = replacements.get(i);
                batch.add(replacement.previous());
                batch.add(replacement.replacement());
            }
            PacketDistributor.sendToPlayersInDimension(level, new OverheadLineBatch(Action.REPLACE, batch));
        }
    }

    private static void sendBatches(Action action, Iterator<OverheadLineConnection> links,
                                    Consumer<OverheadLineBatch> send) {
        while (links.hasNext()) {
            var batch = new ArrayList<OverheadLineConnection>(OverheadLineBatch.MAX_LINKS);
            while (links.hasNext() && batch.size() < OverheadLineBatch.MAX_LINKS) batch.add(links.next());
            send.accept(new OverheadLineBatch(action, batch));
        }
    }

    static void applyBatch(OverheadLineBatch batch) {
        switch (batch.action()) {
            case RESET -> clearClient();
            case APPEND -> {
                boolean changed = false;
                for (var link : batch.links()) changed |= CONNECTIONS.add(link);
                if (changed) touchClient();
            }
            case REMOVE -> {
                boolean changed = false;
                for (var link : batch.links()) changed |= CONNECTIONS.remove(link);
                if (changed) touchClient();
            }
            case REPLACE -> {
                for (int i = 0; i < batch.links().size(); i += 2) {
                    updateClient(batch.links().get(i), batch.links().get(i + 1));
                }
            }
        }
    }

    private static void touchClient() {
        clientRevision++;
    }

    public static void upsertClient(OverheadLineConnection link) {
        if (CONNECTIONS.add(link)) touchClient();
    }

    /**
     * Replaces one client record in place: the old connection is removed before the new one is
     * added so both can never coexist, and the render hook clears the old simulation/mesh cache.
     */
    public static void updateClient(OverheadLineConnection previous, OverheadLineConnection replacement) {
        boolean changed = false;
        if (!previous.equals(replacement)) changed = CONNECTIONS.remove(previous);
        changed |= CONNECTIONS.add(replacement);
        if (changed) touchClient();
        replacementListener.accept(previous);
    }

    public static void removeClient(OverheadLineConnection link) {
        if (CONNECTIONS.remove(link)) touchClient();
    }

    public static Set<OverheadLineConnection> clientConnections() {
        return Collections.unmodifiableSet(CONNECTIONS);
    }

    /** Increments whenever the synced client connection set changes. */
    public static long clientRevision() {
        return clientRevision;
    }

    /** Cached support index rebuilt only when the client connection set changed. */
    public static WireConnectionRules.Index clientIndex() {
        if (clientIndex == null || clientIndexRevision != clientRevision) {
            clientIndex = new WireConnectionRules.Index(CONNECTIONS);
            clientIndexRevision = clientRevision;
        }
        return clientIndex;
    }

    public static void clearClient() {
        if (!CONNECTIONS.isEmpty()) {
            CONNECTIONS.clear();
            touchClient();
        }
    }
}
