package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.CouplingSounds;
import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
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
import java.util.List;
import java.util.Map;

/**
 * Scans train contraptions for conductor blocks, resolves coupler world positions/orientations,
 * detects meeting couplers, and plays coupling audio-visual effects.
 */
public final class TrainConductorScanner {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TrainConductorScanner() {}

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

        List<CarriageAdditionalData> carriageDataList = new ArrayList<>(train.carriages.size());
        for (Carriage carriage : train.carriages) {
            CarriageContraptionEntity entity = carriage.anyAvailableEntity();
            if (entity == null || !(entity.getContraption() instanceof CarriageContraption cc)) {
                return device;
            }
            Map<BlockPos, StructureTemplate.StructureBlockInfo> blocks = cc.getBlocks();
            Direction assemblyDir = cc.getAssemblyDirection();
            int axisStep = assemblyDir.getAxisDirection().getStep();

            Conductable bestLeading = null;
            int bestLeadingCoord = Integer.MAX_VALUE;
            Conductable bestTrailing = null;
            int bestTrailingCoord = Integer.MIN_VALUE;

            BlockPos leadExtPos = BlockPos.ZERO;
            int leadExtCoord = Integer.MAX_VALUE;
            BlockPos trailExtPos = BlockPos.ZERO;
            int trailExtCoord = Integer.MIN_VALUE;

            for (Map.Entry<BlockPos, StructureTemplate.StructureBlockInfo> entry : blocks.entrySet()) {
                BlockPos pos = entry.getKey();
                int signedCoord = (assemblyDir.getAxis() == Direction.Axis.X ? pos.getX() : pos.getZ()) * axisStep;
                if (signedCoord < leadExtCoord) {
                    leadExtCoord = signedCoord;
                    leadExtPos = pos;
                }
                if (signedCoord > trailExtCoord) {
                    trailExtCoord = signedCoord;
                    trailExtPos = pos;
                }

                ConductorProvider provider = ConductorCandidateRegistry.getProvider(entry.getValue().state());
                if (provider == null) {
                    continue;
                }
                if (signedCoord <= 0 && signedCoord < bestLeadingCoord) {
                    bestLeadingCoord = signedCoord;
                    bestLeading = provider.modifyConductor(provider.getType().build(train, carriage, true));
                    bestLeading.setLocalPos(pos);
                }
                if (signedCoord >= 0 && signedCoord > bestTrailingCoord) {
                    bestTrailingCoord = signedCoord;
                    bestTrailing = provider.modifyConductor(provider.getType().build(train, carriage, false));
                    bestTrailing.setLocalPos(pos);
                }
            }

            int bogeyCount = carriage.isOnTwoBogeys() ? 2 : 1;
            CarriageAdditionalData carriageData = new CarriageAdditionalData(
                    blocks.size(),
                    bogeyCount,
                    BlockPos.ZERO,
                    Pair.of(bestLeading, bestTrailing)
            );
            carriageData.leadingExtremityPos = leadExtPos;
            carriageData.trailingExtremityPos = trailExtPos;
            carriageData.extremitiesInitialized = true;
            carriageDataList.add(carriageData);
        }

        device.replaceCarriages(carriageDataList);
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
                if (distSqr <= maxDistSqr && TrainCollisionPhysics.areCouplersAligned(posA, dirA, posB, dirB)) {
                    float spacing = computeBogeySpacing(trainA, flagsA[i] > 0, trainB, flagsB[j] > 0, ca, cb);
                    return new ConductorHelper.CollidedConnectors(flagsA[i], ca, flagsB[j], cb, spacing);
                }
            }
        }
        return ConductorHelper.CollidedConnectors.invalid();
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
