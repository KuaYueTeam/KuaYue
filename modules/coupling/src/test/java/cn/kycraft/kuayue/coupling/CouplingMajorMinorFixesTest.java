package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.attachment.CarriagePorts;
import cn.kycraft.kuayue.coupling.attachment.EndPort;
import cn.kycraft.kuayue.coupling.attachment.TrainLine;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.Conductor;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.ConductorType;
import cn.kycraft.kuayue.coupling.conductor.DefaultConductorProvider;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.diagnostics.VehicleBus;
import cn.kycraft.kuayue.coupling.event.CouplingServerEvents;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPostMergeEvent;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPreMergeEvent;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.AimedCarriageHit;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.PlayerContext;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.TrainSnapshot;
import cn.kycraft.lattice.create.content.train.circuit.CircuitLines;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit test coverage for the Major and Minor coupling fixes (A12-013..A12-018, A12-022,
 * A12-025, A12-026, A12-028).
 */
class CouplingMajorMinorFixesTest {

    @BeforeAll
    static void initRegistries() {
        AllConductorTypes.init();
        CouplingDeviceSystem.register();
    }

    // --- A12-013: Paid electrical cable refund persistence and non-overwrite ---

    @Test
    void detachMovesPaidCableToPendingRefundPersistsAndNeverOverwrites() {
        EndPort paid = new EndPort(TrainLine.CONTROL);
        EndPort unpaid = new EndPort(TrainLine.CONTROL);
        paid.toggleLid();
        unpaid.toggleLid();
        paid.installCable(unpaid, true);

        assertTrue(paid.hasInstalledCable());
        assertFalse(unpaid.hasInstalledCable());
        assertEquals(0, paid.pendingRefundCables());

        // Simulating assembling only the paid half (or unloaded divide): detach moves cable to pending refund.
        paid.detach();
        unpaid.detach();
        assertNull(paid.mate());
        assertFalse(paid.hasInstalledCable());
        assertEquals(1, paid.pendingRefundCables());
        assertEquals(0, unpaid.pendingRefundCables());

        // Persists across NBT round-trip when no drop point was available.
        EndPort reloadedPaid = EndPort.read(paid.save());
        EndPort reloadedUnpaid = EndPort.read(unpaid.save());
        assertNotNull(reloadedPaid);
        assertNotNull(reloadedUnpaid);
        assertEquals(1, reloadedPaid.pendingRefundCables());
        assertEquals(0, reloadedUnpaid.pendingRefundCables());

        // Installing a new cable without settling first cannot erase the pending refund credit.
        EndPort third = new EndPort(TrainLine.CONTROL);
        third.toggleLid();
        reloadedPaid.installCable(third, true);
        assertEquals(1, reloadedPaid.pendingRefundCables());
        assertTrue(reloadedPaid.hasInstalledCable());

        // Draining refundable cables recovers both the pending refund and the active cable (2 total).
        assertEquals(2, reloadedPaid.drainRefundableCables());
        assertEquals(0, reloadedPaid.pendingRefundCables());
        assertFalse(reloadedPaid.hasInstalledCable());
        assertEquals(0, reloadedUnpaid.drainRefundableCables());
    }

    // --- A12-014: Stable physical end-pair cooldown symmetry, flip, and cleanup ---

    @Test
    void stableCooldownPairIsSymmetricFlipsOnReversalAndClearsByCarriage() {
        TrainExtensionSystem ext = TrainExtensionSystem.getInstance();
        ext.clearRuntimeState();
        try {
            UUID carA = UUID.randomUUID();
            UUID carB = UUID.randomUUID();
            var endA = new TrainExtensionSystem.CarriageEndId(carA, false);
            var endB = new TrainExtensionSystem.CarriageEndId(carB, true);

            assertEquals(
                    TrainExtensionSystem.CooldownPair.of(endA, endB),
                    TrainExtensionSystem.CooldownPair.of(endB, endA)
            );

            ext.registerCooldown(endA, endB);
            assertTrue(ext.isCoolingDown(endA, endB));
            assertTrue(ext.isCoolingDown(endB, endA));
            assertEquals(1, ext.cooldownPeersFor(carA).size());
            assertEquals(1, ext.cooldownPeersFor(carB).size());

            // Reversing carriage A flips its tracked end from trailing (false) to leading (true).
            ext.flipCarriageEnds(carA);
            assertFalse(ext.isCoolingDown(endA, endB));
            assertTrue(ext.isCoolingDown(endA.flipped(), endB));

            ext.clearForCarriage(carA);
            assertFalse(ext.isCoolingDown(endA.flipped(), endB));
            assertTrue(ext.getStableCooldowns().isEmpty());
        } finally {
            ext.clearRuntimeState();
        }
    }

    // --- A12-015: Zero-coord alignment & coupler-end range gating for divide vs height ---

    @Test
    void zeroCoordAlignsWithScannerAndMidCarriageBlocksDivideButAllowsHeight() {
        // coord == 0 must be leading (true), matching TrainConductorScanner.scan's coord <= 0 rule.
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            assertTrue(CouplingInteractionValidator.computeIsLeading(BlockPos.ZERO, dir),
                    "Zero coord must be leading for " + dir);
        }

        // Long 21-block coach (-10..+10 along SOUTH): midpoint (0) is > 4 blocks from either end.
        assertFalse(CouplingInteractionValidator.isWithinCouplerEndRange(
                new BlockPos(0, 0, 0), new BlockPos(0, 0, 10), Direction.SOUTH));
        assertFalse(CouplingInteractionValidator.isWithinCouplerEndRange(
                new BlockPos(0, 0, 5), new BlockPos(0, 0, 10), Direction.SOUTH));
        assertTrue(CouplingInteractionValidator.isWithinCouplerEndRange(
                new BlockPos(0, 0, 6), new BlockPos(0, 0, 10), Direction.SOUTH));
        assertTrue(CouplingInteractionValidator.isWithinCouplerEndRange(
                new BlockPos(0, 0, 10), new BlockPos(0, 0, 10), Direction.SOUTH));

        UUID trainId = UUID.randomUUID();
        PlayerContext player = new PlayerContext(
                UUID.randomUUID(), true, false, true, Level.OVERWORLD, 5.5
        );
        TrainSnapshot train = new TrainSnapshot(trainId, false, 3);
        AimedCarriageHit midCarHit = new AimedCarriageHit(
                trainId, 0, Level.OVERWORLD, 2.5, new BlockPos(0, 0, 2), Direction.SOUTH, false
        );

        // Middle of a long coach must NOT allow divide shortcut, but still allows height adjustment.
        assertNull(CouplingInteractionValidator.validateDivideRequest(player, midCarHit, train, trainId, 0));
        assertNotNull(CouplingInteractionValidator.validateHeightUpdate(player, midCarHit, train, trainId, 0, 0.25f));
    }

    // --- A12-016: Spatial hash bucketing avoids O(N^2) far / cross-dim pairing ---

    @Test
    void spatialNeighborBucketingPairsOnlyNearbySameDimensionEntries() {
        record Stub(UUID id) {}
        List<CouplingServerEvents.PositionedItem<Stub>> items = new ArrayList<>();

        // 198 distant trains spaced 32 blocks apart (starting at x = 100) in Overworld + Nether.
        for (int i = 0; i < 198; i++) {
            ResourceKey<Level> dim = (i % 2 == 0) ? Level.OVERWORLD : Level.NETHER;
            items.add(new CouplingServerEvents.PositionedItem<>(
                    new Stub(UUID.randomUUID()),
                    dim,
                    new Vec3(100.0 + i * 32.0, 64.0, 100.0 + (i % 7) * 32.0)
            ));
        }

        // One genuinely proximate pair in Overworld straddling a cell boundary (x = 3.9 vs x = 4.2).
        Stub closeA = new Stub(UUID.randomUUID());
        Stub closeB = new Stub(UUID.randomUUID());
        // A same-coordinate train in Nether must NEVER pair with Overworld closeA/closeB.
        Stub netherSamePos = new Stub(UUID.randomUUID());
        items.add(new CouplingServerEvents.PositionedItem<>(closeA, Level.OVERWORLD, new Vec3(3.9, 64.0, -0.1)));
        items.add(new CouplingServerEvents.PositionedItem<>(closeB, Level.OVERWORLD, new Vec3(4.2, 64.0, 0.1)));
        items.add(new CouplingServerEvents.PositionedItem<>(netherSamePos, Level.NETHER, new Vec3(4.0, 64.0, 0.0)));

        List<Pair<Stub, Stub>> pairs = CouplingServerEvents.findSpatialNeighborPairs(items, Stub::id);
        assertEquals(1, pairs.size(), "Only the single nearby same-dimension pair should be emitted");
        UUID firstId = pairs.getFirst().getFirst().id();
        UUID secondId = pairs.getFirst().getSecond().id();
        assertTrue((firstId.equals(closeA.id()) && secondId.equals(closeB.id()))
                || (firstId.equals(closeB.id()) && secondId.equals(closeA.id())));
    }

    // --- A12-017: No-op height update does not mark dirty ---

    @Test
    void setCarriageHeightOffsetIgnoresUnchangedAndInvalidValues() {
        CouplingDeviceSystem device = new CouplingDeviceSystem(null);
        CarriageAdditionalData car = new CarriageAdditionalData(10, 1, BlockPos.ZERO);
        car.heightOffset = 0.25f;
        device.replaceCarriages(List.of(car));

        assertFalse(device.setCarriageHeightOffset(0, 0.25f), "Unchanged offset must be a no-op");
        assertFalse(device.setCarriageHeightOffset(0, Float.NaN), "NaN rejected");
        assertFalse(device.setCarriageHeightOffset(0, Float.POSITIVE_INFINITY), "Infinity rejected");
        assertFalse(device.setCarriageHeightOffset(-1, 0.5f), "Negative index rejected");
        assertFalse(device.setCarriageHeightOffset(1, 0.5f), "Out-of-range index rejected");

        assertTrue(device.setCarriageHeightOffset(0, 0.5f), "Changed offset updates and marks dirty");
        assertEquals(0.5f, device.getCarriages().getFirst().heightOffset, 1e-6f);
    }

    // --- A12-018: All mechanical coupler providers declare TrainLine.COUPLER and share joint rules ---

    @Test
    void allMechanicalConductorProvidersDeclareCouplerLineAndShareJointCompatibility() {
        for (DefaultConductorProvider provider : List.of(
                DefaultConductorProvider.JAN,
                DefaultConductorProvider.SIMPLE,
                DefaultConductorProvider.LINK,
                DefaultConductorProvider.SCREW_LINK,
                DefaultConductorProvider.LINKLESS
        )) {
            assertEquals(TrainLine.COUPLER, provider.mechanicalLine(),
                    provider.getType().id() + " must expose TrainLine.COUPLER");
        }
        DefaultConductorProvider dummyProvider = new DefaultConductorProvider(AllConductorTypes.DUMMY, 0f);
        assertNull(dummyProvider.mechanicalLine(), "DUMMY provider must not expose a mechanical port");

        // Matching non-JAN (LINK <-> LINK) joins both Conductable and CarriagePorts.
        UUID trainId = UUID.randomUUID();
        CarriageAdditionalData linkLeft = makeCarWithCoupler(trainId, 0, AllConductorTypes.LINK, true);
        CarriageAdditionalData linkRight = makeCarWithCoupler(trainId, 1, AllConductorTypes.LINK, true);
        assertTrue(CouplingDeviceSystem.connectMechanicalJoint(linkLeft, linkRight));
        assertSame(linkRight.getFirstConductor(), linkLeft.getSecondConductor().connected());
        assertTrue(linkLeft.ports.passesTo(linkRight.ports, TrainLine.COUPLER));

        // Mismatched types (JAN <-> LINK) must NOT falsely connect!
        CarriageAdditionalData janLeft = makeCarWithCoupler(trainId, 0, AllConductorTypes.JAN, true);
        CarriageAdditionalData linkRight2 = makeCarWithCoupler(trainId, 1, AllConductorTypes.LINK, true);
        assertFalse(CouplingDeviceSystem.connectMechanicalJoint(janLeft, linkRight2));
        assertNull(janLeft.getSecondConductor().connected());
        assertFalse(janLeft.ports.passesTo(linkRight2.ports, TrainLine.COUPLER));
    }

    // --- A12-022: CarriageAdditionalData control capability persistence & reversal ---

    @Test
    void carriageControlFactsPersistAcrossNbtAndSwapOnReverse() {
        CarriageAdditionalData data = new CarriageAdditionalData(12, 2, BlockPos.ZERO);
        assertFalse(data.controlsKnown);

        data.recordControls(true, false);
        assertTrue(data.controlsKnown);
        assertTrue(data.hasForwardControls);
        assertFalse(data.hasBackwardControls);

        CompoundTag tag = new CompoundTag();
        data.write(tag);
        CarriageAdditionalData restored = new CarriageAdditionalData(tag, null);
        assertTrue(restored.controlsKnown);
        assertTrue(restored.hasForwardControls);
        assertFalse(restored.hasBackwardControls);

        restored.reverse();
        assertTrue(restored.controlsKnown);
        assertFalse(restored.hasForwardControls);
        assertTrue(restored.hasBackwardControls);
    }

    // --- A12-025: All four PreMerge / PostMerge meeting-end combinations ---

    @Test
    void preAndPostMergeEventsDistinguishAttachedEndFromReversalForAllFourCombinations() {
        UUID locoId = UUID.randomUUID();
        UUID attachedId = UUID.randomUUID();

        record Case(boolean locoHead, boolean attachedHead, boolean expectedReverse, boolean expectedTail) {}
        List<Case> cases = List.of(
                new Case(true, true, true, false),    // head-to-head: reverse=true, attachedTail=false
                new Case(true, false, false, true),   // loco head to attached tail: reverse=false, attachedTail=true
                new Case(false, true, false, false),  // loco tail to attached head: reverse=false, attachedTail=false
                new Case(false, false, true, true)    // tail-to-tail: reverse=true, attachedTail=true
        );

        for (Case c : cases) {
            TrainCouplerPreMergeEvent pre = new TrainCouplerPreMergeEvent(
                    locoId, attachedId, c.locoHead, c.attachedHead, c.expectedReverse, 4.0f
            );
            assertEquals(c.locoHead, pre.isLocoHead());
            assertEquals(c.attachedHead, pre.isAttachedHead());
            assertEquals(c.attachedHead, pre.isCarriageHead());
            assertEquals(c.expectedTail, pre.isCarriageTail());
            assertEquals(c.expectedReverse, pre.shouldReverseCarriages());

            TrainCouplerPostMergeEvent post = new TrainCouplerPostMergeEvent(
                    locoId, attachedId, c.locoHead, c.attachedHead, c.expectedReverse, 4.0f
            );
            assertEquals(c.locoHead, post.isLocoHead());
            assertEquals(c.attachedHead, post.isAttachedHead());
            assertEquals(c.attachedHead, post.isCarriageHead());
            assertEquals(c.expectedTail, post.isCarriageTail());
            assertEquals(c.expectedReverse, post.shouldReverseCarriages());

            // Verify backward-compatible 5-arg constructor derives matching attachedHead & reversal.
            @SuppressWarnings("deprecation")
            TrainCouplerPreMergeEvent legacyPre = new TrainCouplerPreMergeEvent(
                    locoId, attachedId, c.locoHead, c.expectedTail, 4.0f
            );
            assertEquals(c.attachedHead, legacyPre.isAttachedHead());
            assertEquals(c.expectedTail, legacyPre.isCarriageTail());
            assertEquals(c.expectedReverse, legacyPre.shouldReverseCarriages());
        }
    }

    // --- A12-026: Air diagnostics account for master enable permission lines ---

    @Test
    void airMeterStateDistinguishesUninstalledManualCutoutMasterDisableAndActiveStates() {
        // Brake distributor cases
        assertEquals("未装制动机", VehicleBus.describeAirState(brakeSample(0, 0, 1, 0, 0), true));
        assertEquals("手动切除", VehicleBus.describeAirState(brakeSample(1, 0, 1, 0, 0), true));
        assertEquals("许可断开", VehicleBus.describeAirState(brakeSample(1, 1, 0, 0, 0), true));
        assertEquals("缓解", VehicleBus.describeAirState(brakeSample(1, 1, 1, 0, 0), true));
        assertEquals("制动", VehicleBus.describeAirState(brakeSample(1, 1, 1, 0.5, 0), true));
        assertEquals("紧急制动", VehicleBus.describeAirState(brakeSample(1, 1, 1, 1.0, 1), true));

        // Legacy sample missing BRAKE_ENABLE treats master enable as permitted.
        VehicleBus.Sample legacyBrake = new VehicleBus.Sample(
                VehicleBus.BRAKE.id,
                List.of(),
                List.of(),
                List.of(
                        new VehicleBus.Reading(CircuitLines.DISTRIBUTOR.name(), 1.0, 1),
                        new VehicleBus.Reading(CircuitLines.APPLIED_BRAKE.name(), 0.0, 1),
                        new VehicleBus.Reading(CircuitLines.PIPE_EMERGENCY.name(), 0.0, 1)
                )
        );
        assertEquals("缓解", VehicleBus.describeAirState(legacyBrake, true));

        // Compressor cases
        assertEquals("未装空压机", VehicleBus.describeAirState(compressorSample(0, 0, 1, 0), false));
        assertEquals("手动切除", VehicleBus.describeAirState(compressorSample(1, 0, 1, 0), false));
        assertEquals("许可断开", VehicleBus.describeAirState(compressorSample(1, 1, 0, 0), false));
        assertEquals("待机", VehicleBus.describeAirState(compressorSample(1, 1, 1, 0), false));
        assertEquals("打风", VehicleBus.describeAirState(compressorSample(1, 1, 1, 1), false));
    }

    // --- A12-028: Unmodifiable collections, registration contracts, reflexive vs physical line semantics ---

    @Test
    void publicViewsAreUnmodifiableRegistriesRejectDuplicatesAndSameCarSemanticsAreExplicit() {
        CouplingDeviceSystem device = new CouplingDeviceSystem(null);
        CarriageAdditionalData car = makeCarWithCoupler(UUID.randomUUID(), 0, AllConductorTypes.JAN, false);
        device.replaceCarriages(List.of(car));

        assertThrows(UnsupportedOperationException.class, () -> device.getCarriages().clear());
        assertThrows(UnsupportedOperationException.class, () -> device.getConductorMap().clear());

        // Duplicate registration rejected for ConductorType, TrainLine, VehicleBus
        // (tested against built-in IDs to avoid polluting shared static registries across tests).
        assertSame(AllConductorTypes.JAN, ConductorType.register(AllConductorTypes.JAN),
                "Idempotent re-register of same ConductorType instance succeeds");
        assertThrows(IllegalArgumentException.class,
                () -> ConductorType.register(new ConductorType(AllConductorTypes.JAN.id(), Conductor::new, Conductor::new)));

        assertThrows(IllegalArgumentException.class,
                () -> TrainLine.register(new TrainLine(TrainLine.CONTROL.id(), false, false)));

        assertThrows(IllegalArgumentException.class,
                () -> VehicleBus.register(VehicleBus.BRAKE.id, "BP2", "Duplicate", null, null));

        // Same-carriage reachability is reflexive even with no external fittings, while hasLine() checks physical mounts.
        CarriagePorts emptyPorts = new CarriagePorts();
        assertFalse(emptyPorts.hasLine(TrainLine.CONTROL));
        assertFalse(emptyPorts.hasLine(TrainLine.BRAKE));
        assertTrue(CarriagePorts.reachable(List.of(emptyPorts), 0, 0, TrainLine.CONTROL));
        assertTrue(CarriagePorts.reachable(List.of(emptyPorts), 0, 0, TrainLine.BRAKE));
        assertFalse(CarriagePorts.reachable(List.of(emptyPorts), 0, TrainLine.BRAKE, 0, TrainLine.RESERVOIR));

        emptyPorts.install(BlockPos.ZERO, true, new EndPort(TrainLine.CONTROL));
        assertTrue(emptyPorts.hasLine(TrainLine.CONTROL));

        // Deprecated Conductable.connect default returns false.
        @SuppressWarnings("removal")
        boolean legacyConnect = car.getFirstConductor().connect(null, null, null, car.getSecondConductor());
        assertFalse(legacyConnect);
    }

    private static CarriageAdditionalData makeCarWithCoupler(
            UUID trainId,
            int index,
            ConductorType type,
            boolean mountPorts
    ) {
        CompoundTag headTag = new CompoundTag();
        headTag.put("self", new ConductorLocation(trainId, index, true).toTag());
        CompoundTag tailTag = new CompoundTag();
        tailTag.put("self", new ConductorLocation(trainId, index, false).toTag());
        Conductable head = new Conductor(type, null, headTag);
        Conductable tail = new Conductor(type, null, tailTag);
        head.setLocalPos(new BlockPos(0, 0, -2));
        tail.setLocalPos(new BlockPos(0, 0, 2));
        CarriageAdditionalData data = new CarriageAdditionalData(10, 1, BlockPos.ZERO, Pair.of(head, tail));
        data.extremitiesInitialized = true;
        if (mountPorts) {
            data.ports.install(new BlockPos(0, 0, -2), true, new EndPort(TrainLine.COUPLER));
            data.ports.install(new BlockPos(0, 0, 2), false, new EndPort(TrainLine.COUPLER));
        }
        return data;
    }

    private static VehicleBus.Sample brakeSample(
            int drivers,
            double switchVal,
            double enableVal,
            double appliedBrake,
            double emergency
    ) {
        return new VehicleBus.Sample(
                VehicleBus.BRAKE.id,
                List.of(),
                List.of(),
                List.of(
                        new VehicleBus.Reading(CircuitLines.DISTRIBUTOR.name(), switchVal, drivers),
                        new VehicleBus.Reading(CircuitLines.BRAKE_ENABLE.name(), enableVal, 1),
                        new VehicleBus.Reading(CircuitLines.APPLIED_BRAKE.name(), appliedBrake, drivers),
                        new VehicleBus.Reading(CircuitLines.PIPE_EMERGENCY.name(), emergency, 1)
                )
        );
    }

    private static VehicleBus.Sample compressorSample(
            int drivers,
            double switchVal,
            double enableVal,
            double running
    ) {
        return new VehicleBus.Sample(
                VehicleBus.MAIN.id,
                List.of(),
                List.of(),
                List.of(
                        new VehicleBus.Reading(CircuitLines.COMPRESSOR.name(), switchVal, drivers),
                        new VehicleBus.Reading(CircuitLines.COMPRESSOR_ENABLE.name(), enableVal, 1),
                        new VehicleBus.Reading(CircuitLines.COMPRESSOR_RUNNING.name(), running, 1)
                )
        );
    }
}
