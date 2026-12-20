package cn.kycraft.kuayue.driving;

import java.util.List;
import java.util.Objects;
import java.util.function.ToDoubleFunction;

/**
 * Replaceable game vehicle/subtype data. No real vehicle calibration is supplied here.
 * All speed-dependent functions receive m/s; their acceleration results are in m/s².
 * Functions supplied by a data provider must be pure (snapshots are cached).
 */
public record LkjVehicleData(
        String modelId,
        double maximumSpeedKph,
        Braking service,
        Braking emergency,
        Polynomial resistance,
        SpeedReference resistanceSpeed,
        ToDoubleFunction<LkjCurve.Context> gradeDeceleration) {
    public LkjVehicleData {
        LkjCurve.identifier(modelId);
        LkjCurve.speed(maximumSpeedKph);
        Objects.requireNonNull(service);
        Objects.requireNonNull(emergency);
        Objects.requireNonNull(resistance);
        Objects.requireNonNull(resistanceSpeed);
        Objects.requireNonNull(gradeDeceleration);
    }

    public enum BrakeMode { SERVICE, EMERGENCY }

    public enum SpeedReference {
        START, MEAN;

        double of(double startMps, double targetMps) {
            return this == START ? startMps : (startMps + targetMps) / 2;
        }
    }

    /** Coefficients are expressed against speed in m/s, not km/h. */
    public record Polynomial(double constant, double linear, double quadratic) {
        public Polynomial {
            LkjCurve.finite(constant);
            LkjCurve.finite(linear);
            LkjCurve.finite(quadratic);
        }

        public double at(double speedMps) {
            return constant + linear * speedMps + quadratic * speedMps * speedMps;
        }
    }

    @FunctionalInterface
    public interface Deceleration {
        double metersPerSecondSquared(double startMps, double targetMps, LkjCurve.Context context);
    }

    @FunctionalInterface
    public interface ResponseTime {
        double seconds(double startMps, double targetMps, LkjCurve.Context context);
    }

    /** Explicit display-transfer form. Context-dependent providers may replace this immutable
     * polynomial when context changes. A constant polynomial represents a fixed response time.
     * Arbitrary ResponseTime lambdas remain usable on the server but cannot be transferred.
     */
    public record PolynomialResponse(Polynomial seconds, SpeedReference speed) implements ResponseTime {
        public PolynomialResponse {
            Objects.requireNonNull(seconds);
            Objects.requireNonNull(speed);
        }

        @Override
        public double seconds(double startMps, double targetMps, LkjCurve.Context context) {
            return seconds.at(speed.of(startMps, targetMps));
        }
    }

    public record Braking(
            Deceleration deceleration,
            ToDoubleFunction<LkjCurve.Context> correction,
            ResponseTime responseTime,
            SpeedReference responseSpeed) {
        public Braking {
            Objects.requireNonNull(deceleration);
            Objects.requireNonNull(correction);
            Objects.requireNonNull(responseTime);
            Objects.requireNonNull(responseSpeed);
        }
    }

    /** A boundary belongs to the band starting at that speed. */
    public record Band(double minimumStartSpeedKph, Polynomial deceleration) {
        public Band {
            LkjCurve.speed(minimumStartSpeedKph);
            Objects.requireNonNull(deceleration);
        }
    }

    /** Select once by the starting speed; do not integrate over crossed bands. */
    public record DirectBrake(List<Band> bands) implements Deceleration {
        public DirectBrake {
            bands = List.copyOf(bands);
            if (bands.isEmpty() || bands.getFirst().minimumStartSpeedKph() != 0)
                throw new IllegalArgumentException("brake bands must start at zero");
            for (int i = 1; i < bands.size(); i++)
                if (bands.get(i).minimumStartSpeedKph() <= bands.get(i - 1).minimumStartSpeedKph())
                    throw new IllegalArgumentException("brake bands must be strictly increasing");
        }

        @Override
        public double metersPerSecondSquared(double startMps, double targetMps, LkjCurve.Context context) {
            Band selected = bands.getFirst();
            for (Band band : bands) {
                if (startMps < band.minimumStartSpeedKph() / 3.6) break;
                selected = band;
            }
            return selected.deceleration().at(startMps);
        }
    }

    /** An alternative data representation feeding the same distance calculation, not a curve mode. */
    public record FrictionBrake(
            double brakeRatio,
            Polynomial meanSpeedFriction,
            Polynomial startSpeedCorrection,
            double accelerationScaleMps2) implements Deceleration {
        public FrictionBrake {
            LkjCurve.nonnegative(brakeRatio);
            LkjCurve.nonnegative(accelerationScaleMps2);
            Objects.requireNonNull(meanSpeedFriction);
            Objects.requireNonNull(startSpeedCorrection);
        }

        @Override
        public double metersPerSecondSquared(double startMps, double targetMps, LkjCurve.Context context) {
            return brakeRatio * meanSpeedFriction.at((startMps + targetMps) / 2)
                    * startSpeedCorrection.at(startMps) * accelerationScaleMps2;
        }
    }

    public Braking braking(BrakeMode mode) {
        return Objects.requireNonNull(mode) == BrakeMode.SERVICE ? service : emergency;
    }
}
