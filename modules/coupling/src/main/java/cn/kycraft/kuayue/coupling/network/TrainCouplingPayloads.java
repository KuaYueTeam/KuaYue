package cn.kycraft.kuayue.coupling.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.attachment.SocketHit;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPostDivideEvent;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPreDivideEvent;
import com.simibubi.create.Create;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.entity.AddTrainPacket;
import com.simibubi.create.content.trains.entity.RemoveTrainPacket;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackGraph;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class TrainCouplingPayloads {

    public static final String PROTOCOL_VERSION = "5";

    private record PendingHeightUpdate(ServerPlayer player, CarriageHeightUpdatePayload payload) {}

    private static final Map<UUID, PendingHeightUpdate> PENDING_HEIGHT_UPDATES = new HashMap<>();

    private TrainCouplingPayloads() {}

    public static void clearPendingHeightUpdates() {
        PENDING_HEIGHT_UPDATES.clear();
    }

    /**
     * Flushes coalesced per-player carriage height updates at most once per server tick so rapid
     * UI clicks do not run redundant contraption raycasts or mark TDS dirty multiple times per tick.
     */
    public static void flushPendingHeightUpdates() {
        if (PENDING_HEIGHT_UPDATES.isEmpty()) {
            return;
        }
        List<PendingHeightUpdate> batch = new ArrayList<>(PENDING_HEIGHT_UPDATES.values());
        PENDING_HEIGHT_UPDATES.clear();
        for (PendingHeightUpdate entry : batch) {
            applyHeightUpdate(entry.player(), entry.payload());
        }
    }

    public record TrainMergePayload(
            UUID locoId,
            UUID carriagesId,
            boolean shouldReverseCarriages,
            boolean isLocoHead,
            float spacing
    ) implements CustomPacketPayload {
        public static final Type<TrainMergePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "train_merge"));
        public static final StreamCodec<FriendlyByteBuf, TrainMergePayload> STREAM_CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC, TrainMergePayload::locoId,
                        UUIDUtil.STREAM_CODEC, TrainMergePayload::carriagesId,
                        ByteBufCodecs.BOOL, TrainMergePayload::shouldReverseCarriages,
                        ByteBufCodecs.BOOL, TrainMergePayload::isLocoHead,
                        ByteBufCodecs.FLOAT, TrainMergePayload::spacing,
                        TrainMergePayload::new
                );

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TrainDividePayload(
            UUID trainId,
            UUID newTrainId,
            int carriageIndex
    ) implements CustomPacketPayload {
        public static final Type<TrainDividePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "train_divide"));
        public static final StreamCodec<FriendlyByteBuf, TrainDividePayload> STREAM_CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC, TrainDividePayload::trainId,
                        UUIDUtil.STREAM_CODEC, TrainDividePayload::newTrainId,
                        ByteBufCodecs.VAR_INT, TrainDividePayload::carriageIndex,
                        TrainDividePayload::new
                );

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TrainCrashSyncPayload(UUID trainId, float newSpeed) implements CustomPacketPayload {
        public static final Type<TrainCrashSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "train_crash_sync"));
        public static final StreamCodec<FriendlyByteBuf, TrainCrashSyncPayload> STREAM_CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC, TrainCrashSyncPayload::trainId,
                        ByteBufCodecs.FLOAT, TrainCrashSyncPayload::newSpeed,
                        TrainCrashSyncPayload::new
                );

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TrainDivideRequestPayload(UUID trainId, int splitIndex) implements CustomPacketPayload {
        public static final Type<TrainDivideRequestPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "train_divide_request"));
        public static final StreamCodec<FriendlyByteBuf, TrainDivideRequestPayload> STREAM_CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC, TrainDivideRequestPayload::trainId,
                        ByteBufCodecs.VAR_INT, TrainDivideRequestPayload::splitIndex,
                        TrainDivideRequestPayload::new
                );

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record CarriageHeightUpdatePayload(
            UUID trainId,
            int carriageIndex,
            float heightOffset
    ) implements CustomPacketPayload {
        public static final Type<CarriageHeightUpdatePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "carriage_height_update"));
        public static final StreamCodec<FriendlyByteBuf, CarriageHeightUpdatePayload> STREAM_CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC, CarriageHeightUpdatePayload::trainId,
                        ByteBufCodecs.VAR_INT, CarriageHeightUpdatePayload::carriageIndex,
                        ByteBufCodecs.FLOAT, CarriageHeightUpdatePayload::heightOffset,
                        CarriageHeightUpdatePayload::new
                );

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Sent by a client that failed to apply a merge/divide broadcast (e.g. missing train locally)
     * so the server can resync the authoritative Create train state.
     */
    public record TrainResyncRequestPayload(
            UUID primaryTrainId,
            Optional<UUID> secondaryTrainId
    ) implements CustomPacketPayload {
        public static final Type<TrainResyncRequestPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "train_resync_request"));
        public static final StreamCodec<FriendlyByteBuf, TrainResyncRequestPayload> STREAM_CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC, TrainResyncRequestPayload::primaryTrainId,
                        ByteBufCodecs.optional(UUIDUtil.STREAM_CODEC), TrainResyncRequestPayload::secondaryTrainId,
                        TrainResyncRequestPayload::new
                );

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** The sneak modifier is sampled with the click, before the player's eye height changes. */
    public record SocketRequest(UUID id, boolean detach) implements CustomPacketPayload {
        public static final Type<SocketRequest> TYPE = new Type<>(
                ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "use_end_socket"));
        /** Sends the intended gesture and port identity. The server resolves the visible fitting. */
        public static final StreamCodec<FriendlyByteBuf, SocketRequest> STREAM_CODEC =
                StreamCodec.composite(UUIDUtil.STREAM_CODEC, SocketRequest::id,
                        ByteBufCodecs.BOOL, SocketRequest::detach, SocketRequest::new);
        @Override public Type<SocketRequest> type() { return TYPE; }
    }

    /** A visual cue only. The definitive connection is part of the regular CDS snapshot. */
    public record LinkMotion(int owner, int vehicle, net.minecraft.core.BlockPos pos, UUID port, byte action)
            implements CustomPacketPayload {
        public static final byte SELECT = 0, CANCEL = 1, JOIN = 2, OPEN = 3, CLOSE = 4;
        public static final Type<LinkMotion> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "link_motion"));
        @Override public Type<LinkMotion> type() { return TYPE; }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(KuaYue.MODID + "_coupling").versioned(PROTOCOL_VERSION);

        registrar.playToClient(LinkMotion.TYPE,
                StreamCodec.composite(ByteBufCodecs.VAR_INT, LinkMotion::owner, ByteBufCodecs.VAR_INT, LinkMotion::vehicle,
                        net.minecraft.core.BlockPos.STREAM_CODEC, LinkMotion::pos, UUIDUtil.STREAM_CODEC, LinkMotion::port,
                        ByteBufCodecs.BYTE, LinkMotion::action, LinkMotion::new),
                (motion, ctx) -> ctx.enqueueWork(() -> cn.kycraft.kuayue.coupling.client.LinkPreview.receive(motion)));
        registrar.playToServer(SocketRequest.TYPE, SocketRequest.STREAM_CODEC,
                (request, ctx) -> ctx.enqueueWork(() ->
                        SocketHit.use(ctx.player(), request.id(), request.detach())));
        registrar.playToClient(
                TrainMergePayload.TYPE,
                TrainMergePayload.STREAM_CODEC,
                TrainCouplingPayloads::handleTrainMerge
        );
        registrar.playToClient(
                TrainDividePayload.TYPE,
                TrainDividePayload.STREAM_CODEC,
                TrainCouplingPayloads::handleTrainDivide
        );
        registrar.playToClient(
                TrainCrashSyncPayload.TYPE,
                TrainCrashSyncPayload.STREAM_CODEC,
                TrainCouplingPayloads::handleTrainCrashSync
        );
        registrar.playToServer(
                TrainDivideRequestPayload.TYPE,
                TrainDivideRequestPayload.STREAM_CODEC,
                TrainCouplingPayloads::handleTrainDivideRequest
        );
        registrar.playToServer(
                CarriageHeightUpdatePayload.TYPE,
                CarriageHeightUpdatePayload.STREAM_CODEC,
                TrainCouplingPayloads::handleCarriageHeightUpdate
        );
        registrar.playToServer(
                TrainResyncRequestPayload.TYPE,
                TrainResyncRequestPayload.STREAM_CODEC,
                TrainCouplingPayloads::handleTrainResyncRequest
        );
    }

    private static void handleTrainMerge(TrainMergePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            boolean applied = ConductorHelper.mergeCreateTrainsInManager(
                    CreateClient.RAILWAYS,
                    payload.locoId(),
                    payload.carriagesId(),
                    payload.isLocoHead(),
                    payload.shouldReverseCarriages(),
                    payload.spacing()
            );
            if (!applied) {
                PacketDistributor.sendToServer(
                        new TrainResyncRequestPayload(payload.locoId(), Optional.of(payload.carriagesId()))
                );
            }
        });
    }

    private static void handleTrainDivide(TrainDividePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Train created = ConductorHelper.divideCreateTrainsInManager(
                    CreateClient.RAILWAYS,
                    payload.trainId(),
                    payload.newTrainId(),
                    payload.carriageIndex(),
                    true
            );
            if (created == null) {
                PacketDistributor.sendToServer(
                        new TrainResyncRequestPayload(payload.trainId(), Optional.of(payload.newTrainId()))
                );
            }
        });
    }

    private static void handleTrainResyncRequest(TrainResyncRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            resyncTrainToPlayer(player, payload.primaryTrainId());
            payload.secondaryTrainId().ifPresent(id -> resyncTrainToPlayer(player, id));
        });
    }

    private static void resyncTrainToPlayer(ServerPlayer player, UUID trainId) {
        Train train = Create.RAILWAYS.trains.get(trainId);
        if (train != null) {
            CatnipServices.NETWORK.sendToClient(player, new AddTrainPacket(train));
            CouplingDeviceSystem device = CouplingDeviceSystem.get(train);
            if (device != null) {
                device.portsChanged();
            }
        } else {
            CatnipServices.NETWORK.sendToClient(player, new RemoveTrainPacket(trainId));
        }
    }

    private static void handleTrainDivideRequest(TrainDivideRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            if (payload.trainId() == null) {
                return;
            }
            CouplingInteractionValidator.PlayerContext playerCtx =
                    CouplingInteractionValidator.PlayerContext.from(player);
            if (!playerCtx.alive() || playerCtx.spectator() || !playerCtx.holdingWrench()) {
                return;
            }
            Train original = Create.RAILWAYS.trains.get(payload.trainId());
            if (original == null
                    || original.derailed
                    || original.carriages.size() <= 1
                    || payload.splitIndex() < 0
                    || payload.splitIndex() >= original.carriages.size() - 1) {
                return;
            }
            CouplingInteractionValidator.AimedCarriageHit aimed =
                    CouplingInteractionValidator.findAimedCarriage(player);
            if (aimed == null) {
                return;
            }
            CouplingInteractionValidator.ValidatedDivide validated =
                    CouplingInteractionValidator.validateDivideRequest(
                            playerCtx,
                            aimed,
                            CouplingInteractionValidator.TrainSnapshot.from(original),
                            payload.trainId(),
                            payload.splitIndex()
                    );
            if (validated == null) {
                return;
            }

            CouplingDeviceSystem device = ConductorHelper.ensureTrainIndexed(original);
            List<UUID> idsBefore = CouplingDeviceSystem.reliableCarriageIds(original);
            if (device == null || !device.isIndexedFor(original) || idsBefore == null) {
                return;
            }
            TrackGraph graphBefore = original.graph;

            UUID trainId = validated.trainId();
            int splitIndex = validated.splitIndex();
            UUID newTrainId = UUID.randomUUID();
            TrainCouplerPreDivideEvent preEvent = new TrainCouplerPreDivideEvent(trainId, newTrainId, splitIndex);
            if (NeoForge.EVENT_BUS.post(preEvent).isCanceled()) {
                return;
            }

            // Re-verify train identity, graph, derailment, carriage UUIDs, and index after pre-event listeners.
            if (Create.RAILWAYS.trains.get(trainId) != original
                    || original.derailed
                    || original.graph != graphBefore
                    || splitIndex < 0
                    || splitIndex >= original.carriages.size() - 1
                    || !Objects.equals(idsBefore, CouplingDeviceSystem.reliableCarriageIds(original))
                    || !device.isIndexedFor(original)) {
                return;
            }

            Train newTrain = ConductorHelper.divideCreateTrainsInManager(
                    Create.RAILWAYS, trainId, newTrainId, splitIndex, false
            );
            if (newTrain == null) {
                return;
            }

            ConductorHelper.playCouplerEffects(original, splitIndex, false);
            PacketDistributor.sendToAllPlayers(new TrainDividePayload(trainId, newTrainId, splitIndex));
            NeoForge.EVENT_BUS.post(new TrainCouplerPostDivideEvent(trainId, newTrainId, splitIndex));
        });
    }

    private static void handleTrainCrashSync(TrainCrashSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Train train = CreateClient.RAILWAYS.trains.get(payload.trainId());
            if (train != null) {
                ConductorHelper.gentlyCrash(train, payload.newSpeed());
            }
        });
    }

    private static void handleCarriageHeightUpdate(CarriageHeightUpdatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            if (payload.trainId() == null || !Float.isFinite(payload.heightOffset())) {
                return;
            }
            CouplingInteractionValidator.PlayerContext playerCtx =
                    CouplingInteractionValidator.PlayerContext.from(player);
            if (!playerCtx.alive() || playerCtx.spectator() || !playerCtx.holdingWrench()) {
                return;
            }
            Train train = Create.RAILWAYS.trains.get(payload.trainId());
            if (train == null
                    || train.derailed
                    || payload.carriageIndex() < 0
                    || payload.carriageIndex() >= train.carriages.size()) {
                return;
            }
            PENDING_HEIGHT_UPDATES.put(player.getUUID(), new PendingHeightUpdate(player, payload));
        });
    }

    private static void applyHeightUpdate(ServerPlayer player, CarriageHeightUpdatePayload payload) {
        if (player == null || player.hasDisconnected()) {
            return;
        }
        CouplingInteractionValidator.PlayerContext playerCtx =
                CouplingInteractionValidator.PlayerContext.from(player);
        if (!playerCtx.alive() || playerCtx.spectator() || !playerCtx.holdingWrench()) {
            return;
        }
        Train train = Create.RAILWAYS.trains.get(payload.trainId());
        if (train == null
                || train.derailed
                || payload.carriageIndex() < 0
                || payload.carriageIndex() >= train.carriages.size()) {
            return;
        }
        CouplingInteractionValidator.AimedCarriageHit aimed =
                CouplingInteractionValidator.findAimedCarriage(player);
        if (aimed == null) {
            return;
        }
        CouplingInteractionValidator.ValidatedHeightUpdate validated =
                CouplingInteractionValidator.validateHeightUpdate(
                        playerCtx,
                        aimed,
                        CouplingInteractionValidator.TrainSnapshot.from(train),
                        payload.trainId(),
                        payload.carriageIndex(),
                        payload.heightOffset()
                );
        if (validated == null) {
            return;
        }
        CouplingDeviceSystem device = ConductorHelper.ensureTrainIndexed(train);
        if (device == null || !device.isIndexedFor(train)) {
            return;
        }
        device.setCarriageHeightOffset(validated.carriageIndex(), validated.clampedOffset());
    }
}
