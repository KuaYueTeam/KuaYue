package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Calculates the current section exit only. All distances are on the installed journey. */
final class LkjSignalControl {
    private LkjCurve.Target stepOrder;

    record Restriction(LkjCurve.Target target, double end) {
        Restriction {
            if (!Double.isFinite(end) || end < target.routePositionMeters())
                throw new IllegalArgumentException("Invalid restriction end");
        }
    }

    // Persist orders, never the live lamp. An approach becomes an occupied restriction
    // on the first sample at or beyond the signal, including the first tick after loading.
    List<Restriction> held() {
        var orders = new ArrayList<>(occupied);
        if (approach != null) orders.add(approach);
        if (stepOrder != null) orders.add(new Restriction(stepOrder, stepOrder.routePositionMeters()));
        return orders;
    }

    void restore(List<Restriction> orders, double head) {
        reset();
        for (var order : orders) {
            if (order.target.id().startsWith("cab/step/")) stepOrder = order.target;
            else if (head >= order.target.routePositionMeters()) occupied.add(order);
            else approach = order;
        }
    }

    private Restriction approach;
    private final List<Restriction> occupied = new ArrayList<>();

    void reset() {
        stepOrder = null;
        approach = null;
        occupied.clear();
    }

    List<LkjCurve.Target> targets(
            LkjCabSignal code,
            LkjRuntime runtime,
            LkjVehicleData vehicle,
            LkjCurve.Context context,
            TrainGradeModel model) {
        // The carrier may change as the leading axle crosses the signal. The tail has not
        // cleared the turnout yet. Retain only previously entered restrictions under the train.
        double head = runtime.position();
        if (approach != null && head >= approach.target.routePositionMeters()) {
            occupied.add(approach);
            approach = null;
        }
        occupied.removeIf(
                r -> head - runtime.trainLength() > r.end || head < r.target.routePositionMeters());
        LkjCurve.Target underTrain =
                occupied.stream()
                        .map(Restriction::target)
                        .min(Comparator.comparingDouble(LkjCurve.Target::speedKph))
                        .orElse(null);
        var current = target(code, runtime, vehicle, context, model);
        // With a constant brake model, even the worst downhill stop from maximum speed
        // bounds all targets that can affect the head. Unknown models use the full path.
        double range = Double.POSITIVE_INFINITY;
        var brake = vehicle.service();
        if (brake.deceleration() instanceof LkjVehicleData.DirectBrake direct
                && direct.bands().size() == 1 && direct.bands().getFirst().deceleration().linear() == 0
                && direct.bands().getFirst().deceleration().quadratic() == 0
                && brake.responseTime() instanceof LkjVehicleData.PolynomialResponse response
                && response.seconds().equals(new LkjVehicleData.Polynomial(0, 0, 0))) {
            double worst = 0;
            for (var segment : runtime.grades().segments())
                worst = Math.min(worst, model.contribution(segment.uphillGradePermille()));
            double a = direct.bands().getFirst().deceleration().constant()
                    * brake.correction().applyAsDouble(context) + worst;
            double v = vehicle.maximumSpeedKph() / 3.6;
            if (a > 0) range = Math.max(4000, LkjConfig.previewDistanceMeters()
                    + v * v / (2 * a) + context.additionalDistanceMeters());
        }
        return runtime.targets(current, underTrain, range);
    }

    private LkjCurve.Target target(
            LkjCabSignal code,
            LkjRuntime runtime,
            LkjVehicleData vehicle,
            LkjCurve.Context context,
            TrainGradeModel model) {
        double head = runtime.position();
        if (code == LkjCabSignal.NONE || code == LkjCabSignal.B)
            return approach != null ? approach.target : stepOrder;
        approach = null;
        // Do not move an unpassed stop order to the next signal on code loss or overrun.
        if (stepOrder != null && stepOrder.speedKph() == 0 && code == LkjCabSignal.HU && head >= stepOrder.routePositionMeters())
            return stepOrder;
        stepOrder = null;
        if (code == LkjCabSignal.H) return stepOrder = new LkjCurve.Target("cab/step/H", head, 0, true);
        if (code == LkjCabSignal.L || code == LkjCabSignal.LS) return null;
        var signals = runtime.signals();
        int index = 0;
        while (index < signals.size() && signals.get(index).at() <= head) index++;
        // With no more signals, the compiled route end is already a stop target.
        if (index == signals.size()) return null;
        var exit = signals.get(index);
        if (code == LkjCabSignal.HU)
            return stepOrder = new LkjCurve.Target("cab/step/" + exit.id(), exit.at(), 0, true);

        if (code == LkjCabSignal.HB)
            return stepOrder = new LkjCurve.Target(
                    "cab/step/" + exit.id(),
                    exit.at(),
                    Math.min(
                            20, runtime.limitBetween(exit.at() - runtime.trainLength(), exit.at())),
                    true);
        boolean atTurnout = code == LkjCabSignal.UU || code == LkjCabSignal.UUS;
        boolean preannounce = code == LkjCabSignal.U2 || code == LkjCabSignal.U2S;
        int steps = atTurnout ? 0 : code == LkjCabSignal.LU ? 2 : 1;
        int end = Math.min(index + steps, signals.size());
        boolean hasDestination = end < signals.size();
        double to = hasDestination ? signals.get(end).at() : runtime.pieces().getLast().end();
        double speed = 0;
        if ((atTurnout || preannounce) && hasDestination) {
            boolean flashing = code == LkjCabSignal.UUS || code == LkjCabSignal.U2S;
            speed = Math.min(vehicle.maximumSpeedKph(), LkjConfig.sideLimitKph(flashing));
            double last = runtime.sideEnd(signals.get(end));
            speed = Math.min(speed, runtime.limitBetween(to - runtime.trainLength(), last));
            if (atTurnout) {
                var target = new LkjCurve.Target("cab/side/" + exit.id(), exit.at(), speed, true);
                approach = new Restriction(target, last);
                return target;
            }
        }
        for (int i = end - 1; i >= index; i--) {
            double from = signals.get(i).at();
            double length = to - from;
            double cap = runtime.limitBetween(from - runtime.trainLength(), from);
            if (length > 0) {
                double work =
                        runtime.grades()
                                .aheadComplete(from, 1, length, model)
                                .work(0, length)
                                .orElseThrow();
                speed =
                        LkjCurve.intervalSpeedKph(
                                vehicle,
                                LkjVehicleData.BrakeMode.SERVICE,
                                context,
                                speed,
                                length,
                                cap,
                                work);
            } else speed = Math.min(speed, cap);
            to = from;
        }
        return stepOrder = new LkjCurve.Target("cab/step/" + exit.id(), exit.at(), speed, true);
    }
}
