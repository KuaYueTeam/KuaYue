package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.attachment.EndPort;
import cn.kycraft.kuayue.coupling.attachment.TrainLine;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.Conductor;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.TrainCollisionPhysics;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.network.TrainCouplingPayloads;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import io.netty.buffer.Unpooled;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure unit tests covering Critical coupling fixes (A12-004, A12-006, A12-007, A12-008, A12-011).
 */
class CouplingCriticalFixesTest {

    @BeforeAll
    static void init() {
        AllConductorTypes.init();
        CouplingDeviceSystem.register();
    }

    // -------------------------------------------------------------------------
    // A12-004: External reorder / removal / full reverse must sever broken mates
    // -------------------------------------------------------------------------

    @Test
    void externalReorderSeversBrokenPairsAndRestoringOrderNeverRevivesOldLines() {
        UUID trainId = UUID.randomUUID();
        UUID carA = UUID.randomUUID();
        UUID carB = UUID.randomUUID();
        UUID carC = UUID.randomUUID();

        CarriageAdditionalData dataA = makeFittedCarriage(trainId, 0);
        CarriageAdditionalData dataB = makeFittedCarriage(trainId, 1);
        CarriageAdditionalData dataC = makeFittedCarriage(trainId, 2);

        // Couple mechanical, brake hose, and control cable across A-B and B-C.
        coupleAllLines(dataA, dataB);
        coupleAllLines(dataB, dataC);
        assertTrue(dataA.ports.passesTo(dataB.ports, TrainLine.CONTROL));
        assertTrue(dataB.ports.passesTo(dataC.ports, TrainLine.CONTROL));
        assertTrue(dataA.ports.passesTo(dataB.ports, TrainLine.BRAKE));

        CouplingDeviceSystem system = new CouplingDeviceSystem(null);
        system.replaceCarriages(List.of(dataA, dataB, dataC));

        // External reorder: A-B-C -> A-C-B
        system.onConsistObserved(true, TrainAssemblyChanged.of(trainId, List.of(carA, carB, carC), List.of(carA, carC, carB)));

        // Every severed non-mechanical port must have mate == null (not bricked!), while mechanical joints rebuild.
        assertNull(port(dataA, false, TrainLine.CONTROL).mate());
        assertNull(port(dataA, false, TrainLine.BRAKE).mate());
        assertNull(port(dataB, true, TrainLine.CONTROL).mate());
        assertNull(port(dataB, false, TrainLine.CONTROL).mate());
        assertNull(port(dataC, true, TrainLine.CONTROL).mate());
        assertNull(port(dataC, false, TrainLine.CONTROL).mate());

        assertTrue(dataA.ports.passesTo(dataC.ports, TrainLine.COUPLER));
        assertTrue(dataC.ports.passesTo(dataB.ports, TrainLine.COUPLER));
        assertSame(dataC.getFirstConductor(), dataA.getSecondConductor().connected());
        assertSame(dataB.getFirstConductor(), dataC.getSecondConductor().connected());
        assertNull(dataA.getFirstConductor().connected());
        assertNull(dataB.getSecondConductor().connected());

        // Restore original order: A-C-B -> A-B-C; old control/brake connections must NOT revive!
        system.onConsistObserved(true, TrainAssemblyChanged.of(trainId, List.of(carA, carC, carB), List.of(carA, carB, carC)));

        assertFalse(dataA.ports.passesTo(dataB.ports, TrainLine.CONTROL));
        assertFalse(dataB.ports.passesTo(dataC.ports, TrainLine.CONTROL));
        assertFalse(dataA.ports.passesTo(dataB.ports, TrainLine.BRAKE));
        assertFalse(dataB.ports.passesTo(dataC.ports, TrainLine.BRAKE));
        assertTrue(dataA.ports.passesTo(dataB.ports, TrainLine.COUPLER));
        assertTrue(dataB.ports.passesTo(dataC.ports, TrainLine.COUPLER));
    }

    @Test
    void removingEndOrMiddleCarSeversOnlyBrokenPairsAndFreesNewOuterCouplers() {
        UUID trainId = UUID.randomUUID();
        UUID carA = UUID.randomUUID();
        UUID carB = UUID.randomUUID();
        UUID carC = UUID.randomUUID();

        // Case 1: Tail removal A-B-C -> A-B keeps (A, B) intact and frees B's trailing end.
        CarriageAdditionalData a1 = makeFittedCarriage(trainId, 0);
        CarriageAdditionalData b1 = makeFittedCarriage(trainId, 1);
        CarriageAdditionalData c1 = makeFittedCarriage(trainId, 2);
        coupleAllLines(a1, b1);
        coupleAllLines(b1, c1);

        CouplingDeviceSystem sys1 = new CouplingDeviceSystem(null);
        sys1.replaceCarriages(List.of(a1, b1, c1));
        sys1.onConsistObserved(true, TrainAssemblyChanged.of(trainId, List.of(carA, carB, carC), List.of(carA, carB)));

        assertTrue(a1.ports.passesTo(b1.ports, TrainLine.CONTROL), "Unchanged (A, B) control link stays intact");
        assertTrue(a1.ports.passesTo(b1.ports, TrainLine.BRAKE), "Unchanged (A, B) brake hose stays intact");
        assertTrue(b1.getSecondConductor().canBeConnected(), "B's new outer trailing coupler must be free");
        assertNull(port(b1, false, TrainLine.CONTROL).mate());
        assertNull(port(c1, true, TrainLine.CONTROL).mate(), "Removed car C's leading port also cleaned");

        // Case 2: Middle removal A-B-C -> A-C severs both (A, B) and (B, C) and joins (A, C) mechanically only.
        CarriageAdditionalData a2 = makeFittedCarriage(trainId, 0);
        CarriageAdditionalData b2 = makeFittedCarriage(trainId, 1);
        CarriageAdditionalData c2 = makeFittedCarriage(trainId, 2);
        coupleAllLines(a2, b2);
        coupleAllLines(b2, c2);

        CouplingDeviceSystem sys2 = new CouplingDeviceSystem(null);
        sys2.replaceCarriages(List.of(a2, b2, c2));
        sys2.onConsistObserved(true, TrainAssemblyChanged.of(trainId, List.of(carA, carB, carC), List.of(carA, carC)));

        assertNull(port(a2, false, TrainLine.CONTROL).mate());
        assertNull(port(c2, true, TrainLine.CONTROL).mate());
        assertNull(port(b2, true, TrainLine.CONTROL).mate());
        assertNull(port(b2, false, TrainLine.CONTROL).mate());
        assertTrue(a2.ports.passesTo(c2.ports, TrainLine.COUPLER));
        assertSame(c2.getFirstConductor(), a2.getSecondConductor().connected());
        assertTrue(a2.getFirstConductor().canBeConnected());
        assertTrue(c2.getSecondConductor().canBeConnected());

        // Case 3: Full order reversal A-B-C -> C-B-A severs all old edges without reviving hoses/cables.
        CarriageAdditionalData a3 = makeFittedCarriage(trainId, 0);
        CarriageAdditionalData b3 = makeFittedCarriage(trainId, 1);
        CarriageAdditionalData c3 = makeFittedCarriage(trainId, 2);
        coupleAllLines(a3, b3);
        coupleAllLines(b3, c3);

        CouplingDeviceSystem sys3 = new CouplingDeviceSystem(null);
        sys3.replaceCarriages(List.of(a3, b3, c3));
        sys3.onConsistObserved(true, TrainAssemblyChanged.of(trainId, List.of(carA, carB, carC), List.of(carC, carB, carA)));

        assertNull(port(a3, false, TrainLine.CONTROL).mate());
        assertNull(port(b3, true, TrainLine.CONTROL).mate());
        assertNull(port(b3, false, TrainLine.CONTROL).mate());
        assertNull(port(c3, true, TrainLine.CONTROL).mate());
        assertTrue(c3.ports.passesTo(b3.ports, TrainLine.COUPLER));
        assertTrue(b3.ports.passesTo(a3.ports, TrainLine.COUPLER));
    }

    // -------------------------------------------------------------------------
    // A12-006: External movedIn preserves heightOffset on surviving carriages
    // -------------------------------------------------------------------------

    @Test
    void externalInsertionPreservesSurvivingHeightOffsetAndMarksOnlyNewCarriageUninitialized() {
        UUID trainId = UUID.randomUUID();
        UUID carA = UUID.randomUUID();
        UUID carB = UUID.randomUUID();
        UUID carNew = UUID.randomUUID();

        CarriageAdditionalData dataA = makeFittedCarriage(trainId, 0);
        dataA.heightOffset = 0.45f;
        CarriageAdditionalData dataB = makeFittedCarriage(trainId, 1);
        dataB.heightOffset = -0.35f;

        CouplingDeviceSystem system = new CouplingDeviceSystem(null);
        system.replaceCarriages(List.of(dataA, dataB));

        // Prepend carNew: [A, B] -> [New, A, B]
        system.onConsistObserved(true, TrainAssemblyChanged.of(trainId, List.of(carA, carB), List.of(carNew, carA, carB)));

        assertEquals(3, system.getCarriages().size());
        assertFalse(system.getCarriages().get(0).extremitiesInitialized, "Moved-in car awaits scan");
        assertTrue(system.getCarriages().get(1).extremitiesInitialized);
        assertEquals(0.45f, system.getCarriages().get(1).heightOffset, 1e-6f);
        assertTrue(system.getCarriages().get(2).extremitiesInitialized);
        assertEquals(-0.35f, system.getCarriages().get(2).heightOffset, 1e-6f);
        assertEquals(List.of(carNew, carA, carB), system.getIndexedCarriageIds());
    }

    // -------------------------------------------------------------------------
    // A12-007: Signed relative closing speed distinguishes crash, overtake, and separation
    // -------------------------------------------------------------------------

    @Test
    void closingSpeedComputesRelativeImpactForOpposingChaseAndSeparation() {
        // Head-to-head high-speed approach: +0.20 + +0.20 = 0.40 > 0.30 (crash)
        assertEquals(0.40, TrainCollisionPhysics.closingSpeed(0.20, true, 0.20, true), 1e-6);

        // Head-to-head gentle coupling: +0.10 + 0.0 = 0.10 <= 0.30 (safe)
        assertEquals(0.10, TrainCollisionPhysics.closingSpeed(0.10, true, 0.0, true), 1e-6);

        // Same-direction gentle overtake (A front meets B rear): +0.25 + (-0.20) = 0.05 <= 0.30 (safe, NOT 0.45!)
        assertEquals(0.05, TrainCollisionPhysics.closingSpeed(0.25, true, 0.20, false), 1e-6);

        // Same-direction high-speed rear-end: +0.50 + (-0.10) = 0.40 > 0.30 (crash)
        assertEquals(0.40, TrainCollisionPhysics.closingSpeed(0.50, true, 0.10, false), 1e-6);

        // Same-direction separating (B pulling ahead): +0.15 + (-0.25) = -0.10 < 0 (separating)
        assertEquals(-0.10, TrainCollisionPhysics.closingSpeed(0.15, true, 0.25, false), 1e-6);

        // Tail-to-tail reversing into each other: -(-0.20) + -(-0.20) = 0.40 > 0.30 (crash)
        assertEquals(0.40, TrainCollisionPhysics.closingSpeed(-0.20, false, -0.20, false), 1e-6);

        // 3D vector closing speed: same-direction chase, opposing head-on, separating, and T-bone
        assertEquals(0.05, TrainCollisionPhysics.closingSpeed(
                new Vec3(0, 0, 0), new Vec3(0, 0, 0.25),
                new Vec3(0, 0, 5), new Vec3(0, 0, 0.20)
        ), 1e-6);
        assertEquals(0.40, TrainCollisionPhysics.closingSpeed(
                new Vec3(0, 0, 0), new Vec3(0, 0, 0.20),
                new Vec3(0, 0, 5), new Vec3(0, 0, -0.20)
        ), 1e-6);
        assertEquals(-0.10, TrainCollisionPhysics.closingSpeed(
                new Vec3(0, 0, 0), new Vec3(0, 0, 0.15),
                new Vec3(0, 0, 5), new Vec3(0, 0, 0.25)
        ), 1e-6);
        assertEquals(0.40, TrainCollisionPhysics.closingSpeed(
                new Vec3(-5, 0, 0), new Vec3(0.40, 0, 0),
                new Vec3(0, 0, 0), new Vec3(0, 0, 0.10)
        ), 1e-6);
    }

    // -------------------------------------------------------------------------
    // A12-008 & A12-011: Resync payload codec and identity reliability state transitions
    // -------------------------------------------------------------------------

    @Test
    void resyncRequestPayloadRoundTripsWithAndWithoutSecondaryId() {
        UUID primary = UUID.randomUUID();
        UUID secondary = UUID.randomUUID();

        var withTwo = new TrainCouplingPayloads.TrainResyncRequestPayload(primary, Optional.of(secondary));
        FriendlyByteBuf buf1 = new FriendlyByteBuf(Unpooled.buffer());
        TrainCouplingPayloads.TrainResyncRequestPayload.STREAM_CODEC.encode(buf1, withTwo);
        assertEquals(withTwo, TrainCouplingPayloads.TrainResyncRequestPayload.STREAM_CODEC.decode(buf1));

        var withOne = new TrainCouplingPayloads.TrainResyncRequestPayload(primary, Optional.empty());
        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.buffer());
        TrainCouplingPayloads.TrainResyncRequestPayload.STREAM_CODEC.encode(buf2, withOne);
        assertEquals(withOne, TrainCouplingPayloads.TrainResyncRequestPayload.STREAM_CODEC.decode(buf2));
    }

    @Test
    void unreliableIdentityTransitionPreservesRawStateAndRecoversCleanly() {
        UUID trainId = UUID.randomUUID();
        UUID carA = UUID.randomUUID();
        UUID carB = UUID.randomUUID();

        CarriageAdditionalData dataA = makeFittedCarriage(trainId, 0);
        dataA.heightOffset = 0.25f;
        CarriageAdditionalData dataB = makeFittedCarriage(trainId, 1);

        CouplingDeviceSystem system = new CouplingDeviceSystem(null);
        system.replaceCarriages(List.of(dataA, dataB));
        system.onConsistObserved(true, TrainAssemblyChanged.of(trainId, List.of(carA, carB), List.of(carA, carB)));
        assertEquals(CouplingDeviceSystem.IdentityState.INDEXED, system.getIdentityState());
        assertTrue(system.areIdentitiesReliable());

        // Identities become unavailable: state transitions to UNRELIABLE while raw data is preserved.
        system.onConsistObserved(false, null);
        assertEquals(CouplingDeviceSystem.IdentityState.UNRELIABLE, system.getIdentityState());
        assertFalse(system.areIdentitiesReliable());
        assertEquals(2, system.getCarriages().size());
        assertEquals(0.25f, system.getCarriages().get(0).heightOffset, 1e-6f);

        // Recovering with identical UUID sequence restores INDEXED state cleanly.
        system.onConsistObserved(true, null);
        assertEquals(CouplingDeviceSystem.IdentityState.INDEXED, system.getIdentityState());
        assertTrue(system.areIdentitiesReliable());
        assertEquals(List.of(carA, carB), system.getIndexedCarriageIds());
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static CarriageAdditionalData makeFittedCarriage(UUID trainId, int idx) {
        Conductable head = makeConductor(trainId, idx, true, new BlockPos(0, 0, -2));
        Conductable tail = makeConductor(trainId, idx, false, new BlockPos(0, 0, 2));
        CarriageAdditionalData data = new CarriageAdditionalData(10, 2, BlockPos.ZERO, Pair.of(head, tail));
        data.extremitiesInitialized = true;
        data.leadingExtremityPos = new BlockPos(0, 0, -2);
        data.trailingExtremityPos = new BlockPos(0, 0, 2);
        data.ports.install(new BlockPos(0, 0, -2), true, new EndPort(TrainLine.COUPLER));
        data.ports.install(new BlockPos(0, 0, 2), false, new EndPort(TrainLine.COUPLER));
        data.ports.install(new BlockPos(1, 0, -2), true, new EndPort(TrainLine.BRAKE));
        data.ports.install(new BlockPos(1, 0, 2), false, new EndPort(TrainLine.BRAKE));
        data.ports.install(new BlockPos(-1, 0, -2), true, new EndPort(TrainLine.CONTROL));
        data.ports.install(new BlockPos(-1, 0, 2), false, new EndPort(TrainLine.CONTROL));
        return data;
    }

    private static Conductable makeConductor(UUID trainId, int idx, boolean leading, BlockPos pos) {
        CompoundTag tag = new CompoundTag();
        tag.put("self", new ConductorLocation(trainId, idx, leading).toTag());
        Conductor c = new Conductor(AllConductorTypes.JAN, null, tag);
        c.setLocalPos(pos);
        return c;
    }

    private static EndPort port(CarriageAdditionalData data, boolean leading, TrainLine line) {
        return data.ports.all().stream()
                .filter(m -> m.leading() == leading && m.port().line().equals(line))
                .findFirst()
                .orElseThrow()
                .port();
    }

    private static void coupleAllLines(CarriageAdditionalData left, CarriageAdditionalData right) {
        left.ports.joinMechanical(right.ports);
        left.getSecondConductor().setConnected(right.getFirstConductor());
        right.getFirstConductor().setConnected(left.getSecondConductor());

        EndPort leftBrake = port(left, false, TrainLine.BRAKE);
        EndPort rightBrake = port(right, true, TrainLine.BRAKE);
        leftBrake.toggle(rightBrake);

        EndPort leftCtrl = port(left, false, TrainLine.CONTROL);
        EndPort rightCtrl = port(right, true, TrainLine.CONTROL);
        leftCtrl.toggleLid();
        rightCtrl.toggleLid();
        leftCtrl.installCable(rightCtrl, true);
    }
}
