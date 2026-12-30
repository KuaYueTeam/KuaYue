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
import cn.kycraft.kuayue.mixins.CarriageAccessor;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.schedule.Schedule;
import com.simibubi.create.content.trains.schedule.ScheduleEntry;
import com.simibubi.create.content.trains.schedule.ScheduleRuntime;
import com.simibubi.create.content.trains.schedule.destination.DestinationInstruction;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class CouplingBlockerGameTest {

    private static final UUID OWNER_A = UUID.fromString("00000000-0000-0000-0000-00000000001a");
    private static final UUID OWNER_B = UUID.fromString("00000000-0000-0000-0000-00000000001b");
    private static final UUID PLAYER_C = UUID.fromString("00000000-0000-0000-0000-00000000001c");

    private CouplingBlockerGameTest() {}

    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void couplingAllowsCrossOwnerAndNonOwnerOperationsWithoutPermissionChecks(GameTestHelper h) {
        Train trainA = makeTrain(h.getLevel(), OWNER_A, 1);
        Train trainB = makeTrain(h.getLevel(), OWNER_B, 2);
        var ids = new java.util.IdentityHashMap<Carriage, Integer>();
        trainA.carriages.forEach(car -> ids.put(car, car.id));
        trainB.carriages.forEach(car -> ids.put(car, car.id));
        List<UUID> registeredIds = new ArrayList<>();
        try {
            Create.RAILWAYS.addTrain(trainA);
            Create.RAILWAYS.addTrain(trainB);
            registeredIds.add(trainA.id);
            registeredIds.add(trainB.id);

            h.assertTrue(ConductorHelper.mergeCreateTrains(trainA, trainB, true, true, 4f),
                    "Cross-owner merge succeeds without ownership checks");
            h.assertTrue(trainA.carriages.size() == 3, "Merged train has 3 carriages");

            TrainSnapshot snapshot = TrainSnapshot.from(trainA);
            PlayerContext playerC = new PlayerContext(PLAYER_C, true, false, true, Level.OVERWORLD, 5.5);
            AimedCarriageHit hit = new AimedCarriageHit(
                    trainA.id, 1, Level.OVERWORLD, 2.0, new BlockPos(0, 0, 2), Direction.SOUTH
            );
            h.assertTrue(CouplingInteractionValidator.validateHeightUpdate(
                    playerC, hit, snapshot, trainA.id, 1, 0.25f) != null,
                    "Any player holding a wrench in range may adjust carriage height");
            h.assertTrue(CouplingInteractionValidator.validateDivideRequest(
                    playerC, hit, snapshot, trainA.id, 1) != null,
                    "Any player holding a wrench in range may divide a train");

            UUID splitId = UUID.randomUUID();
            registeredIds.add(splitId);
            Train split = TrainConsistOperations.divideCreateTrainsInManager(
                    Create.RAILWAYS, trainA.id, splitId, 1, false);
            h.assertTrue(split != null && trainA.carriages.size() == 2 && split.carriages.size() == 1,
                    "Divide succeeds cleanly");
            ids.forEach((car, id) -> h.assertTrue(car.id == id, "Create carriage ID changed during regrouping"));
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
        Train loco = makeTrain(h.getLevel(), OWNER_A, 1);
        Train attached = makeTrain(h.getLevel(), OWNER_A, 2);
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
                    "Merge with two schedules succeeds");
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
            CouplingDeviceSystem.get(loco).write(couplingTag);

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
            var stale = couplingTag.copy();
            var rows = stale.getCompound("Data");
            h.assertTrue(b0Id.equals(rows.getCompound("conductor1").getUUID("CarriageId")),
                    "Saved coupling rows follow the reversed carriage order");
            var first = rows.getCompound("conductor0");
            rows.put("conductor0", rows.getCompound("conductor1"));
            rows.put("conductor1", first);
            coupling.read(stale);
            h.assertTrue(coupling.getCarriages().isEmpty() && !coupling.isIndexedFor(reloaded),
                    "Reject same-length coupling rows in a different carriage order");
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

    static Train makeTrain(UUID owner, int count) {
        return makeTrain(null, owner, count);
    }

    static Train makeTrain(Level level, UUID owner, int count) {
        List<Carriage> cars = new ArrayList<>();
        List<Integer> spacing = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Carriage car = new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0);
            if (level != null) {
                CarriageContraption cc = new CarriageContraption(Direction.SOUTH);
                cc.anchor = BlockPos.ZERO;
                cc.bounds = new AABB(BlockPos.ZERO);
                CompoundTag serialised = new CompoundTag();
                serialised.put("Contraption", cc.writeNBT(level.registryAccess(), false));
                ((CarriageAccessor) car).kuayue$setSerialisedEntity(serialised);
            }
            cars.add(car);
            if (i > 0) {
                spacing.add(4);
            }
        }
        Train train = new Train(UUID.randomUUID(), owner, null, cars, spacing, false, 0);
        List<CarriageAdditionalData> data = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            BlockPos leadPos = new BlockPos(0, 0, -2);
            BlockPos trailPos = new BlockPos(0, 0, 2);
            Conductable head = makeConductor(train.id, i, true, leadPos);
            Conductable tail = makeConductor(train.id, i, false, trailPos);
            CarriageAdditionalData cd = new CarriageAdditionalData(10, 1, BlockPos.ZERO, Pair.of(head, tail));
            cd.extremitiesInitialized = true;
            cd.leadingExtremityPos = leadPos;
            cd.trailingExtremityPos = trailPos;
            cd.ports.install(leadPos, true, new EndPort(TrainLine.COUPLER));
            cd.ports.install(trailPos, false, new EndPort(TrainLine.COUPLER));
            data.add(cd);
        }
        CouplingDeviceSystem.getOrCreate(train).replaceCarriages(data);
        return train;
    }

    static Conductable makeConductor(UUID trainId, int idx, boolean leading) {
        return makeConductor(trainId, idx, leading, leading ? new BlockPos(0, 0, -2) : new BlockPos(0, 0, 2));
    }

    static Conductable makeConductor(UUID trainId, int idx, boolean leading, BlockPos pos) {
        CompoundTag tag = new CompoundTag();
        tag.put("self", new ConductorLocation(trainId, idx, leading).toTag());
        Conductor c = new Conductor(AllConductorTypes.JAN, null, tag);
        c.setLocalPos(pos);
        return c;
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
