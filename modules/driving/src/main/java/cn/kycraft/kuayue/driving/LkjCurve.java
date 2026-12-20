package cn.kycraft.kuayue.driving;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.ToDoubleFunction;

/** Independent implementation of CURVE-BEHAVIOR-SPEC.md for the game's display only. */
public final class LkjCurve {
    // Game display resolution/bounds, not equipment constants.
    public static final int MAX_TARGETS = 64, POINT_COUNT = 129;
    public static final double MAX_SPEED_KPH = 1000;

    private LkjCurve() {}

    /** Positive grade is uphill; the vehicle provider decides its acceleration contribution. */
    public record Context(
            int carCount,
            double massTonnes,
            double brakeFraction,
            double uphillGradePermille,
            boolean includeResponse,
            double additionalDistanceMeters) {
        public Context {
            if (carCount < 0) throw new IllegalArgumentException("car count");
            nonnegative(massTonnes);
            nonnegative(brakeFraction);
            if (brakeFraction > 1) throw new IllegalArgumentException("brake fraction");
            finite(uphillGradePermille);
            nonnegative(additionalDistanceMeters);
        }
    }

    /**
     * Positions use a fixed route axis; Route.direction selects the direction of travel. Validity is upstream's
     * decision. A still-valid target holds its speed at and beyond its position until removed.
     */
    public record Target(String id, double routePositionMeters, double speedKph, boolean valid,
                         ToDoubleFunction<Context> gradeDecelerationOverride) {
        public Target(String id, double routePositionMeters, double speedKph, boolean valid) {
            this(id, routePositionMeters, speedKph, valid, null);
        }

        /** Pure upstream rule for this target's grade contribution in m/s². Null uses the
         * vehicle's current-context rule. No route grade aggregation is inferred here.
         */
        public double gradeDeceleration(LkjVehicleData vehicle, Context context) {
            return (gradeDecelerationOverride == null ? vehicle.gradeDeceleration()
                    : gradeDecelerationOverride).applyAsDouble(context);
        }

        public Target {
            identifier(id);
            finite(routePositionMeters);
            speed(speedKph);
        }
    }

    public record Route(
            double currentPositionMeters,
            double lineSpeedKph,
            List<Target> targets,
            LkjVehicleData.BrakeMode brakeMode,
            Context context, int direction, LkjGradeProfile gradeProfile) {
        public Route(double currentPositionMeters, double lineSpeedKph, List<Target> targets,
                     LkjVehicleData.BrakeMode brakeMode, Context context) {
            this(currentPositionMeters, lineSpeedKph, targets, brakeMode, context, 1, null);
        }
        public Route {
            if (direction != 1 && direction != -1) throw new IllegalArgumentException("route direction");
            finite(currentPositionMeters);
            speed(lineSpeedKph);
            targets = List.copyOf(targets);
            if (targets.size() > MAX_TARGETS) throw new IllegalArgumentException("too many targets");
            var ids = new HashSet<String>();
            for (Target target : targets)
                if (!ids.add(target.id())) throw new IllegalArgumentException("duplicate target id");
            Objects.requireNonNull(brakeMode);
            Objects.requireNonNull(context);
        }
    }

    public enum Source { VEHICLE, LINE, TARGET }
    public enum Status { DISCONNECTED, VEHICLE_UNCONFIGURED, ROUTE_UNAVAILABLE, READY, DATA_UNSUPPORTED, CALCULATOR_UNAVAILABLE, CONFIGURATION_UNAVAILABLE, GRADE_UNAVAILABLE, GRADE_UNSUPPORTED }

    public record Point(
            double distanceAheadMeters,
            double allowedSpeedKph,
            Source source,
            String sourceId,
            double targetDistanceMeters) {
        public Point {
            nonnegative(distanceAheadMeters);
            speed(allowedSpeedKph);
            Objects.requireNonNull(source);
            identifier(sourceId);
            nonnegative(targetDistanceMeters);
        }
    }

    public record View(Status status, List<Point> points) {
        public View {
            Objects.requireNonNull(status);
            points = List.copyOf(points);
            if (status == Status.READY ? points.size() != POINT_COUNT : !points.isEmpty())
                throw new IllegalArgumentException("curve point count");
            for (int i = 0; i < points.size(); i++)
                if (points.get(i).distanceAheadMeters() != LkjConfig.previewDistanceMeters() * i / (POINT_COUNT - 1))
                    throw new IllegalArgumentException("curve position grid");
        }

        public static View unavailable(Status status) {
            return new View(status, List.of());
        }
    }

    public static double requiredDistanceMeters(
            LkjVehicleData vehicle, LkjVehicleData.BrakeMode mode,
            Context context, double startSpeedKph, double targetSpeedKph) {
        return requiredDistanceMeters(vehicle, mode, context, startSpeedKph, targetSpeedKph,
                vehicle.gradeDeceleration().applyAsDouble(context));
    }

    private static double requiredDistanceMeters(
            LkjVehicleData vehicle, LkjVehicleData.BrakeMode mode, Context context,
            double startSpeedKph, double targetSpeedKph, double gradeDeceleration) {
        Objects.requireNonNull(vehicle);
        Objects.requireNonNull(context);
        var braking = vehicle.braking(mode);
        speed(startSpeedKph);
        speed(targetSpeedKph);
        if (startSpeedKph <= targetSpeedKph) return 0;
        double start = startSpeedKph / 3.6, target = targetSpeedKph / 3.6;
        double brake = braking.deceleration().metersPerSecondSquared(start, target, context);
        double correction = braking.correction().applyAsDouble(context);
        double resistance = vehicle.resistance().at(vehicle.resistanceSpeed().of(start, target));
        double effective = brake * correction + resistance + gradeDeceleration;
        if (!Double.isFinite(brake) || brake < 0 || !Double.isFinite(correction) || correction < 0
                || !Double.isFinite(resistance) || resistance < 0 || !Double.isFinite(effective) || effective <= 0)
            return Double.POSITIVE_INFINITY;
        double responseDistance = 0;
        if (context.includeResponse()) {
            double seconds = braking.responseTime().seconds(start, target, context);
            if (!Double.isFinite(seconds) || seconds < 0) return Double.POSITIVE_INFINITY;
            responseDistance = braking.responseSpeed().of(start, target) * seconds;
        }
        double distance = (start * start - target * target) / (2 * effective)
                + responseDistance + context.additionalDistanceMeters();
        return Double.isFinite(distance) ? distance : Double.POSITIVE_INFINITY;
    }

    /** Descending search also works with discontinuities/nonmonotonic starting-speed bands. */
    public static double allowedSpeedKph(
            LkjVehicleData vehicle, LkjVehicleData.BrakeMode mode, Context context,
            double targetSpeedKph, double remainingMeters, double upperSpeedKph) {
        return allowedSpeedKph(vehicle, mode, context, targetSpeedKph, remainingMeters,
                upperSpeedKph, vehicle.gradeDeceleration().applyAsDouble(context));
    }

    private static double allowedSpeedKph(
            LkjVehicleData vehicle, LkjVehicleData.BrakeMode mode, Context context,
            double targetSpeedKph, double remainingMeters, double upperSpeedKph, double gradeDeceleration) {
        speed(targetSpeedKph);
        speed(upperSpeedKph);
        nonnegative(remainingMeters);
        double upper = Math.min(upperSpeedKph, vehicle.maximumSpeedKph());
        if (upper <= targetSpeedKph) return upper;
        if (requiredDistanceMeters(vehicle, mode, context, upper, targetSpeedKph, gradeDeceleration) <= remainingMeters)
            return upper;
        // Check the exact cap first, then integer km/h candidates, then the exact target.
        for (double candidate = Math.ceil(upper) - 1; candidate > targetSpeedKph; candidate--)
            if (requiredDistanceMeters(vehicle, mode, context, candidate, targetSpeedKph, gradeDeceleration) <= remainingMeters)
                return candidate;
        return targetSpeedKph;
    }

    /** Interval work model: braking/resistance acts over D-R, grade over the entire D.
     * R retains the game's candidate-speed response/additional-distance model; this is not a
     * simulation of time-varying response speed. In particular, downhill during R is not omitted.
     */
    static double intervalSpeedKph(LkjVehicleData vehicle, LkjVehicleData.BrakeMode mode, Context context,
                                  double targetKph, double distance, double upperKph, double gradeWork) {
        double upper = Math.min(upperKph, vehicle.maximumSpeedKph());
        if (upper <= targetKph) return upper;
        if (intervalFeasible(vehicle, mode, context, upper, targetKph, distance, gradeWork)) return upper;
        for (double candidate = Math.ceil(upper) - 1; candidate > targetKph; candidate--)
            if (intervalFeasible(vehicle, mode, context, candidate, targetKph, distance, gradeWork)) return candidate;
        return targetKph;
    }

    private static boolean intervalFeasible(LkjVehicleData vehicle, LkjVehicleData.BrakeMode mode,
            Context context, double startKph, double targetKph, double distance, double gradeWork) {
        var braking = vehicle.braking(mode);
        double start = startKph / 3.6, target = targetKph / 3.6;
        double brake = braking.deceleration().metersPerSecondSquared(start, target, context);
        double correction = braking.correction().applyAsDouble(context);
        double resistance = vehicle.resistance().at(vehicle.resistanceSpeed().of(start, target));
        if (!Double.isFinite(brake) || brake < 0 || !Double.isFinite(correction) || correction < 0
                || !Double.isFinite(resistance) || resistance < 0) return false;
        double reserve = context.additionalDistanceMeters();
        if (context.includeResponse()) {
            double seconds = braking.responseTime().seconds(start, target, context);
            if (!Double.isFinite(seconds) || seconds < 0) return false;
            reserve += braking.responseSpeed().of(start, target) * seconds;
        }
        double available = (brake * correction + resistance) * (distance - reserve) + gradeWork;
        return Double.isFinite(reserve) && reserve <= distance && Double.isFinite(available)
                && (start * start - target * target) / 2 <= available;
    }

    public static Point at(LkjVehicleData vehicle, Route route, double distanceAheadMeters) {
        return at(vehicle, route, distanceAheadMeters, null);
    }

    private static Point at(LkjVehicleData vehicle, Route route, double distanceAheadMeters, double[] targetCaps) {
        nonnegative(distanceAheadMeters);
        double sharedCap = Math.min(vehicle.maximumSpeedKph(), route.lineSpeedKph());
        double limit = sharedCap;
        Source source = vehicle.maximumSpeedKph() <= route.lineSpeedKph() ? Source.VEHICLE : Source.LINE;
        String id = source == Source.VEHICLE ? vehicle.modelId() : "line";
        double targetDistance = 0;
        for (int index = 0; index < route.targets().size(); index++) {
            Target target = route.targets().get(index);
            if (!target.valid()) continue;
            double targetAhead = route.direction() * (target.routePositionMeters() - route.currentPositionMeters());
            double remaining = Math.max(0, targetAhead - distanceAheadMeters);
            // Each target has its own search bound. Never reuse the envelope's minimum as
            // another target's cap: distances need not be monotonic across speed bands.
            double candidate;
            if (route.gradeProfile() != null) {
                double work = target.gradeDecelerationOverride() != null
                        ? target.gradeDeceleration(vehicle, route.context()) * remaining
                        : route.gradeProfile().work(distanceAheadMeters, Math.max(distanceAheadMeters, targetAhead)).orElseThrow();
                candidate = intervalSpeedKph(vehicle, route.brakeMode(), route.context(), target.speedKph(),
                        remaining, sharedCap, work);
            } else {
                candidate = allowedSpeedKph(vehicle, route.brakeMode(), route.context(),
                        target.speedKph(), remaining, targetCaps == null ? sharedCap : targetCaps[index],
                        target.gradeDeceleration(vehicle, route.context()));
            }
            if (targetCaps != null) targetCaps[index] = candidate;
            if (candidate < limit || candidate == limit && source == Source.TARGET && target.id().compareTo(id) < 0) {
                limit = candidate;
                source = Source.TARGET;
                id = target.id();
                targetDistance = remaining;
            }
        }
        return new Point(distanceAheadMeters, limit, source, id, targetDistance);
    }

    public static View calculate(LkjVehicleData vehicle, Route route) {
        var points = new ArrayList<Point>(POINT_COUNT);
        var targetCaps = route.gradeProfile() == null ? new double[route.targets().size()] : null;
        if (targetCaps != null) Arrays.fill(targetCaps, Math.min(vehicle.maximumSpeedKph(), route.lineSpeedKph()));
        // Only legacy constant-grade inputs can reuse the decreasing search cap. Interval grade
        // work changes with position; a formerly rejected speed can become feasible later.
        for (int i = 0; i < POINT_COUNT; i++)
            points.add(at(vehicle, route, LkjConfig.previewDistanceMeters() * i / (POINT_COUNT - 1), targetCaps));
        return new View(Status.READY, points);
    }

    static void finite(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("non-finite value");
    }

    static void nonnegative(double value) {
        finite(value);
        if (value < 0) throw new IllegalArgumentException("negative value");
    }

    static void speed(double value) {
        nonnegative(value);
        if (value > MAX_SPEED_KPH) throw new IllegalArgumentException("game speed bound");
    }

    static void identifier(String value) {
        if (value == null || value.isBlank() || value.length() > 64)
            throw new IllegalArgumentException("curve source identifier");
    }
}
