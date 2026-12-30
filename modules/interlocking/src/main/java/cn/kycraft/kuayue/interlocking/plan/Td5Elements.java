package cn.kycraft.kuayue.interlocking.plan;

import cn.kycraft.kuayue.interlocking.survey.*;

import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.*;
import static cn.kycraft.kuayue.interlocking.plan.Td5Layout.Hue.*;
import static cn.kycraft.kuayue.interlocking.plan.Td5Planner.*;

import java.util.*;

/** Fit instruments to the finished contact grid. Geometry never creates a connection. */
final class Td5Elements {
    private final Td5Planner p;
    private final Map<String, Element> elements = new LinkedHashMap<>();
    private final List<Strip> strips = new ArrayList<>();
    private final List<Fixture> fixtures = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private final List<Junction> junctions = new ArrayList<>();
    private final List<Cut> cuts = new ArrayList<>();
    private final Set<XY> buttons = new HashSet<>();
    private final Set<XY> centers = new HashSet<>();
    private final List<Rack> racks = new ArrayList<>();

    private record Rack(
            SwitchZones.SwitchZone zone,
            int slot,
            int count,
            List<List<Fork>> groups,
            List<String> qTracks,
            boolean la,
            boolean da,
            boolean entry,
            List<Head> guides,
            int top,
            int bottom) {}

    private final Map<String, List<Integer>> lettering;

    private void caption(String source, String code) {
        lettering.computeIfAbsent(elementId(p.area, source, code), k -> new ArrayList<>()).add(labels.size() - 1);
    }

    Td5Elements(Td5Planner p, Map<String, List<Integer>> lettering) {
        this.lettering = lettering;
        this.p = p;
    }

    private static int number(Fork f) {
        try {
            return Integer.parseInt(f.name());
        } catch (NumberFormatException ignored) {
            return Integer.MAX_VALUE;
        }
    }

    int racks() {
        var order = Comparator.comparingInt(Td5Elements::number).thenComparing(Fork::name);
        var free = new LinkedHashMap<String, Fork>();
        for (var f : p.controls) free.put(f.id(), f);
        var groups = new ArrayList<List<Fork>>();
        for (var f : p.controls) {
            if (free.remove(f.id()) == null) continue;
            var other = p.paired.get(f.id());
            if (other == null) {
                groups.add(List.of(f));
                continue;
            }
            var g = free.remove(other);
            if (g == null || !f.id().equals(p.paired.get(other)))
                throw new Limit(f.name() + " 号岔的双动关系不完整或搭档不在本图");
            groups.add(order.compare(f, g) <= 0 ? List.of(f, g) : List.of(g, f));
        }
        groups.sort(Comparator.comparing(g -> g.getFirst(), order));
        var stockTracks = new HashSet<String>();
        for (var d : p.plan.devices.values())
            if (d.kind() == InterlockingPlan.Kind.STOCK && p.area.equals(d.area()))
                stockTracks.addAll(p.plan.members.getOrDefault(d.id(), List.of()));
        var zones = SwitchZones.decompose(p.plan, p.area, "", p::u);
        int max = 0;
        var active = new ArrayList<Rack>();
        for (var zone : zones) {
            var here =
                    groups.stream()
                            .filter(
                                    gs ->
                                            gs.stream()
                                                    .anyMatch(g -> zone.points().contains(g.id())))
                            .toList();
            var qTracks =
                    zone.tracks().stream()
                            .filter(
                                    t -> {
                                        var d = p.plan.devices.get(t);
                                        return d != null
                                                && d.kind() == InterlockingPlan.Kind.TRACK
                                                && p.area.equals(d.area())
                                                && !stockTracks.contains(t);
                                    })
                            .sorted(
                                    Comparator.comparing(
                                                    (String t) ->
                                                            p.names.getOrDefault(
                                                                    t,
                                                                    p.plan.devices.get(t).title()))
                                            .thenComparing(t -> t))
                            .toList();
            var sig = p.signals.stream().filter(g -> zone.signals().contains(g.id())).toList();
            if (here.isEmpty() && sig.isEmpty() && qTracks.isEmpty()) continue;
            boolean la = sig.stream().anyMatch(Head::la),
                    da = sig.stream().anyMatch(Head::da),
                    entry = sig.stream().anyMatch(Head::entry);
            // An adjacent interval sheet can show the same boundary signal.
            // Only the station that controls it gets its own guide request.
            var guides =
                    sig.stream()
                            .filter(Head::entry)
                            .filter(this::controlsEntry)
                            .sorted(
                                    Comparator.comparingDouble(
                                                    (Head g) -> p.v(g.gate().point().xyz()))
                                            .thenComparing(Head::label))
                            .toList();
            int top = here.isEmpty() ? 0 : here.size() + 4;
            if (la || da) top += top == 0 ? 2 : 3;
            int bottom =
                    (la || da ? 4 : 0)
                            + qTracks.size()
                            + 3
                            + (here.isEmpty() ? 0 : 1)
                            + (entry ? 1 + guides.size() : 0);
            max = Math.max(max, Math.max(top, bottom));
            active.add(new Rack(zone, 0, 0, here, qTracks, la, da, entry, guides, top, bottom));
        }
        int count = active.size();
        for (int i = 0; i < count; i++) {
            var r = active.get(i);
            racks.add(
                    new Rack(
                            r.zone,
                            i,
                            count,
                            r.groups,
                            r.qTracks,
                            r.la,
                            r.da,
                            r.entry,
                            r.guides,
                            r.top,
                            r.bottom));
        }
        return count == 0 ? 0 : count * (max + 2);
    }

    private boolean controlsEntry(Head g) {
        var device = p.plan.devices.get(g.id());
        return p.plan.areaKinds.get(p.area) == InterlockingPlan.AreaKind.STATION
                && device != null
                && p.area.equals(device.area())
                && !p.plan.external.contains(g.id());
    }

    private String element(String source, String code, String title, Role role) {
        String id = elementId(p.area, source, code);
        elements.putIfAbsent(id, new Element(title, role, source));
        return id;
    }

    private void lamp(String source, String code, String title, XY q, Hue hue, double radius) {
        fixtures.add(new Fixture(element(source, code, title, Role.LAMP), q, hue, radius));
    }

    private void button(String source, String code, String title, XY q, Hue hue, double radius) {
        fixtures.add(new Fixture(element(source, code, title, Role.BUTTON), q, hue, radius));
    }

    private double x(Rack r, int i, int n) {
        if (r.count <= 1) return (p.width - n) / 2.0 + i + .5;
        if (r.count == 2) {
            double col = (p.width / 2.0 - n) / 2.0 + i + .5;
            return r.slot == 1 ? p.width - col : col;
        }
        double slotWidth = (double) p.width / r.count;
        return r.slot * slotWidth + (slotWidth - n) / 2.0 + i + .5;
    }

    private void aux(Rack r, int i, boolean top, String code, String label, Hue hue) {
        var q =
                new XY(
                        x(r, i, top ? r.top : r.bottom),
                        top ? 2.5 : p.height - p.blockRows - 1.5);
        labels.add(new Label(label, q.shift(0, -.78), 7));
        String key = r.zone.id() + " " + code;
        caption(p.area, key);
        String title = r.zone.name() + " " + code + " " + label;
        if (code.equals("YZSA") || code.equals("TCA")) maintained(key, title, q, hue, 6.1);
        else button(p.area, key, title, q, hue, 6.1);
    }

    private void maintained(String code, String title, XY q, Hue hue, double radius) {
        maintained(p.area, code, title, q, hue, radius);
    }

    private void maintained(
            String source, String code, String title, XY q, Hue hue, double radius) {
        var id = elementId(p.area, source, code);
        elements.putIfAbsent(id, new Element(title, Role.BUTTON, source, true));
        fixtures.add(new Fixture(id, q, hue, radius));
    }

    private void auxLamp(Rack r, int i, boolean top, String code, String label, Hue hue) {
        var q =
                new XY(
                        x(r, i, top ? r.top : r.bottom),
                        top ? 2.5 : p.height - p.blockRows - 1.5);
        labels.add(new Label(label, q.shift(0, -.78), 7));
        String key = r.zone.id() + " " + code;
        caption(p.area, key);
        String title = r.zone.name() + " " + code + " " + label;
        lamp(p.area, key, title, q, hue, 3);
    }

    private void instruments(Rack r) {
        int i = 0;
        for (var group : r.groups) {
            double x = x(r, i++, r.top);
            String label = String.join("/", group.stream().map(Fork::name).toList());
            var id = group.getFirst().id();
            labels.add(new Label(label, new XY(x, 1.26), 8));
            caption(id, "CA");
            int count = 0;
            for (var f : group) {
                var pairs = new HashSet<Integer>();
                for (int k = 0; k < f.arms().size(); k++)
                    for (int target : f.to().get(k))
                        pairs.add(Math.min(k, target) * 4 + Math.max(k, target));
                count = Math.max(count, pairs.size());
            }
            for (int k = 0; k < count; k++) {
                double spacing = count == 2 ? 13 : Math.min(8, 34d / count);
                String title = count == 2 ? (k == 0 ? "定表" : "反表") : "走向 " + (k + 1);
                lamp(
                        id,
                        "dir" + k,
                        label + " " + title,
                        new XY(x + (k - (count - 1) * .5) * spacing / WIDTH, 1.7),
                        k == (count == 2 ? 0 : 1) ? GREEN : YELLOW,
                        2.5);
            }
            button(id, "CA", label + " CA", new XY(x, 2.5), WHITE, 6.15);
            maintained(id, "lock", label + " 单锁", new XY(x, 3.5), RED, 6.15);
        }
        String zPrefix = r.zone.id() + " ";
        String zTitle = r.zone.name() + " ";
        if (!r.groups.isEmpty()) {
            aux(r, i + 1, true, "ZFA", "总反位", YELLOW);
            aux(r, i + 2, true, "ZDA", "总定位", GREEN);
            double jx = x(r, i + 3, r.top);
            labels.add(new Label("挤岔", new XY(jx, 1.26), 7));
            lamp(p.area, zPrefix + "JCJ", zTitle + "JCJ 挤岔报警", new XY(jx, 1.7), RED, 2.8);
            button(p.area, zPrefix + "JCA", zTitle + "JCA 挤岔切铃", new XY(jx, 2.5), WHITE, 6.1);
        }
        if (r.la || r.da) {
            labels.add(new Label("进路排列", new XY(x(r, r.top - 2, r.top), 2.5), 7));
            lamp(p.area, zPrefix + "进路排列", zTitle + "进路排列", new XY(x(r, r.top - 1, r.top), 2.5), RED, 3);
            labels.add(new Label("主灯丝断丝", new XY(x(r, r.top - 2, r.top), 3.5), 7));
            var centre = new XY(x(r, r.top - 1, r.top), 3.5);
            boolean mirrorRight = r.count > 1 && r.slot == r.count - 1;
            double offset = mirrorRight ? -.22 : .22;
            lamp(
                    p.area,
                    zPrefix + "DSD",
                    zTitle + "DSD 主灯丝断丝",
                    centre.shift(-offset, 0),
                    RED,
                    3);
            maintained(
                    zPrefix + "DSA",
                    zTitle + "DSA 切断断丝报警",
                    centre.shift(offset, 0),
                    RED,
                    5.6);
        }
        i = 0;
        if (r.la || r.da) {
            aux(r, i++, false, "ZQA", "总取消", RED);
            auxLamp(r, i++, false, "3'", "3'", YELLOW);
            aux(r, i++, false, "ZRA", "总人解", RED);
            auxLamp(r, i++, false, "30\"", "30\"", YELLOW);
        }
        for (var trackId : r.qTracks) {
            var dev = p.plan.devices.get(trackId);
            String shortName = p.names.getOrDefault(trackId, dev == null ? trackId : dev.title());
            var q = new XY(x(r, i++, r.bottom), p.height - p.blockRows - 1.5);
            labels.add(new Label(shortName + "解", q.shift(0, -.78), 6));
            caption(trackId, "SGA");
            button(trackId, "SGA", shortName + " SGA 故障解锁", q, RED, 6.1);
        }
        aux(r, i++, false, "TGA", "接通光带", WHITE);
        if (!r.groups.isEmpty()) {
            aux(r, i++, false, "TCA", "道岔表示", WHITE);
        }
        aux(r, i++, false, "GDA", "轨道停电", WHITE);
        aux(r, i++, false, "ZFDA", "电源切换", WHITE);
        if (r.entry) {
            for (var g : r.guides) {
                var q = new XY(x(r, i++, r.bottom), p.height - p.blockRows - 1.5);
                labels.add(new Label(g.label() + "引导", q.shift(0, -.78), 7));
                caption(g.id(), "YA");
                button(g.id(), "YA", g.label() + " YA 引导按钮", q, WHITE, 6.1);
            }
            aux(r, i, false, "YZSA", "引导总锁", WHITE);
        }
    }

    private static String arm(int side, int slope) {
        return (side < 0 ? "左" : "右") + (slope == 0 ? "直" : slope * side < 0 ? "上" : "下");
    }

    private void junction(Fork f) {
        var directions = new ArrayList<String>();
        var arcs = new ArrayList<List<XY>>();
        var tips = new ArrayList<XY>();
        var slopes = new ArrayList<Integer>();
        var ends = new ArrayList<Integer>();
        Set<String> contacts = new HashSet<>();
        var measured = p.map.forks.get(f.node());
        boolean fan = f.arms().size() >= 5;
        XY here = null;
        if (fan) {
            var stem =
                    f.arms().stream()
                            .filter(a -> !measured.exits().contains(a.r().edge()))
                            .findFirst()
                            .orElseThrow(() -> new Limit(f.name() + " 号岔缺少引入线"));
            var path = p.paths.get(stem.r());
            here = (stem.fromA() ? path.firstEntry() : path.lastEntry()).getValue();
        }
        var labelsByArm = new ArrayList<String>();
        var exitTips = new LinkedHashMap<Integer, XY>();
        int vertical = 0;
        for (var a : f.arms()) {
            var path = p.paths.get(a.r());
            var head = a.fromA() ? path.firstEntry() : path.lastEntry();
            XY q = head.getValue();
            if (here == null) here = q;
            if (!here.equals(q) && !(fan && here.y() == q.y() && Math.abs(here.x() - q.x()) == 2))
                throw new Limit(f.name() + " 号岔岔尖未对齐");
            XY next =
                    (a.fromA() ? path.higherEntry(head.getKey()) : path.lowerEntry(head.getKey()))
                            .getValue();
            double dx = next.x() - q.x(), dy = next.y() - q.y();
            if (Math.abs(dx) < EPS
                    || Math.abs(dy) > EPS && Math.abs(Math.abs(dx) - Math.abs(dy)) > EPS)
                throw new Limit(f.name() + " 号岔未对准单元边中点");
            int end = dx > 0 ? 1 : -1, slope = (int) Math.round(dy / dx);
            labelsByArm.add(
                    measured != null && !measured.exits().isEmpty()
                            ? measured.outlet(measured.exits().indexOf(a.r().edge()))
                            : arm(end, slope));
            if (!contacts.add(q.x() + "/" + end + "/" + slope))
                throw new Limit(f.name() + " 号岔有两条岔臂共用出口");
            ends.add(end);
            slopes.add(slope);
            vertical += slope * end;
            tips.add(q.shift(.38 * end, .38 * slope * end));
            if (measured != null) {
                int index = measured.exits().indexOf(a.r().edge());
                if (index >= 0) exitTips.put(index, tips.getLast());
            }
        }
        if (!centers.add(here)) throw new Limit(f.name() + " 号岔与另一处岔心重合");
        boolean cross = Collections.frequency(ends, 1) == 2 && Collections.frequency(ends, -1) == 2;
        if (cross && (!slopes.contains(0) || new HashSet<>(slopes).size() != 2))
            throw new Limit(f.name() + " 号交叉对向岔臂未在竖缝对齐");
        var drawn = new HashSet<Integer>();
        for (int i = 0; i < ends.size(); i++)
            for (int j : f.to().get(i)) {
                if (ends.get(i).equals(ends.get(j)))
                    throw new Limit(f.name() + " 号岔需要同侧折返，无法拼成贯通单元");
                directions.add(labelsByArm.get(i) + " → " + labelsByArm.get(j));
                if (cross
                        && !slopes.get(i).equals(slopes.get(j))
                        && drawn.add(Math.min(i, j) * 4 + Math.max(i, j)))
                    arcs.add(List.of(tips.get(i), here, tips.get(j)));
            }
        if (f.selectable() && !f.name().isEmpty())
            labels.add(
                    new Label(
                            f.name(),
                            here.shift(
                                    ends.stream().mapToInt(Integer::intValue).sum() >= 0
                                            ? .18
                                            : -.18,
                                    vertical > 0 ? -.31 : .31),
                            8));
        junctions.add(new Junction(f.id(), f.name(), here, directions, arcs, Map.copyOf(exitTips)));
    }

    // TD5 units 11, 33 and 36. Distances are measured from the signal boundary,
    // in the direction of travel. Only the first aperture has a post.
    private void repeater(Head g, XY row, double first, double post, Hue... colors) {
        for (int i = 0; i < colors.length; i++) {
            var hue = colors[i];
            String code =
                    switch (hue) {
                        case RED -> "红";
                        case GREEN -> "绿";
                        case WHITE -> "白";
                        default -> throw new IllegalArgumentException("未知复示器灯色");
                    };
            var id = element(g.id(), code, g.label() + " 复示" + code, Role.LAMP);
            var center = row.shift(g.sign() * (first + 7 * i) / WIDTH, 0);
            fixtures.add(new Fixture(id, center, hue, 2.65, i == 0 ? -g.sign() * post : 0));
        }
    }

    private void signals() {
        var slots = new HashSet<String>();
        for (var g : p.signals) {
            XY q = p.point(g.rail(), g.gate().point().at());
            int s = g.sign();
            if (!q.equals(p.cell(p.col(g.u()), p.row(g.gate().point().xyz())))
                    || centers.contains(q)) throw new Limit("信号机 " + g.label() + " 与光带接点冲突");
            if (!slots.add(q.shift((g.entry() ? .5 : -.5) * s, 0) + "/" + s))
                throw new Limit(g.label() + " 的复示器与其他单元重合");
            XY cap = q.shift(-s * (g.entry() ? .5 : 1.5), 0);
            if (g.la()) {
                if (!buttons.add(cap)) throw new Limit(g.label() + " 的列车按钮与其他按钮重合");
                button(g.id(), "LA", g.label() + " LA", cap, GREEN, 4.6);
            }
            XY pos = q.shift(0, -s * .29);
            if (g.entry()) repeater(g, pos, 15, 10, RED, WHITE, GREEN);
            else if (g.la() && g.da()) repeater(g, pos, -20, 7.5, WHITE, GREEN);
            else if (g.la()) repeater(g, pos, -22, 10, GREEN);
            else if (g.da()) repeater(g, pos, -20, 7.5, WHITE);
            else lamp(g.id(), "rep", g.label() + " 复示", pos.shift(-s * .81, 0), WHITE, 3.3);
            if (g.da())
                button(g.id(), "DA", g.label() + " DA", pos.shift(-s * .84, 0), WHITE, 4.05);
            var label = g.la() ? cap.shift(0, -s * .29) : pos.shift(-s * (g.da() ? .19 : .32), 0);
            labels.add(new Label(g.label(), label, g.entry() ? 8 : 6));
            caption(g.id(), g.la() ? "LA" : g.da() ? "DA" : "rep");
        }
        for (var ins : p.map.insulators) {
            var j = ins.point();
            var r = p.rail(j, true);
            var a = p.point(r, j.at() - .00001);
            var b = p.point(r, j.at() + .00001);
            cuts.add(
                    new Cut(
                            p.point(r, j.at()),
                            Math.atan2((b.y() - a.y()) * HEIGHT, (b.x() - a.x()) * WIDTH)));
        }
    }

    private record Stock(String label, String id, double length) {}

    private record Limits(double head, double tail) {}

    private final Map<Stock, Limits> thresholds = new HashMap<>();

    // The two central units (3H) belong to the entire stock, including a
    // stock split across multiple measured edges. See fig. 9-2, pp. 117, 120.
    private static double distanceAt(NavigableMap<Double, Double> ruler, double x) {
        var a = ruler.floorEntry(x);
        var b = ruler.ceilingEntry(x);
        if (a.getKey().equals(b.getKey())) return a.getValue();
        double t = (x - a.getKey()) / (b.getKey() - a.getKey());
        return a.getValue() + t * (b.getValue() - a.getValue());
    }

    private record Hit(Stock stock, double offset, boolean reverse) {}

    private final Map<Rail, NavigableMap<Double, Hit>> spans = new IdentityHashMap<>();

    private void stocks() {
        var names = new HashSet<String>();
        for (var s : p.stocks) {
            String name = s.name();
            String label =
                    switch (name) {
                        case "I" -> "ⅠG";
                        case "II" -> "ⅡG";
                        default -> name.endsWith("道") || name.endsWith("G") ? name : name + "G";
                    };
            if (!names.add(label)) throw new Limit("股道标识重复 " + label);
            var legs = s.path();
            var stock =
                    new Stock(
                            label,
                            key(p.area + "/stock/" + s.id()),
                            legs.stream().mapToDouble(Leg::length).sum());
            if (stock.length < EPS) throw new Limit(label + " 缺少股道路径");
            double cursor = 0;
            var ruler = new TreeMap<Double, Double>();
            ruler.put(0d, 0d);
            String last = null, first = null;
            for (var leg : legs) {
                if (leg.length() < EPS) throw new Limit(label + " 有长度为零的轨道段");
                boolean rev = leg.from() > leg.to();
                var edges = p.edges.getOrDefault(leg.edge(), List.of());
                double at = leg.from();
                for (var r : rev ? edges.reversed() : edges) {
                    double a = Math.max(Math.min(leg.from(), leg.to()), r.lo()),
                            b = Math.min(Math.max(leg.from(), leg.to()), r.hi());
                    if (b - a < EPS) continue;
                    double start = rev ? b : a, stop = rev ? a : b;
                    if (Math.abs(start - at) > EPS || last != null && !last.equals(r.vertex(start)))
                        throw new Limit(label + " 的股道路径不连续");
                    if (first == null) first = r.vertex(start);
                    last = r.vertex(stop);
                    var cuts = spans.computeIfAbsent(r, k -> new TreeMap<>());
                    var prev = cuts.floorEntry(a);
                    if (prev != null && prev.getValue() != null
                            || !cuts.subMap(a, false, b, false).isEmpty())
                        throw new Limit(label + " 的路径重复或与其他股道重叠");
                    cuts.put(a, new Hit(stock, rev ? cursor + b - a : cursor, rev));
                    cuts.putIfAbsent(b, null);
                    var steps = new TreeMap<>(p.paths.get(r).subMap(a, false, b, false));
                    steps.put(stop, p.point(r, stop));
                    XY lastPoint = p.point(r, start);
                    for (var step : (rev ? steps.descendingMap() : steps).entrySet()) {
                        var point = step.getValue();
                        double length =
                                Math.hypot(
                                        point.x() - lastPoint.x(),
                                        (point.y() - lastPoint.y()) * HEIGHT / WIDTH);
                        ruler.put(
                                ruler.lastKey() + length, cursor + Math.abs(step.getKey() - start));
                        lastPoint = point;
                    }
                    cursor += b - a;
                    at = stop;
                }
                if (Math.abs(at - leg.to()) > EPS)
                    throw new Limit(label + " 的路径未完整测绘 " + leg.edge());
            }
            if (s.pins().size() == 2) {
                Point a = s.pins().getFirst(), b = s.pins().getLast();
                if (!(pin(a, first) && pin(b, last) || pin(b, first) && pin(a, last)))
                    throw new Limit(label + " 的登记端点与股道路径不一致");
            }
            double distance = ruler.lastKey();
            if (distance < EPS) throw new Limit(label + " 在盘面上的长度为零");
            // Keep shorter hand-drawn stock legible if it cannot fit four complete units.
            double margin = (distance - Math.min(2, distance / 2)) / 2;
            thresholds.put(
                    stock,
                    new Limits(distanceAt(ruler, margin), distanceAt(ruler, distance - margin)));
            XY q = p.point(p.rail(s.point(), true), s.point().at());
            labels.add(new Label(label, new XY(Math.floor(q.x()) + .5, q.y() - .31), 8));
        }
    }

    private boolean pin(Point pin, String vertex) {
        for (var r : p.edges.getOrDefault(pin.edge(), List.of()))
            if (pin.at() >= r.lo() - EPS
                    && pin.at() <= r.hi() + EPS
                    && vertex.equals(r.vertex(pin.at()))) return true;
        return false;
    }

    private void strips() {
        var dark = new LinkedHashSet<String>();
        var lit = new HashSet<String>();
        for (var span : p.plan.spans.values()) {
            if (!span.area().equals(p.area)) continue;
            var piece = p.plan.ranges.get(span.id());
            var rail = piece.rail();
            var stock = spans.getOrDefault(rail, Collections.emptyNavigableMap());
            var limits =
                    new TreeSet<>(stock.subMap(piece.start(), false, piece.stop(), false).keySet());
            limits.add(piece.start());
            limits.add(piece.stop());
            for (var e : stock.entrySet()) {
                var h = e.getValue();
                if (h == null) continue;
                var bounds = thresholds.get(h.stock);
                for (double distance : new double[] {bounds.head, bounds.tail}) {
                    double at = e.getKey() + (distance - h.offset) * (h.reverse ? -1 : 1);
                    if (at > Math.max(e.getKey(), piece.start()) + EPS
                            && at < Math.min(stock.higherKey(e.getKey()), piece.stop()) - EPS)
                        limits.add(at);
                }
            }
            int index = 0;
            for (double a : limits) {
                if (a == piece.stop()) break;
                double b = limits.higher(a);
                String id;
                var e = stock.floorEntry(a);
                if (e != null && e.getValue() != null) {
                    Hit h = e.getValue();
                    double where = h.offset + ((a + b) * .5 - e.getKey()) * (h.reverse ? -1 : 1);
                    var bounds = thresholds.get(h.stock);
                    boolean mid = where > bounds.head && where < bounds.tail;
                    String title = h.stock.label + (mid ? " 中段" : " 两端");
                    if (p.plan.members.getOrDefault(h.stock.id, List.of()).size() > 1)
                        title += " " + p.plan.devices.get(span.track()).title();
                    id =
                            element(
                                    h.stock.id,
                                    span.track() + (mid ? "middle" : "ends"),
                                    title,
                                    Role.BAND);
                } else {
                    var title =
                            p.names.getOrDefault(
                                            span.track(), p.plan.devices.get(span.track()).title())
                                    + " · "
                                    + (strips.size() + 1);
                    id = element(span.id(), "strip" + index++, title, Role.BAND);
                }
                var path = new ArrayList<XY>();
                path.add(p.point(rail, a));
                path.addAll(p.paths.get(rail).subMap(a, false, b, false).values());
                path.add(p.point(rail, b));
                strips.add(new Strip(id, span.track(), path));
                dark.add(span.track());
                for (int k = 1; k < path.size(); k++) {
                    var u = path.get(k - 1);
                    var v = path.get(k);
                    boolean vertical = Math.abs(u.x() - v.x()) < EPS;
                    double x = vertical ? u.y() : u.x(), z = vertical ? v.y() : v.x();
                    for (int n = (int) Math.ceil(2 * Math.min(x, z) - .5 - EPS);
                            n < Math.ceil(2 * Math.max(x, z) - .5 - EPS);
                            n++)
                        if (vertical
                                || u.y() != v.y()
                                || !buttons.contains(new XY(n / 2 + .5, u.y())))
                            lit.add(span.track());
                }
            }
        }
        dark.removeAll(lit);
        if (!dark.isEmpty())
            throw new Limit(
                    "绝缘区段 " + p.plan.devices.get(dark.iterator().next()).title() + " 没有可见光窗");
    }

    private void blocks() {
        if (p.blockModes.isEmpty()) return;
        int n = p.blockModes.size();
        double slotWidth = (double) p.width / n;
        double y = p.height - 1.8;
        int idx = 0;
        for (var entry : p.blockModes.entrySet()) {
            String gateId = entry.getKey();
            var kind = entry.getValue();
            String source = "block/" + gateId;
            int firstLabel = labels.size();
            int firstFixture = fixtures.size();
            String gateName = p.names.getOrDefault(gateId, p.plan.devices.get(gateId).title());
            double cx = (idx + 0.5) * slotWidth;
            if (kind.direction()) {
                labels.add(new Label(p.plan.signals.get(gateId).withDirection(gateName)
                        + " 自动闭塞", new XY(cx, y - 1.35), 7));
                if (kind == BlockKind.REVERSE) {
                    maintained(source, "YGFA", gateName + " 允许改方", new XY(cx - 3, y), GREEN, 5.8);
                    labels.add(new Label("允改", new XY(cx - 3, y - .72), 6));
                }
                maintained(source, "ZFZA", gateName + " 总辅助", new XY(cx - 1.9, y), RED, 5.8);
                labels.add(new Label("总辅", new XY(cx - 1.9, y - .72), 6));
                button(source, "JFA", gateName + " 接车辅助", new XY(cx - .8, y), YELLOW, 5.8);
                labels.add(new Label("接辅", new XY(cx - .8, y - .72), 6));
                button(source, "FFA", gateName + " 发车辅助", new XY(cx + .3, y), GREEN, 5.8);
                labels.add(new Label("发辅", new XY(cx + .3, y - .72), 6));
                lamp(source, "JQD", gateName + " 接车方向", new XY(cx + 1.35, y), YELLOW, 4);
                lamp(source, "FQD", gateName + " 发车方向", new XY(cx + 2.05, y), GREEN, 4);
                lamp(source, "JQD_R", gateName + " 监督区间", new XY(cx + 2.75, y), RED, 4);
                lamp(source, "FZD", gateName + " 辅助办理", new XY(cx + 3.45, y), WHITE, 4);
                idx++;
                continue;
            }
            labels.add(
                    new Label(
                            p.plan.signals.get(gateId).withDirection(gateName)
                                    + (kind.d64() ? " 64D闭塞" : kind.send() ? " 64F 发车" : " 64F 接车")
                                    + (kind.axle() && !kind.d64() ? " 仅监测，须人工复原" : ""),
                            new XY(cx, y - 1.35),
                            7));
            if (kind.d64()) {
                if (kind != BlockKind.STATION) {
                    button(source, "BSA", gateName + " 闭塞", new XY(cx - 2.4, y), GREEN, 5.8);
                    labels.add(new Label("闭塞", new XY(cx - 2.4, y - .72), 6));
                }
                button(source, "FUA", gateName + " 复原", new XY(cx - 1.2, y), YELLOW, 5.8);
                labels.add(new Label("复原", new XY(cx - 1.2, y - .72), 6));
                button(source, "SGA", gateName + " 事故(铅封)", new XY(cx, y), RED, 5.8);
                labels.add(new Label("事故·铅封", new XY(cx, y - .72), 6));
                lamp(source, "JBD_Y", gateName + " 接车黄", new XY(cx + 1.0, y - .4), YELLOW, 3.6);
                lamp(source, "JBD_G", gateName + " 接车绿", new XY(cx + 1.6, y - .4), GREEN, 3.6);
                lamp(source, "JBD_R", gateName + " 接车红", new XY(cx + 2.2, y - .4), RED, 3.6);
                lamp(source, "FBD_Y", gateName + " 发车黄", new XY(cx + 1.0, y + .4), YELLOW, 3.6);
                lamp(source, "FBD_G", gateName + " 发车绿", new XY(cx + 1.6, y + .4), GREEN, 3.6);
                lamp(source, "FBD_R", gateName + " 发车红", new XY(cx + 2.2, y + .4), RED, 3.6);
                lamp(source, "JGD", gateName + " 接近/电铃", new XY(cx + 3.0, y), RED, 4.0);
            } else {
                button(
                        source,
                        kind.send() ? "YGA" : "FUA",
                        gateName + (kind.send() ? " 发车预告" : " 人工到达复原"),
                        new XY(cx - 1.4, y),
                        kind.send() ? GREEN : YELLOW,
                        5.8);
                labels.add(new Label(kind.send() ? "预告" : "复原", new XY(cx - 1.4, y - .72), 6));
                lamp(source, "OPEN", gateName + " 开通", new XY(cx, y), GREEN, 4.2);
                labels.add(new Label(kind.send() ? "开通" : "空闲", new XY(cx, y - .72), 6));
                lamp(source, "LOCKED", gateName + " 占用", new XY(cx + 1.4, y), RED, 4.2);
                labels.add(new Label("占用", new XY(cx + 1.4, y - .72), 6));
            }
            if (kind.axle()) {
                double base = y;
                y -= 2.4;
                lamp(source, "BAND_R", gateName + " 计轴红", new XY(cx - 2.3, y), RED, 4.2);
                lamp(source, "BAND_W", gateName + " 计轴白", new XY(cx - 1.4, y), WHITE, 4.2);
                if (kind == BlockKind.STATION)
                    lamp(source, "FQD", gateName + " 发车方向", new XY(cx - 0.5, y), GREEN, 4.2);
                if (kind == BlockKind.STATION)
                    lamp(source, "JQD", gateName + " 接车方向", new XY(cx + 0.4, y), YELLOW, 4.2);
                lamp(source, "GZD", gateName + " 故障告警", new XY(cx + 1.3, y), RED, 4.2);
                button(source, "FLA", gateName + " 复零", new XY(cx + 2.4, y), YELLOW, 5.8);
                labels.add(new Label("复零", new XY(cx + 2.4, y - .72), 6));
                y = base;
            }
            if (fixtures.size() > firstFixture) {
                var owned = lettering.computeIfAbsent(fixtures.get(firstFixture).element(), k -> new ArrayList<>());
                for (int i = firstLabel; i < labels.size(); i++) owned.add(i);
            }
            idx++;
        }
    }

    Td5Layout finish() {
        for (var f : p.forks) junction(f);
        signals();
        for (var r : racks) instruments(r);
        stocks();
        strips();
        blocks();
        return new Td5Layout(
                p.area, p.width, p.height, elements, strips, fixtures, labels, junctions, cuts);
    }
}
