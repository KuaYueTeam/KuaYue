package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.coupling.TrainExtensionSystem;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import com.simibubi.create.Create;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.trains.GlobalRailwayManager;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Pair;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Facade for train coupling operations. Implementations are split across:
 * <ul>
 *     <li>{@link TrainCollisionPhysics} — momentum exchange, coupler alignment, and extremity collision</li>
 *     <li>{@link TrainConductorScanner} — conductor indexing, world position/direction lookup, and effects</li>
 *     <li>{@link TrainConsistOperations} — train sorting, merging, dividing, and carriage reversal</li>
 * </ul>
 */
public final class ConductorHelper {

    public static final float MAX_SAFE_COLLISION_SPEED = TrainCollisionPhysics.MAX_SAFE_COLLISION_SPEED;
    public static final double MAX_OPPOSING_DOT = TrainCollisionPhysics.MAX_OPPOSING_DOT;
    public static final double MIN_FACING_DOT = TrainCollisionPhysics.MIN_FACING_DOT;

    public record TrainCollideResult(byte aFlag, byte bFlag, float spacing) {
        public static TrainCollideResult invalid() {
            return new TrainCollideResult((byte) 0, (byte) 0, -1);
        }
    }

    public record CollidedConnectors(
            byte aFlag,
            @Nullable Conductable conductorA,
            byte bFlag,
            @Nullable Conductable conductorB,
            float spacing
    ) {
        public static CollidedConnectors invalid() {
            return new CollidedConnectors((byte) 0, null, (byte) 0, null, -1);
        }

        public boolean isAHead() {
            return aFlag > 0;
        }

        public boolean isBHead() {
            return bFlag > 0;
        }

        public boolean isValid() {
            return aFlag != 0 && bFlag != 0 && conductorA != null && conductorB != null && spacing >= 0;
        }
    }

    public record TrainSortResult(
            Train loco,
            Conductable locoConductor,
            Train carriages,
            Conductable carriageConductor,
            boolean isLocoHead,
            boolean shouldReverseCarriages
    ) {}

    public record TrainMergeRequest(
            Train loco,
            Train carriages,
            boolean shouldReverseCarriages,
            boolean isLocoHead,
            float spacing,
            boolean clientSide
    ) {}

    public record TrainDivideRequest(
            Train loco,
            UUID newTrainUUID,
            int carriageIndex
    ) {}

    private ConductorHelper() {}

    // --- Physics & collision ---

    public static @Nullable Pair<Float, Float> momentumExchange(
            float massA,
            float speedA,
            float massB,
            float speedB,
            float restitution
    ) {
        return TrainCollisionPhysics.momentumExchange(massA, speedA, massB, speedB, restitution);
    }

    public static @Nullable Pair<Float, Float> momentumExchange(Train trainA, Train trainB, float restitution) {
        return TrainCollisionPhysics.momentumExchange(trainA, trainB, restitution);
    }

    public static float estimateTrainMass(Train train) {
        return TrainCollisionPhysics.estimateTrainMass(train);
    }

    public static void gentlyCrash(Train train, float newSpeed) {
        TrainCollisionPhysics.gentlyCrash(train, newSpeed);
    }

    public static boolean areCouplersAligned(Vec3 posA, Vec3 dirA, Vec3 posB, Vec3 dirB) {
        return TrainCollisionPhysics.areCouplersAligned(posA, dirA, posB, dirB);
    }

    public static @Nullable Vec3 findExtremityCollisionPos(Train trainA, Train trainB, float maxDistance) {
        return TrainCollisionPhysics.findExtremityCollisionPos(trainA, trainB, maxDistance);
    }

    // --- Scanning, positioning & effects ---

    public static boolean isValidCollide(CollidedConnectors collided) {
        return collided != null && collided.isValid();
    }

    public static @Nullable CouplingDeviceSystem ensureTrainIndexed(Train train) {
        return TrainConductorScanner.ensureTrainIndexed(train);
    }

    public static @Nullable Vec3 getConductorWorldPos(Train train, Conductable conductor) {
        return TrainConductorScanner.getConductorWorldPos(train, conductor);
    }

    public static @Nullable ResourceKey<Level> getConductorDimension(Train train, Conductable conductor) {
        return TrainConductorScanner.getConductorDimension(train, conductor);
    }

    public static @Nullable Vec3 getConductorOutwardDir(Train train, Conductable conductor) {
        return TrainConductorScanner.getConductorOutwardDir(train, conductor);
    }

    public static float getConductorFlatDistSqr(
            Couple<ConductorLocation> pair,
            TrainExtensionSystem.ConductorCooldownInfo info
    ) {
        return TrainConductorScanner.getConductorFlatDistSqr(pair, info);
    }

    public static CollidedConnectors getCollidedConnector(Train trainA, Train trainB, float maxDistance) {
        return TrainConductorScanner.getCollidedConnector(trainA, trainB, maxDistance);
    }

    public static void playCouplerEffects(Train train, int carriageIndex, boolean isLeading) {
        TrainConductorScanner.playCouplerEffects(train, carriageIndex, isLeading);
    }

    // --- Consist operations ---

    public static boolean canDivideTrain(Train train, int carriageIndex, boolean isLeading) {
        return TrainConsistOperations.canDivideTrain(train, carriageIndex, isLeading);
    }

    public static boolean haveCompatibleOwners(@Nullable Train trainA, @Nullable Train trainB) {
        return TrainConsistOperations.haveCompatibleOwners(trainA, trainB);
    }

    public static TrainSortResult sortTrains(
            Train trainA,
            Conductable conductorA,
            boolean isAHead,
            Train trainB,
            Conductable conductorB,
            boolean isBHead
    ) {
        return TrainConsistOperations.sortTrains(trainA, conductorA, isAHead, trainB, conductorB, isBHead);
    }

    public static boolean mergeCouplingDevices(
            UUID locoId,
            @Nullable CouplingDeviceSystem locoData,
            @Nullable CouplingDeviceSystem attachedData,
            boolean isLocoHead,
            boolean shouldReverseCarriages
    ) {
        return TrainConsistOperations.mergeCouplingDevices(
                locoId, locoData, attachedData, isLocoHead, shouldReverseCarriages, null
        );
    }

    public static boolean mergeCouplingDevices(
            UUID locoId,
            @Nullable CouplingDeviceSystem locoData,
            @Nullable CouplingDeviceSystem attachedData,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            @Nullable List<@Nullable StructureTransform> reverseTransforms
    ) {
        return TrainConsistOperations.mergeCouplingDevices(
                locoId, locoData, attachedData, isLocoHead, shouldReverseCarriages, reverseTransforms
        );
    }

    public static @Nullable StructureTransform reverseCarriage(Carriage carriage, boolean isClientSide) {
        return TrainConsistOperations.reverseCarriage(carriage, isClientSide);
    }

    public static boolean mergeCreateTrains(
            Train loco,
            Train attached,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            float spacing
    ) {
        return TrainConsistOperations.mergeCreateTrains(loco, attached, isLocoHead, shouldReverseCarriages, spacing);
    }

    public static boolean mergeCreateTrains(
            Train loco,
            Train attached,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            float spacing,
            boolean allowCrossOwner
    ) {
        return TrainConsistOperations.mergeCreateTrains(
                loco, attached, isLocoHead, shouldReverseCarriages, spacing, allowCrossOwner
        );
    }

    public static boolean mergeCreateTrainsInManager(
            GlobalRailwayManager manager,
            UUID locoId,
            UUID attachedId,
            boolean isLocoHead,
            boolean shouldReverseCarriages,
            float spacing
    ) {
        return TrainConsistOperations.mergeCreateTrainsInManager(
                manager, locoId, attachedId, isLocoHead, shouldReverseCarriages, spacing
        );
    }

    public static @Nullable Train divideCreateTrainsInManager(
            GlobalRailwayManager manager,
            UUID trainId,
            UUID newTrainId,
            int splitIndex
    ) {
        return TrainConsistOperations.divideCreateTrainsInManager(
                manager, trainId, newTrainId, splitIndex, manager != Create.RAILWAYS
        );
    }

    public static @Nullable Train divideCreateTrainsInManager(
            GlobalRailwayManager manager,
            UUID trainId,
            UUID newTrainId,
            int splitIndex,
            boolean isClientSide
    ) {
        return TrainConsistOperations.divideCreateTrainsInManager(
                manager, trainId, newTrainId, splitIndex, isClientSide
        );
    }

    public static boolean divideCouplingDevices(
            UUID trainId,
            UUID newTrainId,
            @Nullable CouplingDeviceSystem original,
            @Nullable CouplingDeviceSystem splitTarget,
            int splitIndex
    ) {
        return TrainConsistOperations.divideCouplingDevices(
                trainId, newTrainId, original, splitTarget, splitIndex, true
        );
    }

    public static boolean divideCouplingDevices(
            UUID trainId,
            UUID newTrainId,
            @Nullable CouplingDeviceSystem original,
            @Nullable CouplingDeviceSystem splitTarget,
            int splitIndex,
            boolean registerCooldown
    ) {
        return TrainConsistOperations.divideCouplingDevices(
                trainId, newTrainId, original, splitTarget, splitIndex, registerCooldown
        );
    }
}
