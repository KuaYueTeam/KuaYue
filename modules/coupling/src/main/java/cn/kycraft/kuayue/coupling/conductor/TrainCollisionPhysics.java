package cn.kycraft.kuayue.coupling.conductor;

import cn.kycraft.kuayue.coupling.CarriageAdditionalData;
import cn.kycraft.kuayue.coupling.device.CouplingDeviceSystem;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageBogey;
import com.simibubi.create.content.trains.entity.Train;
import net.createmod.catnip.data.Pair;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Train collision physics: momentum exchange, relative closing speed, mass estimation,
 * coupler alignment, and extremity collision detection.
 */
public final class TrainCollisionPhysics {

    public static final float MAX_SAFE_COLLISION_SPEED = 0.3f;
    /** Couplers must face roughly opposite directions (within ~31.8 degrees of 180 degrees). */
    public static final double MAX_OPPOSING_DOT = -0.85;
    /** When separated by >0.2 blocks, each coupler must point toward the other (within ~41.4 degrees). */
    public static final double MIN_FACING_DOT = 0.75;

    /**
     * Result of an outermost-extremity collision check between two trains.
     *
     * @param pos     midpoint world position of the colliding extremities
     * @param isAHead whether train A's leading end was involved ({@code false} = trailing end)
     * @param isBHead whether train B's leading end was involved ({@code false} = trailing end)
     */
    public record ExtremityCollision(Vec3 pos, boolean isAHead, boolean isBHead) {}

    private TrainCollisionPhysics() {}

    /**
     * Computes the signed closing speed at a meeting coupler or extremity interface along the track.
     *
     * <p>Positive values mean the two trains are approaching each other; zero means stationary
     * relative to each other; negative values mean they are moving apart.
     *
     * @param speedA  signed speed of train A ({@code > 0} moves toward train A's leading end)
     * @param isAHead {@code true} if train A's leading end meets train B, {@code false} for trailing end
     * @param speedB  signed speed of train B ({@code > 0} moves toward train B's leading end)
     * @param isBHead {@code true} if train B's leading end meets train A, {@code false} for trailing end
     * @return signed relative closing speed in blocks per tick
     */
    public static double closingSpeed(double speedA, boolean isAHead, double speedB, boolean isBHead) {
        double outwardA = isAHead ? speedA : -speedA;
        double outwardB = isBHead ? speedB : -speedB;
        return outwardA + outwardB;
    }

    /**
     * Computes the signed relative closing speed along the vector from {@code posA} to {@code posB}.
     * Positive values mean approaching; negative values mean separating.
     */
    public static double closingSpeed(Vec3 posA, Vec3 velA, Vec3 posB, Vec3 velB) {
        if (posA == null || velA == null || posB == null || velB == null) {
            return Double.NaN;
        }
        Vec3 relVel = velA.subtract(velB);
        Vec3 delta = posB.subtract(posA);
        if (delta.lengthSqr() > 1e-6) {
            return relVel.dot(delta.normalize());
        }
        return relVel.length();
    }

    /**
     * Computes the signed relative closing speed between two colliding trains using their world
     * velocities projected onto the body-to-body direction vector, avoiding false high-speed
     * classifications for same-direction overtakes while properly summing opposing speeds.
     */
    public static double relativeCollisionSpeed(Train trainA, Train trainB) {
        if (trainA == null || trainB == null) {
            return 0.0;
        }
        Vec3 facingA = getTrainFacing(trainA);
        Vec3 facingB = getTrainFacing(trainB);
        if (facingA != null && facingB != null) {
            Vec3 velA = facingA.scale(trainA.speed);
            Vec3 velB = facingB.scale(trainB.speed);
            Vec3 centerA = getTrainCenter(trainA);
            Vec3 centerB = getTrainCenter(trainB);
            if (centerA != null && centerB != null) {
                double projected = closingSpeed(centerA, velA, centerB, velB);
                if (Double.isFinite(projected)) {
                    return projected;
                }
            }
            return velA.subtract(velB).length();
        }
        return Math.abs(trainA.speed) + Math.abs(trainB.speed);
    }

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
            Vec3 diff = leading.getAnchorPosition().subtract(first.trailingBogey().getAnchorPosition());
            if (diff.lengthSqr() > 1e-6) {
                return diff.normalize();
            }
        }
        if (leading.leading() != null && leading.leading().edge != null && train.graph != null) {
            Vec3 front = leading.leading().getPosition(train.graph, leading.isUpsideDown());
            Vec3 diff = front.subtract(leading.getAnchorPosition());
            if (diff.lengthSqr() > 1e-6) {
                return diff.normalize();
            }
        }
        return null;
    }

    private static @Nullable Vec3 getTrainCenter(Train train) {
        if (train == null || train.carriages.isEmpty()) {
            return null;
        }
        double sumX = 0.0;
        double sumY = 0.0;
        double sumZ = 0.0;
        int count = 0;
        for (Carriage carriage : train.carriages) {
            CarriageBogey leading = carriage.leadingBogey();
            if (leading != null && leading.getAnchorPosition() != null) {
                Vec3 p = leading.getAnchorPosition();
                sumX += p.x;
                sumY += p.y;
                sumZ += p.z;
                count++;
            }
            if (carriage.isOnTwoBogeys() && carriage.trailingBogey() != null
                    && carriage.trailingBogey().getAnchorPosition() != null) {
                Vec3 p = carriage.trailingBogey().getAnchorPosition();
                sumX += p.x;
                sumY += p.y;
                sumZ += p.z;
                count++;
            }
        }
        if (count == 0) {
            return null;
        }
        return new Vec3(sumX / count, sumY / count, sumZ / count);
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

    /** The supplied positions are knuckle tips, not centres of the hosting blocks.
     * Keep enough longitudinal tolerance for a low-speed approach between ticks. */
    public static boolean knucklesMeet(Vec3 a, Vec3 facingA, Vec3 b, Vec3 facingB) {
        if (facingA.dot(facingB) > MAX_OPPOSING_DOT) return false;
        var axis = facingA.subtract(facingB).normalize();
        var delta = b.subtract(a);
        double gap = delta.dot(axis);
        return Math.abs(gap) <= .25 && delta.subtract(axis.scale(gap)).lengthSqr() <= .25 * .25;
    }

    /**
     * Checks whether the outermost leading/trailing blocks of two trains are colliding within {@code maxDistance}.
     *
     * @return the midpoint world position of the colliding extremities, or {@code null} if not colliding.
     */
    public static @Nullable Vec3 findExtremityCollisionPos(Train trainA, Train trainB, float maxDistance) {
        ExtremityCollision hit = findExtremityCollision(trainA, trainB, maxDistance);
        return hit != null ? hit.pos() : null;
    }

    /**
     * Checks whether the outermost leading/trailing blocks of two trains are colliding within {@code maxDistance},
     * returning the midpoint position and which end of each train made contact.
     */
    public static @Nullable ExtremityCollision findExtremityCollision(Train trainA, Train trainB, float maxDistance) {
        CouplingDeviceSystem dataA = CouplingDeviceSystem.get(trainA);
        CouplingDeviceSystem dataB = CouplingDeviceSystem.get(trainB);
        if (dataA == null || dataB == null
                || dataA.getCarriages().isEmpty() || dataB.getCarriages().isEmpty()) {
            return null;
        }
        var endsA = getTrainExtremityWorldPositions(trainA, dataA);
        var endsB = getTrainExtremityWorldPositions(trainB, dataB);
        for (var a : endsA) {
            for (var b : endsB) {
                if (!a.dimension.equals(b.dimension)) continue;
                if (a.center.distanceToSqr(b.center) > maxDistance * maxDistance) continue;
                // A recessed pair (e.g. DF5) may be within the generic block test while
                // its two knuckles are still apart. Do not bounce it away before contact.
                if (Double.isFinite(TrainConductorScanner.hookReach(trainA, dataA, a.hook))
                        && Double.isFinite(TrainConductorScanner.hookReach(trainB, dataB, b.hook))) {
                    var tipA = TrainConductorScanner.getConductorWorldPos(trainA, a.hook);
                    var tipB = TrainConductorScanner.getConductorWorldPos(trainB, b.hook);
                    if (tipA != null && tipB != null && tipA.distanceToSqr(tipB) > .25 * .25
                            && areCouplersAligned(tipA, TrainConductorScanner.getConductorOutwardDir(trainA, a.hook),
                                    tipB, TrainConductorScanner.getConductorOutwardDir(trainB, b.hook))) continue;
                }
                return new ExtremityCollision(a.center.lerp(b.center, .5), a.leading, b.leading);
            }
        }
        return null;
    }

    private record Extremity(Vec3 center, ResourceKey<Level> dimension, @Nullable Conductable hook, boolean leading) {}

    private static List<Extremity> getTrainExtremityWorldPositions(Train train, CouplingDeviceSystem data) {
        List<Extremity> result = new ArrayList<>(2);
        int last = Math.min(train.carriages.size(), data.getCarriages().size()) - 1;
        if (last < 0) return result;
        for (boolean leading : new boolean[]{true, false}) {
            int index = leading ? 0 : last;
            var entity = train.carriages.get(index).anyAvailableEntity();
            if (entity == null) continue;
            var car = data.getCarriages().get(index);
            var center = leading ? car.leadingExtremityPos : car.trailingExtremityPos;
            var hook = leading ? car.getFirstConductor() : car.getSecondConductor();
            result.add(new Extremity(entity.toGlobalVector(Vec3.atCenterOf(center), 1),
                    entity.level().dimension(), hook, leading));
        }
        return result;
    }
}
