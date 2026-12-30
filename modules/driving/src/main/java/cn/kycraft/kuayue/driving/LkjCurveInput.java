package cn.kycraft.kuayue.driving;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Complete immutable logical display input. Transport separately sends configuration and runtime
 * data through LkjCurveSync; this value remains complete for equality checks and local calculation.
 * Providers must replace vehicle/route values when their pure rules or upstream data change.
 */
public record LkjCurveInput(LkjCurve.Status status, Configuration configuration, Runtime runtime) {
    public static final int MAX_BANDS = 32;

    public LkjCurveInput {
        Objects.requireNonNull(status);
        if (status == LkjCurve.Status.READY) {
            Objects.requireNonNull(configuration);
            Objects.requireNonNull(runtime);
            if (runtime.includeResponse() && configuration.response() == null)
                throw new IllegalArgumentException("unsupported response function");
        } else if (configuration != null || runtime != null) {
            throw new IllegalArgumentException("unavailable curve has parameters");
        }
    }

    public static LkjCurveInput unavailable(LkjCurve.Status status) {
        return new LkjCurveInput(status, null, null);
    }

    /** Current train-to-target distance, not distance from a future sample. Passed valid targets
     * stay at zero until removed upstream. Each target carries its own evaluated grade term (m/s²).
     */
    public record TargetPoint(String id, double distanceAheadMeters, double speedKph, double gradeDeceleration, boolean gradeOverride) {
        public TargetPoint(String id, double distanceAheadMeters, double speedKph, double gradeDeceleration) {
            this(id, distanceAheadMeters, speedKph, gradeDeceleration, true);
        }
        public TargetPoint {
            LkjCurve.identifier(id);
            LkjCurve.nonnegative(distanceAheadMeters);
            LkjCurve.speed(speedKph);
            LkjCurve.finite(gradeDeceleration);
        }
    }

    /** Stable selected-mode data. Mode changes intentionally require a new initialization.
     * A known response descriptor is retained even while response distance is disabled.
     * Null response means the provider's response function is not transferable; runtime cannot
     * enable it. All registered calculators share this explicit bounded parameter contract.
     */
    public record Configuration(
            ResourceLocation calculator, String modelId, double maximumSpeedKph,
            LkjVehicleData.BrakeMode mode, LkjVehicleData.Deceleration deceleration,
            LkjVehicleData.Polynomial resistance, LkjVehicleData.SpeedReference resistanceSpeed,
            LkjVehicleData.PolynomialResponse response, LkjVehicleData.SpeedReference responseSpeed) {
        public Configuration {
            Objects.requireNonNull(calculator);
            LkjCurve.identifier(modelId);
            LkjCurve.speed(maximumSpeedKph);
            Objects.requireNonNull(mode);
            if (!(deceleration instanceof LkjVehicleData.DirectBrake direct
                    && direct.bands().size() <= MAX_BANDS)
                    && !(deceleration instanceof LkjVehicleData.FrictionBrake))
                throw new IllegalArgumentException("unsupported display braking data");
            Objects.requireNonNull(resistance);
            Objects.requireNonNull(resistanceSpeed);
            Objects.requireNonNull(responseSpeed);
        }
    }

    /** Current-context values remain dynamic; no evaluated correction or grade is frozen in init. */
    public record Runtime(double lineSpeedKph, double correction, boolean includeResponse,
                          double additionalDistanceMeters, List<TargetPoint> targets, LkjGradeProfile gradeProfile,
                          List<Double> samples) {
        public Runtime(double lineSpeedKph, double correction, boolean includeResponse,
                       double additionalDistanceMeters, List<TargetPoint> targets, LkjGradeProfile gradeProfile) {
            this(lineSpeedKph, correction, includeResponse, additionalDistanceMeters, targets, gradeProfile, List.of());
        }
        public Runtime(double lineSpeedKph, double correction, boolean includeResponse,
                       double additionalDistanceMeters, List<TargetPoint> targets) {
            this(lineSpeedKph, correction, includeResponse, additionalDistanceMeters, targets, null);
        }
        public Runtime {
            LkjCurve.speed(lineSpeedKph);
            LkjCurve.nonnegative(correction);
            LkjCurve.nonnegative(additionalDistanceMeters);
            samples = List.copyOf(samples);
            if (!samples.isEmpty()) {
                if (samples.size() != LkjCurve.POINT_COUNT || !targets.isEmpty() || gradeProfile != null)
                    throw new IllegalArgumentException("invalid sampled envelope");
                samples.forEach(LkjCurve::speed);
            }
            targets = List.copyOf(targets);
            if (gradeProfile != null && gradeProfile.segments().size() > LkjGradeProfile.MAX_SEGMENTS)
                throw new IllegalArgumentException("too many grade segments");
            if (targets.size() > LkjCurve.MAX_TARGETS) throw new IllegalArgumentException("too many targets");
            var ids = new HashSet<String>();
            for (var target : targets) {
                if (!ids.add(target.id())) throw new IllegalArgumentException("duplicate target id");
                if (!target.gradeOverride() && (gradeProfile == null
                        || gradeProfile.work(0, target.distanceAheadMeters()).isEmpty()))
                    throw new IllegalArgumentException("unknown grade coverage");
            }
        }
    }

    /** No sampling or serialization of arbitrary speed-dependent functions. */
    public static LkjCurveInput from(ResourceLocation calculator, LkjVehicleData vehicle, LkjCurve.Route route) {
        Objects.requireNonNull(calculator);
        var braking = vehicle.braking(route.brakeMode());
        if (!(braking.deceleration() instanceof LkjVehicleData.DirectBrake)
                && !(braking.deceleration() instanceof LkjVehicleData.FrictionBrake))
            return unavailable(LkjCurve.Status.DATA_UNSUPPORTED);
        if (route.context().includeResponse()
                && !(braking.responseTime() instanceof LkjVehicleData.PolynomialResponse))
            return unavailable(LkjCurve.Status.DATA_UNSUPPORTED);
        try {
            var targets = route.targets().stream().filter(LkjCurve.Target::valid)
                    .map(t -> new TargetPoint(t.id(),
                            Math.max(0, route.direction() * (t.routePositionMeters() - route.currentPositionMeters())), t.speedKph(),
                            route.gradeProfile() == null || t.gradeDecelerationOverride() != null
                                    ? t.gradeDeceleration(vehicle, route.context()) : 0,
                            route.gradeProfile() == null || t.gradeDecelerationOverride() != null))
                    .toList();
            var configuration = new Configuration(calculator, vehicle.modelId(), vehicle.maximumSpeedKph(),
                    route.brakeMode(), braking.deceleration(), vehicle.resistance(), vehicle.resistanceSpeed(),
                    braking.responseTime() instanceof LkjVehicleData.PolynomialResponse response ? response : null,
                    braking.responseSpeed());
            if (targets.size() > LkjCurve.MAX_TARGETS || route.gradeProfile() != null
                    && route.gradeProfile().segments().size() > LkjGradeProfile.MAX_SEGMENTS) {
                var samples = LkjCurve.calculate(vehicle, route).points().stream()
                        .map(LkjCurve.Point::allowedSpeedKph).toList();
                return new LkjCurveInput(LkjCurve.Status.READY, configuration,
                        new Runtime(route.lineSpeedKph(), braking.correction().applyAsDouble(route.context()),
                                route.context().includeResponse(), route.context().additionalDistanceMeters(),
                                List.of(), null, samples));
            }
            var runtime = new Runtime(route.lineSpeedKph(), braking.correction().applyAsDouble(route.context()),
                    route.context().includeResponse(), route.context().additionalDistanceMeters(), targets, route.gradeProfile());
            return new LkjCurveInput(LkjCurve.Status.READY, configuration, runtime);
        } catch (RuntimeException unsupported) {
            return unavailable(LkjCurve.Status.DATA_UNSUPPORTED);
        }
    }

    static void writeConfiguration(FriendlyByteBuf b, Configuration p) {
        b.writeResourceLocation(p.calculator());
        b.writeUtf(p.modelId(), 64);
        b.writeDouble(p.maximumSpeedKph());
        b.writeEnum(p.mode());
        if (p.deceleration() instanceof LkjVehicleData.DirectBrake direct) {
            b.writeByte(0);
            b.writeVarInt(direct.bands().size());
            for (var band : direct.bands()) {
                b.writeDouble(band.minimumStartSpeedKph());
                writePolynomial(b, band.deceleration());
            }
        } else if (p.deceleration() instanceof LkjVehicleData.FrictionBrake friction) {
            b.writeByte(1);
            b.writeDouble(friction.brakeRatio());
            writePolynomial(b, friction.meanSpeedFriction());
            writePolynomial(b, friction.startSpeedCorrection());
            b.writeDouble(friction.accelerationScaleMps2());
        } else throw new IllegalArgumentException("unsupported display braking data");
        writePolynomial(b, p.resistance());
        b.writeEnum(p.resistanceSpeed());
        b.writeBoolean(p.response() != null);
        if (p.response() != null) {
            writePolynomial(b, p.response().seconds());
            b.writeEnum(p.response().speed());
        }
        b.writeEnum(p.responseSpeed());
    }

    static Configuration readConfiguration(FriendlyByteBuf b) {
        var calculator = b.readResourceLocation();
        var model = b.readUtf(64);
        double maximum = b.readDouble();
        var mode = b.readEnum(LkjVehicleData.BrakeMode.class);
        LkjVehicleData.Deceleration deceleration;
        int kind = b.readUnsignedByte();
        if (kind == 0) {
            int count = count(b, MAX_BANDS);
            var bands = new ArrayList<LkjVehicleData.Band>(count);
            for (int i = 0; i < count; i++)
                bands.add(new LkjVehicleData.Band(b.readDouble(), readPolynomial(b)));
            deceleration = new LkjVehicleData.DirectBrake(bands);
        } else if (kind == 1) {
            deceleration = new LkjVehicleData.FrictionBrake(
                    b.readDouble(), readPolynomial(b), readPolynomial(b), b.readDouble());
        } else throw new IllegalArgumentException("unknown braking representation");
        var resistance = readPolynomial(b);
        var resistanceSpeed = b.readEnum(LkjVehicleData.SpeedReference.class);
        var response = b.readBoolean() ? new LkjVehicleData.PolynomialResponse(
                readPolynomial(b), b.readEnum(LkjVehicleData.SpeedReference.class)) : null;
        var responseSpeed = b.readEnum(LkjVehicleData.SpeedReference.class);
        return new Configuration(calculator, model, maximum, mode, deceleration, resistance,
                resistanceSpeed, response, responseSpeed);
    }

    static void writeRuntime(FriendlyByteBuf b, Runtime p) {
        b.writeDouble(p.lineSpeedKph());
        b.writeDouble(p.correction());
        b.writeBoolean(p.includeResponse());
        b.writeDouble(p.additionalDistanceMeters());
        if (!p.samples().isEmpty()) {
            b.writeVarInt(-1);
            p.samples().forEach(b::writeDouble);
            return;
        }
        b.writeVarInt(p.targets().size());
        for (var target : p.targets()) {
            b.writeUtf(target.id(), 64);
            b.writeDouble(target.distanceAheadMeters());
            b.writeDouble(target.speedKph());
            b.writeBoolean(target.gradeOverride());
            if (target.gradeOverride()) b.writeDouble(target.gradeDeceleration());
        }
        b.writeBoolean(p.gradeProfile() != null);
        if (p.gradeProfile() != null) {
            b.writeVarInt(p.gradeProfile().segments().size());
            for (var segment : p.gradeProfile().segments()) {
                b.writeDouble(segment.startMeters());
                b.writeDouble(segment.endMeters());
                b.writeDouble(segment.decelerationMps2());
            }
        }
    }

    static Runtime readRuntime(FriendlyByteBuf b) {
        double line = b.readDouble(), correction = b.readDouble();
        boolean response = b.readBoolean();
        double additional = b.readDouble();
        int count = b.readVarInt();
        if (count == -1) {
            var samples = new ArrayList<Double>(LkjCurve.POINT_COUNT);
            for (int i = 0; i < LkjCurve.POINT_COUNT; i++) samples.add(b.readDouble());
            return new Runtime(line, correction, response, additional, List.of(), null, samples);
        }
        if (count < 0 || count > LkjCurve.MAX_TARGETS) throw new IllegalArgumentException("curve input count");
        var targets = new ArrayList<TargetPoint>(count);
        for (int i = 0; i < count; i++) {
            String id = b.readUtf(64);
            double distance = b.readDouble(), speed = b.readDouble();
            boolean override = b.readBoolean();
            targets.add(new TargetPoint(id, distance, speed, override ? b.readDouble() : 0, override));
        }
        LkjGradeProfile profile = null;
        if (b.readBoolean()) {
            int segments = count(b, LkjGradeProfile.MAX_SEGMENTS);
            var values = new ArrayList<LkjGradeProfile.Segment>(segments);
            for (int i = 0; i < segments; i++)
                values.add(new LkjGradeProfile.Segment(b.readDouble(), b.readDouble(), b.readDouble()));
            profile = new LkjGradeProfile(values);
        }
        return new Runtime(line, correction, response, additional, targets, profile);
    }

    private static int count(FriendlyByteBuf b, int maximum) {
        int count = b.readVarInt();
        if (count < 0 || count > maximum) throw new IllegalArgumentException("curve input count");
        return count;
    }

    private static void writePolynomial(FriendlyByteBuf b, LkjVehicleData.Polynomial p) {
        b.writeDouble(p.constant());
        b.writeDouble(p.linear());
        b.writeDouble(p.quadratic());
    }

    private static LkjVehicleData.Polynomial readPolynomial(FriendlyByteBuf b) {
        return new LkjVehicleData.Polynomial(b.readDouble(), b.readDouble(), b.readDouble());
    }
}
