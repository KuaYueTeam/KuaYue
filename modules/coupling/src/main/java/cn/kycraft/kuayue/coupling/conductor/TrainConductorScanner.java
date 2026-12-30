package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.attachment.*;
import cn.kycraft.kuayue.coupling.CouplingSounds;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import cn.kycraft.kuayue.mixins.CarriageContraptionAccessor;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import com.mojang.logging.LogUtils;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Scans train contraptions for conductor blocks, resolves coupler world positions/orientations,
 * detects meeting couplers, and plays coupling audio-visual effects.
 */
public final class TrainConductorScanner {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Outcome of inspecting a pair of physical ends awaiting post-uncouple separation.
     */
    public enum SeparationStatus {
        /** At least one train or carriage no longer exists, or both ends are now on the same train. */
        TRAIN_REMOVED,
        /** Both trains exist, but at least one carriage entity or coupling index is currently unloaded. */
        UNLOADED,
        /** Both ends are loaded in the same dimension and still within the separation distance. */
        STILL_CLOSE,
        /** Both ends are confirmed separated (different dimensions or beyond the separation distance). */
        SEPARATED
    }

    /**
     * Per-tick precomputed physical state of one loaded outer end of a train so coupling and
     * extremity checks never recompute contraption transforms per pair.
     */
    public record TrainEndSnapshot(
            Train train,
            CouplingDeviceSystem data,
            boolean leading,
            int carriageIndex,
            CarriageContraptionEntity entity,
            ResourceKey<Level> dimension,
            Vec3 extremityPos,
            @Nullable Conductable conductor,
            @Nullable Vec3 conductorPos,
            @Nullable Vec3 conductorDir,
            double hookReach
    ) {}

    private TrainConductorScanner() {}

    /** Resolve one mechanical mounting point per end. A real fitting wins over a model
     * socket, which wins over the generic end-panel tag, regardless of block iteration order. */
    private record Candidate(BlockPos pos, int distance, ConductorProvider provider,
                             EndLayout layout, EndPort separate) {
        private int priority() { return layout != null ? 1 : 0; }

        Candidate prefer(Candidate old) {
            if (old == null) return this;
            if (priority() != old.priority()) return priority() > old.priority() ? this : old;
            if (distance != old.distance) return distance > old.distance ? this : old;
            return pos.compareTo(old.pos) < 0 ? this : old;
        }

        Conductable mount(Train train, Carriage carriage, boolean leading,
                          CarriagePorts ports, CarriagePorts previous) {
            if (separate != null) {
                ports.install(pos, leading, separate);
            } else if (layout != null) {
                ports.installSockets(pos, leading, layout, previous, true);
            } else {
                TrainLine mechanicalLine = provider.mechanicalLine();
                if (mechanicalLine != null && mechanicalLine.mechanical()) {
                    var prior = previous == null ? null : previous.at(pos);
                    ports.install(pos, leading, prior != null && prior.port().line().equals(mechanicalLine)
                            ? prior.port() : new EndPort(mechanicalLine));
                }
            }
            var hook = provider.modifyConductor(provider.getType().build(train, carriage, leading));
            hook.setLocalPos(pos);
            return hook;
        }
    }

    /**
     * Ensures the train's {@link CouplingDeviceSystem} (TDS) has scanned and indexed conductor blocks.
     */
    public static @Nullable CouplingDeviceSystem ensureTrainIndexed(Train train) {
        if (train == null || train.carriages.isEmpty()) {
            return null;
        }
        CouplingDeviceSystem device = CouplingDeviceSystem.getOrCreate(train);
        if (device == null) {
            return null;
        }
        if (device.isIndexedFor(train)) {
            return device;
        }

        List<UUID> currentIds = CouplingDeviceSystem.reliableCarriageIds(train);
        if (currentIds == null) {
            device.markIdentitiesUnreliable();
            return device;
        }

        var cars = TrainDeviceManager.getManager(train).carriages();
        if (cars.size() != train.carriages.size()) return device;

        // Cheap readiness check before allocating lists or scanning any visible prefix when a
        // trailing/middle carriage entity is currently unloaded.
        for (int i = 0; i < cars.size(); i++) {
            CarriageContraptionEntity entity = cars.get(i).carriage().anyAvailableEntity();
            if (entity == null || !(entity.getContraption() instanceof CarriageContraption)) {
                return device;
            }
        }

        List<CarriageAdditionalData> carriageDataList = new ArrayList<>(train.carriages.size());
        List<CarriageContraptionEntity> entities = new ArrayList<>(cars.size());
        List<CarriageContraption> contraptions = new ArrayList<>(cars.size());

        List<CarriageAdditionalData> previousCarriages = device.getCarriages();
        List<UUID> previousIds = device.getIndexedCarriageIds();
        Map<UUID, CarriageAdditionalData> previousById = new HashMap<>();
        if (previousIds.size() == previousCarriages.size()) {
            for (int i = 0; i < previousIds.size(); i++) {
                previousById.putIfAbsent(previousIds.get(i), previousCarriages.get(i));
            }
        }
        boolean fallbackByIndex = previousById.isEmpty() && previousCarriages.size() == cars.size();

        for (int i = 0; i < cars.size(); i++) {
            var car = cars.get(i);
            var carriage = car.carriage();
            CarriageContraptionEntity entity = carriage.anyAvailableEntity();
            if (entity == null || !(entity.getContraption() instanceof CarriageContraption cc)) return device;
            entities.add(entity);
            contraptions.add(cc);
            CarriageAdditionalData previousData = previousById.get(car.id());
            if (previousData == null && fallbackByIndex) {
                previousData = previousCarriages.get(i);
            }
            CarriagePorts previousPorts = car.getSystem(CarriagePorts.TYPE);
            if ((previousPorts == null || previousPorts.all().isEmpty()) && previousData != null) {
                previousPorts = previousData.ports;
            }
            CarriageAdditionalData scanned = scan(train, carriage, cc.getBlocks(), cc.getAssemblyDirection(),
                    previousPorts);
            if (cc instanceof CarriageContraptionAccessor ccAccessor) {
                scanned.recordControls(
                        ccAccessor.kuayue$hasForwardControls(),
                        ccAccessor.kuayue$hasBackwardControls()
                );
            }
            if (previousData != null) {
                scanned.heightOffset = previousData.heightOffset;
            }
            carriageDataList.add(scanned);
        }

        // Never infer a hose connection from train membership. A captured half whose mate
        // stayed on the ground is detached, even if the cars later meet again, and any paid
        // cable on that orphaned half is settled immediately at the carriage's world outlet.
        for (int i = 0; i < carriageDataList.size(); i++) {
            CarriageContraptionEntity entity = entities.get(i);
            Direction assemblyDir = contraptions.get(i).getAssemblyDirection();
            for (var fitting : carriageDataList.get(i).ports.all()) {
                int next = i + (fitting.leading() ? -1 : 1);
                if (next < 0 || next >= carriageDataList.size()
                        || carriageDataList.get(next).ports.all().stream().noneMatch(
                                peer -> peer.leading() != fitting.leading() && fitting.port().coupled(peer.port()))) {
                    fitting.port().detach();
                }
                if (fitting.port().pendingRefundCables() > 0) {
                    FittingPlacement.settlePendingCables(entity, assemblyDir, fitting);
                }
            }
        }
        for (int i = 1; i < carriageDataList.size(); i++) {
            CouplingDeviceSystem.connectMechanicalJoint(
                    carriageDataList.get(i - 1),
                    carriageDataList.get(i)
            );
        }
        device.replaceCarriages(carriageDataList);
        TrainConsistOperations.recomputeDoubleEnded(train);
        Pair<Conductable, Conductable> ends = device.getSidedConductors();
        LOGGER.info(
                "Indexed train {} ({} carriages): head={}@{}, tail={}@{}",
                train.id,
                carriageDataList.size(),
                ends.getFirst() != null ? ends.getFirst().type().id() : "none",
                ends.getFirst() != null ? ends.getFirst().getLocalPos() : "n/a",
                ends.getSecond() != null ? ends.getSecond().type().id() : "none",
                ends.getSecond() != null ? ends.getSecond().getLocalPos() : "n/a"
        );
        return device;
    }

    public static CarriageAdditionalData scan(Train train, Carriage carriage,
            Map<BlockPos, StructureTemplate.StructureBlockInfo> blocks, Direction assembly,
            @Nullable CarriagePorts previous) {
        Candidate head = null, tail = null;
        Candidate separateHead = null, separateTail = null;
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        var ports = new CarriagePorts();
        var data = new CarriageAdditionalData(blocks.size(), carriage.isOnTwoBogeys() ? 2 : 1, BlockPos.ZERO);
        for (var entry : blocks.entrySet()) {
            var pos = entry.getKey();
            int coord = assembly.getAxis().choose(pos.getX(), pos.getY(), pos.getZ())
                    * assembly.getAxisDirection().getStep();
            var info = entry.getValue();
            var state = info.state();
            var layout = EndLayout.of(state);
            Direction out = null;
            EndPort separate = null;
            if (state.getBlock() instanceof EndFittingBlock fitting) {
                out = state.getValue(EndFittingBlock.FACING);
                if (out.getAxis() != assembly.getAxis()) continue;
                var prior = previous == null ? null : previous.at(pos);
                if (prior != null && prior.socket() == null && prior.port().line().equals(fitting.line)) {
                    separate = prior.port();
                } else {
                    if (info.nbt() == null) continue;
                    separate = EndPort.read(info.nbt().getCompound("Port"));
                    if (separate == null || !separate.line().equals(fitting.line)) continue;
                }
                if (!fitting.line.mechanical()) {
                    ports.install(pos, out != assembly, separate);
                    continue; // Hoses cannot change the collision envelope.
                }
            } else if (layout != null) {
                out = layout.outward(state);
            }
            if (coord < min) { min = coord; data.leadingExtremityPos = pos; }
            if (coord > max) { max = coord; data.trailingExtremityPos = pos; }
            var provider = separate != null || layout != null ? DefaultConductorProvider.JAN
                    : ConductorCandidateRegistry.getProvider(state);
            if (provider == null) continue;
            var candidate = new Candidate(pos, Math.abs(coord), provider, layout, separate);
            if (out != null && out.getAxis() != assembly.getAxis()) continue;
            boolean leading = out != null ? out == assembly.getOpposite() : coord <= 0;
            if (separate != null) {
                if (leading) separateHead = candidate.prefer(separateHead);
                else separateTail = candidate.prefer(separateTail);
            } else if (leading) head = candidate.prefer(head);
            else tail = candidate.prefer(tail);
        }
        // An additional coupler replaces the hook, never the host's non-mechanical sockets.
        if (separateHead != null) {
            if (head != null && head.layout != null) ports.installSockets(head.pos, true, head.layout, previous, false);
            head = separateHead;
        }
        if (separateTail != null) {
            if (tail != null && tail.layout != null) ports.installSockets(tail.pos, false, tail.layout, previous, false);
            tail = separateTail;
        }
        data.ports = ports;
        data.conductors = Pair.of(
                head == null ? null : head.mount(train, carriage, true, ports, previous),
                tail == null ? null : tail.mount(train, carriage, false, ports, previous));
        data.extremitiesInitialized = true;
        return data;
    }

    public static @Nullable Vec3 getConductorWorldPos(Train train, Conductable conductor) {
        if (train == null || conductor == null) {
            return null;
        }
        int idx = conductor.carriage();
        if (idx < 0 || idx >= train.carriages.size()) {
            return null;
        }
        Carriage carriage = train.carriages.get(idx);
        CarriageContraptionEntity entity = carriage.anyAvailableEntity();
        if (entity == null) {
            return null;
        }
        var system = CouplingDeviceSystem.get(train);
        if (system != null && idx < system.getCarriages().size()
                && entity.getContraption() instanceof CarriageContraption cc) {
            var mount = system.getCarriages().get(idx).ports.mechanical(conductor.isLeading());
            if (mount != null && mount.pos().equals(conductor.getLocalPos()))
                return entity.toGlobalVector(mount.outlet(cc.getAssemblyDirection()), 1.0f);
        }
        return entity.toGlobalVector(Vec3.atCenterOf(conductor.getLocalPos()), 1.0f);
    }

    public static @Nullable ResourceKey<Level> getConductorDimension(Train train, Conductable conductor) {
        if (train == null || conductor == null) {
            return null;
        }
        int idx = conductor.carriage();
        if (idx < 0 || idx >= train.carriages.size()) {
            return null;
        }
        CarriageContraptionEntity entity = train.carriages.get(idx).anyAvailableEntity();
        return entity != null ? entity.level().dimension() : null;
    }

    public static @Nullable Vec3 getConductorOutwardDir(Train train, Conductable conductor) {
        if (train == null || conductor == null) {
            return null;
        }
        int idx = conductor.carriage();
        if (idx < 0 || idx >= train.carriages.size()) {
            return null;
        }
        CarriageContraptionEntity entity = train.carriages.get(idx).anyAvailableEntity();
        if (entity == null || !(entity.getContraption() instanceof CarriageContraption cc)) {
            return null;
        }
        Direction assemblyDir = cc.getAssemblyDirection();
        Direction localOutward = conductor.isLeading() ? assemblyDir.getOpposite() : assemblyDir;
        Vec3 localBase = Vec3.atCenterOf(conductor.getLocalPos());
        Vec3 localTip = localBase.add(localOutward.getStepX(), localOutward.getStepY(), localOutward.getStepZ());
        Vec3 worldDir = entity.toGlobalVector(localTip, 1.0f).subtract(entity.toGlobalVector(localBase, 1.0f));
        return worldDir.lengthSqr() > 1e-6 ? worldDir.normalize() : null;
    }

    public static float getConductorFlatDistSqr(
            Couple<ConductorLocation> pair,
            TrainExtensionSystem.ConductorCooldownInfo info
    ) {
        Train trainA = Create.RAILWAYS.trains.get(pair.getFirst().getTrainId());
        Train trainB = Create.RAILWAYS.trains.get(pair.getSecond().getTrainId());
        if (trainA == null || trainB == null) {
            return -1f;
        }
        ResourceKey<Level> dimA = getConductorDimension(trainA, info.conductorA);
        ResourceKey<Level> dimB = getConductorDimension(trainB, info.conductorB);
        if (dimA == null || !dimA.equals(dimB)) {
            return -1f;
        }
        Vec3 posA = getConductorWorldPos(trainA, info.conductorA);
        Vec3 posB = getConductorWorldPos(trainB, info.conductorB);
        if (posA == null || posB == null) {
            return -1f;
        }
        double dx = posA.x - posB.x;
        double dz = posA.z - posB.z;
        return (float) (dx * dx + dz * dz);
    }

    /**
     * Evaluates whether a stable physical end-pair cooldown has genuinely separated, distinguishing
     * removed trains from temporarily unloaded chunks/entities.
     */
    public static SeparationStatus checkCooldownSeparation(
            TrainExtensionSystem.CooldownPair pair,
            float clearDistSqr
    ) {
        if (pair == null) {
            return SeparationStatus.TRAIN_REMOVED;
        }
        var ownA = TrainAssemblies.resolve(pair.first().carriageId());
        var ownB = TrainAssemblies.resolve(pair.second().carriageId());
        if (ownA.isEmpty() || ownB.isEmpty()) {
            return SeparationStatus.TRAIN_REMOVED;
        }
        Train trainA = ownA.get().train();
        Train trainB = ownB.get().train();
        if (trainA == trainB) {
            return SeparationStatus.TRAIN_REMOVED;
        }
        CarriageContraptionEntity entityA = ownA.get().carriage().anyAvailableEntity();
        CarriageContraptionEntity entityB = ownB.get().carriage().anyAvailableEntity();
        if (entityA == null || entityB == null) {
            return SeparationStatus.UNLOADED;
        }
        if (!entityA.level().dimension().equals(entityB.level().dimension())) {
            return SeparationStatus.SEPARATED;
        }
        Vec3 posA = resolveEndWorldPos(trainA, ownA.get().carriageIndex(), entityA, pair.first().leading());
        Vec3 posB = resolveEndWorldPos(trainB, ownB.get().carriageIndex(), entityB, pair.second().leading());
        if (posA == null || posB == null) {
            return SeparationStatus.UNLOADED;
        }
        double dx = posA.x - posB.x;
        double dz = posA.z - posB.z;
        return (dx * dx + dz * dz) > clearDistSqr
                ? SeparationStatus.SEPARATED
                : SeparationStatus.STILL_CLOSE;
    }

    /**
     * Evaluates separation status for legacy {@link ConductorLocation}-keyed cooldowns, preserving
     * entries when either carriage entity is unloaded rather than treating missing entities as separated.
     */
    public static SeparationStatus checkLegacyCooldownSeparation(
            Couple<ConductorLocation> pair,
            TrainExtensionSystem.ConductorCooldownInfo info,
            float clearDistSqr
    ) {
        if (pair == null || info == null || info.conductorA == null || info.conductorB == null) {
            return SeparationStatus.TRAIN_REMOVED;
        }
        Train trainA = Create.RAILWAYS.trains.get(pair.getFirst().getTrainId());
        Train trainB = Create.RAILWAYS.trains.get(pair.getSecond().getTrainId());
        if (trainA == null || trainB == null || trainA == trainB) {
            return SeparationStatus.TRAIN_REMOVED;
        }
        int idxA = info.conductorA.carriage();
        int idxB = info.conductorB.carriage();
        if (idxA < 0 || idxA >= trainA.carriages.size() || idxB < 0 || idxB >= trainB.carriages.size()) {
            return SeparationStatus.TRAIN_REMOVED;
        }
        CarriageContraptionEntity entityA = trainA.carriages.get(idxA).anyAvailableEntity();
        CarriageContraptionEntity entityB = trainB.carriages.get(idxB).anyAvailableEntity();
        if (entityA == null || entityB == null) {
            return SeparationStatus.UNLOADED;
        }
        if (!entityA.level().dimension().equals(entityB.level().dimension())) {
            return SeparationStatus.SEPARATED;
        }
        Vec3 posA = getConductorWorldPos(trainA, info.conductorA);
        Vec3 posB = getConductorWorldPos(trainB, info.conductorB);
        if (posA == null || posB == null) {
            return SeparationStatus.UNLOADED;
        }
        double dx = posA.x - posB.x;
        double dz = posA.z - posB.z;
        return (dx * dx + dz * dz) > clearDistSqr
                ? SeparationStatus.SEPARATED
                : SeparationStatus.STILL_CLOSE;
    }

    private static @Nullable Vec3 resolveEndWorldPos(
            Train train,
            int carriageIndex,
            CarriageContraptionEntity entity,
            boolean leading
    ) {
        CouplingDeviceSystem data = CouplingDeviceSystem.get(train);
        if (data == null || !data.isIndexedFor(train)) {
            data = ensureTrainIndexed(train);
        }
        if (data == null || carriageIndex < 0 || carriageIndex >= data.getCarriages().size()) {
            return null;
        }
        CarriageAdditionalData cd = data.getCarriages().get(carriageIndex);
        Conductable conductor = leading ? cd.getFirstConductor() : cd.getSecondConductor();
        if (conductor != null && conductor.isLocalPosInitialized()) {
            if (entity.getContraption() instanceof CarriageContraption cc) {
                var mount = cd.ports.mechanical(leading);
                if (mount != null && mount.pos().equals(conductor.getLocalPos())) {
                    return entity.toGlobalVector(mount.outlet(cc.getAssemblyDirection()), 1.0f);
                }
            }
            return entity.toGlobalVector(Vec3.atCenterOf(conductor.getLocalPos()), 1.0f);
        }
        if (cd.extremitiesInitialized) {
            BlockPos ext = leading ? cd.leadingExtremityPos : cd.trailingExtremityPos;
            return entity.toGlobalVector(Vec3.atCenterOf(ext), 1.0f);
        }
        return null;
    }

    /**
     * Computes loaded outer-end snapshots for {@code train} at most once per tick (0..2 entries).
     */
    public static List<TrainEndSnapshot> snapshotTrainEnds(Train train, CouplingDeviceSystem data) {
        if (train == null || data == null) {
            return List.of();
        }
        int last = Math.min(train.carriages.size(), data.getCarriages().size()) - 1;
        if (last < 0) {
            return List.of();
        }
        List<TrainEndSnapshot> result = new ArrayList<>(2);
        for (int pass = 0; pass < 2; pass++) {
            boolean leading = (pass == 0);
            int idx = leading ? 0 : last;
            Carriage carriage = train.carriages.get(idx);
            CarriageContraptionEntity entity = carriage.anyAvailableEntity();
            if (entity == null) {
                continue;
            }
            CarriageAdditionalData cd = data.getCarriages().get(idx);
            BlockPos extBlock = leading ? cd.leadingExtremityPos : cd.trailingExtremityPos;
            Vec3 extPos = entity.toGlobalVector(Vec3.atCenterOf(extBlock), 1.0f);
            ResourceKey<Level> dimension = entity.level().dimension();

            Conductable conductor = leading ? cd.getFirstConductor() : cd.getSecondConductor();
            Vec3 conductorPos = null;
            Vec3 conductorDir = null;
            double reach = Double.NaN;
            if (conductor != null && conductor.isLocalPosInitialized()
                    && conductor.carriage() >= 0 && conductor.carriage() < train.carriages.size()) {
                CarriageContraption cc = entity.getContraption() instanceof CarriageContraption contraption
                        ? contraption
                        : null;
                CarriagePorts.Mount mount = cd.ports.mechanical(leading);
                if (cc != null && mount != null && mount.pos().equals(conductor.getLocalPos())) {
                    Direction assemblyDir = cc.getAssemblyDirection();
                    conductorPos = entity.toGlobalVector(mount.outlet(assemblyDir), 1.0f);
                    var info = cc.getBlocks().get(mount.pos());
                    if (mount.socket() != null
                            || (info != null && info.state().getBlock() instanceof EndFittingBlock)) {
                        reach = mount.overhang(assemblyDir, carriage.bogeySpacing);
                    }
                } else {
                    conductorPos = entity.toGlobalVector(Vec3.atCenterOf(conductor.getLocalPos()), 1.0f);
                }
                if (cc != null) {
                    Direction assemblyDir = cc.getAssemblyDirection();
                    Direction localOutward = conductor.isLeading() ? assemblyDir.getOpposite() : assemblyDir;
                    Vec3 localBase = Vec3.atCenterOf(conductor.getLocalPos());
                    Vec3 localTip = localBase.add(
                            localOutward.getStepX(),
                            localOutward.getStepY(),
                            localOutward.getStepZ()
                    );
                    Vec3 worldDir = entity.toGlobalVector(localTip, 1.0f)
                            .subtract(entity.toGlobalVector(localBase, 1.0f));
                    if (worldDir.lengthSqr() > 1e-6) {
                        conductorDir = worldDir.normalize();
                    }
                }
            }
            result.add(new TrainEndSnapshot(
                    train,
                    data,
                    leading,
                    idx,
                    entity,
                    dimension,
                    extPos,
                    conductor,
                    conductorPos,
                    conductorDir,
                    reach
            ));
        }
        return result;
    }

    /**
     * Matches two trains' precomputed outer-end snapshots for compatible meeting couplers without
     * recomputing contraption transforms.
     */
    public static ConductorHelper.CollidedConnectors matchCollidedConnector(
            List<TrainEndSnapshot> endsA,
            List<TrainEndSnapshot> endsB,
            float maxDistance
    ) {
        if (endsA.isEmpty() || endsB.isEmpty()) {
            return ConductorHelper.CollidedConnectors.invalid();
        }
        double maxDistSqr = (double) maxDistance * maxDistance;
        for (TrainEndSnapshot a : endsA) {
            Conductable ca = a.conductor();
            if (ca == null || !ca.canBeConnected() || a.conductorPos() == null || a.conductorDir() == null) {
                continue;
            }
            for (TrainEndSnapshot b : endsB) {
                Conductable cb = b.conductor();
                if (cb == null || !cb.canBeConnected() || b.conductorPos() == null || b.conductorDir() == null) {
                    continue;
                }
                if (!a.dimension().equals(b.dimension())) {
                    continue;
                }
                if (a.conductorPos().distanceToSqr(b.conductorPos()) > maxDistSqr) {
                    continue;
                }
                float spacing;
                if (Double.isFinite(a.hookReach() + b.hookReach())) {
                    if (!TrainCollisionPhysics.knucklesMeet(
                            a.conductorPos(), a.conductorDir(), b.conductorPos(), b.conductorDir())) {
                        continue;
                    }
                    spacing = (float) Math.max(1, a.hookReach() + b.hookReach());
                } else {
                    if (!TrainCollisionPhysics.areCouplersAligned(
                            a.conductorPos(), a.conductorDir(), b.conductorPos(), b.conductorDir())) {
                        continue;
                    }
                    spacing = computeBogeySpacing(a.train(), a.leading(), b.train(), b.leading(), ca, cb);
                }
                return new ConductorHelper.CollidedConnectors(
                        (byte) (a.leading() ? 1 : -1),
                        ca,
                        (byte) (b.leading() ? 1 : -1),
                        cb,
                        spacing
                );
            }
        }
        return ConductorHelper.CollidedConnectors.invalid();
    }

    /**
     * Matches two trains' precomputed outer-end snapshots for extremity collisions while preserving
     * the recessed-coupler tolerance guard.
     */
    public static @Nullable TrainCollisionPhysics.ExtremityCollision matchExtremityCollision(
            List<TrainEndSnapshot> endsA,
            List<TrainEndSnapshot> endsB,
            float maxDistance
    ) {
        if (endsA.isEmpty() || endsB.isEmpty()) {
            return null;
        }
        double maxDistSqr = (double) maxDistance * maxDistance;
        for (TrainEndSnapshot a : endsA) {
            for (TrainEndSnapshot b : endsB) {
                if (!a.dimension().equals(b.dimension())) {
                    continue;
                }
                if (a.extremityPos().distanceToSqr(b.extremityPos()) > maxDistSqr) {
                    continue;
                }
                if (Double.isFinite(a.hookReach()) && Double.isFinite(b.hookReach())
                        && a.conductorPos() != null && b.conductorPos() != null
                        && a.conductorDir() != null && b.conductorDir() != null
                        && a.conductorPos().distanceToSqr(b.conductorPos()) > .25 * .25
                        && TrainCollisionPhysics.areCouplersAligned(
                                a.conductorPos(), a.conductorDir(), b.conductorPos(), b.conductorDir())) {
                    continue;
                }
                return new TrainCollisionPhysics.ExtremityCollision(
                        a.extremityPos().lerp(b.extremityPos(), 0.5),
                        a.leading(),
                        b.leading()
                );
            }
        }
        return null;
    }

    public static ConductorHelper.CollidedConnectors getCollidedConnector(Train trainA, Train trainB, float maxDistance) {
        CouplingDeviceSystem dataA = CouplingDeviceSystem.get(trainA);
        CouplingDeviceSystem dataB = CouplingDeviceSystem.get(trainB);
        if (dataA == null || dataB == null) {
            return ConductorHelper.CollidedConnectors.invalid();
        }
        Pair<Conductable, Conductable> endsA = dataA.getSidedConductors();
        Pair<Conductable, Conductable> endsB = dataB.getSidedConductors();

        float maxDistSqr = maxDistance * maxDistance;
        Conductable[] listA = new Conductable[]{endsA.getFirst(), endsA.getSecond()};
        byte[] flagsA = new byte[]{1, -1};
        Conductable[] listB = new Conductable[]{endsB.getFirst(), endsB.getSecond()};
        byte[] flagsB = new byte[]{1, -1};

        for (int i = 0; i < 2; i++) {
            Conductable ca = listA[i];
            if (ca == null || !ca.canBeConnected()) {
                continue;
            }
            ResourceKey<Level> dimA = getConductorDimension(trainA, ca);
            Vec3 posA = getConductorWorldPos(trainA, ca);
            Vec3 dirA = getConductorOutwardDir(trainA, ca);
            if (dimA == null || posA == null || dirA == null) {
                continue;
            }
            for (int j = 0; j < 2; j++) {
                Conductable cb = listB[j];
                if (cb == null || !cb.canBeConnected()) {
                    continue;
                }
                ResourceKey<Level> dimB = getConductorDimension(trainB, cb);
                if (!dimA.equals(dimB)) {
                    continue;
                }
                Vec3 posB = getConductorWorldPos(trainB, cb);
                Vec3 dirB = getConductorOutwardDir(trainB, cb);
                if (posB == null || dirB == null) {
                    continue;
                }
                double distSqr = posA.distanceToSqr(posB);
                if (distSqr > maxDistSqr) continue;
                double reachA = hookReach(trainA, dataA, ca);
                double reachB = hookReach(trainB, dataB, cb);
                float spacing;
                if (Double.isFinite(reachA + reachB)) {
                    if (!TrainCollisionPhysics.knucklesMeet(posA, dirA, posB, dirB)) continue;
                    // Use the two fixed overhangs. Approach speed and tick phase cannot add
                    // another block to the integer carriage spacing used by Create.
                    spacing = (float) Math.max(1, reachA + reachB);
                } else {
                    if (!TrainCollisionPhysics.areCouplersAligned(posA, dirA, posB, dirB)) continue;
                    spacing = computeBogeySpacing(trainA, flagsA[i] > 0, trainB, flagsB[j] > 0, ca, cb);
                }
                return new ConductorHelper.CollidedConnectors(flagsA[i], ca, flagsB[j], cb, spacing);
            }
        }
        return ConductorHelper.CollidedConnectors.invalid();
    }

    /** Distance along the car from the outer bogey pivot to a measured coupling face.
     * A generic legacy tag supplies no model geometry. */
    static double hookReach(Train train, CouplingDeviceSystem data, Conductable hook) {
        if (hook == null || hook.carriage() < 0 || hook.carriage() >= data.getCarriages().size()
                || hook.carriage() >= train.carriages.size()) return Double.NaN;
        var mount = data.getCarriages().get(hook.carriage()).ports.mechanical(hook.isLeading());
        if (mount == null || !mount.pos().equals(hook.getLocalPos())) return Double.NaN;
        var carriage = train.carriages.get(hook.carriage());
        var entity = carriage.anyAvailableEntity();
        if (entity == null || !(entity.getContraption() instanceof CarriageContraption cc)) return Double.NaN;
        var info = cc.getBlocks().get(mount.pos());
        if (mount.socket() == null && (info == null || !(info.state().getBlock() instanceof EndFittingBlock)))
            return Double.NaN;
        return mount.overhang(cc.getAssemblyDirection(), carriage.bogeySpacing);
    }

    private static float computeBogeySpacing(
            Train trainA,
            boolean isAHead,
            Train trainB,
            boolean isBHead,
            Conductable ca,
            Conductable cb
    ) {
        Carriage carriageA = isAHead ? trainA.carriages.get(0) : trainA.carriages.get(trainA.carriages.size() - 1);
        Carriage carriageB = isBHead ? trainB.carriages.get(0) : trainB.carriages.get(trainB.carriages.size() - 1);
        CarriageBogey bogeyA = (carriageA.isOnTwoBogeys() && !isAHead) ? carriageA.trailingBogey() : carriageA.leadingBogey();
        CarriageBogey bogeyB = (carriageB.isOnTwoBogeys() && !isBHead) ? carriageB.trailingBogey() : carriageB.leadingBogey();
        Vec3 anchorA = bogeyA != null ? bogeyA.getAnchorPosition() : null;
        Vec3 anchorB = bogeyB != null ? bogeyB.getAnchorPosition() : null;
        if (anchorA != null && anchorB != null) {
            return (float) Math.max(1.0, anchorA.distanceTo(anchorB));
        }
        return Math.max(1f, ca.getOffset() + cb.getOffset());
    }

    public static void playCouplerEffects(Train train, int carriageIndex, boolean isLeading) {
        if (train == null || carriageIndex < 0 || carriageIndex >= train.carriages.size()) {
            return;
        }
        Carriage carriage = train.carriages.get(carriageIndex);
        CarriageContraptionEntity entity = carriage.anyAvailableEntity();
        if (entity == null || !(entity.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockPos localPos = BlockPos.ZERO;
        CouplingDeviceSystem data = CouplingDeviceSystem.get(train);
        if (data != null && carriageIndex < data.getCarriages().size()) {
            CarriageAdditionalData cd = data.getCarriages().get(carriageIndex);
            Conductable c = isLeading ? cd.getFirstConductor() : cd.getSecondConductor();
            if (c != null && c.isLocalPosInitialized()) {
                localPos = c.getLocalPos();
            } else {
                localPos = isLeading ? cd.leadingExtremityPos : cd.trailingExtremityPos;
            }
        }
        Vec3 effectPos = entity.toGlobalVector(Vec3.atCenterOf(localPos), 1.0f);
        serverLevel.playSound(
                null,
                BlockPos.containing(effectPos),
                CouplingSounds.COUPLER.get(),
                SoundSource.BLOCKS,
                0.8f,
                1.0f
        );
        serverLevel.sendParticles(
                ParticleTypes.CRIT,
                effectPos.x, effectPos.y, effectPos.z,
                20, 0.2, 0.2, 0.2, 0.2
        );
    }
}
