package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Node;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Op;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import java.util.*;
import java.util.function.BiFunction;

/**
 * Five optional {@link LogicGraph} hook slots attached per route or device in a pure CBI station.
 *
 * <p>Permission hooks default to {@link Value#ON} when absent and are strictly {@code AND}-chained
 * after the deterministic safety kernel: a hook returning {@link Value#OFF} or {@link
 * Value#UNKNOWN} always denies/holds, and can NEVER bypass core safety checks.
 */
public final class CbiConditionHooks {
    public enum HookSlot {
        CAN_SELECT,
        CAN_LOCK,
        CAN_OPEN_AND_HOLD_SIGNAL,
        ASPECT_OVERRIDE,
        CAN_RELEASE_SECTION
    }

    public record RouteHooks(
            LogicGraph canSelect,
            LogicGraph canLock,
            LogicGraph canOpenAndHoldSignal,
            LogicGraph aspectOverride,
            LogicGraph canReleaseSection) {
        public static final RouteHooks EMPTY = new RouteHooks(null, null, null, null, null);

        public RouteHooks {
            canSelect = canSelect == null ? null : canSelect.copy();
            canLock = canLock == null ? null : canLock.copy();
            canOpenAndHoldSignal =
                    canOpenAndHoldSignal == null ? null : canOpenAndHoldSignal.copy();
            aspectOverride = aspectOverride == null ? null : aspectOverride.copy();
            canReleaseSection = canReleaseSection == null ? null : canReleaseSection.copy();
        }

        public LogicGraph slot(HookSlot slot) {
            return switch (slot) {
                case CAN_SELECT -> canSelect;
                case CAN_LOCK -> canLock;
                case CAN_OPEN_AND_HOLD_SIGNAL -> canOpenAndHoldSignal;
                case ASPECT_OVERRIDE -> aspectOverride;
                case CAN_RELEASE_SECTION -> canReleaseSection;
            };
        }

        public RouteHooks with(HookSlot slot, LogicGraph graph) {
            return switch (slot) {
                case CAN_SELECT ->
                        new RouteHooks(
                                graph,
                                canLock,
                                canOpenAndHoldSignal,
                                aspectOverride,
                                canReleaseSection);
                case CAN_LOCK ->
                        new RouteHooks(
                                canSelect,
                                graph,
                                canOpenAndHoldSignal,
                                aspectOverride,
                                canReleaseSection);
                case CAN_OPEN_AND_HOLD_SIGNAL ->
                        new RouteHooks(
                                canSelect, canLock, graph, aspectOverride, canReleaseSection);
                case ASPECT_OVERRIDE ->
                        new RouteHooks(
                                canSelect,
                                canLock,
                                canOpenAndHoldSignal,
                                graph,
                                canReleaseSection);
                case CAN_RELEASE_SECTION ->
                        new RouteHooks(
                                canSelect, canLock, canOpenAndHoldSignal, aspectOverride, graph);
            };
        }

        public boolean isEmpty() {
            return canSelect == null
                    && canLock == null
                    && canOpenAndHoldSignal == null
                    && aspectOverride == null
                    && canReleaseSection == null;
        }
    }

    /** Side-effect-free read context passed to hook evaluators. */
    @FunctionalInterface
    public interface EvaluationContext {
        Value read(String target, String port);

        static EvaluationContext of(BiFunction<String, String, Value> fn) {
            return (t, p) -> {
                Value v = fn.apply(t, p);
                return v == null ? Value.UNKNOWN : v;
            };
        }
    }

    public static final CbiConditionHooks EMPTY = new CbiConditionHooks(Map.of(), Map.of());

    private final Map<String, RouteHooks> routeHooks;
    private final Map<String, RouteHooks> deviceHooks;

    public CbiConditionHooks(
            Map<String, RouteHooks> routeHooks, Map<String, RouteHooks> deviceHooks) {
        var r = new LinkedHashMap<String, RouteHooks>();
        if (routeHooks != null) {
            routeHooks.forEach(
                    (k, v) -> {
                        if (k != null && !k.isBlank() && v != null && !v.isEmpty()) r.put(k, v);
                    });
        }
        var d = new LinkedHashMap<String, RouteHooks>();
        if (deviceHooks != null) {
            deviceHooks.forEach(
                    (k, v) -> {
                        if (k != null && !k.isBlank() && v != null && !v.isEmpty()) d.put(k, v);
                    });
        }
        this.routeHooks = Collections.unmodifiableMap(r);
        this.deviceHooks = Collections.unmodifiableMap(d);
    }

    public static CbiConditionHooks mutableEmpty() {
        return new CbiConditionHooks(Map.of(), Map.of());
    }

    public Map<String, RouteHooks> routeHooks() {
        return routeHooks;
    }

    public Map<String, RouteHooks> deviceHooks() {
        return deviceHooks;
    }

    public RouteHooks forRoute(String routeId) {
        return routeHooks.getOrDefault(routeId, RouteHooks.EMPTY);
    }

    public RouteHooks forDevice(String deviceId) {
        return deviceHooks.getOrDefault(deviceId, RouteHooks.EMPTY);
    }

    public CbiConditionHooks withRouteHook(String routeId, HookSlot slot, LogicGraph graph) {
        var next = new LinkedHashMap<>(routeHooks);
        var updated = next.getOrDefault(routeId, RouteHooks.EMPTY).with(slot, graph);
        if (updated.isEmpty()) next.remove(routeId);
        else next.put(routeId, updated);
        return new CbiConditionHooks(next, deviceHooks);
    }

    public CbiConditionHooks withDeviceHook(String deviceId, HookSlot slot, LogicGraph graph) {
        var next = new LinkedHashMap<>(deviceHooks);
        var updated = next.getOrDefault(deviceId, RouteHooks.EMPTY).with(slot, graph);
        if (updated.isEmpty()) next.remove(deviceId);
        else next.put(deviceId, updated);
        return new CbiConditionHooks(routeHooks, next);
    }

    /** Convenience helper: build a single-node constant or single-input permission hook graph. */
    public static LogicGraph constantHook(boolean permit) {
        var g = new LogicGraph();
        var c = g.add(permit ? Op.TRUE : Op.FALSE, "", "", 0, 0);
        var out = g.add(Op.RESULT, "hook", "permit", 160, 0);
        g.wire(c.id, out, 0);
        return g;
    }

    /** Convenience helper: build a hook reading one input target/port directly into RESULT. */
    public static LogicGraph readHook(String target, String port) {
        var g = new LogicGraph();
        var r = g.add(Op.READ, target, port, 0, 0);
        var out = g.add(Op.RESULT, "hook", "permit", 160, 0);
        g.wire(r.id, out, 0);
        return g;
    }

    /**
     * Evaluate a boolean permission hook deterministically without side effects.
     * Absent hook defaults to {@link Value#ON}. Any error or {@link Value#UNKNOWN} yields {@link
     * Value#UNKNOWN} (fail-safe deny/hold).
     */
    public static Value evaluatePermission(LogicGraph graph, EvaluationContext context) {
        if (graph == null) return Value.ON;
        if (context == null) return Value.UNKNOWN;
        try {
            var out = graph.output();
            var preview = graph.preview((Node n, String port) -> context.read(n.target, port));
            return preview.values().getOrDefault(out.id, Value.UNKNOWN);
        } catch (RuntimeException ex) {
            return Value.UNKNOWN;
        }
    }

    public static final Set<String> VALID_ASPECT_CODES =
            Set.of("H", "A", "B", "L", "U", "UU", "LU", "LL", "HB");

    private static final List<String> TRAIN_ASPECTS = List.of("L", "LU", "U", "UU");

    public static boolean isValidAspectCode(String code) {
        return code != null && VALID_ASPECT_CODES.contains(code);
    }

    /**
     * Applies a display hook only when its aspect is no more permissive than the already
     * authorized aspect. Unrelated lamp meanings are incomparable and therefore force stop.
     */
    public static String restrictAspect(String authorized, String candidate, boolean trainRoute) {
        String stop = trainRoute ? "H" : "A";
        if (!isValidAspectCode(candidate) || !isValidAspectCode(authorized)) return stop;
        if (authorized.equals(candidate)) return authorized;
        if (candidate.equals(stop)) return stop;
        if (authorized.equals(stop)) return stop;
        if (!trainRoute) return stop;
        // The listed train indications have a clear decreasing speed authority. Other
        // indications (LL and HB) have different route meanings; only equality is safe.
        int current = TRAIN_ASPECTS.indexOf(authorized);
        int proposed = TRAIN_ASPECTS.indexOf(candidate);
        return current >= 0 && proposed >= current ? candidate : stop;
    }

    /**
     * Evaluate an aspect-override hook.
     *
     * <ul>
     *   <li>When {@code graph == null}, no override hook is configured: returns {@link
     *       Optional#empty()} so the caller uses the compiled target aspect.
     *   <li>When {@code graph != null}, a hook IS configured and is strictly stop-safe:
     *       <ul>
     *         <li>{@link Op#RESULT}: {@link Value#ON} keeps the normal target aspect ({@link
     *             Optional#empty()}); {@link Value#OFF} or {@link Value#UNKNOWN} forces {@code
     *             stopAspect}.
     *         <li>{@link Op#LAMP} / {@link Op#OUTPUT}: evaluates rows in priority order; any
     *             {@link Value#UNKNOWN} input before a match, no matching row, or any non-aspect
     *             code (such as lamp modes {@code "亮"}/{@code "闪"}/{@code "灭"}) forces {@code
     *             stopAspect}.
     *         <li>Any other output node or evaluation error forces {@code stopAspect}.
     *       </ul>
     * </ul>
     */
    public static Optional<String> evaluateAspectOverride(
            LogicGraph graph, EvaluationContext context, String stopAspect) {
        if (graph == null) return Optional.empty();
        String safeStop = isValidAspectCode(stopAspect) ? stopAspect : "H";
        if (context == null) return Optional.of(safeStop);
        try {
            var out = graph.output();
            var preview = graph.preview((Node n, String port) -> context.read(n.target, port));
            if (out.op == Op.RESULT) {
                Value v = preview.values().getOrDefault(out.id, Value.UNKNOWN);
                return v == Value.ON ? Optional.empty() : Optional.of(safeStop);
            }
            if (out.op == Op.LAMP || out.op == Op.OUTPUT) {
                if (out.rows.isEmpty() || out.sources.isEmpty()) {
                    return Optional.of(safeStop);
                }
                int count = Math.min(out.rows.size(), out.sources.size());
                for (int i = 0; i < count; i++) {
                    int src = out.sources.get(i);
                    Value v =
                            src == 0
                                    ? Value.UNKNOWN
                                    : preview.values().getOrDefault(src, Value.UNKNOWN);
                    if (v == Value.UNKNOWN) {
                        return Optional.of(safeStop);
                    }
                    if (v == Value.ON) {
                        String code = out.rows.get(i).code();
                        return isValidAspectCode(code)
                                ? Optional.of(code)
                                : Optional.of(safeStop);
                    }
                }
                return Optional.of(safeStop);
            }
            return Optional.of(safeStop);
        } catch (RuntimeException ex) {
            return Optional.of(safeStop);
        }
    }

    public List<String> validate() {
        var errors = new ArrayList<String>();
        validateMap("route", routeHooks, errors);
        validateMap("device", deviceHooks, errors);
        return errors;
    }

    private static void validateMap(
            String scope, Map<String, RouteHooks> map, List<String> errors) {
        map.forEach(
                (id, hooks) -> {
                    for (var slot : HookSlot.values()) {
                        var g = hooks.slot(slot);
                        if (g == null) continue;
                        try {
                            g.output();
                        } catch (RuntimeException ex) {
                            errors.add(scope + " " + id + " hook " + slot + " 缺少输出节点");
                            continue;
                        }
                        for (var err : g.errors()) {
                            errors.add(scope + " " + id + " hook " + slot + ": " + err);
                        }
                    }
                });
    }
}
