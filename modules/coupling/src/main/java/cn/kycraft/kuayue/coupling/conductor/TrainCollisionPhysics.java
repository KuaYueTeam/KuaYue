package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Pair;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Train collision physics: momentum exchange, mass estimation, coupler alignment, and extremity collision detection.
 */
public final class TrainCollisionPhysics {

    public static final float MAX_SAFE_COLLISION_SPEED = 0.3f;
    /** Couplers must face roughly opposite directions (within ~31.8 degrees of 180 degrees). */
    public static final double MAX_OPPOSING_DOT = -0.85;
    /** When separated by >0.2 blocks, each coupler must point toward the other (within ~41.4 degrees). */
    public static final double MIN_FACING_DOT = 0.75;

    private TrainCollisionPhysics() {}

    /**
     * Computes 1D elastic/inelastic momentum exchange for two colliding trains.
     *
     * @return {@code Pair.of(newSpeedA, newSpeedB)} or {@code null} if invalid mass.
     */
    public static @Nullable Pair<Float, Float> momentumExchange(
            float massA,
            float speedA,
            float massB,
            float speedB,
            float restitution
    ) {
        if (massA <= 0f || massB <= 0f) {
            return null;
        }
        float totalMass = massA + massB;
        float e = Math.max(0f, Math.min(1f, restitution));
        float newSpeedA = (massA * speedA + massB * speedB - massB * e * (speedA - speedB)) / totalMass;
        float newSpeedB = (massA * speedA + massB * speedB + massA * e * (speedA - speedB)) / totalMass;
        return Pair.of(newSpeedA, newSpeedB);
    }

    public static @Nullable Pair<Float, Float> momentumExchange(Train trainA, Train trainB, float restitution) {
        float massA = estimateTrainMass(trainA);
        float massB = estimateTrainMass(trainB);
        boolean oppositeOrientation = areTrainsOppositeFacing(trainA, trainB);
        float speedA = (float) trainA.speed;
        float speedBInAFrame = oppositeOrientation ? (float) (-trainB.speed) : (float) trainB.speed;
        Pair<Float, Float> exchanged = momentumExchange(massA, speedA, massB, speedBInAFrame, restitution);
        if (exchanged == null) {
            return null;
        }
        float finalSpeedB = oppositeOrientation ? -exchanged.getSecond() : exchanged.getSecond();
        return Pair.of(exchanged.getFirst(), finalSpeedB);
    }

    private static boolean areTrainsOppositeFacing(Train trainA, Train trainB) {
        Vec3 dirA = getTrainFacing(trainA);
        Vec3 dirB = getTrainFacing(trainB);
        if (dirA == null || dirB == null) {
            return false;
        }
        return dirA.dot(dirB) < 0.0;
    }

    private static @Nullable Vec3 getTrainFacing(Train train) {
        if (train == null || train.carriages.isEmpty()) {
            return null;
        }
        Carriage first = train.carriages.get(0);
        CarriageBogey leading = first.leadingBogey();
        if (leading == null || leading.getAnchorPosition() == null) {
            return null;
        }
        if (first.isOnTwoBogeys() && first.trailingBogey() != null && first.trailingBogey().getAnchorPosition() != null) {
            return leading.getAnchorPosition().subtract(first.trailingBogey().getAnchorPosition()).normalize();
        }
        if (leading.leading().edge != null && train.graph != null) {
            Vec3 front = leading.leading().getPosition(train.graph, leading.isUpsideDown());
            return front.subtract(leading.getAnchorPosition()).normalize();
        }
        return null;
    }

    public static float estimateTrainMass(Train train) {
        CouplingDeviceSystem device = CouplingDeviceSystem.get(train);
        if (device != null && !device.getCarriages().isEmpty()) {
            int totalBlocks = 0;
            for (CarriageAdditionalData carriage : device.getCarriages()) {
                totalBlocks += Math.max(1, carriage.blockCount);
            }
            if (totalBlocks > 0) {
                return totalBlocks;
            }
        }
        return Math.max(1, train.carriages.size()) * 100f;
    }

    public static void gentlyCrash(Train train, float newSpeed) {
        train.speed = newSpeed;
        train.targetSpeed = 0;
        train.derailed = false;
    }

    /**
     * Checks that two couplers are facing each other along the track rather than converging
     * in the same direction or grazing side-by-side (e.g., at a Y-switch / converging turnout).
     */
    public static boolean areCouplersAligned(Vec3 posA, Vec3 dirA, Vec3 posB, Vec3 dirB) {
        if (posA == null || dirA == null || posB == null || dirB == null) {
            return false;
        }
        if (dirA.lengthSqr() < 1e-6 || dirB.lengthSqr() < 1e-6) {
            return false;
        }
        Vec3 normA = dirA.normalize();
        Vec3 normB = dirB.normalize();
        if (normA.dot(normB) > MAX_OPPOSING_DOT) {
            return false;
        }
        Vec3 toB = posB.subtract(posA);
        if (toB.lengthSqr() > 0.04) {
            Vec3 u = toB.normalize();
            if (normA.dot(u) < MIN_FACING_DOT || normB.dot(u) > -MIN_FACING_DOT) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks whether the outermost leading/trailing blocks of two trains are colliding within {@code maxDistance}.
     *
     * @return the midpoint world position of the colliding extremities, or {@code null} if not colliding.
     */
    public static @Nullable Vec3 findExtremityCollisionPos(Train trainA, Train trainB, float maxDistance) {
        CouplingDeviceSystem dataA = CouplingDeviceSystem.get(trainA);
        CouplingDeviceSystem dataB = CouplingDeviceSystem.get(trainB);
        if (dataA == null || dataB == null
                || dataA.getCarriages().isEmpty() || dataB.getCarriages().isEmpty()) {
            return null;
        }
        List<Pair<Vec3, ResourceKey<Level>>> endsA = getTrainExtremityWorldPositions(trainA, dataA);
        List<Pair<Vec3, ResourceKey<Level>>> endsB = getTrainExtremityWorldPositions(trainB, dataB);
        double maxDistSqr = (double) maxDistance * maxDistance;

        for (Pair<Vec3, ResourceKey<Level>> ea : endsA) {
            for (Pair<Vec3, ResourceKey<Level>> eb : endsB) {
                if (!ea.getSecond().equals(eb.getSecond())) {
                    continue;
                }
                if (ea.getFirst().distanceToSqr(eb.getFirst()) <= maxDistSqr) {
                    return ea.getFirst().add(eb.getFirst()).scale(0.5);
                }
            }
        }
        return null;
    }

    private static List<Pair<Vec3, ResourceKey<Level>>> getTrainExtremityWorldPositions(
            Train train,
            CouplingDeviceSystem data
    ) {
        List<Pair<Vec3, ResourceKey<Level>>> result = new ArrayList<>(2);
        if (!train.carriages.isEmpty() && !data.getCarriages().isEmpty()) {
            Carriage firstCarriage = train.carriages.get(0);
            CarriageContraptionEntity firstEntity = firstCarriage.anyAvailableEntity();
            if (firstEntity != null) {
                result.add(Pair.of(
                        firstEntity.toGlobalVector(
                                Vec3.atCenterOf(data.getCarriages().get(0).leadingExtremityPos), 1.0f
                        ),
                        firstEntity.level().dimension()
                ));
            }
            int lastIdx = Math.min(train.carriages.size(), data.getCarriages().size()) - 1;
            Carriage lastCarriage = train.carriages.get(lastIdx);
            CarriageContraptionEntity lastEntity = lastCarriage.anyAvailableEntity();
            if (lastEntity != null) {
                result.add(Pair.of(
                        lastEntity.toGlobalVector(
                                Vec3.atCenterOf(data.getCarriages().get(lastIdx).trailingExtremityPos), 1.0f
                        ),
                        lastEntity.level().dimension()
                ));
            }
        }
        return result;
    }
}
