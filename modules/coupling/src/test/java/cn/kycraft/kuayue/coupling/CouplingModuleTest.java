package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.Conductor;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.event.CouplingServerEvents;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;
import io.netty.buffer.Unpooled;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec2;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CouplingModuleTest {

    @BeforeAll
    static void initTypes() {
        AllConductorTypes.init();
        CouplingDeviceSystem.register();
    }

    @Test
    void conductorLocationRoundTripsThroughNbt() {
        UUID trainId = UUID.randomUUID();
        ConductorLocation original = new ConductorLocation(trainId, 2, true);
        ConductorLocation restored = new ConductorLocation(original.toTag());

        assertEquals(original, restored);
        assertEquals(original.hashCode(), restored.hashCode());
    }

    @Test
    void couplingDeviceSystemRoundTripsThroughTdsNbtAndSyncTag() {
        UUID trainId = UUID.randomUUID();

        Conductable head = makeConductor(trainId, 0, true);
        head.setOffset(0.5f);
        head.setLocalPos(new BlockPos(0, 0, -2));
        head.setDistanceToAnchor(new Vec2(1.5f, -0.5f));
        Conductable tail = makeConductor(trainId, 0, false);
        tail.setLocalPos(new BlockPos(0, 0, 2));
        head.setConnected(tail);
        tail.setConnected(head);

        CarriageAdditionalData carriage = new CarriageAdditionalData(
                42,
                2,
                new BlockPos(0, 0, 8),
                Pair.of(head, tail)
        );
        carriage.shouldRemap = true;

        CouplingDeviceSystem original = new CouplingDeviceSystem(null);
        original.replaceCarriages(List.of(carriage));

        // Verify TDS write/read round-trip (SchemaVersion + Data)
        CompoundTag savedTag = new CompoundTag();
        original.write(savedTag);

        CouplingDeviceSystem restored = new CouplingDeviceSystem(null);
        restored.read(savedTag);
        Pair<Conductable, Conductable> sided = restored.getSidedConductors();
        assertNotNull(sided.getFirst());
        assertNotNull(sided.getSecond());
        assertEquals(new BlockPos(0, 0, -2), sided.getFirst().getLocalPos());
        assertTrue(sided.getFirst().isLocalPosInitialized());
        assertEquals(1.5f, sided.getFirst().getDistanceToAnchor().x);
        assertEquals(-0.5f, sided.getFirst().getDistanceToAnchor().y);
        assertSame(sided.getSecond(), sided.getFirst().connected());

        // Verify TDS sync tag round-trip
        CompoundTag syncTag = new CompoundTag();
        assertTrue(original.isSyncEnabled());
        original.writeSyncTag(syncTag);

        CouplingDeviceSystem synced = new CouplingDeviceSystem(null);
        synced.readSyncTag(syncTag, original.schemaVersion());
        assertEquals(1, synced.getCarriages().size());
        assertNotNull(synced.getSidedConductors().getFirst());

        CarriageAdditionalData restoredCarriage = restored.getCarriages().get(0);
        restoredCarriage.reverse();
        assertSame(sided.getSecond(), restoredCarriage.getFirstConductor());
        assertTrue(restoredCarriage.getFirstConductor().isLeading());
        assertFalse(restoredCarriage.getSecondConductor().isLeading());
    }

    @Test
    void momentumExchangeConservesMomentum() {
        Pair<Float, Float> elastic = ConductorHelper.momentumExchange(100f, 0.4f, 100f, 0.0f, 1.0f);
        assertNotNull(elastic);
        assertEquals(0.0f, elastic.getFirst(), 1e-4f);
        assertEquals(0.4f, elastic.getSecond(), 1e-4f);

        Pair<Float, Float> inelastic = ConductorHelper.momentumExchange(100f, 0.4f, 300f, 0.0f, 0.0f);
        assertNotNull(inelastic);
        assertEquals(0.1f, inelastic.getFirst(), 1e-4f);
        assertEquals(0.1f, inelastic.getSecond(), 1e-4f);
    }

    @Test
    void payloadsRoundTripThroughStreamCodec() {
        UUID locoId = UUID.randomUUID();
        UUID carriagesId = UUID.randomUUID();
        TrainCouplingPayloads.TrainMergePayload mergeOriginal =
                new TrainCouplingPayloads.TrainMergePayload(locoId, carriagesId, true, false, 1.25f);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        TrainCouplingPayloads.TrainMergePayload.STREAM_CODEC.encode(buf, mergeOriginal);
        TrainCouplingPayloads.TrainMergePayload mergeDecoded =
                TrainCouplingPayloads.TrainMergePayload.STREAM_CODEC.decode(buf);
        assertEquals(mergeOriginal, mergeDecoded);

        TrainCouplingPayloads.TrainDividePayload divideOriginal =
                new TrainCouplingPayloads.TrainDividePayload(locoId, carriagesId, 3);
        FriendlyByteBuf divideBuf = new FriendlyByteBuf(Unpooled.buffer());
        TrainCouplingPayloads.TrainDividePayload.STREAM_CODEC.encode(divideBuf, divideOriginal);
        TrainCouplingPayloads.TrainDividePayload divideDecoded =
                TrainCouplingPayloads.TrainDividePayload.STREAM_CODEC.decode(divideBuf);
        assertEquals(divideOriginal, divideDecoded);

        TrainCouplingPayloads.CarriageHeightUpdatePayload heightOriginal =
                new TrainCouplingPayloads.CarriageHeightUpdatePayload(locoId, 1, -0.25f);
        FriendlyByteBuf heightBuf = new FriendlyByteBuf(Unpooled.buffer());
        TrainCouplingPayloads.CarriageHeightUpdatePayload.STREAM_CODEC.encode(heightBuf, heightOriginal);
        TrainCouplingPayloads.CarriageHeightUpdatePayload heightDecoded =
                TrainCouplingPayloads.CarriageHeightUpdatePayload.STREAM_CODEC.decode(heightBuf);
        assertEquals(heightOriginal, heightDecoded);
    }

    @Test
    void mergeAndDivideCouplingDevicesConnectDisconnectAndSetCooldown() {
        TrainExtensionSystem runtime = TrainExtensionSystem.getInstance();
        runtime.clearRuntimeState();

        UUID locoId = UUID.randomUUID();
        UUID attachedId = UUID.randomUUID();

        Conductable locoHead = makeConductor(locoId, 0, true);
        Conductable locoTail = makeConductor(locoId, 0, false);
        Conductable attHead = makeConductor(attachedId, 0, true);
        Conductable attTail = makeConductor(attachedId, 0, false);

        CouplingDeviceSystem locoDevice = new CouplingDeviceSystem(null);
        locoDevice.replaceCarriages(List.of(
                new CarriageAdditionalData(10, 2, BlockPos.ZERO, Pair.of(locoHead, locoTail))
        ));
        CouplingDeviceSystem attachedDevice = new CouplingDeviceSystem(null);
        attachedDevice.replaceCarriages(List.of(
                new CarriageAdditionalData(12, 2, BlockPos.ZERO, Pair.of(attHead, attTail))
        ));

        assertTrue(ConductorHelper.mergeCouplingDevices(locoId, locoDevice, attachedDevice, false, false));
        assertEquals(2, locoDevice.getCarriages().size());
        assertSame(attHead, locoTail.connected());
        assertSame(locoTail, attHead.connected());
        assertEquals(locoId, attHead.train());
        assertEquals(1, attHead.carriage());
        assertEquals(1, attTail.carriage());

        UUID splitTrainId = UUID.randomUUID();
        CouplingDeviceSystem splitDevice = new CouplingDeviceSystem(null);
        assertTrue(ConductorHelper.divideCouplingDevices(locoId, splitTrainId, locoDevice, splitDevice, 0));
        assertEquals(1, locoDevice.getCarriages().size());
        assertEquals(1, splitDevice.getCarriages().size());
        assertNull(locoTail.connected());
        assertNull(attHead.connected());
        assertEquals(splitTrainId, attHead.train());
        assertEquals(0, attHead.carriage());
        assertTrue(CouplingServerEvents.isCoolingDown(runtime, locoTail.getLoc(), attHead.getLoc()));
        assertTrue(CouplingServerEvents.isCoolingDown(runtime, attHead.getLoc(), locoTail.getLoc()));

        runtime.clearRuntimeState();
    }

    private static Conductable makeConductor(UUID trainId, int carriageIndex, boolean leading) {
        CompoundTag tag = new CompoundTag();
        tag.put("self", new ConductorLocation(trainId, carriageIndex, leading).toTag());
        return new Conductor(AllConductorTypes.JAN, null, tag);
    }
}
