package cn.kycraft.kuayue.driving;

import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Local display calculators. Register pure, deterministic implementations during mod setup.
 * IDs must change when semantics change; all implementations share LkjCurveInput's wire schema.
 * Registration never grants authority to change server-side controls or vehicle data.
 */
public final class LkjCurveCalculators {
    public static final ResourceLocation DEFAULT = ResourceLocation.parse("kuayue:braking_envelope_v2");
    private static final Map<ResourceLocation, Calculator> CALCULATORS = new HashMap<>();
    private static long revision;

    static {
        register(DEFAULT, LkjCurveCalculators::envelope);
    }

    private LkjCurveCalculators() {}

    @FunctionalInterface
    public interface Calculator {
        LkjCurve.View calculate(LkjCurveInput.Configuration configuration, LkjCurveInput.Runtime runtime);
    }

    public static synchronized void register(ResourceLocation id, Calculator calculator) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(calculator);
        if (CALCULATORS.putIfAbsent(id, calculator) != null)
            throw new IllegalArgumentException("duplicate curve calculator: " + id);
        revision++;
    }

    private static LkjCurve.View envelope(LkjCurveInput.Configuration p, LkjCurveInput.Runtime runtime) {
        if (!runtime.samples().isEmpty()) {
            var points = new java.util.ArrayList<LkjCurve.Point>(LkjCurve.POINT_COUNT);
            for (int i = 0; i < LkjCurve.POINT_COUNT; i++)
                points.add(new LkjCurve.Point(LkjConfig.previewDistanceMeters() * i / (LkjCurve.POINT_COUNT - 1),
                        runtime.samples().get(i), LkjCurve.Source.LINE, "envelope", 0));
            return new LkjCurve.View(LkjCurve.Status.READY, points);
        }
        // Context-only rules were resolved on the server, independently for every target.
        var braking = new LkjVehicleData.Braking(p.deceleration(), c -> runtime.correction(),
                p.response() == null ? (s, t, c) -> 0 : p.response(), p.responseSpeed());
        var vehicle = new LkjVehicleData(p.modelId(), p.maximumSpeedKph(), braking, braking,
                p.resistance(), p.resistanceSpeed(), c -> 0);
        var context = new LkjCurve.Context(0, 0, 0, 0, runtime.includeResponse(), runtime.additionalDistanceMeters());
        var targets = runtime.targets().stream().map(t -> new LkjCurve.Target(
                t.id(), t.distanceAheadMeters(), t.speedKph(), true, t.gradeOverride() ? c -> t.gradeDeceleration() : null)).toList();
        return LkjCurve.calculate(vehicle, new LkjCurve.Route(0, runtime.lineSpeedKph(), targets,
                p.mode(), context, 1, runtime.gradeProfile()));
    }

    /** One-entry cache owned by the client display, independent of changing speed/UI snapshots.
     * Unavailable input replaces any earlier curve. Late calculator registration invalidates it.
     */
    public static final class Cache {
        private LkjCurveInput previous;
        private long previousRevision = -1;
        private LkjCurve.View cached;
        private double previousPreview;

        public LkjCurve.View view(LkjCurveInput input) {
            Objects.requireNonNull(input);
            Calculator calculator;
            long currentRevision;
            synchronized (LkjCurveCalculators.class) {
                currentRevision = revision;
                calculator = input.configuration() == null ? null : CALCULATORS.get(input.configuration().calculator());
            }
            if (cached != null && currentRevision == previousRevision && input.equals(previous)
                    && previousPreview == LkjConfig.previewDistanceMeters()) return cached;
            previousPreview = LkjConfig.previewDistanceMeters();
            previous = input;
            previousRevision = currentRevision;
            if (input.status() != LkjCurve.Status.READY)
                return cached = LkjCurve.View.unavailable(input.status());
            if (calculator == null)
                return cached = LkjCurve.View.unavailable(LkjCurve.Status.CALCULATOR_UNAVAILABLE);
            try {
                return cached = Objects.requireNonNull(calculator.calculate(input.configuration(), input.runtime()));
            } catch (RuntimeException failure) {
                return cached = LkjCurve.View.unavailable(LkjCurve.Status.DATA_UNSUPPORTED);
            }
        }
    }
}
