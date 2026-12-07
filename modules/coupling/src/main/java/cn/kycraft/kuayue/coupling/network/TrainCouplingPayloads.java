package cn.kycraft.kuayue.coupling.network;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.coupling.TrainAdditionalData;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPostDivideEvent;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPreDivideEvent;
import com.simibubi.create.Create;
import com.simibubi.create.CreateClient;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

public final class TrainCouplingPayloads {

    public static final String PROTOCOL_VERSION = "1";

    private TrainCouplingPayloads() {}

    public record TrainExtensionSyncPayload(CompoundTag data) implements CustomPacketPayload {
        public static final Type<TrainExtensionSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "train_extension_sync"));
        public static final StreamCodec<FriendlyByteBuf, TrainExtensionSyncPayload> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.COMPOUND_TAG,
                        TrainExtensionSyncPayload::data,
                        TrainExtensionSyncPayload::new
                );

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TrainExtensionChangePayload(CompoundTag trainTag) implements CustomPacketPayload {
        public static final Type<TrainExtensionChangePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "train_extension_change"));
        public static final StreamCodec<FriendlyByteBuf, TrainExtensionChangePayload> STREAM_CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.COMPOUND_TAG,
                        TrainExtensionChangePayload::trainTag,
                        TrainExtensionChangePayload::new
                );

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TrainExtensionRemovePayload(UUID trainId) implements CustomPacketPayload {
        public static final Type<TrainExtensionRemovePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "train_extension_remove"));
        public static final StreamCodec<FriendlyByteBuf, TrainExtensionRemovePayload> STREAM_CODEC =
                StreamCodec.composite(
                        UUIDUtil.STREAM_CODEC,
                        TrainExtensionRemovePayload::trainId,
                        TrainExtensionRemovePayload::new
                );

        @Override
        public @NotNull Type<? extends CustomPacketPayload> type() {
            return TYPE;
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

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(KuaYue.MODID + "_coupling").versioned(PROTOCOL_VERSION);

        registrar.playToClient(
                TrainExtensionSyncPayload.TYPE,
                TrainExtensionSyncPayload.STREAM_CODEC,
                TrainCouplingPayloads::handleExtensionSync
        );
        registrar.playToClient(
                TrainExtensionChangePayload.TYPE,
                TrainExtensionChangePayload.STREAM_CODEC,
                TrainCouplingPayloads::handleExtensionChange
        );
        registrar.playToClient(
                TrainExtensionRemovePayload.TYPE,
                TrainExtensionRemovePayload.STREAM_CODEC,
                TrainCouplingPayloads::handleExtensionRemove
        );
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
    }

    private static void handleExtensionSync(TrainExtensionSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            TrainExtensionSystem system = TrainExtensionSystem.getInstance();
            system.clearRuntimeState();
            CompoundTag tag = payload.data();
            int index = 0;
            while (tag.contains("train" + index)) {
                TrainAdditionalData trainData = new TrainAdditionalData(tag.getCompound("train" + index), CreateClient.RAILWAYS);
                system.put(trainData);
                index++;
            }
        });
    }

    private static void handleExtensionChange(TrainExtensionChangePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            TrainAdditionalData trainData = new TrainAdditionalData(payload.trainTag(), CreateClient.RAILWAYS);
            TrainExtensionSystem.getInstance().put(trainData);
        });
    }

    private static void handleExtensionRemove(TrainExtensionRemovePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> TrainExtensionSystem.getInstance().remove(payload.trainId()));
    }

    private static void handleTrainMerge(TrainMergePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            ConductorHelper.mergeCreateTrainsInManager(
                    CreateClient.RAILWAYS,
                    payload.locoId(),
                    payload.carriagesId(),
                    payload.isLocoHead(),
                    payload.shouldReverseCarriages(),
                    payload.spacing()
            );
            TrainExtensionSystem.getInstance().remove(payload.carriagesId());
        });
    }

    private static void handleTrainDivide(TrainDividePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            ConductorHelper.divideCreateTrainsInManager(
                    CreateClient.RAILWAYS,
                    payload.trainId(),
                    payload.newTrainId(),
                    payload.carriageIndex()
            );
            ConductorHelper.divideExtensionData(
                    payload.trainId(),
                    payload.newTrainId(),
                    payload.carriageIndex()
            );
        });
    }

    private static void handleTrainDivideRequest(TrainDivideRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            UUID trainId = payload.trainId();
            int splitIndex = payload.splitIndex();
            Train original = Create.RAILWAYS.trains.get(trainId);
            if (original == null || splitIndex < 0 || splitIndex >= original.carriages.size() - 1) {
                return;
            }
            UUID newTrainId = UUID.randomUUID();
            TrainCouplerPreDivideEvent preEvent = new TrainCouplerPreDivideEvent(trainId, newTrainId, splitIndex);
            if (NeoForge.EVENT_BUS.post(preEvent).isCanceled()) {
                return;
            }

            Train newTrain = ConductorHelper.divideCreateTrainsInManager(
                    Create.RAILWAYS, trainId, newTrainId, splitIndex
            );
            if (newTrain == null) {
                return;
            }

            Pair<TrainAdditionalData, TrainAdditionalData> extPair =
                    ConductorHelper.divideExtensionData(trainId, newTrainId, splitIndex);

            PacketDistributor.sendToAllPlayers(new TrainDividePayload(trainId, newTrainId, splitIndex));
            if (extPair != null) {
                CompoundTag keptTag = new CompoundTag();
                extPair.getFirst().write(keptTag);
                PacketDistributor.sendToAllPlayers(new TrainExtensionChangePayload(keptTag));

                CompoundTag splitTag = new CompoundTag();
                extPair.getSecond().write(splitTag);
                PacketDistributor.sendToAllPlayers(new TrainExtensionChangePayload(splitTag));
            }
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
}
