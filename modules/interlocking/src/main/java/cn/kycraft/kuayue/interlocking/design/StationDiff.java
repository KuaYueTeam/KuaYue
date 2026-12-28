package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;

import java.util.*;
import java.util.stream.Collectors;

/** Diff two automatic projections. User route membership is never used as the old projection. */
public final class StationDiff {
    public enum Type {
        ADD("新增", 0xff70d596),
        CHANGE("修改", 0xffedb563),
        REMOVE("移除", 0xffe16f76),
        CONFLICT("冲突", 0xffc495eb);
        public final String title;
        public final int color;

        Type(String title, int color) {
            this.title = title;
            this.color = color;
        }
    }

    public record Fact(String id, String name, String field, String value, String display) {
        String key() {
            return id + "/" + field;
        }
    }

    public record Change(
            String key, Type type, Fact before, Fact after, String current, boolean optional) {
        public Fact subject() {
            return after == null ? before : after;
        }

        public String description() {
            return subject().name
                    + " · "
                    + subject().field
                    + "  "
                    + (before == null ? "—" : before.display)
                    + " → "
                    + (after == null ? "—" : after.display)
                    + (current.isEmpty() ? "" : "  · " + current);
        }
    }

    public final List<Change> changes = new ArrayList<>();
    public final Set<String> selected = new LinkedHashSet<>();
    private final Set<String> retained = new HashSet<>();
    private final Map<String, StationDesign.Route> reviewedRoutes = new HashMap<>();
    private final InterlockingProject next;
    private final Map<String, Fact> proposed;
    // Earlier drawings serialized the housing breaks with Set iteration order. Only normalize
    // that field. Lamp order, breaks at different positions and the rest of the mast still matter.
    private static final java.util.regex.Pattern BREAKS =
            java.util.regex.Pattern.compile("breaks=\\[([1-7](?:, [1-7])+)\\]");

    static boolean sameFact(Fact before, Fact after) {
        if (before.value.equals(after.value)) return true;
        if (!"信号机".equals(before.field)) return false;
        return BREAKS.matcher(before.value).replaceAll(m -> "breaks=[" +
                Arrays.stream(m.group(1).split(", ")).sorted().collect(Collectors.joining(", ")) + "]")
                .equals(after.value);
    }

    private static final String ROUTE = "进路", PROTECT = "防护道岔";

    private static String name(InterlockingProject p, String id) {
        var d = p.plan.devices.get(id);
        return p.edits.names.getOrDefault(
                id, d == null ? "已移除 " + id.substring(0, Math.min(6, id.length())) : d.title());
    }

    private static void put(
            Map<String, Fact> map,
            String id,
            String name,
            String field,
            String value,
            String text) {
        var f = new Fact(id, name, field, value, text);
        map.put(f.key(), f);
    }

    private static String show(InterlockingProject p, Map<String, Boolean> points) {
        return points.isEmpty()
                ? "无"
                : points.entrySet().stream()
                        .map(e -> name(p, e.getKey()) + (e.getValue() ? "反" : "定"))
                        .sorted()
                        .collect(Collectors.joining("、"));
    }

    private static String encode(Map<String, Boolean> points) {
        return new TreeMap<>(points)
                .entrySet().stream()
                        .map(e -> e.getKey() + (e.getValue() ? "-" : "+"))
                        .collect(Collectors.joining(","));
    }

    static Map<String, Fact> facts(InterlockingProject p, StationDesign s) {
        var map = new LinkedHashMap<String, Fact>();
        for (var d : p.plan.devices.values()) {
            String id = d.id(), name = name(p, id);
            switch (d.kind()) {
                case SIGNAL -> {
                    var g = p.plan.signals.get(id);
                    String lamps = String.join(" ", p.lamps(id));
                    int indicator = g.configuration() == null ? 0 : g.configuration().indicator();
                    put(
                            map,
                            id,
                            name,
                            "信号机",
                            g.kind() + "/" + g.number() + "/" + g.configuration(),
                            name
                                    + " "
                                    + lamps
                                    + " 表示器 "
                                    + (indicator == 0 ? "自动" : indicator < 0 ? "无" : indicator));
                }
                case JOINT -> {
                    var position = p.plan.jointLocations.get(id);
                    put(map, id, name, "绝缘节", position.key() + "/" + position.xyz(), position.xyz().toString());
                }
                case TRACK -> {
                    var ends = p.plan.jointEnds(id);
                    var joints = ends.stream().map(e -> name(p, e.joint())).sorted().toList();
                    put(map, id, name, "轨道区段", id, joints.isEmpty() ? name : String.join("、", joints));
                }
                case POINTS -> {
                    var measured = p.plan.measured.get(p.plan.sites.get(id));
                    if (measured != null) {
                        int count = measured.exits().size();
                        put(map, id, name, "道岔出口", measured.toString(),
                                count + " 个出口，定位第 " + (measured.normal() + 1) + " 口，已装 "
                                        + Integer.bitCount(measured.fitted()) + " 台转辙机");
                    }
                    String paired = p.edits.paired.getOrDefault(id, "");
                    var arm = p.normal(id);
                    var fork = s.flanks.forks.get(id);
                    String pos =
                            fork == null
                                    ? "定位 " + (p.plan.arms.get(id).indexOf(arm) + 1)
                                    : "定位通向 "
                                            + name(
                                                    p,
                                                    p.plan.spans.get(fork.normal().span()).track());
                    put(
                            map,
                            id,
                            name,
                            "定位与双动",
                            arm + "/" + paired + "/" + p.edits.frog.get(id),
                            pos + " · " + (paired.isEmpty() ? "单动" : name(p, paired) + " 双动"));
                }
                case STOCK -> {
                    var members = p.plan.members.getOrDefault(id, List.of());
                    String use = s.stockUse.getOrDefault(id, "");
                    put(
                            map,
                            id,
                            name,
                            "股道边界",
                            name + "/" + members + "/" + use,
                            name
                                    + " "
                                    + use
                                    + " "
                                    + members.stream()
                                            .map(k -> name(p, k))
                                            .collect(Collectors.joining("、")));
                }
                default -> {}
            }
        }
        for (var e : s.ends.values()) {
            String id = e.gate();
            var a = s.profile(id);
            var terminal = s.terminal(id);
            if (terminal != null && !terminal.directionName().isEmpty())
                put(map, id, name(p, id), "端子方向名称", terminal.directionName(), terminal.directionName());
            String detail =
                    s.title(id)
                            + " "
                            + s.use(id).title
                            + " "
                            + a.layout().title
                            + " "
                            + a.equipment().title
                            + " "
                            + a.detection().title
                            + " "
                            + a.mode().title
                            + (a.reverse() ? " 可反向" : "")
                            + (a.minor() ? " 次要线路" : "");
            put(
                    map,
                    id,
                    name(p, id),
                    "线路制式",
                    s.line(id)
                            + "/"
                            + s.use(id)
                            + "/"
                            + a
                            + "/"
                            + e.receivingBand()
                            + "/"
                            + e.departingBand()
                            + "/"
                            + (e.approvalId() == null ? "" : e.approvalId()),
                    detail);
            put(
                    map,
                    id,
                    name(p, id),
                    "本站接口",
                    e.interval()
                            + "/"
                            + e.terminalId()
                            + "/"
                            + (a.axle() && terminal != null ? terminal.named("") : "")
                            + "/"
                            + e.issue(),
                    (terminal == null ? "未采到端子箱" : "站间外线端子箱 " + terminal.id().toString().substring(0, 8))
                            + " · " + (e.issue().isEmpty() ? a.components() : e.issue()));
        }
        var outward = new LinkedHashMap<String, List<Way>>();
        for (var w : p.plan.ways.values()) {
            if (w.block() || !s.allowed(w)) continue;
            if (s.ends.containsKey(w.to())
                    && p.plan.signals.get(w.from()).kind() == SurveyRails.SignalKind.EXIT)
                outward.computeIfAbsent(w.from(), unused -> new ArrayList<>()).add(w);
            String id = w.id(), name = name(p, id);
            put(map, id, name, ROUTE, w.from() + "/" + w.to(), name);
            var pos = positions(p, w);
            put(
                    map,
                    id,
                    name,
                    "经由",
                    encode(pos) + "/" + w.tracks(),
                    show(p, pos)
                            + " "
                            + w.tracks().stream()
                                    .map(k -> name(p, k))
                                    .collect(Collectors.joining("、")));
            var guards = s.flanks.suggest(w).guards();
            put(map, id, name, PROTECT, encode(guards), show(p, guards));
            if (s.ends.containsKey(w.to())) {
                var profile = s.profile(w.to());
                put(
                        map,
                        id,
                        name,
                        "发车显示",
                        profile + "/" + s.use(w.to()) + "/" + s.line(w.to()),
                        s.title(w.to())
                                + " "
                                + profile.equipment().title
                                + (s.use(w.to()) == StationDesign.Use.IN ? " 反向" : " 正向"));
            }
        }
        for (var entry : outward.entrySet()) {
            String signal = entry.getKey();
            var ways = entry.getValue();
            String text;
            try {
                var gen = new Departure6502(p, ways.getFirst().area());
                var display = gen.classify(signal, ways, s);
                text =
                        (display.dual() ? "2LXF" : "1LXF")
                                + " · "
                                + ways.stream()
                                        .map(Way::to)
                                        .distinct()
                                        .sorted()
                                        .map(
                                                k ->
                                                        p.plan.signals.get(k).number()
                                                                + " "
                                                                + display.aspect(k)
                                                                + (display.outlets().contains(k)
                                                                        ? " 白灯"
                                                                        : ""))
                                        .collect(Collectors.joining("、"));
            } catch (IllegalArgumentException ex) {
                text = ex.getMessage();
            }
            put(map, signal, name(p, signal), "主体与表示器", text, text);
        }
        return map;
    }

    public StationDiff(InterlockingProject next) {
        this.next = next;
        var s = next.station;
        var data = s.data;
        var old = data.baseline;
        proposed = facts(next, s);
        // If one path disappears and a different one appears between the same signals,
        // neither the endpoint labels nor the order of the rows identifies a replacement.
        var replaced = new HashSet<String>();
        for (var entry : old.entrySet())
            if (ROUTE.equals(entry.getValue().field) && !proposed.containsKey(entry.getKey()))
                replaced.add(entry.getValue().value);
        var introduced = new HashSet<String>();
        for (var entry : proposed.entrySet())
            if (ROUTE.equals(entry.getValue().field) && !old.containsKey(entry.getKey()))
                introduced.add(entry.getValue().value);
        replaced.retainAll(introduced);
        var keys = new LinkedHashSet<>(old.keySet());
        keys.addAll(proposed.keySet());
        for (String key : keys) {
            Fact a = old.get(key), b = proposed.get(key);
            if (a != null && b != null && sameFact(a, b)) continue;
            Fact f = b == null ? a : b;
            String id = f.id;
            boolean route = ROUTE.equals(f.field);
            boolean guard = PROTECT.equals(f.field);
            var manual = data.routes.get(id);
            boolean existed = old.containsKey(id + "/" + ROUTE),
                    willExist = proposed.containsKey(id + "/" + ROUTE);
            if (!route && (existed || willExist) && (existed != willExist || manual == null))
                continue;
            if (route && (manual != null) == willExist) continue;
            Type type = a == null ? Type.ADD : b == null ? Type.REMOVE : Type.CHANGE;
            String local = "";
            if (guard && manual != null) {
                if (b != null && encode(manual.guards()).equals(b.value)) continue;
                var conflict = guardConflict(id, manual);
                if (!conflict.isEmpty()) {
                    type = Type.CONFLICT;
                    local = conflict;
                } else if ((a != null && !encode(manual.guards()).equals(a.value))
                        || (a == null && !manual.guards().isEmpty())) {
                    type = Type.CONFLICT;
                    local = show(next, manual.guards());
                }
            }
            if (route && manual != null && b == null) {
                Fact prior = old.get(id + "/" + PROTECT);
                if (!manual.followers().isEmpty()
                        || prior != null && !prior.value.equals(encode(manual.guards()))) {
                    type = Type.CONFLICT;
                    local = "有人工道岔条件";
                }
            }
            if (route && replaced.contains(f.value) && (a == null || b == null)) {
                type = Type.CONFLICT;
                local = "始终端相同，经由改变，请核对" + (local.isEmpty() ? "" : " · " + local);
            }
            if (s.ends.containsKey(id)) {
                String problem = s.problem(id);
                if (!problem.isBlank()
                        && (problem.contains("冲突")
                                || problem.startsWith("区间") && f.field.equals("区间衔接"))) {
                    type = Type.CONFLICT;
                    local = problem;
                }
            }
            if ((guard || route) && manual != null) reviewedRoutes.put(id, manual.copy());
            changes.add(new Change(key, type, a, b, local, guard || route));
            if (type != Type.CONFLICT) selected.add(key);
        }
    }

    public void keep(Change c) {
        if (c.type != Type.CONFLICT || !c.optional) return;
        selected.remove(c.key);
        if (!retained.add(c.key)) retained.remove(c.key);
    }

    String changedTurnout() {
        for (var change : changes) {
            if (change.before == null || change.after == null) continue;
            if (change.after.field.equals("道岔出口") || change.after.field.equals("定位与双动"))
                return change.after.name;
        }
        return "";
    }

    public boolean keeping(Change c) {
        return retained.contains(c.key);
    }

    public void toggle(Change c) {
        retained.remove(c.key);
        if (c.optional && !selected.remove(c.key)) selected.add(c.key);
    }

    /** Only materialize a route preview when the player opens a detail row. */
    public List<String> impacts(String id) {
        var rows = new LinkedHashSet<String>();
        var w = next.plan.ways.get(id);
        var affected = new LinkedHashSet<String>();
        affected.add(id);
        if (w != null && !w.block()) {
            affected.add(w.from());
            affected.add(w.to());
            affected.addAll(w.points().keySet());
            affected.addAll(w.tracks());
            var manual = next.station.data.routes.get(id);
            var suggested = next.station.flanks.suggest(w);
            var route = manual == null ? suggested : manual;
            if (selected.contains(id + "/" + PROTECT))
                route = new StationDesign.Route(suggested.guards(), route.followers());
            var changesToRoute = selected.contains(id + "/" + ROUTE);
            if (changesToRoute && manual != null) rows.add("移除进路及其组成员、整条敌对");
            rows.add((next.basic(id) ? "基本" : "经由") + " · " + show(next, positions(next, w)));
            rows.add("防护 " + show(next, route.guards()));
            rows.add("带动 " + show(next, route.followers()));
            affected.addAll(route.guards().keySet());
            affected.addAll(route.followers().keySet());
            next.edits.groups.forEach(
                    (k, g) -> {
                        if (g.members().contains(id)) rows.add("组 · " + next.name(k));
                    });
            var conflicts = next.conflicts(id, route);
            conflicts.forEach(
                    (k, reasons) -> rows.add(next.name(k) + " · " + String.join("、", reasons)));
        }
        for (var e : next.panelElements.values())
            if (affected.contains(e.source())) rows.add("盘面 · " + e.name());
        next.edits.instances.forEach(
                (k, instance) -> {
                    if (instance.children().values().stream()
                            .anyMatch(link -> affected.contains(link.target())))
                        rows.add("组合 · " + next.name(k));
                });
        for (var bus : next.edits.buses.values())
            bus.children.forEach(
                    (k, m) -> {
                        if (affected.contains(m.host))
                            rows.add(
                                    bus.name
                                            + " · "
                                            + next.name(k)
                                            + " 接点 "
                                            + String.join("、", m.mapping.keySet()));
                    });
        for (var r : next.references(id, null)) rows.add("引用 · " + r.title());
        return List.copyOf(rows);
    }

    private static Map<String, Boolean> positions(InterlockingProject p, Way w) {
        var pos = new LinkedHashMap<String, Boolean>();
        w.points().forEach((k, v) -> pos.put(k, !p.normal(k).equals(v)));
        return pos;
    }

    private String guardConflict(String id, StationDesign.Route manual) {
        var way = next.plan.ways.get(id);
        if (way == null) return "";
        var guards = next.station.flanks.suggest(way).guards();
        return next.station.roleConflict(way, new StationDesign.Route(guards, manual.followers()));
    }

    // Send only deviations from the preview defaults. The server calculates every fact itself.
    private record Choices(Set<String> toggled, Set<String> kept) {}

    byte[] choices() {
        var toggled = new LinkedHashSet<String>();
        for (var c : changes)
            if (c.optional && (c.type != Type.CONFLICT) != selected.contains(c.key))
                toggled.add(c.key);
        return new com.google.gson.Gson().toJson(new Choices(toggled, retained))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    void applyChoices(byte[] data) {
        readChoices(data);
        apply();
    }

    void readChoices(byte[] data) {
        if (data.length != 0) {
            var choices = AuthoringCodec.decode("底图差异选择", () ->
                    new com.google.gson.Gson().fromJson(
                            new String(data, java.nio.charset.StandardCharsets.UTF_8), Choices.class));
            if (choices == null || choices.toggled == null || choices.kept == null)
                throw new IllegalArgumentException("请重新核对底图差异");
            for (var c : changes) {
                if (c.optional && choices.toggled.remove(c.key)) toggle(c);
                else if (c.type == Type.CONFLICT && c.optional && choices.kept.remove(c.key)) keep(c);
            }
            if (!choices.toggled.isEmpty() || !choices.kept.isEmpty())
                throw new IllegalArgumentException("底图差异已变化，请重新预览");
        }
    }

    public void apply() {
        var s = next.station;
        // Recheck explicitly selected conflicts before applying any part of the transaction.
        for (var c : changes) {
            var field = c.subject();
            if (!selected.contains(c.key) || !c.optional) continue;
            var manual = s.data.routes.get(field.id);
            if (!Objects.equals(manual, reviewedRoutes.get(field.id)))
                throw new IllegalArgumentException(field.name + " 的道岔条件已改变，请重新核对差异");
            if (manual == null || !PROTECT.equals(field.field)) continue;
            String error = guardConflict(field.id, manual);
            if (!error.isEmpty()) throw new IllegalArgumentException(error);
        }
        var data = s.data;
        var baseline = new LinkedHashMap<>(proposed);
        for (var c : changes) {
            var f = c.subject();
            if (!selected.contains(c.key)) {
                if (c.type == Type.CONFLICT && !retained.contains(c.key)) {
                    if (c.before == null) baseline.remove(c.key);
                    else baseline.put(c.key, c.before);
                    if (f.field.equals(ROUTE)) {
                        // Keep the original protection evidence for a deferred removal.
                        // A manually deleted old path may have no removal row of its own.
                        for (var old : data.baseline.values())
                            if (ROUTE.equals(old.field)
                                    && f.value.equals(old.value)
                                    && !proposed.containsKey(old.key())
                                    && !selected.contains(old.key())) {
                                baseline.put(old.key(), old);
                                var protection = data.baseline.get(old.id + "/" + PROTECT);
                                if (protection != null) baseline.put(protection.key(), protection);
                            }
                    }
                }
                continue;
            }
            if (f.field.equals(ROUTE)) {
                if (c.after == null) s.delete(f.id);
                else s.add(f.id);
            } else if (f.field.equals(PROTECT) && data.routes.containsKey(f.id)) {
                var map = data.routes.get(f.id).guards();
                map.clear();
                map.putAll(s.flanks.suggest(next.plan.ways.get(f.id)).guards());
            }
        }
        data.baseline.clear();
        data.baseline.putAll(baseline);
        next.rebuild();
    }
}
