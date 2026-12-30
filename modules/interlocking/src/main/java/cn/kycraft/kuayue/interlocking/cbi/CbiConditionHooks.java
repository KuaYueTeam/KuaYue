package cn.kycraft.kuayue.interlocking.cbi;

import cn.kycraft.kuayue.interlocking.signal.SignalFlash;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject;
import cn.kycraft.kuayue.interlocking.design.RailwayOutputs;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Node;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Op;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;

import java.util.*;
import java.util.function.BiFunction;

/**
 * Optional {@link LogicGraph} hook slots attached per route or device in a pure CBI station.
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
        CAN_RELEASE_SECTION,
        TRACK_CODE
    }

    public record RouteHooks(
            LogicGraph canSelect,
            LogicGraph canLock,
            LogicGraph canOpenAndHoldSignal,
            LogicGraph aspectOverride,
            LogicGraph canReleaseSection,
            LogicGraph trackCode) {
        public static final RouteHooks EMPTY = new RouteHooks(null, null, null, null, null, null);

        public RouteHooks {
            canSelect = canSelect == null ? null : canSelect.copy();
            canLock = canLock == null ? null : canLock.copy();
            canOpenAndHoldSignal =
                    canOpenAndHoldSignal == null ? null : canOpenAndHoldSignal.copy();
            aspectOverride = aspectOverride == null ? null : aspectOverride.copy();
            canReleaseSection = canReleaseSection == null ? null : canReleaseSection.copy();
            trackCode = trackCode == null ? null : trackCode.copy();
        }

        public LogicGraph slot(HookSlot slot) {
            return switch (slot) {
                case CAN_SELECT -> canSelect;
                case CAN_LOCK -> canLock;
                case CAN_OPEN_AND_HOLD_SIGNAL -> canOpenAndHoldSignal;
                case ASPECT_OVERRIDE -> aspectOverride;
                case CAN_RELEASE_SECTION -> canReleaseSection;
                case TRACK_CODE -> trackCode;
            };
        }

        public RouteHooks with(HookSlot slot, LogicGraph graph) {
            return new RouteHooks(
                    slot == HookSlot.CAN_SELECT ? graph : canSelect,
                    slot == HookSlot.CAN_LOCK ? graph : canLock,
                    slot == HookSlot.CAN_OPEN_AND_HOLD_SIGNAL ? graph : canOpenAndHoldSignal,
                    slot == HookSlot.ASPECT_OVERRIDE ? graph : aspectOverride,
                    slot == HookSlot.CAN_RELEASE_SECTION ? graph : canReleaseSection,
                    slot == HookSlot.TRACK_CODE ? graph : trackCode);
        }

        public boolean isEmpty() {
            return canSelect == null
                    && canLock == null
                    && canOpenAndHoldSignal == null
                    && aspectOverride == null
                    && canReleaseSection == null && trackCode == null;
        }
    }

    /** Side-effect-free read context passed to hook evaluators. */
    @FunctionalInterface
    public interface EvaluationContext {
        Value read(String target, String port);

        /** Report exceptions only. An ordinary UNKNOWN contact does not indicate a program failure. */
        default void evaluated(LogicGraph graph, RuntimeException failure) {}

        static EvaluationContext of(BiFunction<String, String, Value> fn) {
            return (t, p) -> {
                Value v = fn.apply(t, p);
                return v == null ? Value.UNKNOWN : v;
            };
        }
    }

    /** Use the designer's actual receiver nodes. Inherited 6502 combination wiring stays on the rack. */
    static CbiConditionHooks fromOutputs(InterlockingProject project, CbiInterlockingTable table) {
        var devices = new LinkedHashMap<String, RouteHooks>();
        for (var device : project.objects.values()) {
            String id = device.id();
            var existing = table.signals().get(id);
            if (existing != null && existing.indicationOnly()) continue;
            boolean signal = existing != null;
            if (!signal && device.kind() != Kind.SIGNAL_SECTION && !table.sections().containsKey(id)) continue;
            var page = new InterlockingProject.Page(id, "output");
            if (!project.edits.graphs.containsKey(page.id()) || !project.combinations.canEdit(page)) continue;
            if (!signal && project.sectionOf.containsKey(id)) continue;
            var graph = project.graph(page).copy();
            var out = graph.output();
            if (out.op != (signal ? Op.LAMP : Op.CODE) || !out.target.equals(id))
                throw new IllegalArgumentException(project.name(id) + " 的输出节点不匹配");
            var connected = graph.connections();
            for (var node : graph.nodes) {
                if (node.op != Op.READ) continue;
                for (var pin : node.reads(connected)) {
                    table.observeSignal(project, node.target);
                    if (!node.range.isEmpty() || !node.also.isEmpty() || !supportsInput(table, node.target, pin))
                        throw new IllegalArgumentException(project.name(id) + " 输出图节点 #" + node.id
                                + " 引用了纯 CBI 无法采集的接点 " + project.name(node.target) + " " + pin);
                }
            }
            if (signal) {
                var head = table.signals().get(id);
                for (int i = 0; i < out.rows.size(); i++)
                    out.code(i, aspect(project, head, out.rows.get(i).code()));
                devices.put(id, RouteHooks.EMPTY.with(HookSlot.ASPECT_OVERRIDE, graph));
            } else {
                for (var row : out.rows)
                    if (!Set.of("上行", "下行").contains(row.band())
                            || !RailwayOutputs.CAB_CODE.choices().contains(row.code()))
                        throw new IllegalArgumentException(project.name(id) + " 发码规则无效 "
                                + row.band() + " " + row.code());
                var rules = RouteHooks.EMPTY.with(HookSlot.TRACK_CODE, graph);
                for (var section : project.codeRecipients(id))
                    if (table.sections().containsKey(section)) devices.put(section, rules);
            }
        }
        return new CbiConditionHooks(Map.of(), devices);
    }

    private static String aspect(InterlockingProject project, CbiInterlockingTable.SignalEntry head, String row) {
        String id = head.signalId();
        var modes = project.schema(id).resolveLamps(row).orElseThrow(() ->
                new IllegalArgumentException(project.name(id) + " 缺少灯位 " + row));
        var lit = new LinkedHashSet<String>();
        modes.forEach((lens, mode) -> { if (!"灭".equals(mode)) lit.add(lens); });
        if (lit.isEmpty()) return head.stopAspect();
        return VALID_ASPECT_CODES.stream()
                .filter(a -> CbiField.lampTargets(head.lamps(), a).equals(lit))
                .filter(a -> lit.stream().allMatch(lens ->
                        "闪".equals(modes.get(lens)) == SignalFlash.pulses(a, lens)))
                .findFirst().orElseThrow(() -> new IllegalArgumentException(
                        project.name(id) + " 的点灯规则无法对应 CBI 灯形 " + row));
    }

    private static boolean supportsInput(CbiInterlockingTable table, String id, String pin) {
        if (table.sections().containsKey(id))
            return Set.of("占用", "空闲", "有效", "接收有效", "占用已知", "锁闭", "解锁").contains(pin);
        if (table.points().containsKey(id))
            return Set.of("定位表示", "反位表示", "失表示", "单锁", "反馈有效", "锁闭表示", "解锁表示").contains(pin);
        if (table.signals().containsKey(id))
            return Set.of("开放", "关闭", "有效").contains(pin)
                    || table.signals().get(id).lamps().contains(pin)
                    || pin.startsWith("显示 ") && isValidAspectCode(pin.substring(3));
        return table.routes().containsKey(id) && Set.of("分配", "持锁", "开放", "正常驶入").contains(pin);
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
            var value = preview.values().getOrDefault(out.id, Value.UNKNOWN);
            context.evaluated(graph, null);
            return value;
        } catch (RuntimeException ex) {
            context.evaluated(graph, ex);
            return Value.UNKNOWN;
        }
    }

    public static final Set<String> VALID_ASPECT_CODES =
            Set.of("H", "A", "B", "L", "U", "UU", "UUS", "LU", "LL", "HB");


    public static boolean isValidAspectCode(String code) {
        return code != null && VALID_ASPECT_CODES.contains(code);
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
            var result = selectAspect(graph, context, safeStop);
            context.evaluated(graph, null);
            return result;
        } catch (RuntimeException ex) {
            context.evaluated(graph, ex);
            return Optional.of(safeStop);
        }
    }

    private static Optional<String> selectAspect(
            LogicGraph graph, EvaluationContext context, String safeStop) {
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
    }

    /** A connected receiver replaces the default for this direction, including an explicit no-code. */
    static String evaluateCode(LogicGraph graph, EvaluationContext context, String direction) {
        var out = graph.output();
        if (out.op != Op.CODE || direction.isEmpty()) return "";
        var values = graph.preview((n, port) -> context.read(n.target, port)).values();
        for (int i = 0; i < out.rows.size(); i++) {
            var row = out.rows.get(i);
            if (!row.band().equals(direction)) continue;
            var value = values.getOrDefault(out.sources.get(i), Value.UNKNOWN);
            if (value == Value.UNKNOWN) return "";
            if (value == Value.ON)
                return RailwayOutputs.CAB_CODE.choices().contains(row.code()) && !"无码".equals(row.code())
                        ? row.code() : "";
        }
        return "";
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
