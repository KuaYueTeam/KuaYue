package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.Conductor;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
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
    void trainAdditionalDataRoundTripsAndReverses() {
        UUID trainId = UUID.randomUUID();

        CompoundTag headTag = new CompoundTag();
        headTag.put("self", new ConductorLocation(trainId, 0, true).toTag());
        headTag.putFloat("offset", 0.5f);
        headTag.putInt("priority", 10);

        CompoundTag tailTag = new CompoundTag();
        tailTag.put("self", new ConductorLocation(trainId, 0, false).toTag());
        tailTag.putFloat("offset", 0.25f);
        tailTag.putInt("priority", 5);

        Conductable head = new Conductor(AllConductorTypes.JAN, null, headTag);
        head.setDistanceToAnchor(new Vec2(1.5f, -0.5f));
        Conductable tail = new Conductor(AllConductorTypes.JAN, null, tailTag);
        head.setConnected(tail);
        tail.setConnected(head);

        CarriageAdditionalData carriage = new CarriageAdditionalData(
                42,
                2,
                new BlockPos(0, 0, 8),
                Pair.of(head, tail)
        );
        carriage.shouldRemap = true;

        TrainAdditionalData original = new TrainAdditionalData(trainId, List.of(carriage));
        CompoundTag savedTag = new CompoundTag();
        original.write(savedTag);

        TrainAdditionalData restored = new TrainAdditionalData(savedTag, null);
        Pair<Conductable, Conductable> sided = restored.getSidedConductors();
        assertNotNull(sided.getFirst());
        assertNotNull(sided.getSecond());
        assertEquals(1.5f, sided.getFirst().getDistanceToAnchor().x);
        assertEquals(-0.5f, sided.getFirst().getDistanceToAnchor().y);
        assertSame(sided.getSecond(), sided.getFirst().connected());

        CarriageAdditionalData restoredCarriage = restored.getCarriages().get(0);
        restoredCarriage.reverse();
        assertSame(sided.getSecond(), restoredCarriage.getFirstConductor());
        assertTrue(restoredCarriage.getFirstConductor().isLeading());
        assertFalse(restoredCarriage.getSecondConductor().isLeading());
    }

    @Test
    void momentumExchangeConservesMomentum() {
        // Equal mass elastic collision: velocities swap
        Pair<Float, Float> elastic = ConductorHelper.momentumExchange(100f, 0.4f, 100f, 0.0f, 1.0f);
        assertNotNull(elastic);
        assertEquals(0.0f, elastic.getFirst(), 1e-4f);
        assertEquals(0.4f, elastic.getSecond(), 1e-4f);

        // Completely inelastic collision: both trains move at combined center-of-mass velocity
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
    }

    @Test
    void mergeExtensionDataConnectsInteriorConductorsAndReindexes() {
        TrainExtensionSystem system = TrainExtensionSystem.getInstance();
        system.clearRuntimeState();

        UUID locoId = UUID.randomUUID();
        UUID attachedId = UUID.randomUUID();

        Conductable locoHead = makeConductor(locoId, 0, true);
        Conductable locoTail = makeConductor(locoId, 0, false);
        Conductable attHead = makeConductor(attachedId, 0, true);
        Conductable attTail = makeConductor(attachedId, 0, false);

        system.put(new TrainAdditionalData(locoId, List.of(
                new CarriageAdditionalData(10, 2, BlockPos.ZERO, Pair.of(locoHead, locoTail))
        )));
        system.put(new TrainAdditionalData(attachedId, List.of(
                new CarriageAdditionalData(12, 2, BlockPos.ZERO, Pair.of(attHead, attTail))
        )));

        TrainAdditionalData merged = ConductorHelper.mergeExtensionData(locoId, attachedId, false, false);
        assertNotNull(merged);
        assertEquals(2, merged.getCarriages().size());
        assertFalse(system.contains(attachedId));
        assertSame(attHead, locoTail.connected());
        assertSame(locoTail, attHead.connected());
        assertEquals(locoId, attHead.train());
        assertEquals(1, attHead.carriage());
        assertEquals(1, attTail.carriage());

        system.clearRuntimeState();
    }

    @Test
    void cooldownCheckIsSymmetric() {
        TrainExtensionSystem system = TrainExtensionSystem.getInstance();
        system.clearRuntimeState();

        ConductorLocation locA = new ConductorLocation(UUID.randomUUID(), 0, true);
        ConductorLocation locB = new ConductorLocation(UUID.randomUUID(), 0, false);
        Conductable ca = makeConductor(locA.getTrainId(), 0, true);
        Conductable cb = makeConductor(locB.getTrainId(), 0, false);

        system.getConductorsCoolingDown().put(
                Couple.create(locA, locB),
                new TrainExtensionSystem.ConductorCooldownInfo(ca, cb)
        );
        assertTrue(CouplingServerEvents.isCoolingDown(system, locA, locB));
        assertTrue(CouplingServerEvents.isCoolingDown(system, locB, locA));

        system.clearRuntimeState();
    }

    private static Conductable makeConductor(UUID trainId, int carriageIndex, boolean leading) {
        CompoundTag tag = new CompoundTag();
        tag.put("self", new ConductorLocation(trainId, carriageIndex, leading).toTag());
        return new Conductor(AllConductorTypes.JAN, null, tag);
    }
}
