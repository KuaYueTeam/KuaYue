package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.Conductor;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.event.CouplingServerEvents;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import com.simibubi.create.content.contraptions.StructureTransform;
import io.netty.buffer.Unpooled;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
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
    void socketRequestCarriesTheModifierAtTheInstantOfUse() {
        var id = UUID.randomUUID();
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var codec = TrainCouplingPayloads.SocketRequest.STREAM_CODEC;
            for (boolean detach : new boolean[] {false, true, false}) {
                var request = new TrainCouplingPayloads.SocketRequest(id, detach);
                codec.encode(buffer, request);
                assertEquals(request, codec.decode(buffer));
                assertFalse(buffer.isReadable());
            }
        } finally {
            buffer.release();
        }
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

    @Test
    void clientSideDivideDoesNotPolluteServerCooldownTable() {
        TrainExtensionSystem runtime = TrainExtensionSystem.getInstance();
        runtime.clearRuntimeState();

        UUID trainId = UUID.randomUUID();
        UUID newTrainId = UUID.randomUUID();

        Conductable c0Head = makeConductor(trainId, 0, true);
        Conductable c0Tail = makeConductor(trainId, 0, false);
        Conductable c1Head = makeConductor(trainId, 1, true);
        Conductable c1Tail = makeConductor(trainId, 1, false);
        c0Tail.setConnected(c1Head);
        c1Head.setConnected(c0Tail);

        CouplingDeviceSystem original = new CouplingDeviceSystem(null);
        original.replaceCarriages(List.of(
                new CarriageAdditionalData(10, 2, BlockPos.ZERO, Pair.of(c0Head, c0Tail)),
                new CarriageAdditionalData(10, 2, BlockPos.ZERO, Pair.of(c1Head, c1Tail))
        ));
        CouplingDeviceSystem splitTarget = new CouplingDeviceSystem(null);

        assertTrue(ConductorHelper.divideCouplingDevices(trainId, newTrainId, original, splitTarget, 0, false));
        assertTrue(runtime.getConductorsCoolingDown().isEmpty());
        assertNull(c0Tail.connected());
        assertNull(c1Head.connected());
    }

    @Test
    void reverseWithTransformUpdatesConductorAndExtremityLocalPositions() {
        UUID trainId = UUID.randomUUID();
        Conductable head = makeConductor(trainId, 0, true);
        head.setLocalPos(new BlockPos(0, 0, -3));
        Conductable tail = makeConductor(trainId, 0, false);
        tail.setLocalPos(new BlockPos(0, 0, 5));

        CarriageAdditionalData carriage = new CarriageAdditionalData(20, 2, new BlockPos(0, 0, 4), Pair.of(head, tail));
        carriage.leadingExtremityPos = new BlockPos(0, 0, -4);
        carriage.trailingExtremityPos = new BlockPos(0, 0, 6);
        carriage.extremitiesInitialized = true;

        StructureTransform transform = new StructureTransform(
                BlockPos.ZERO.relative(Direction.SOUTH, 4),
                Direction.Axis.Y,
                Rotation.CLOCKWISE_180,
                Mirror.NONE
        );

        carriage.reverse(transform);

        assertSame(tail, carriage.getFirstConductor());
        assertSame(head, carriage.getSecondConductor());
        assertEquals(transform.apply(new BlockPos(0, 0, 5)), carriage.getFirstConductor().getLocalPos());
        assertEquals(transform.apply(new BlockPos(0, 0, -3)), carriage.getSecondConductor().getLocalPos());
        assertEquals(transform.apply(new BlockPos(0, 0, 6)), carriage.leadingExtremityPos);
        assertEquals(transform.apply(new BlockPos(0, 0, -4)), carriage.trailingExtremityPos);
    }

    @Test
    void couplerAlignmentAllowsOpposingTrackApproachAndRejectsYSwitchConvergence() {
        // Straight opposing couplers facing each other along +Z / -Z
        assertTrue(ConductorHelper.areCouplersAligned(
                new Vec3(0, 0, 0), new Vec3(0, 0, 1),
                new Vec3(0, 0, 1.5), new Vec3(0, 0, -1)
        ));

        // Gentle curve opposing couplers (~15 degrees off)
        assertTrue(ConductorHelper.areCouplersAligned(
                new Vec3(0, 0, 0), new Vec3(0.13, 0, 0.99),
                new Vec3(0.1, 0, 1.5), new Vec3(-0.13, 0, -0.99)
        ));

        // Y-switch: two trains moving in the same direction (+Z) converging at ~30 degrees
        assertFalse(ConductorHelper.areCouplersAligned(
                new Vec3(-0.5, 0, 0), new Vec3(0.25, 0, 0.97),
                new Vec3(0.5, 0, 0), new Vec3(-0.25, 0, 0.97)
        ));

        // Y-switch side-by-side graze: opposing coupler directions but offset laterally (not collinear)
        assertFalse(ConductorHelper.areCouplersAligned(
                new Vec3(0, 0, 0), new Vec3(0, 0, 1),
                new Vec3(1.5, 0, 0.1), new Vec3(0, 0, -1)
        ));
    }

    @Test
    void consistReorderReordersCarriagesAndUpdatesConductorIndices() {
        UUID trainId = UUID.randomUUID();
        UUID carA = UUID.randomUUID();
        UUID carB = UUID.randomUUID();

        Conductable aLead = makeConductor(trainId, 0, true);
        Conductable bLead = makeConductor(trainId, 1, true);
        CarriageAdditionalData dataA = new CarriageAdditionalData(10, 1, BlockPos.ZERO, Pair.of(aLead, null));
        CarriageAdditionalData dataB = new CarriageAdditionalData(20, 2, BlockPos.ZERO, Pair.of(bLead, null));
        dataA.extremitiesInitialized = true;
        dataB.extremitiesInitialized = true;

        CouplingDeviceSystem system = new CouplingDeviceSystem(null);
        system.replaceCarriages(List.of(dataA, dataB));

        TrainAssemblyChanged reorder = TrainAssemblyChanged.of(trainId, List.of(carA, carB), List.of(carB, carA));
        system.onConsistObserved(true, reorder);

        assertEquals(2, system.getCarriages().size());
        assertSame(dataB, system.getCarriages().get(0));
        assertSame(dataA, system.getCarriages().get(1));
        assertEquals(0, bLead.carriage());
        assertEquals(1, aLead.carriage());
        assertSame(bLead, system.getConductorAt(new ConductorLocation(trainId, 0, true)));
        assertSame(aLead, system.getConductorAt(new ConductorLocation(trainId, 1, true)));
    }

    private static Conductable makeConductor(UUID trainId, int carriageIndex, boolean leading) {
        CompoundTag tag = new CompoundTag();
        tag.put("self", new ConductorLocation(trainId, carriageIndex, leading).toTag());
        return new Conductor(AllConductorTypes.JAN, null, tag);
    }
}
