package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.attachment.CarriagePorts;
import cn.kycraft.kuayue.coupling.attachment.EndFittingBlock;
import cn.kycraft.kuayue.coupling.attachment.EndFittings;
import cn.kycraft.kuayue.coupling.attachment.EndPort;
import cn.kycraft.kuayue.coupling.attachment.TrainLine;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.Conductor;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.TrainConductorScanner;
import cn.kycraft.kuayue.coupling.conductor.TrainConsistOperations;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.event.CouplingServerEvents;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPreMergeEvent;
import cn.kycraft.kuayue.mixins.CarriageAccessor;
import cn.kycraft.kuayue.mixins.CarriageContraptionAccessor;
import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * End-to-end NeoForge GameTests verifying Critical coupling fixes (A12-004, A12-005, A12-006,
 * A12-007/X01-005, A12-008, A12-011) against live Create Train/Carriage and Lattice TDS/CDS objects.
 */
public final class CouplingCriticalGameTest {

    private CouplingCriticalGameTest() {}

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void externalReorderOnLiveTrainManagerSeversLinesAndNeverRevives(GameTestHelper h) {
        Train train = makeFittedTrain(null, 3);
        CouplingDeviceSystem system = CouplingDeviceSystem.get(train);
        TrainDeviceManager manager = TrainDeviceManager.getManager(train);

        // Couple control cables across 0-1 and 1-2.
        coupleControl(system.getCarriages().get(0), system.getCarriages().get(1));
        coupleControl(system.getCarriages().get(1), system.getCarriages().get(2));
        UUID idA = TrainAssemblies.identity(train.carriages.get(0));
        UUID idB = TrainAssemblies.identity(train.carriages.get(1));
        UUID idC = TrainAssemblies.identity(train.carriages.get(2));
        h.assertTrue(system.controlConnected(idA, idC), "Control initially passes A-B-C");

        // External reorder: A-B-C -> A-C-B
        Collections.swap(train.carriages, 1, 2);
        manager.markConsistDirty();
        manager.remapConsistIfNeeded();

        h.assertTrue(!system.controlConnected(idA, idC), "Control disconnected after reorder A-C-B");
        h.assertTrue(!system.controlConnected(idC, idB), "Control disconnected after reorder A-C-B");
        h.assertTrue(system.getCarriages().get(0).ports.all().stream()
                .filter(m -> !m.leading() && m.port().line().equals(TrainLine.CONTROL))
                .allMatch(m -> m.port().mate() == null), "Severed port has no stale mate");

        // External restore: A-C-B -> A-B-C; control line must stay disconnected!
        Collections.swap(train.carriages, 1, 2);
        manager.markConsistDirty();
        manager.remapConsistIfNeeded();

        h.assertTrue(!system.controlConnected(idA, idB), "Restoring A-B-C must never revive old A-B control line");
        h.assertTrue(!system.controlConnected(idB, idC), "Restoring A-B-C must never revive old B-C control line");
        h.assertTrue(system.connected(idA, idC, TrainLine.COUPLER), "Mechanical coupler adjacency rebuilt across A-B-C");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void mergeAvoidsReentrantInvalidationPreservesHeightAndPrefersLiveStandalonePorts(GameTestHelper h) {
        Train loco = makeFittedTrain(null, 1);
        Train attached = makeFittedTrain(null, 1);
        CouplingDeviceSystem locoDev = CouplingDeviceSystem.get(loco);
        CouplingDeviceSystem attachedDev = CouplingDeviceSystem.get(attached);
        locoDev.getCarriages().getFirst().heightOffset = 0.625f;
        attachedDev.getCarriages().getFirst().heightOffset = -0.375f;

        List<UUID> registered = new ArrayList<>();
        try {
            Create.RAILWAYS.addTrain(loco);
            Create.RAILWAYS.addTrain(attached);
            registered.add(loco.id);
            registered.add(attached.id);

            h.assertTrue(ConductorHelper.mergeCreateTrains(loco, attached, false, false, 4f),
                    "Merge succeeds");
            // A12-006: replaceCarriages must not re-entrantly clear extremitiesInitialized!
            h.assertTrue(locoDev.isIndexedFor(loco),
                    "Merged train stays indexed without re-entrant invalidation");
            h.assertTrue(locoDev.getCarriages().stream().allMatch(c -> c.extremitiesInitialized),
                    "All carriages retain extremitiesInitialized = true after merge");
            h.assertTrue(Math.abs(locoDev.getCarriages().get(0).heightOffset - 0.625f) < 1e-6f,
                    "Loco heightOffset preserved across merge");
            h.assertTrue(Math.abs(locoDev.getCarriages().get(1).heightOffset - (-0.375f)) < 1e-6f,
                    "Attached heightOffset preserved across merge");

            // A12-006: TrainConductorScanner.scan must prefer live CDS standalone EndPort over stale block NBT!
            Carriage car = loco.carriages.getFirst();
            BlockPos hosePos = new BlockPos(0, 0, -2);
            EndPort livePort = new EndPort(TrainLine.BRAKE);
            livePort.toggleValve(); // closed in live CDS
            CarriagePorts previousPorts = new CarriagePorts();
            previousPorts.install(hosePos, true, livePort);

            // Stale block NBT on offline entity still claims valve is open!
            EndPort staleCopy = EndPort.read(livePort.save());
            staleCopy.toggleValve(); // open in stale snapshot
            CompoundTag staleBlockNbt = new CompoundTag();
            staleBlockNbt.put("Port", staleCopy.save());
            var blockState = EndFittingBlock.of(TrainLine.BRAKE).defaultBlockState()
                    .setValue(EndFittingBlock.FACING, Direction.NORTH);
            Map<BlockPos, StructureTemplate.StructureBlockInfo> blocks = new HashMap<>();
            blocks.put(hosePos, new StructureTemplate.StructureBlockInfo(hosePos, blockState, staleBlockNbt));

            CarriageAdditionalData rescanned = TrainConductorScanner.scan(
                    loco, car, blocks, Direction.SOUTH, previousPorts
            );
            var scannedMount = rescanned.ports.at(hosePos);
            h.assertTrue(scannedMount != null && scannedMount.port() == livePort && !scannedMount.port().open(),
                    "Rescan must keep authoritative live CDS standalone EndPort instead of regressing to stale NBT");
        } finally {
            for (UUID id : registered) {
                Create.RAILWAYS.removeTrain(id);
            }
            TrainExtensionSystem.getInstance().clearRuntimeState();
        }
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void reversedMergeTransformsUnloadedSerializedCarriageAndRejectsMissingContraptionGeometry(GameTestHelper h) {
        // Part 1: Unloaded carriage with serialized CarriageContraption NBT gets reversed cleanly.
        Train loco = makeFittedTrain(null, 1);
        Train attached = makeFittedTrain(null, 1);
        Carriage unloadedCar = attached.carriages.getFirst();
        unloadedCar.bogeySpacing = 4;

        CarriageContraption cc = new CarriageContraption(Direction.SOUTH);
        cc.anchor = BlockPos.ZERO;
        cc.bounds = new AABB(BlockPos.ZERO);
        BlockPos frontBlockPos = new BlockPos(0, 0, -2);
        cc.getBlocks().put(frontBlockPos, new StructureTemplate.StructureBlockInfo(
                frontBlockPos, Blocks.IRON_BLOCK.defaultBlockState(), null));
        ((CarriageContraptionAccessor) cc).kuayue$setForwardControls(true);
        ((CarriageContraptionAccessor) cc).kuayue$setBackwardControls(false);

        CompoundTag serialised = new CompoundTag();
        serialised.put("Contraption", cc.writeNBT(h.getLevel().registryAccess(), false));
        ((CarriageAccessor) unloadedCar).kuayue$setSerialisedEntity(serialised);

        // Set known local positions on attached carriage before reversed merge.
        CouplingDeviceSystem attachedDev = CouplingDeviceSystem.get(attached);
        attachedDev.getCarriages().getFirst().getFirstConductor().setLocalPos(new BlockPos(0, 0, -2));
        attachedDev.getCarriages().getFirst().getSecondConductor().setLocalPos(new BlockPos(0, 0, 6));

        List<UUID> registered = new ArrayList<>();
        try {
            Create.RAILWAYS.addTrain(loco);
            Create.RAILWAYS.addTrain(attached);
            registered.add(loco.id);
            registered.add(attached.id);

            h.assertTrue(ConductorHelper.mergeCreateTrains(loco, attached, true, true, 4f),
                    "Reversed merge transforms unloaded carriage with serialized contraption");

            // Verify serialized contraption NBT was reversed (front block moved & controls swapped!).
            CompoundTag updatedContraptionTag =
                    ((CarriageAccessor) unloadedCar).kuayue$getSerialisedEntity().getCompound("Contraption");
            Contraption deserialized = Contraption.fromNBT(h.getLevel(), updatedContraptionTag, false);
            h.assertTrue(deserialized instanceof CarriageContraption, "Updated serialized contraption valid");
            CarriageContraption updatedCc = (CarriageContraption) deserialized;
            // Transform: 180 deg around Y + offset SOUTH*4 => (0,0,-2) -> (0,0,6)
            BlockPos expectedPos = new BlockPos(0, 0, 6);
            h.assertTrue(updatedCc.getBlocks().containsKey(expectedPos)
                            && !updatedCc.getBlocks().containsKey(frontBlockPos),
                    "Unloaded serialized contraption blocks were transformed by 180 degrees");
            h.assertTrue(!((CarriageContraptionAccessor) updatedCc).kuayue$hasForwardControls()
                            && ((CarriageContraptionAccessor) updatedCc).kuayue$hasBackwardControls(),
                    "Unloaded serialized contraption forward/backward controls swapped");
            h.assertTrue(expectedPos.equals(CouplingDeviceSystem.get(loco).getCarriages().getFirst()
                            .getSecondConductor().getLocalPos()),
                    "CarriageAdditionalData conductor localPos transformed identically to serialized contraption");

            // Part 2: Indexed carriage with ports/localPos but NO entity and NO serialized contraption MUST abort!
            Train loco2 = makeFittedTrain(null, 1);
            Train missingBody = makeFittedTrain(null, 1);
            GlobalStation dest = new GlobalStation();
            loco2.navigation.destination = dest;
            missingBody.navigation.destination = dest;
            // missingBody has ports & non-zero localPos from makeFittedTrain, but empty serialisedEntity.
            h.assertTrue(!ConductorHelper.mergeCreateTrains(loco2, missingBody, true, true, 4f),
                    "Reversed merge must abort when carriage has indexed geometry/ports without contraption");
            h.assertTrue(loco2.carriages.size() == 1 && missingBody.carriages.size() == 1,
                    "Aborted reversed merge does not mutate consists");
            h.assertTrue(loco2.navigation.destination == dest && missingBody.navigation.destination == dest,
                    "Aborted reversed merge does not cancel navigation");
        } finally {
            for (UUID id : registered) {
                Create.RAILWAYS.removeTrain(id);
            }
            TrainExtensionSystem.getInstance().clearRuntimeState();
        }
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void atomicPreconditionsRejectCrossGraphUnindexedAndPreEventMutations(GameTestHelper h) {
        // 1. Different TrackGraphs rejected before cancelling navigation.
        TrackGraph graphA = new TrackGraph();
        TrackGraph graphB = new TrackGraph();
        Train tA = makeTrainOnGraph(graphA, 1);
        Train tB = makeTrainOnGraph(graphB, 1);
        GlobalStation navA = new GlobalStation();
        GlobalStation navB = new GlobalStation();
        tA.navigation.destination = navA;
        tB.navigation.destination = navB;

        h.assertTrue(!ConductorHelper.mergeCreateTrains(tA, tB, false, false, 4f),
                "Cross-graph merge must be rejected");
        h.assertTrue(tA.navigation.destination == navA && tB.navigation.destination == navB,
                "Cross-graph rejection preserves navigation");

        // 2. Unindexed train rejected for both merge and server-side divide without mutating state.
        Train unindexed = new Train(
                UUID.randomUUID(), null, null,
                new ArrayList<>(List.of(
                        new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0),
                        new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0)
                )),
                new ArrayList<>(List.of(4)), false, 0
        );
        GlobalStation navU = new GlobalStation();
        unindexed.navigation.destination = navU;
        Train indexed = CouplingBlockerGameTest.makeTrain(null, 1);
        List<UUID> registered = new ArrayList<>();
        try {
            Create.RAILWAYS.addTrain(unindexed);
            Create.RAILWAYS.addTrain(indexed);
            registered.add(unindexed.id);
            registered.add(indexed.id);

            h.assertTrue(!ConductorHelper.mergeCreateTrains(indexed, unindexed, false, false, 4f),
                    "Unindexed merge must be rejected");
            h.assertTrue(TrainConsistOperations.divideCreateTrainsInManager(
                    Create.RAILWAYS, unindexed.id, UUID.randomUUID(), 0, false) == null,
                    "Unindexed server divide must be rejected");
            h.assertTrue(unindexed.carriages.size() == 2 && unindexed.navigation.destination == navU,
                    "Rejected unindexed divide preserves consist and navigation");

            // 3. PreMergeEvent listener mutating a train's consist aborts commit cleanly!
            Train loco = CouplingBlockerGameTest.makeTrain(null, 1);
            Train attached = CouplingBlockerGameTest.makeTrain(null, 1);
            Create.RAILWAYS.addTrain(loco);
            Create.RAILWAYS.addTrain(attached);
            registered.add(loco.id);
            registered.add(attached.id);

            Consumer<TrainCouplerPreMergeEvent> mutatingListener = event -> {
                if (event.getLocoId().equals(loco.id)) {
                    attached.carriages.add(
                            new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0));
                }
            };
            NeoForge.EVENT_BUS.addListener(mutatingListener);
            try {
                boolean merged = CouplingServerEvents.executeMergeRequest(
                        new ConductorHelper.TrainMergeRequest(loco, attached, false, false, 4f, false)
                );
                h.assertTrue(!merged, "PreMergeEvent consist mutation must abort merge commit");
                h.assertTrue(loco.carriages.size() == 1 && Create.RAILWAYS.trains.containsKey(attached.id),
                        "Aborted pre-event merge leaves loco intact and does not remove attached train");
            } finally {
                NeoForge.EVENT_BUS.unregister(mutatingListener);
            }

            // 4. Real derailment after merge is NEVER wiped (A12-007 / X01-005).
            Train m1 = CouplingBlockerGameTest.makeTrain(null, 1);
            Train m2 = CouplingBlockerGameTest.makeTrain(null, 1);
            Create.RAILWAYS.addTrain(m1);
            Create.RAILWAYS.addTrain(m2);
            registered.add(m1.id);
            registered.add(m2.id);
            h.assertTrue(ConductorHelper.mergeCreateTrains(m1, m2, false, false, 4f), "Clean merge succeeds");
            m1.crash();
            h.assertTrue(m1.derailed, "Train crashes and sets derailed = true");
            // Simulate next server tick pre-handler: derailment must remain true!
            new CouplingServerEvents().onServerTickPre(null);
            h.assertTrue(m1.derailed, "Real derailment after merge must NEVER be cleared on next tick");
        } finally {
            for (UUID id : registered) {
                Create.RAILWAYS.removeTrain(id);
            }
            TrainExtensionSystem.getInstance().clearRuntimeState();
        }
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void unreliableNullAndDuplicateCarriageIdsNeverThrowAndBlockIndexConsumption(GameTestHelper h) {
        Train train = CouplingBlockerGameTest.makeTrain(null, 2);
        CouplingDeviceSystem system = CouplingDeviceSystem.get(train);
        TrainDeviceManager manager = TrainDeviceManager.getManager(train);
        UUID id0 = TrainAssemblies.identity(train.carriages.get(0));
        UUID id1 = TrainAssemblies.identity(train.carriages.get(1));
        h.assertTrue(system.isIndexedFor(train), "Initially indexed with reliable UUIDs");

        // Explicit null UUID must NOT throw NPE on replaceCarriages and must mark index unreliable.
        ((CarriageIdentity) train.carriages.get(1)).lattice$setCarriageId(null);
        manager.markConsistDirty();
        manager.remapConsistIfNeeded();
        h.assertTrue(!system.isIndexedFor(train), "Null carriage UUID invalidates isIndexedFor");
        h.assertTrue(!system.areIdentitiesReliable(), "Identity state is UNRELIABLE");

        // replaceCarriages with a null UUID present must not throw NPE.
        system.replaceCarriages(new ArrayList<>(system.getCarriages()));
        h.assertTrue(!system.isIndexedFor(train), "replaceCarriages with null UUID stays UNRELIABLE");

        // Duplicate UUID also blocks isIndexedFor.
        ((CarriageIdentity) train.carriages.get(1)).lattice$setCarriageId(id0);
        manager.markConsistDirty();
        manager.remapConsistIfNeeded();
        h.assertTrue(!system.isIndexedFor(train), "Duplicate carriage UUID blocks isIndexedFor");

        // Restore original reliable UUIDs and re-bind cleanly.
        ((CarriageIdentity) train.carriages.get(1)).lattice$setCarriageId(id1);
        manager.markConsistDirty();
        system.replaceCarriages(new ArrayList<>(system.getCarriages()));
        h.assertTrue(system.isIndexedFor(train), "Restored unique UUIDs re-establish INDEXED state");

        // Also test temporary unreliable -> exact same UUID recovery without rescanning!
        ((CarriageIdentity) train.carriages.get(1)).lattice$setCarriageId(null);
        manager.markConsistDirty();
        manager.remapConsistIfNeeded();
        h.assertTrue(!system.isIndexedFor(train), "Temporarily missing UUID stops index consumption");

        ((CarriageIdentity) train.carriages.get(1)).lattice$setCarriageId(id1);
        manager.markConsistDirty();
        manager.remapConsistIfNeeded();
        h.assertTrue(system.isIndexedFor(train),
                "Recovering the exact same UUID sequence restores INDEXED state cleanly");
        h.succeed();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static Train makeTrainOnGraph(TrackGraph graph, int count) {
        List<Carriage> cars = new ArrayList<>();
        List<Integer> spacing = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            cars.add(new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0));
            if (i > 0) spacing.add(4);
        }
        Train train = new Train(UUID.randomUUID(), null, graph, cars, spacing, false, 0);
        List<CarriageAdditionalData> data = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Conductable head = CouplingBlockerGameTest.makeConductor(train.id, i, true);
            Conductable tail = CouplingBlockerGameTest.makeConductor(train.id, i, false);
            CarriageAdditionalData cd = new CarriageAdditionalData(10, 1, BlockPos.ZERO, Pair.of(head, tail));
            cd.extremitiesInitialized = true;
            data.add(cd);
        }
        CouplingDeviceSystem.getOrCreate(train).replaceCarriages(data);
        return train;
    }

    private static Train makeFittedTrain(UUID owner, int count) {
        List<Carriage> cars = new ArrayList<>();
        List<Integer> spacing = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            cars.add(new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0));
            if (i > 0) spacing.add(4);
        }
        Train train = new Train(UUID.randomUUID(), owner, null, cars, spacing, false, 0);
        List<CarriageAdditionalData> data = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Conductable head = makePositionedConductor(train.id, i, true, new BlockPos(0, 0, -2));
            Conductable tail = makePositionedConductor(train.id, i, false, new BlockPos(0, 0, 2));
            CarriageAdditionalData cd = new CarriageAdditionalData(10, 1, BlockPos.ZERO, Pair.of(head, tail));
            cd.extremitiesInitialized = true;
            cd.leadingExtremityPos = new BlockPos(0, 0, -2);
            cd.trailingExtremityPos = new BlockPos(0, 0, 2);
            cd.ports.install(new BlockPos(0, 0, -2), true, new EndPort(TrainLine.COUPLER));
            cd.ports.install(new BlockPos(0, 0, 2), false, new EndPort(TrainLine.COUPLER));
            cd.ports.install(new BlockPos(-1, 0, -2), true, new EndPort(TrainLine.CONTROL));
            cd.ports.install(new BlockPos(-1, 0, 2), false, new EndPort(TrainLine.CONTROL));
            data.add(cd);
        }
        for (int i = 0; i + 1 < count; i++) {
            data.get(i).ports.joinMechanical(data.get(i + 1).ports);
            data.get(i).getSecondConductor().setConnected(data.get(i + 1).getFirstConductor());
            data.get(i + 1).getFirstConductor().setConnected(data.get(i).getSecondConductor());
        }
        CouplingDeviceSystem.getOrCreate(train).replaceCarriages(data);
        return train;
    }

    private static Conductable makePositionedConductor(UUID trainId, int idx, boolean leading, BlockPos pos) {
        CompoundTag tag = new CompoundTag();
        tag.put("self", new ConductorLocation(trainId, idx, leading).toTag());
        Conductor c = new Conductor(AllConductorTypes.JAN, null, tag);
        c.setLocalPos(pos);
        return c;
    }

    private static void coupleControl(CarriageAdditionalData left, CarriageAdditionalData right) {
        EndPort a = left.ports.all().stream()
                .filter(m -> !m.leading() && m.port().line().equals(TrainLine.CONTROL))
                .findFirst().orElseThrow().port();
        EndPort b = right.ports.all().stream()
                .filter(m -> m.leading() && m.port().line().equals(TrainLine.CONTROL))
                .findFirst().orElseThrow().port();
        a.toggleLid();
        b.toggleLid();
        a.installCable(b, true);
    }
}
