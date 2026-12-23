package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.MonitorOutput;

/** One controller per physical host. All thresholds and speeds in km/h. */
final class LkjBrakeControl {
    enum Stage {
        CLEAR,
        UNLOAD,
        SERVICE,
        EMERGENCY
    }

    private static final MonitorOutput UNLOAD = new MonitorOutput(true, 0, false);
    private static final MonitorOutput SERVICE = new MonitorOutput(true, 1, false);
    private static final MonitorOutput EMERGENCY = new MonitorOutput(true, 1, true, true);

    record Limits(double unload, double service, double emergency, double release) {
        static Limits fixed(double red, double emergencyMargin) {
            return new Limits(
                    Math.max(0, red - 2),
                    red,
                    red == 0 ? 0 : red + emergencyMargin,
                    Math.max(0, red - 5));
        }

        static Limits curve(LkjCurveState state, LkjCurve.Point point, boolean special) {
            double red = point.allowedSpeedKph();
            if (LkjSpeedRestriction.platform(point) || red == 0) return fixed(red, special ? 2 : 3);
            var target =
                    state.route.targets().stream()
                            .filter(t -> t.valid() && t.id().equals(point.sourceId()))
                            .findFirst()
                            .orElseThrow();
            // The red line already includes the service control threshold. Never add
            // speed to a stop target. For the shared game brake model only the moving
            // threshold has a margin, not the end of the curve.
            return new Limits(
                    Math.max(0, red - 1), red, state.emergencySpeedKph(red), target.speedKph());
        }
    }

    private Stage stage = Stage.CLEAR;
    private double releaseSpeed;
    private boolean releaseAllowed;

    Stage stage() {
        return stage;
    }

    double releaseSpeed() {
        return releaseSpeed;
    }

    boolean releaseAllowed() {
        return releaseAllowed;
    }

    void restore(Stage stage, double releaseSpeed) {
        this.stage = stage;
        this.releaseSpeed = releaseSpeed;
        // Permission depends on the current sample, never on a saved button light.
        releaseAllowed = false;
    }

    void update(double speed, Limits limits, boolean immediateStop) {
        boolean stopped = speed <= LkjMonitorHost.STOP_THRESHOLD * 3.6;
        releaseAllowed = false;
        if (stage == Stage.EMERGENCY
                || (!stopped && (immediateStop || speed >= limits.emergency))) {
            stage = stopped ? Stage.CLEAR : Stage.EMERGENCY;
            releaseSpeed = 0;
            return;
        }
        if (!stopped && speed >= limits.service) {
            releaseSpeed =
                    stage == Stage.SERVICE
                            ? Math.min(releaseSpeed, limits.release)
                            : limits.release;
            stage = Stage.SERVICE;
        }
        if (stage == Stage.SERVICE) {
            // A signal clearing or a direction change does not release an applied brake.
            releaseAllowed =
                    stopped
                            || speed <= releaseSpeed
                                    && speed <= limits.release
                                    && speed <= limits.service - 3;
            return;
        }
        if (stopped || speed <= limits.service - 3) stage = Stage.CLEAR;
        else if (speed >= limits.unload) stage = Stage.UNLOAD;
    }

    boolean release() {
        if (!releaseAllowed || stage != Stage.SERVICE) return false;
        restore(Stage.CLEAR, 0);
        return true;
    }

    MonitorOutput output() {
        return switch (stage) {
            case CLEAR -> LkjMonitorHost.CLEAR;
            case UNLOAD -> UNLOAD;
            case SERVICE -> SERVICE;
            case EMERGENCY -> EMERGENCY;
        };
    }
}
