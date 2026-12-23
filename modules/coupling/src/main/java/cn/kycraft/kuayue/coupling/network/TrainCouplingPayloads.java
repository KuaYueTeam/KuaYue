package cn.kycraft.kuayue.coupling.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.coupling.attachment.SocketHit;
import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPostDivideEvent;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPreDivideEvent;
import com.simibubi.create.Create;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.entity.Train;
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

import java.util.UUID;

public final class TrainCouplingPayloads {

    public static final String PROTOCOL_VERSION = "3";

    private TrainCouplingPayloads() {}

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

    public record SocketRequest(UUID id) implements CustomPacketPayload {
        public static final Type<SocketRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "use_end_socket"));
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
        registrar.playToServer(SocketRequest.TYPE,
                UUIDUtil.STREAM_CODEC.map(SocketRequest::new, SocketRequest::id),
                (request, ctx) -> ctx.enqueueWork(() -> SocketHit.use(ctx.player(), request.id())));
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
    }

    private static void handleTrainMerge(TrainMergePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ConductorHelper.mergeCreateTrainsInManager(
                CreateClient.RAILWAYS,
                payload.locoId(),
                payload.carriagesId(),
                payload.isLocoHead(),
                payload.shouldReverseCarriages(),
                payload.spacing()
        ));
    }

    private static void handleTrainDivide(TrainDividePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ConductorHelper.divideCreateTrainsInManager(
                CreateClient.RAILWAYS,
                payload.trainId(),
                payload.newTrainId(),
                payload.carriageIndex(),
                true
        ));
    }

    private static void handleTrainDivideRequest(TrainDivideRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            CouplingInteractionValidator.PlayerContext playerCtx =
                    CouplingInteractionValidator.PlayerContext.from(player);
            CouplingInteractionValidator.AimedCarriageHit aimed =
                    CouplingInteractionValidator.findAimedCarriage(player);
            if (aimed == null) {
                return;
            }
            Train original = Create.RAILWAYS.trains.get(aimed.trainId());
            if (original == null) {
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

            UUID trainId = validated.trainId();
            int splitIndex = validated.splitIndex();
            UUID newTrainId = UUID.randomUUID();
            TrainCouplerPreDivideEvent preEvent = new TrainCouplerPreDivideEvent(trainId, newTrainId, splitIndex);
            if (NeoForge.EVENT_BUS.post(preEvent).isCanceled()) {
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
            CouplingInteractionValidator.PlayerContext playerCtx =
                    CouplingInteractionValidator.PlayerContext.from(player);
            CouplingInteractionValidator.AimedCarriageHit aimed =
                    CouplingInteractionValidator.findAimedCarriage(player);
            if (aimed == null) {
                return;
            }
            Train train = Create.RAILWAYS.trains.get(aimed.trainId());
            if (train == null) {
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
            if (device == null) {
                return;
            }
            int idx = validated.carriageIndex();
            if (idx < 0 || idx >= device.getCarriages().size()) {
                return;
            }
            CarriageAdditionalData data = device.getCarriages().get(idx);
            data.heightOffset = validated.clampedOffset();
            device.markHeightDirty();
        });
    }
}
