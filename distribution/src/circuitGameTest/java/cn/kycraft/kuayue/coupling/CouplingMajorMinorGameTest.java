package cn.kycraft.kuayue.coupling;

import static cn.kycraft.lattice.create.content.train.circuit.CircuitLines.*;

import cn.kycraft.kuayue.coupling.attachment.CarriagePorts;
import cn.kycraft.kuayue.coupling.attachment.EndFittingBlock;
import cn.kycraft.kuayue.coupling.attachment.EndFittings;
import cn.kycraft.kuayue.coupling.attachment.EndPort;
import cn.kycraft.kuayue.coupling.attachment.FittingEntity;
import cn.kycraft.kuayue.coupling.attachment.TrainLine;
import cn.kycraft.kuayue.coupling.conductor.AllConductorTypes;
import cn.kycraft.kuayue.coupling.conductor.Conductable;
import cn.kycraft.kuayue.coupling.conductor.Conductor;
import cn.kycraft.kuayue.coupling.conductor.ConductorCandidateRegistry;
import cn.kycraft.kuayue.coupling.conductor.ConductorHelper;
import cn.kycraft.kuayue.coupling.conductor.ConductorLocation;
import cn.kycraft.kuayue.coupling.conductor.ConductorProvider;
import cn.kycraft.kuayue.coupling.conductor.ConductorType;
import cn.kycraft.kuayue.coupling.conductor.DefaultConductorProvider;
import cn.kycraft.kuayue.coupling.conductor.TrainConductorScanner;
import cn.kycraft.kuayue.coupling.conductor.TrainConsistOperations;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.coupling.diagnostics.VehicleBus;
import cn.kycraft.kuayue.coupling.event.CouplingServerEvents;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPostMergeEvent;
import cn.kycraft.kuayue.coupling.event.TrainCouplerPreMergeEvent;
import cn.kycraft.kuayue.coupling.network.CouplingInteractionValidator;
import cn.kycraft.kuayue.mixins.CarriageAccessor;
import cn.kycraft.kuayue.mixins.CarriageContraptionAccessor;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.ContraptionHandler;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.jetbrains.annotations.NotNull;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * End-to-end NeoForge GameTests verifying the Major and Minor coupling fixes
 * (A12-013, A12-014, A12-015, A12-016, A12-017, A12-018, A12-022, A12-025, A12-026, A12-028).
 */
public final class CouplingMajorMinorGameTest {

    private static final AtomicReference<ConductorProvider> ACTIVE_TEST_PROVIDER = new AtomicReference<>();
    private static volatile boolean testMatcherRegistered = false;

    private static synchronized void ensureTestMatcherRegistered() {
        if (!testMatcherRegistered) {
            ConductorCandidateRegistry.register(
                    state -> state.is(Blocks.BEDROCK) ? ACTIVE_TEST_PROVIDER.get() : null
            );
            testMatcherRegistered = true;
        }
    }

    private CouplingMajorMinorGameTest() {}

    /** Both wrench shortcuts must be able to hit the end far from the entity's section. */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe")
    public static void wrenchFindsRotatedAndPitchedCarriageEnd(GameTestHelper h) {
        var level = h.getLevel();
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var car = new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0);
        var train = new Train(UUID.randomUUID(), null, null, new ArrayList<>(List.of(car)),
                new ArrayList<>(), false, 0);
        var body = new CarriageContraption(Direction.SOUTH);
        var end = new BlockPos(0, 0, 48);
        body.anchor = h.absolutePos(BlockPos.ZERO).above(24);
        body.bounds = new AABB(0, 0, 0, 1, 1, 49);
        body.getBlocks().put(end, new StructureTemplate.StructureBlockInfo(end, Blocks.IRON_BLOCK.defaultBlockState(), null));
        var entity = CarriageContraptionEntity.create(level, body);
        var loaded = ContraptionHandler.loadedContraptions.get(level);
        try {
            Create.RAILWAYS.addTrain(train);
            entity.setCarriage(car);
            entity.setPos(body.anchor.getCenter());
            entity.yaw += 90;
            entity.pitch = 15;
            h.assertTrue(level.addFreshEntity(entity), "Add the carriage");
            loaded.put(entity.getId(), new WeakReference<>(entity));
            Vec3 target = entity.toGlobalVector(end.getCenter(), 1);
            player.setPos(target.x, target.y - player.getEyeHeight(), target.z - 3);
            player.setYRot(0);
            player.setXRot(0);
            var hit = CouplingInteractionValidator.findAimedCarriage(player, 1);
            h.assertTrue(hit != null && train.id.equals(hit.trainId()) && hit.carriageIndex() == 0
                    && end.equals(hit.localPos()) && hit.nearTargetEnd(), "Wrench selects the live far end");
            player.setPos(player.position().add(0, 0, -8));
            h.assertTrue(CouplingInteractionValidator.findAimedCarriage(player, 1) == null, "Reach is unchanged");
        } finally {
            loaded.remove(entity.getId());
            entity.discard();
            Create.RAILWAYS.removeTrain(train.id);
        }
        h.succeed();
    }

    /**
     * A12-013: Assembling only the paid half vs only the unpaid half of a shared cable block, plus
     * dividing while both carriage entities are unloaded, must never lose or duplicate cable credits.
     */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void singleSideAssemblyAndUnloadedDivideSettleExactCableCount(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        BlockPos pos = h.absolutePos(BlockPos.ZERO.above());

        // Case 1: Take ONLY the paid half (moving=true), leaving unpaid half on ground.
        var paid = new EndPort(TrainLine.CONTROL);
        var unpaid = new EndPort(TrainLine.CONTROL);
        paid.toggleLid();
        unpaid.toggleLid();
        paid.installCable(unpaid, true);

        level.setBlock(
                pos,
                EndFittingBlock.of(TrainLine.CONTROL)
                        .defaultBlockState()
                        .setValue(EndFittingBlock.FACING, Direction.EAST),
                3);
        var entity = (FittingEntity) level.getBlockEntity(pos);
        entity.install(Direction.EAST, paid, false);
        entity.install(Direction.WEST, unpaid, false);

        EndPort takenPaid = entity.take(Direction.EAST, true);
        h.assertTrue(takenPaid == paid && paid.hasInstalledCable(),
                "Moving take preserves paid flag until train indexing settles orphan");
        // Ground orphan tick on the surviving unpaid half drops 0 cables.
        level.getBlockState(pos).tick(level, pos, level.random);
        h.assertTrue(countNearbyCables(level, pos) == 0,
                "Surviving unpaid ground half must not drop a cable");
        // When train indexes only the paid half, detach moves the credit into pendingRefundCables.
        takenPaid.detach();
        h.assertTrue(takenPaid.pendingRefundCables() == 1 && !takenPaid.hasInstalledCable(),
                "Orphaned paid half records exactly 1 pending cable refund instead of dropping the credit");

        // Case 2: Reverse order — take ONLY the unpaid half (moving=true), leaving paid half on ground.
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        var paid2 = new EndPort(TrainLine.CONTROL);
        var unpaid2 = new EndPort(TrainLine.CONTROL);
        paid2.toggleLid();
        unpaid2.toggleLid();
        paid2.installCable(unpaid2, true);

        level.setBlock(
                pos,
                EndFittingBlock.of(TrainLine.CONTROL)
                        .defaultBlockState()
                        .setValue(EndFittingBlock.FACING, Direction.EAST),
                3);
        var entity2 = (FittingEntity) level.getBlockEntity(pos);
        entity2.install(Direction.EAST, paid2, false);
        entity2.install(Direction.WEST, unpaid2, false);

        EndPort takenUnpaid = entity2.take(Direction.WEST, true);
        level.getBlockState(pos).tick(level, pos, level.random);
        h.assertTrue(countNearbyCables(level, pos) == 1,
                "Surviving paid ground half drops exactly 1 cable");
        takenUnpaid.detach();
        h.assertTrue(takenUnpaid.pendingRefundCables() == 0,
                "Orphaned unpaid half must not mint an extra cable refund");

        // Case 3: Unloaded divide on a 2-car train preserves pending cable refund across NBT reload.
        Train train = makeControlCoupledTrain();
        CouplingDeviceSystem origDev = CouplingDeviceSystem.get(train);
        List<UUID> registered = new ArrayList<>();
        try {
            Create.RAILWAYS.addTrain(train);
            registered.add(train.id);
            UUID newId = UUID.randomUUID();
            registered.add(newId);

            Train split = TrainConsistOperations.divideCreateTrainsInManager(
                    Create.RAILWAYS, train.id, newId, 0, false);
            h.assertTrue(split != null, "Unloaded divide succeeds");
            h.assertTrue(origDev.hasPendingCableRefunds(),
                    "Paid side records pending cable refund when entities are unloaded");
            int paidPending = origDev.getCarriages().getFirst().ports.all().stream()
                    .mapToInt(m -> m.port().pendingRefundCables()).sum();
            int unpaidPending = CouplingDeviceSystem.get(split).getCarriages().getFirst().ports.all().stream()
                    .mapToInt(m -> m.port().pendingRefundCables()).sum();
            h.assertTrue(paidPending == 1 && unpaidPending == 0,
                    "Exactly 1 pending cable credit on paid carriage and 0 on unpaid carriage");

            // Save & reload CDS ports -> pending refund credit survives!
            CompoundTag portTag = new CompoundTag();
            origDev.getCarriages().getFirst().ports.write(portTag);
            CarriagePorts reloadedPorts = new CarriagePorts();
            reloadedPorts.read(portTag);
            int reloadedPending = reloadedPorts.all().stream()
                    .mapToInt(m -> m.port().pendingRefundCables()).sum();
            h.assertTrue(reloadedPending == 1, "Pending cable refund survives NBT save/reload");
        } finally {
            for (UUID id : registered) {
                Create.RAILWAYS.removeTrain(id);
            }
            TrainExtensionSystem.getInstance().clearRuntimeState();
        }
        h.succeed();
    }

    /**
     * A12-014: Uncoupling cooldown must survive unloaded entities across 10+ ticks, survive
     * prepending a carriage at head, persist across save/reload, and clear on disassembly/removal.
     */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void cooldownSurvivesUnloadedChunkHeadInsertionAndSaveReload(GameTestHelper h) {
        TrainExtensionSystem ext = TrainExtensionSystem.getInstance();
        ext.clearRuntimeState();
        List<UUID> registered = new ArrayList<>();
        try {
            Train train = makeTypedTrain(AllConductorTypes.JAN, 2);
            Create.RAILWAYS.addTrain(train);
            registered.add(train.id);

            UUID newId = UUID.randomUUID();
            registered.add(newId);
            Train split = TrainConsistOperations.divideCreateTrainsInManager(
                    Create.RAILWAYS, train.id, newId, 0, false);
            h.assertTrue(split != null, "Divide succeeds");

            CouplingDeviceSystem leftDev = CouplingDeviceSystem.get(train);
            CouplingDeviceSystem rightDev = CouplingDeviceSystem.get(split);
            Conductable leftTail = leftDev.getCarriages().getFirst().getSecondConductor();
            Conductable rightHead = rightDev.getCarriages().getFirst().getFirstConductor();
            h.assertTrue(ext.isCoolingDown(train, leftTail, split, rightHead),
                    "Stable physical cooldown registered immediately after divide");
            h.assertTrue(ext.getStableCooldowns().size() == 1,
                    "Cooldown stored under stable CarriageEndId pair");

            // Simulate 25 ticks while both trains' carriage entities are unloaded (null).
            for (int tick = 0; tick < 25; tick++) {
                CouplingServerEvents.tickCooldowns(ext);
            }
            h.assertTrue(ext.isCoolingDown(train, leftTail, split, rightHead),
                    "Unloaded entities must NEVER be treated as separated and clear cooldown");

            // Prepend a new carriage at head of `train` so the cooling carriage shifts from index 0 -> 1.
            Train prefix = makeTypedTrain(AllConductorTypes.JAN, 1);
            Create.RAILWAYS.addTrain(prefix);
            registered.add(prefix.id);
            h.assertTrue(ConductorHelper.mergeCreateTrains(train, prefix, true, false, 4f),
                    "Prepending carriage at head of train succeeds");
            Conductable shiftedTail = leftDev.getCarriages().get(1).getSecondConductor();
            h.assertTrue(shiftedTail.carriage() == 1, "Original carriage shifted to index 1");
            h.assertTrue(ext.isCoolingDown(train, shiftedTail, split, rightHead),
                    "Cooldown still matches by carriage UUID after prepending carriage at head");

            // Save TDS NBT, wipe runtime state, and reload -> cooldown must be restored!
            CompoundTag savedLeft = new CompoundTag();
            leftDev.write(savedLeft);
            ext.clearRuntimeState();
            h.assertTrue(!ext.isCoolingDown(train, shiftedTail, split, rightHead),
                    "Runtime state cleared before simulated restart");
            leftDev.read(savedLeft);
            h.assertTrue(ext.isCoolingDown(train, shiftedTail, split, rightHead),
                    "Cooldown restored from persisted TDS NBT on reload");

            // Disassembly / train cleanup removes cooldown entries for that train.
            ext.clearForTrain(train);
            h.assertTrue(!ext.isCoolingDown(train, shiftedTail, split, rightHead),
                    "Disassembling/clearing train removes its cooldown entries");
        } finally {
            for (UUID id : registered) {
                Create.RAILWAYS.removeTrain(id);
            }
            ext.clearRuntimeState();
        }
        h.succeed();
    }

    /**
     * A12-018: Non-JAN mechanical couplers (SIMPLE, LINK, SCREW_LINK, LINKLESS) must mount
     * TrainLine.COUPLER ports during scanning, participate in connected(..., COUPLER) and
     * VehicleBus.HOOK diagnostics across assembly/merge/divide, and trigger re-index on legacy reload.
     */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void nonJanCouplersParticipateInConnectivityAndDiagnostics(GameTestHelper h) {
        List<DefaultConductorProvider> nonJanProviders = List.of(
                DefaultConductorProvider.SIMPLE,
                DefaultConductorProvider.LINK,
                DefaultConductorProvider.SCREW_LINK,
                DefaultConductorProvider.LINKLESS
        );

        ensureTestMatcherRegistered();
        try {
            for (DefaultConductorProvider provider : nonJanProviders) {
                ACTIVE_TEST_PROVIDER.set(provider);
                Carriage car = new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0);
                Train dummy = new Train(UUID.randomUUID(), null, null, new ArrayList<>(List.of(car)), new ArrayList<>(), false, 0);
                Map<BlockPos, StructureTemplate.StructureBlockInfo> blocks = new LinkedHashMap<>();
                BlockPos frontPos = new BlockPos(0, 0, -2);
                BlockPos rearPos = new BlockPos(0, 0, 2);
                blocks.put(frontPos, new StructureTemplate.StructureBlockInfo(frontPos, Blocks.BEDROCK.defaultBlockState(), null));
                blocks.put(rearPos, new StructureTemplate.StructureBlockInfo(rearPos, Blocks.BEDROCK.defaultBlockState(), null));

                CarriageAdditionalData scanned = TrainConductorScanner.scan(dummy, car, blocks, Direction.SOUTH, null);
                h.assertTrue(scanned.getFirstConductor() != null && scanned.getFirstConductor().type().equals(provider.getType()),
                        "Leading conductor scanned for " + provider.getType().id());
                h.assertTrue(scanned.getSecondConductor() != null && scanned.getSecondConductor().type().equals(provider.getType()),
                        "Trailing conductor scanned for " + provider.getType().id());
                h.assertTrue(scanned.ports.mechanical(true) != null
                                && scanned.ports.mechanical(true).port().line().equals(TrainLine.COUPLER),
                        "Leading mechanical port mounted for " + provider.getType().id());
                h.assertTrue(scanned.ports.mechanical(false) != null
                                && scanned.ports.mechanical(false).port().line().equals(TrainLine.COUPLER),
                        "Trailing mechanical port mounted for " + provider.getType().id());
            }
        } finally {
            ACTIVE_TEST_PROVIDER.set(null);
        }

        // End-to-end LINK train merge -> connected(..., COUPLER) + VehicleBus.HOOK -> divide -> legacy reload.
        List<UUID> registered = new ArrayList<>();
        try {
            Train linkA = makeTypedTrain(AllConductorTypes.LINK, 1);
            Train linkB = makeTypedTrain(AllConductorTypes.LINK, 1);
            Create.RAILWAYS.addTrain(linkA);
            Create.RAILWAYS.addTrain(linkB);
            registered.add(linkA.id);
            registered.add(linkB.id);

            UUID idA = TrainAssemblies.identity(linkA.carriages.getFirst());
            UUID idB = TrainAssemblies.identity(linkB.carriages.getFirst());

            h.assertTrue(ConductorHelper.mergeCreateTrains(linkA, linkB, false, false, 4f),
                    "LINK trains merge cleanly");
            CouplingDeviceSystem dev = CouplingDeviceSystem.get(linkA);
            h.assertTrue(dev.connected(idA, idB, TrainLine.COUPLER),
                    "Merged LINK trains report COUPLER line connected");
            var cdsA = TrainDeviceManager.getManager(linkA).carriages().getFirst();
            var hookSample = VehicleBus.HOOK.sample(cdsA);
            h.assertTrue(hookSample != null && hookSample.ends().stream().anyMatch(t -> !t.front() && t.passes()),
                    "VehicleBus.HOOK reports live passing mechanical terminal on LINK carriage");

            UUID splitId = UUID.randomUUID();
            registered.add(splitId);
            Train split = TrainConsistOperations.divideCreateTrainsInManager(
                    Create.RAILWAYS, linkA.id, splitId, 0, false);
            h.assertTrue(split != null, "LINK train divides cleanly");
            var afterSplitSample = VehicleBus.HOOK.sample(cdsA);
            h.assertTrue(afterSplitSample != null && afterSplitSample.ends().stream().noneMatch(t -> t.passes()),
                    "VehicleBus.HOOK disconnects on divide");

            // Legacy reload of LINK carriage missing mechanical EndPort must mark extremitiesInitialized = false.
            Train legacyLink = makeTypedTrain(AllConductorTypes.LINK, 1);
            CouplingDeviceSystem legacyDev = CouplingDeviceSystem.get(legacyLink);
            CompoundTag saved = new CompoundTag();
            legacyDev.write(saved);
            // Strip EndPorts from CDS and saved NBT to mimic a pre-fix save.
            var legacyCds = TrainDeviceManager.getManager(legacyLink).carriages().getFirst();
            CarriagePorts.TYPE.get(legacyCds).replaceFrom(new CarriagePorts());
            saved.getCompound("Data").getCompound("conductor0").remove("EndPorts");
            legacyDev.read(saved);
            h.assertTrue(!legacyDev.getCarriages().getFirst().extremitiesInitialized,
                    "Legacy non-JAN save without mechanical EndPort triggers re-index");
        } finally {
            for (UUID id : registered) {
                Create.RAILWAYS.removeTrain(id);
            }
            TrainExtensionSystem.getInstance().clearRuntimeState();
        }
        h.succeed();
    }

    /**
     * A12-022: Reversing an unpowered trailer during merge must NEVER fabricate doubleEnded = true,
     * while reversing a single-ended loco head-to-head with another single-ended loco must become
     * doubleEnded = true and return both to false upon divide.
     */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void doubleEndedFollowsInstalledControlsNotMergeReversal(GameTestHelper h) {
        List<UUID> registered = new ArrayList<>();
        try {
            // 1. Single-ended loco (forward only) reverse-merges unpowered trailer (no controls).
            Train loco = makeControlledTrain(h, true, false);
            Train trailer = makeControlledTrain(h, false, false);
            Create.RAILWAYS.addTrain(loco);
            Create.RAILWAYS.addTrain(trailer);
            registered.add(loco.id);
            registered.add(trailer.id);

            h.assertTrue(!loco.doubleEnded && !trailer.doubleEnded, "Both start non-double-ended");
            h.assertTrue(ConductorHelper.mergeCreateTrains(loco, trailer, true, true, 4f),
                    "Reverse-merging unpowered trailer onto single-ended loco succeeds");
            h.assertTrue(!loco.doubleEnded,
                    "Reversing an unpowered trailer must NEVER make a single-ended train doubleEnded");

            // 2. Two single-ended locos (forward only) reverse-merge head-to-head -> becomes doubleEnded!
            Train loco1 = makeControlledTrain(h, true, false);
            Train loco2 = makeControlledTrain(h, true, false);
            Create.RAILWAYS.addTrain(loco1);
            Create.RAILWAYS.addTrain(loco2);
            registered.add(loco1.id);
            registered.add(loco2.id);

            h.assertTrue(ConductorHelper.mergeCreateTrains(loco1, loco2, true, true, 4f),
                    "Head-to-head merge of two single-ended locos succeeds");
            h.assertTrue(loco1.doubleEnded,
                    "Two single-ended locos facing opposite ways form a genuinely doubleEnded consist");

            // 3. Dividing them back restores both halves to doubleEnded == false.
            UUID splitId = UUID.randomUUID();
            registered.add(splitId);
            Train split = TrainConsistOperations.divideCreateTrainsInManager(
                    Create.RAILWAYS, loco1.id, splitId, 0, false);
            h.assertTrue(split != null, "Divide succeeds");
            h.assertTrue(!loco1.doubleEnded && !split.doubleEnded,
                    "Each single-ended loco returns to doubleEnded = false after divide");

            // 4. Cached controlsKnown on an unloaded carriage with no entity/serialized contraption.
            Train cachedLoco = makeTypedTrain(AllConductorTypes.JAN, 1);
            Train cachedTrailer = makeTypedTrain(AllConductorTypes.JAN, 1);
            CouplingDeviceSystem.get(cachedLoco).getCarriages().getFirst().recordControls(true, false);
            CouplingDeviceSystem.get(cachedTrailer).getCarriages().getFirst().recordControls(false, false);
            Create.RAILWAYS.addTrain(cachedLoco);
            Create.RAILWAYS.addTrain(cachedTrailer);
            registered.add(cachedLoco.id);
            registered.add(cachedTrailer.id);
            h.assertTrue(ConductorHelper.mergeCreateTrains(cachedLoco, cachedTrailer, false, false, 4f),
                    "Cached unloaded merge succeeds");
            h.assertTrue(!cachedLoco.doubleEnded,
                    "Cached controlsKnown evaluates accurate doubleEnded without loaded entities");
        } finally {
            for (UUID id : registered) {
                Create.RAILWAYS.removeTrain(id);
            }
            TrainExtensionSystem.getInstance().clearRuntimeState();
        }
        h.succeed();
    }

    /**
     * A12-025: CouplingServerEvents.executeMergeRequest fires accurate PreMergeEvent and
     * PostMergeEvent flags across all 4 (locoHead, attachedHead) combinations.
     */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void mergeEventsReportAccurateEndsForAllFourCombinations(GameTestHelper h) {
        record Combo(boolean locoHead, boolean reverse, boolean expectedAttachedHead, boolean expectedAttachedTail) {}
        List<Combo> combos = List.of(
                new Combo(true, true, true, false),   // head-head
                new Combo(true, false, false, true),  // loco head - attached tail
                new Combo(false, false, true, false), // loco tail - attached head
                new Combo(false, true, false, true)   // tail-tail
        );

        List<UUID> registered = new ArrayList<>();
        AtomicReference<TrainCouplerPreMergeEvent> lastPre = new AtomicReference<>();
        AtomicReference<TrainCouplerPostMergeEvent> lastPost = new AtomicReference<>();
        Consumer<TrainCouplerPreMergeEvent> preListener = event -> lastPre.set(event);
        Consumer<TrainCouplerPostMergeEvent> postListener = event -> lastPost.set(event);
        NeoForge.EVENT_BUS.addListener(TrainCouplerPreMergeEvent.class, preListener);
        NeoForge.EVENT_BUS.addListener(TrainCouplerPostMergeEvent.class, postListener);
        try {
            for (Combo combo : combos) {
                Train loco = makeControlledTrain(h, true, false);
                Train attached = makeControlledTrain(h, false, false);
                Create.RAILWAYS.addTrain(loco);
                Create.RAILWAYS.addTrain(attached);
                registered.add(loco.id);
                registered.add(attached.id);
                lastPre.set(null);
                lastPost.set(null);

                boolean ok = CouplingServerEvents.executeMergeRequest(
                        new ConductorHelper.TrainMergeRequest(
                                loco, attached, combo.reverse, combo.locoHead, 4.0f, false
                        )
                );
                h.assertTrue(ok, "Merge request succeeded for " + combo);
                TrainCouplerPreMergeEvent pre = lastPre.get();
                TrainCouplerPostMergeEvent post = lastPost.get();
                h.assertTrue(pre != null && post != null, "Both Pre and Post merge events fired");
                h.assertTrue(pre.isLocoHead() == combo.locoHead
                                && pre.isAttachedHead() == combo.expectedAttachedHead
                                && pre.isCarriageTail() == combo.expectedAttachedTail
                                && pre.shouldReverseCarriages() == combo.reverse,
                        "PreMergeEvent flags accurate for " + combo);
                h.assertTrue(post.isLocoHead() == combo.locoHead
                                && post.isAttachedHead() == combo.expectedAttachedHead
                                && post.isCarriageTail() == combo.expectedAttachedTail
                                && post.shouldReverseCarriages() == combo.reverse,
                        "PostMergeEvent flags accurate for " + combo);
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(preListener);
            NeoForge.EVENT_BUS.unregister(postListener);
            for (UUID id : registered) {
                Create.RAILWAYS.removeTrain(id);
            }
            TrainExtensionSystem.getInstance().clearRuntimeState();
        }
        h.succeed();
    }

    /**
     * A12-026, A12-028, A12-015, A12-017: Live VehicleBus sampling reflects master-enable cutout,
     * CouplingDeviceSystem.hasLine separates physical mounts from reflexive same-car reachability,
     * and voxel-DDA contraption clipping & end-range checks behave accurately.
     */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 100)
    public static void airDiagnosticsMasterEnableSameCarHasLineAndVoxelRayClipping(GameTestHelper h) {
        // 1. A12-026 + A12-028 on live TrainDeviceManager / CarriageAir / VehicleBus.
        Train train = makeTypedTrain(AllConductorTypes.JAN, 1);
        CouplingDeviceSystem device = CouplingDeviceSystem.get(train);
        var cds = TrainDeviceManager.getManager(train).carriages().getFirst();
        UUID carId = cds.id();

        // A12-028: No CONTROL port installed -> connected(self, self) is reflexive true, hasLine is false.
        h.assertTrue(device.connected(carId, carId, TrainLine.CONTROL),
                "Same-carriage same-line connected() is reflexive true");
        h.assertTrue(!device.hasLine(carId, TrainLine.CONTROL),
                "hasLine() returns false when no CONTROL port is installed");
        CarriagePorts.TYPE.get(cds).install(new BlockPos(0, 1, -2), true, new EndPort(TrainLine.CONTROL));
        h.assertTrue(device.hasLine(carId, TrainLine.CONTROL),
                "hasLine() returns true after installing a CONTROL port");

        // A12-026: Live VehicleBus.BRAKE & VehicleBus.MAIN sampling with master enable cutoff.
        var lines = cds.circuit().lines();
        h.assertTrue("未装制动机".equals(VehicleBus.describeAirState(VehicleBus.BRAKE.sample(cds), true)),
                "Uninstalled brake distributor reported accurately");
        h.assertTrue("未装空压机".equals(VehicleBus.describeAirState(VehicleBus.MAIN.sample(cds), false)),
                "Uninstalled compressor reported accurately");

        var distSwitch = lines.provide(DISTRIBUTOR, () -> 1);
        var brakePermit = lines.provide(BRAKE_ENABLE, () -> 0);
        var compSwitch = lines.provide(COMPRESSOR, () -> 1);
        var compPermit = lines.provide(COMPRESSOR_ENABLE, () -> 0);
        try {
            h.assertTrue("许可断开".equals(VehicleBus.describeAirState(VehicleBus.BRAKE.sample(cds), true)),
                    "Brake meter reports 许可断开 when BRAKE_ENABLE = 0 even with DISTRIBUTOR = 1");
            h.assertTrue("许可断开".equals(VehicleBus.describeAirState(VehicleBus.MAIN.sample(cds), false)),
                    "Compressor meter reports 许可断开 when COMPRESSOR_ENABLE = 0 even with COMPRESSOR = 1");
        } finally {
            distSwitch.close();
            brakePermit.close();
            compSwitch.close();
            compPermit.close();
        }

        // 2. A12-015 & A12-017: Voxel-DDA clipContraptionBlocks & long-coach end-range check.
        CarriageContraption longCc = new CarriageContraption(Direction.SOUTH);
        for (int z = -10; z <= 10; z++) {
            BlockPos p = new BlockPos(0, 0, z);
            longCc.getBlocks().put(p, new StructureTemplate.StructureBlockInfo(p, Blocks.IRON_BLOCK.defaultBlockState(), null));
        }
        // Ray from x = -3 toward (0.5, 0.5, 2.5) must hit exact voxel (0, 0, 2).
        BlockHitResult hit = CouplingInteractionValidator.clipContraptionBlocks(
                longCc, new Vec3(-3.0, 0.5, 2.5), new Vec3(2.0, 0.5, 2.5)
        );
        h.assertTrue(hit != null && hit.getBlockPos().equals(new BlockPos(0, 0, 2)),
                "Voxel-DDA clip hits the exact intersected contraption block");
        // Midpoint of 21-block coach is NOT near coupler end, while z=8 IS near trailing end (z=10).
        h.assertTrue(!CouplingInteractionValidator.isNearCouplerEnd(
                new BlockPos(0, 0, 0), Direction.SOUTH, longCc, null, 0, true),
                "Midpoint of 21-block coach is outside coupler end range");
        h.assertTrue(CouplingInteractionValidator.isNearCouplerEnd(
                new BlockPos(0, 0, 8), Direction.SOUTH, longCc, null, 0, false),
                "Block within 4 blocks of trailing end is inside coupler end range");
        h.succeed();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static int countNearbyCables(ServerLevel level, BlockPos center) {
        int total = 0;
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, new AABB(center).inflate(3.0))) {
            if (item.getItem().is(EndFittings.CABLE.get())) {
                total += item.getItem().getCount();
            }
        }
        return total;
    }

    private static Train makeTypedTrain(ConductorType type, int count) {
        List<Carriage> cars = new ArrayList<>();
        List<Integer> spacing = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            cars.add(new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0));
            if (i > 0) spacing.add(4);
        }
        Train train = new Train(UUID.randomUUID(), null, null, cars, spacing, false, 0);
        List<CarriageAdditionalData> data = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Conductable head = makeConductor(type, train.id, i, true, new BlockPos(0, 0, -2));
            Conductable tail = makeConductor(type, train.id, i, false, new BlockPos(0, 0, 2));
            CarriageAdditionalData cd = new CarriageAdditionalData(10, 1, BlockPos.ZERO, Pair.of(head, tail));
            cd.extremitiesInitialized = true;
            cd.leadingExtremityPos = new BlockPos(0, 0, -2);
            cd.trailingExtremityPos = new BlockPos(0, 0, 2);
            cd.ports.install(new BlockPos(0, 0, -2), true, new EndPort(TrainLine.COUPLER));
            cd.ports.install(new BlockPos(0, 0, 2), false, new EndPort(TrainLine.COUPLER));
            data.add(cd);
        }
        for (int i = 0; i + 1 < count; i++) {
            CouplingDeviceSystem.connectMechanicalJoint(data.get(i), data.get(i + 1));
        }
        CouplingDeviceSystem.getOrCreate(train).replaceCarriages(data);
        return train;
    }

    private static Train makeControlCoupledTrain() {
        Train train = makeTypedTrain(AllConductorTypes.JAN, 2);
        CouplingDeviceSystem dev = CouplingDeviceSystem.get(train);
        var paid = new EndPort(TrainLine.CONTROL);
        var unpaid = new EndPort(TrainLine.CONTROL);
        paid.toggleLid();
        unpaid.toggleLid();
        paid.installCable(unpaid, true);
        dev.getCarriages().get(0).ports.install(new BlockPos(-1, 0, 2), false, paid);
        dev.getCarriages().get(1).ports.install(new BlockPos(-1, 0, -2), true, unpaid);
        return train;
    }

    private static Train makeControlledTrain(GameTestHelper h, boolean forwardControls, boolean backwardControls) {
        Train train = makeTypedTrain(AllConductorTypes.JAN, 1);
        Carriage car = train.carriages.getFirst();
        car.bogeySpacing = 4;
        CarriageContraption cc = new CarriageContraption(Direction.SOUTH);
        cc.anchor = BlockPos.ZERO;
        cc.bounds = new AABB(BlockPos.ZERO);
        BlockPos p = new BlockPos(0, 0, -2);
        cc.getBlocks().put(p, new StructureTemplate.StructureBlockInfo(p, Blocks.IRON_BLOCK.defaultBlockState(), null));
        ((CarriageContraptionAccessor) cc).kuayue$setForwardControls(forwardControls);
        ((CarriageContraptionAccessor) cc).kuayue$setBackwardControls(backwardControls);
        CompoundTag serialised = new CompoundTag();
        serialised.put("Contraption", cc.writeNBT(h.getLevel().registryAccess(), false));
        ((CarriageAccessor) car).kuayue$setSerialisedEntity(serialised);
        CouplingDeviceSystem.get(train).getCarriages().getFirst().recordControls(forwardControls, backwardControls);
        train.doubleEnded = forwardControls && backwardControls;
        return train;
    }

    private static Conductable makeConductor(ConductorType type, UUID trainId, int idx, boolean leading, BlockPos pos) {
        CompoundTag tag = new CompoundTag();
        tag.put("self", new ConductorLocation(trainId, idx, leading).toTag());
        Conductor c = new Conductor(type, null, tag);
        c.setLocalPos(pos);
        return c;
    }
}
