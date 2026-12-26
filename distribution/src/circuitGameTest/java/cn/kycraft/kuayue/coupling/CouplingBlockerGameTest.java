package cn.kycraft.kuayue.coupling;

import cn.kycraft.kuayue.coupling.attachment.EndPort;
import cn.kycraft.kuayue.coupling.attachment.TrainLine;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.Conductor;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.TrainConsistOperations;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.AimedCarriageHit;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.PlayerContext;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator.TrainSnapshot;
import cn.kycraft.kuayue.coupling.schedule.ScheduleHandler;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import com.simibubi.create.content.trains.station.GlobalStation;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class CouplingBlockerGameTest {

    private static final UUID OWNER_A = UUID.fromString("00000000-0000-0000-0000-00000000001a");
    private static final UUID OWNER_B = UUID.fromString("00000000-0000-0000-0000-00000000001b");
    private static final UUID PLAYER_C = UUID.fromString("00000000-0000-0000-0000-00000000001c");

    private CouplingBlockerGameTest() {}

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void crossOwnerAndUnownedAutoMergeRejectedBeforeMutatingTrain(GameTestHelper h) {
        Train trainA = makeTrain(OWNER_A, 1);
        Train trainB = makeTrain(OWNER_B, 1);
        Train unowned = makeTrain(null, 1);

        GlobalStation destA = new GlobalStation();
        GlobalStation destB = new GlobalStation();
        GlobalStation destU = new GlobalStation();
        trainA.navigation.destination = destA;
        trainB.navigation.destination = destB;
        unowned.navigation.destination = destU;

        h.assertTrue(ConductorHelper.haveCompatibleOwners(trainA, makeTrain(OWNER_A, 1)), "Same owner compatible");
        h.assertTrue(ConductorHelper.haveCompatibleOwners(unowned, makeTrain(null, 1)), "Both unowned compatible");
        h.assertTrue(!ConductorHelper.haveCompatibleOwners(trainA, trainB), "Different owners incompatible");
        h.assertTrue(!ConductorHelper.haveCompatibleOwners(unowned, trainA), "Unowned and owned incompatible");

        h.assertTrue(!ConductorHelper.mergeCreateTrains(trainB, trainA, false, false, 4f),
                "Unapproved cross-owner merge must be rejected");
        h.assertTrue(trainA.navigation.destination == destA && trainB.navigation.destination == destB,
                "Rejected cross-owner merge must not cancel navigation");
        h.assertTrue(trainA.carriages.size() == 1 && trainB.carriages.size() == 1,
                "Rejected cross-owner merge must not alter consists");

        h.assertTrue(!ConductorHelper.mergeCreateTrains(unowned, trainA, false, false, 4f),
                "Unapproved unowned+owned merge must be rejected");
        h.assertTrue(unowned.navigation.destination == destU && trainA.navigation.destination == destA,
                "Rejected unowned+owned merge must not cancel navigation");
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void consentedCrossOwnerMergePreservesCarriageOwnershipAndRestoresOnDivide(GameTestHelper h) {
        Train trainA = makeTrain(OWNER_A, 1);
        Train trainB = makeTrain(OWNER_B, 2);
        Train unowned = makeTrain(null, 1);
        Train trainA2 = makeTrain(OWNER_A, 1);
        List<UUID> registeredIds = new ArrayList<>();
        try {
            Create.RAILWAYS.addTrain(trainA);
            Create.RAILWAYS.addTrain(trainB);
            registeredIds.add(trainA.id);
            registeredIds.add(trainB.id);

            // Consented head-to-head reversed merge: [B1, B0, A0]
            h.assertTrue(ConductorHelper.mergeCreateTrains(trainA, trainB, true, true, 4f, true),
                    "Consented cross-owner merge succeeds");
            h.assertTrue(trainA.carriages.size() == 3, "Merged train has 3 carriages");
            TrainSnapshot snapshot = TrainSnapshot.from(trainA);
            h.assertTrue(
                    snapshot.carriageOwners().equals(List.of(
                            Optional.of(OWNER_B), Optional.of(OWNER_B), Optional.of(OWNER_A))),
                    "Snapshot tracks per-carriage original owners across reversal");

            PlayerContext pA = player(OWNER_A, false);
            PlayerContext pB = player(OWNER_B, false);
            PlayerContext pC = player(PLAYER_C, false);
            h.assertTrue(CouplingInteractionValidator.validateHeightUpdate(
                    pA, aimedTrailing(trainA.id, 0), snapshot, trainA.id, 0, 0.2f) == null,
                    "Owner A cannot modify B's carriage");
            h.assertTrue(CouplingInteractionValidator.validateHeightUpdate(
                    pB, aimedTrailing(trainA.id, 0), snapshot, trainA.id, 0, 0.2f) != null,
                    "Owner B can modify B's carriage");
            h.assertTrue(CouplingInteractionValidator.validateDivideRequest(
                    pA, aimedTrailing(trainA.id, 0), snapshot, trainA.id, 0) == null,
                    "Owner A cannot divide B's internal joint");
            h.assertTrue(CouplingInteractionValidator.validateDivideRequest(
                    pA, aimedTrailing(trainA.id, 1), snapshot, trainA.id, 1) != null,
                    "Owner A can divide cross-owner joint");
            h.assertTrue(CouplingInteractionValidator.validateDivideRequest(
                    pC, aimedTrailing(trainA.id, 1), snapshot, trainA.id, 1) == null,
                    "Third party C cannot divide cross-owner joint");

            UUID splitId = UUID.randomUUID();
            registeredIds.add(splitId);
            Train split = TrainConsistOperations.divideCreateTrainsInManager(
                    Create.RAILWAYS, trainA.id, splitId, 1, false);
            h.assertTrue(split != null, "Divide succeeds");
            h.assertTrue(OWNER_B.equals(trainA.owner), "Kept half [B1, B0] restores OWNER_B");
            h.assertTrue(OWNER_A.equals(split.owner), "Split half [A0] restores OWNER_A");

            // Consented unowned faster loco + owned attached must not widen train owner to null
            Create.RAILWAYS.addTrain(unowned);
            Create.RAILWAYS.addTrain(trainA2);
            registeredIds.add(unowned.id);
            registeredIds.add(trainA2.id);
            h.assertTrue(ConductorHelper.mergeCreateTrains(unowned, trainA2, false, false, 4f, true),
                    "Consented unowned+owned merge succeeds");
            h.assertTrue(OWNER_A.equals(unowned.owner), "Merged train owner does not widen to null");
            UUID split2Id = UUID.randomUUID();
            registeredIds.add(split2Id);
            Train split2 = TrainConsistOperations.divideCreateTrainsInManager(
                    Create.RAILWAYS, unowned.id, split2Id, 0, false);
            h.assertTrue(split2 != null && unowned.owner == null && OWNER_A.equals(split2.owner),
                    "Split restores unowned half to null and owned half to OWNER_A");
        } finally {
            for (UUID id : registeredIds) {
                Create.RAILWAYS.removeTrain(id);
            }
            TrainExtensionSystem.getInstance().clearRuntimeState();
        }
        h.succeed();
    }

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void dualSchedulesSurviveMergeSaveReloadReversalAndDivide(GameTestHelper h) {
        var registries = h.getLevel().registryAccess();
        Train loco = makeTrain(OWNER_A, 1);
        Train attached = makeTrain(OWNER_A, 2);
        UUID b0Id = TrainAssemblies.identity(attached.carriages.get(0));
        UUID a0Id = TrainAssemblies.identity(loco.carriages.get(0));

        Schedule locoSchedule = makeSchedule("Main-1", "Main-2");
        Schedule attachedSchedule = makeSchedule("Branch-1", "Branch-2", "Branch-3");
        attachedSchedule.cyclic = false;

        loco.runtime.setSchedule(locoSchedule, false);
        loco.runtime.currentEntry = 1;
        ScheduleHandler.get().attachScheduleToCarriage(loco, 0);

        attached.runtime.setSchedule(attachedSchedule, true);
        attached.runtime.currentEntry = 2;
        attached.runtime.paused = true;
        attached.runtime.completed = true;
        attached.runtime.state = ScheduleRuntime.State.POST_TRANSIT;
        attached.runtime.currentTitle = "Branch-Auto";
        attached.runtime.conditionProgress = new ArrayList<>(List.of(9));
        CompoundTag ctx = new CompoundTag();
        ctx.putInt("Wait", 55);
        attached.runtime.conditionContext = new ArrayList<>(List.of(ctx));
        attached.runtime.predictionTicks = new ArrayList<>(List.of(100, 200, 300));
        ScheduleHandler.get().attachScheduleToCarriage(attached, 0);

        List<UUID> registeredIds = new ArrayList<>();
        try {
            Create.RAILWAYS.addTrain(loco);
            Create.RAILWAYS.addTrain(attached);
            registeredIds.add(loco.id);
            registeredIds.add(attached.id);

            // Reversed head-to-head merge: [B1, B0(Branch), A0(Main)]
            h.assertTrue(ConductorHelper.mergeCreateTrains(loco, attached, true, true, 4f),
                    "Same-owner merge with two schedules succeeds");
            h.assertTrue(loco.runtime.getSchedule() != null
                            && "Main-1".equals(destinationFilter(loco.runtime.getSchedule(), 0)),
                    "Loco active schedule retained");
            h.assertTrue(ScheduleHandler.get().getScheduleOwner(loco) == 2,
                    "Loco active schedule remapped to index 2");
            h.assertTrue(ScheduleHandler.get().getSuspendedSchedules(loco).size() == 1,
                    "Attached schedule suspended instead of discarded");
            var suspended = ScheduleHandler.get().getSuspendedSchedules(loco).getFirst();
            h.assertTrue(suspended.ownerCarriageIndex() == 1 && b0Id.equals(suspended.ownerCarriageId()),
                    "Suspended schedule tracks reversed owning carriage UUID");

            // Save holder NBT & simulate reload into a new Train sharing the same carriages
            CompoundTag holderTag = new CompoundTag();
            ScheduleHandler.get().saveScheduleHolder(loco, holderTag, registries);
            CompoundTag runtimeTag = loco.runtime.write(registries);
            CompoundTag couplingTag = new CompoundTag();
            CouplingDeviceSystem.getOrCreate(loco).write(couplingTag);

            Train reloaded = new Train(
                    UUID.randomUUID(),
                    OWNER_A,
                    null,
                    new ArrayList<>(loco.carriages),
                    new ArrayList<>(loco.carriageSpacing),
                    loco.doubleEnded,
                    0
            );
            reloaded.runtime.read(registries, runtimeTag);
            var coupling = CouplingDeviceSystem.getOrCreate(reloaded);
            coupling.read(couplingTag);
            h.assertTrue(coupling.isIndexedFor(reloaded), "Restored coupling index matches the reloaded consist");
            ScheduleHandler.get().readScheduleHolder(reloaded, holderTag, registries);
            Create.RAILWAYS.addTrain(reloaded);
            registeredIds.add(reloaded.id);

            // Divide reloaded train at index 1 -> reloaded=[B1, B0], split=[A0]
            UUID splitId = UUID.randomUUID();
            registeredIds.add(splitId);
            Train split = TrainConsistOperations.divideCreateTrainsInManager(
                    Create.RAILWAYS, reloaded.id, splitId, 1, false);
            h.assertTrue(split != null, "Divide after reload succeeds");

            // split [A0] gets Main schedule
            h.assertTrue(split.runtime.getSchedule() != null
                            && "Main-1".equals(destinationFilter(split.runtime.getSchedule(), 0))
                            && split.runtime.currentEntry == 1
                            && !split.runtime.isAutoSchedule
                            && ScheduleHandler.get().getScheduleOwner(split) == 0
                            && a0Id.equals(ScheduleHandler.get().getScheduleOwnerCarriageId(split)),
                    "Main schedule transferred to A0 half");

            // reloaded [B1, B0] restores suspended Branch schedule on B0 (index 1)
            h.assertTrue(reloaded.runtime.getSchedule() != null, "Suspended schedule restored onto B half");
            h.assertTrue(!reloaded.runtime.getSchedule().cyclic
                            && reloaded.runtime.getSchedule().entries.size() == 3
                            && "Branch-1".equals(destinationFilter(reloaded.runtime.getSchedule(), 0))
                            && "Branch-3".equals(destinationFilter(reloaded.runtime.getSchedule(), 2)),
                    "Restored schedule entries and cyclic flag preserved");
            h.assertTrue(reloaded.runtime.isAutoSchedule
                            && reloaded.runtime.paused
                            && reloaded.runtime.completed
                            && reloaded.runtime.currentEntry == 2
                            && reloaded.runtime.state == ScheduleRuntime.State.POST_TRANSIT
                            && "Branch-Auto".equals(reloaded.runtime.currentTitle)
                            && reloaded.runtime.conditionProgress.equals(List.of(9))
                            && reloaded.runtime.conditionContext.size() == 1
                            && reloaded.runtime.conditionContext.getFirst().getInt("Wait") == 55
                            && reloaded.runtime.predictionTicks.equals(List.of(100, 200, 300)),
                    "Restored runtime progress, auto, paused, completed, state, title, and predictions preserved");
            h.assertTrue(ScheduleHandler.get().getScheduleOwner(reloaded) == 1
                            && b0Id.equals(ScheduleHandler.get().getScheduleOwnerCarriageId(reloaded)),
                    "Restored schedule owner points to B0");
        } finally {
            for (UUID id : registeredIds) {
                Create.RAILWAYS.removeTrain(id);
            }
            ScheduleHandler.get().clearRuntimeState();
            TrainExtensionSystem.getInstance().clearRuntimeState();
        }
        h.succeed();
    }

    private static Train makeTrain(UUID owner, int count) {
        List<Carriage> cars = new ArrayList<>();
        List<Integer> spacing = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            cars.add(new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0));
            if (i > 0) {
                spacing.add(4);
            }
        }
        Train train = new Train(UUID.randomUUID(), owner, null, cars, spacing, false, 0);
        List<CarriageAdditionalData> data = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Conductable head = makeConductor(train.id, i, true);
            Conductable tail = makeConductor(train.id, i, false);
            CarriageAdditionalData cd = new CarriageAdditionalData(10, 1, BlockPos.ZERO, Pair.of(head, tail));
            cd.extremitiesInitialized = true;
            cd.ports.install(head.getLocalPos(), true, new EndPort(TrainLine.COUPLER));
            cd.ports.install(tail.getLocalPos(), false, new EndPort(TrainLine.COUPLER));
            data.add(cd);
        }
        CouplingDeviceSystem.getOrCreate(train).replaceCarriages(data);
        return train;
    }

    private static Conductable makeConductor(UUID trainId, int idx, boolean leading) {
        CompoundTag tag = new CompoundTag();
        tag.put("self", new ConductorLocation(trainId, idx, leading).toTag());
        var conductor = new Conductor(AllConductorTypes.JAN, null, tag);
        conductor.setLocalPos(new BlockPos(0, 0, leading ? -2 : 2));
        return conductor;
    }

    private static PlayerContext player(UUID id, boolean op) {
        return new PlayerContext(id, true, false, true, op, true, Level.OVERWORLD, 5.5);
    }

    private static AimedCarriageHit aimedTrailing(UUID trainId, int idx) {
        return new AimedCarriageHit(trainId, idx, Level.OVERWORLD, 2.0, new BlockPos(0, 0, 2), Direction.SOUTH);
    }

    private static Schedule makeSchedule(String... stations) {
        Schedule schedule = new Schedule();
        for (String station : stations) {
            ScheduleEntry entry = new ScheduleEntry();
            DestinationInstruction instruction = new DestinationInstruction();
            instruction.getData().putString("Text", station);
            entry.instruction = instruction;
            schedule.entries.add(entry);
        }
        return schedule;
    }

    private static String destinationFilter(Schedule schedule, int index) {
        return ((DestinationInstruction) schedule.entries.get(index).instruction).getFilter();
    }
}
