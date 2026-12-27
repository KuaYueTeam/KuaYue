package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.LkjRouteView.*;

import cn.kycraft.kuayue.driving.data.LkjData.ChoiceKind;
import java.util.*;

/** Projects only the host's installed, spliced route snapshot. Never reads the world. */
public final class LkjRouteProjection {
    public static LkjRouteView of(LkjHostEvents.State state, UUID display) {
        return of(state, display, null);
    }

    public static LkjRouteView of(
            LkjHostEvents.State state, UUID display, LkjHostEvents.Layers layers) {
        if (state == null) return LkjRouteView.empty();
        boolean authority =
                state.authorizedDisplayId() == null || state.authorizedDisplayId().equals(display);
        OperatingState operating =
                state.authorizedDisplayId() == null
                        ? state.shunting() ? OperatingState.SHUNTING : OperatingState.DEGRADED
                        : state.authorizedDisplayId().equals(display)
                                ? OperatingState.AUTHORIZED
                                : OperatingState.UNAUTHORIZED;
        String deviceError = state.deviceErrors().getOrDefault(display, "");
        String error = deviceError.isEmpty() ? state.inputError() : deviceError;
        String status = deviceError.isEmpty() ? state.status().name() : LkjMonitorHost.Status.FAULT.name();
        var runtime = state.runtime();
        if (runtime == null || !runtime.positioned())
            return new LkjRouteView(
                    true,
                    authority,
                    state.shunting(),
                    false,
                    status,
                    "未知",
                    "--",
                    Double.NaN,
                    Double.NaN,
                    0,
                    0,
                    List.of(),
                    0,
                    runtime == null ? Double.NaN : runtime.trainLengthMeters(),
                    operating, error, false, false, state.cabSignal(), state.brakes());
        var features = new ArrayList<Feature>();
        double origin = runtime.position();
        for (var signal : layers == null ? runtime.signals() : layers.signals())
            if (visible(signal.at() - origin, signal.at() - origin))
                features.add(
                        new Feature(
                                switch (signal.kind()) {
                                    case ENTRY -> Kind.SIGNAL_ENTRY;
                                    case EXIT -> Kind.SIGNAL_EXIT;
                                    case BLOCK -> Kind.SIGNAL_BLOCK;
                                    case CHAIN -> Kind.SIGNAL_CHAIN;
                                },
                                signal.at() - origin,
                                signal.at() - origin,
                                signal.kilometre(),
                                signal.number()));
        for (var mark : layers == null ? runtime.marks() : layers.marks()) {
            double from = mark.from() - origin, to = mark.to() - origin;
            if (!visible(from, to)) continue;
            Kind kind =
                    switch (mark.kind()) {
                        case "station" -> Kind.STATION;
                        case "boundary" -> Kind.BOUNDARY;
                        case "turnout_entry" -> Kind.TURNOUT_ENTRY;
                        case "turnout_exit" -> Kind.TURNOUT_EXIT;
                        case "neutral" -> Kind.NEUTRAL;
                        case "neutral_marker" -> Kind.NEUTRAL_MARKER;
                        case "grade" -> Kind.GRADE;
                        case "curve" ->
                                mark.name().startsWith("右") ? Kind.CURVE_RIGHT : Kind.CURVE_LEFT;
                        case "crossing" -> Kind.CROSSING;
                        case "bridge" -> Kind.BRIDGE;
                        case "tunnel" -> Kind.TUNNEL;
                        default -> null;
                    };
            if (kind != null)
                features.add(
                        new Feature(
                                kind,
                                from,
                                to,
                                mark.value() == null ? 0 : mark.value(),
                                mark.name() + (mark.incomplete() ? "（范围未编制）" : "")));
        }
        for (var tick : runtime.mileageTicks())
            features.add(
                    new Feature(
                            Kind.MILEAGE,
                            tick.at() - origin,
                            tick.at() - origin,
                            tick.kilometre(),
                            ""));
        int branch = runtime.effectiveBranch(), siding = runtime.effectiveSiding();
        // The shared route page rejects the entire request when either kind is ambiguous.
        int branchWindows = 0, sidingWindows = 0;
        for (var permission : runtime.permissions()) {
            if (permission.kind() == ChoiceKind.BRANCH) branchWindows++;
            else if (permission.kind() == ChoiceKind.SIDING) sidingWindows++;
        }
        boolean uniqueWindows = branchWindows <= 1 && sidingWindows <= 1;
        var next = runtime.nextSignal();
        if (features.size() > MAX_FEATURES) {
            // Keep the current signal even in a station crowded with overlapping symbols.
            features.sort(Comparator.comparingInt((Feature feature) -> switch (feature.kind()) {
                case SIGNAL_ENTRY, SIGNAL_EXIT, SIGNAL_BLOCK, SIGNAL_CHAIN ->
                        next != null && next.at() - origin == feature.from()
                                && next.number().equals(feature.label()) ? 0 : 2;
                case MILEAGE -> 1;
                case STATION, BOUNDARY, TURNOUT_ENTRY, TURNOUT_EXIT, NEUTRAL, NEUTRAL_MARKER -> 3;
                case GRADE, CURVE_LEFT, CURVE_RIGHT -> 4;
                default -> 5;
            }).thenComparingDouble(feature -> Math.abs(feature.from())));
            features.subList(MAX_FEATURES, features.size()).clear();
        }
        return new LkjRouteView(
                true,
                authority,
                state.shunting(),
                runtime.positioned(),
                status,
                next == null
                        ? "未知"
                        : switch (next.kind()) {
                            case ENTRY -> "进站";
                            case EXIT -> "出站";
                            case BLOCK -> "通过";
                            case CHAIN -> "连锁";
                        },
                next == null ? "--" : next.number(),
                runtime.kilometre(),
                next == null ? Double.NaN : next.at() - origin,
                branch,
                siding,
                features,
                0,
                runtime.trainLengthMeters(),
                operating, error,
                uniqueWindows && branchWindows == 1,
                uniqueWindows && sidingWindows == 1, state.cabSignal(), state.brakes());
    }

    private static boolean visible(double from, double to) {
        return to >= -LkjPlotAxis.behindMeters() && from <= LkjConfig.previewDistanceMeters();
    }
}
