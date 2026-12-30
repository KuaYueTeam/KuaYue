package cn.kycraft.kuayue.interlocking.plan;

import cn.kycraft.kuayue.interlocking.survey.*;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Pure derivation from a set of paper snapshots. Occupation connectivity and permitted train
 * movements have deliberately different adjacency rules.
 */
public final class InterlockingPlan {
    public enum AreaKind {
        STATION,
        INTERVAL
    }

    public enum Kind {
        AREA("站场/区间"),
        SIGNAL("信号机"),
        TRACK("绝缘区段"),
        SIGNAL_SECTION("信号区段"),
        POINTS("道岔"),
        JOINT("绝缘节"),
        AXLE_COUNTER("计轴点"),
        TERMINAL("站间端子"),
        ROUTE("进路"),
        BLOCK("闭塞分区"),
        STOCK("股道"),
        ROUTES("进路组"),
        TRACKS("轨道组"),
        BUTTON("按钮"),
        INDICATOR("盘面表示"),
        BUS("总线"),
        COMBINATION("组合");
        public final String title;

        Kind(String title) {
            this.title = title;
        }
    }

    public record Device(String id, Kind kind, String area, String title, Vec3 point) {}

    public record Ends(String a, String b, String rail) {}

    public final Map<String, Ends> ends = new LinkedHashMap<>();
    public final Map<String, String> sites = new LinkedHashMap<>();

    public record Span(String id, String area, String track, List<Vec3> line) {}

    /** Adjacent rail spans can share a circuit. Leaving it and returning loses position information. */
    public static Optional<String> repeatedCircuit(List<String> tracks) {
        var seen = new HashSet<String>();
        String previous = null;
        for (var track : tracks) {
            if (!track.equals(previous) && !seen.add(track)) return Optional.of(track);
            previous = track;
        }
        return Optional.empty();
    }

    public record Way(
            String id,
            String area,
            String from,
            String to,
            List<String> spans,
            List<String> tracks,
            Map<String, String> points,
            boolean block,
            double length) {}

    public final Map<String, Device> devices = new LinkedHashMap<>();
    public final Map<String, Way> ways = new LinkedHashMap<>();
    private final Map<String, String> receivingButtons = new HashMap<>();

    /** The itinerary still reaches the far signal. The operator presses the near button. */
    public String terminal(Way w) {
        return receivingButtons.getOrDefault(w.id(), w.to());
    }

    public final Map<String, Vec3> directions = new HashMap<>();
    public final Map<String, Gate> signals = new LinkedHashMap<>();
    // Geometry between the two exit signals. members keeps the actual occupation inputs.
    final Set<String> stockSpans = new LinkedHashSet<>();
    public final Map<String, List<String>> members = new LinkedHashMap<>();

    public record SpanRange(Rail rail, double start, double stop) {}

    final Map<String, SpanRange> ranges = new HashMap<>();

    /** True for surveyed geometry between the two stock exits, independent of circuit grouping. */
    public boolean stockSpan(String spanId) {
        return stockSpans.contains(spanId);
    }

    public SpanRange spanRange(String spanId) {
        return ranges.get(spanId);
    }
    public final Map<String, Span> spans = new LinkedHashMap<>();
    public final Map<String, Integer> machineSlots = new HashMap<>();
    public final Map<String, MeasuredFork> measured = new HashMap<>();
    public final Map<String, Map<String, Integer>> wayExits = new LinkedHashMap<>();

    public static String driveId(String site, int slot) {
        return slot == 0 ? site : key(site + "/blade/" + slot);
    }

    public List<String> drives(String site) {
        var fork = measured.get(site);
        if (fork == null) return List.of();
        var ids = new ArrayList<String>();
        for (int i = 0; i + 1 < fork.exits().size(); i++)
            if (fork.installed(i)) ids.add(driveId(key("points/" + site), i));
        return ids;
    }

    public final Set<String> incompleteWays = new HashSet<>();
    public final Map<String, List<String>> arms = new LinkedHashMap<>();
    public final Set<String> external = new LinkedHashSet<>();
    public final Map<String, AreaKind> areaKinds = new LinkedHashMap<>();
    public final Set<String> managedAreas = new LinkedHashSet<>();
    public final List<String> warnings = new ArrayList<>();
    public final Map<String, List<String>> boundaries = new LinkedHashMap<>();

    // Rail samples run in canonical chainage order. Keep the side as well as the
    // joint, so the two dead ends of a single joint cannot be bound interchangeably.
    public record JointEnd(String joint, boolean increasing) {}

    private final Map<String, List<JointEnd>> jointEnds = new HashMap<>();

    public List<JointEnd> jointEnds(String track) {
        return jointEnds.getOrDefault(track, List.of());
    }

    public final Map<String, Point> jointLocations = new HashMap<>();
    public final Map<String, SurveyRails.AxlePoint> axlePoints = new LinkedHashMap<>();
    public final Map<String, Vec3> axleTangents = new LinkedHashMap<>();
    private final Map<String, List<String>> trackJoints = new LinkedHashMap<>();
    private final Set<String> owned = new HashSet<>();
    private final Map<String, String> vertexJoints = new HashMap<>();
    private final Map<String, String> nodeSites = new HashMap<>();
    private final Map<String, List<Piece>> adjacent = new LinkedHashMap<>();

    public String siteForNode(String dimension, String node) {
        String fallback = dimension + "/node/" + node;
        return nodeSites.getOrDefault(fallback, fallback);
    }
    private final Map<String, Piece> pieces = new LinkedHashMap<>();
    private final List<Sheet> sheets = new ArrayList<>();
    private final Map<String, Sheet> byArea = new HashMap<>();
    // Store the local rail address on each side. Rebuilding a track graph can change edge ids.
    private final Map<String, Map<String, Point>> boundaryPoints = new LinkedHashMap<>();
    // Both facing signals at a cut describe the same physical continuation into this sheet.
    private final Map<String, Set<Sheet>> intervalCuts = new HashMap<>();
    private final Map<String, List<Leg>> blockPaths = new HashMap<>();

    public Point boundaryPoint(String id, String area) {
        return boundaryPoints.getOrDefault(id, Map.of()).get(area);
    }

    public List<Leg> blockPath(String way) {
        return blockPaths.getOrDefault(way, List.of());
    }

    public static String key(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    public static InterlockingPlan build(List<SurveyDocument> docs, Set<UUID> managed) {
        return fromRailway(SurveySnapshots.capture(docs), managed);
    }

    public static InterlockingPlan fromRailway(RailwaySnapshot snapshot, Set<UUID> managed) {
        var docs = snapshot.areas();
        if (docs.isEmpty()) throw new IllegalArgumentException("请先装入已测绘的图幅");
        var plan = new InterlockingPlan();
        var managedIds = new HashSet<UUID>();
        if (managed != null) managedIds.addAll(managed);
        else for (var d : docs) if (d.id() != null) managedIds.add(d.id());
        var names = new HashSet<UUID>();
        for (var d :
                docs.stream()
                        .sorted(
                                Comparator.comparing(
                                        RailwaySnapshot.Area::id,
                                        Comparator.nullsLast(Comparator.naturalOrder())))
                        .toList()) {
            if (d.map() == null || d.id() == null || d.map().rails.isEmpty())
                throw new IllegalArgumentException("图册含未测绘图幅");
            if (!names.add(d.id())) {
                plan.warnings.add("重复图幅只读一次 " + d.name());
                continue;
            }
            if (managedIds.contains(d.id())) plan.managedAreas.add(d.id().toString());
            plan.sheets.add(plan.new Sheet(d));
        }
        plan.tracks();
        for (var sheet : plan.sheets) sheet.trace();
        plan.external.addAll(plan.signals.keySet());
        plan.external.removeAll(plan.owned);
        for (var d : plan.devices.values())
            if (d.kind != Kind.AREA
                    && d.kind != Kind.ROUTE
                    && d.kind != Kind.BLOCK
                    && !plan.managedAreas.contains(d.area()))
                plan.external.add(d.id);
        for (var id : plan.external)
            if (plan.signals.containsKey(id)
                    && !plan.owned.contains(id)
                    && !plan.signals.get(id).boundary())
                plan.warnings.add("信号机方向无轨道 " + plan.devices.get(id).title);
        for (var entry : plan.arms.entrySet())
            if (entry.getValue().size() > 2)
                plan.warnings.add(plan.devices.get(entry.getKey()).title + " 有多于两种走向，请复核");
        plan.describeDivisions();
        plan.sheets.clear();
        plan.byArea.clear();
        plan.intervalCuts.clear();
        plan.pieces.clear();
        plan.adjacent.clear();
        return plan;
    }

    // Find a station on the protected piece of line. Other pieces of the same
    // interval drawing, and stations beyond another division, are not evidence.
    private void describeDivisions() {
        signals.forEach((id, signal) -> {
            if (!signal.division()) return;
            var device = devices.get(id);
            var sheet = byArea.get(device.area());
            var candidates = new HashSet<String>();
            if (owned.contains(id)) {
                if (areaKinds.get(sheet.area) == AreaKind.STATION) candidates.add(sheet.area);
                else for (var gate : sheet.doc.map().gates) {
                    if (!gate.entry()) continue;
                    var path = sheet.doc.map().betweenBoundaries(signal.point(), gate.point(), signal.forward());
                    if (path.isEmpty()) continue;
                    var end = sheet.cutVertex.get(gate.point().key());
                    for (var station : sheet.gates.getOrDefault(end, List.of())) {
                        if (!signals.get(station).entry()) continue;
                        for (var area : boundaries.get(station)) {
                            if (areaKinds.get(area) == AreaKind.STATION) candidates.add(area);
                        }
                    }
                }
            }
            String owner = candidates.size() == 1 ? devices.get(candidates.iterator().next()).title() + "管" : "管辖待定";
            devices.put(id, new Device(id, device.kind(), device.area(),
                    SurveySignalNumbers.label(signal) + "〔" + owner + "〕", device.point()));
        });
    }

    public List<String> of(Kind kind) {
        return devices.values().stream().filter(o -> o.kind == kind).map(Device::id).toList();
    }

    public List<String> joints(String track) {
        return trackJoints.getOrDefault(track, List.of());
    }

    public List<String> next(String way, boolean forward) {
        var w = ways.get(way);
        if (w == null) return List.of();
        return ways.values().stream()
                .filter(t -> !w.equals(t) && (forward ? w.to.equals(t.from) : w.from.equals(t.to)))
                .map(Way::id)
                .toList();
    }

    private record Piece(
            String id, String area, String a, String b, Rail rail, double lo, double hi) {
        List<Vec3> shape() {
            var line = new ArrayList<Vec3>();
            line.add(rail.xyz(lo));
            for (int i = 1; i < rail.shape().size() - 1; i++) {
                double at = rail.lo() + (rail.hi() - rail.lo()) * i / (rail.shape().size() - 1);
                if (at > lo && at < hi) line.add(rail.shape().get(i));
            }
            line.add(rail.xyz(hi));
            return List.copyOf(line);
        }
    }

    private record Step(Piece p, boolean forward) {
        String end() {
            return forward ? p.b : p.a;
        }

        Leg leg() {
            return new Leg(p.rail.edge(), forward ? p.lo : p.hi, forward ? p.hi : p.lo);
        }
    }

    // A signal never splits a physical track circuit. Join fragments across sheet cuts
    // unless there is an actual electrical joint at that vertex.
    private void tracks() {
        var seen = new HashSet<String>();
        int number = 0;
        for (var seed : pieces.values()) {
            if (!seen.add(seed.id)) continue;
            var connected = new ArrayList<Piece>();
            connected.add(seed);
            var ends = new TreeSet<String>();
            var joints = new LinkedHashSet<String>();
            var sides = new LinkedHashSet<JointEnd>();
            for (int n = 0; n < connected.size(); n++) {
                var part = connected.get(n);
                for (var v : List.of(part.a, part.b)) {
                    var joint = vertexJoints.get(v);
                    if (joint != null) {
                        joints.add(joint);
                        sides.add(new JointEnd(joint, part.a.equals(v)));
                        ends.add(joint + (part.a.equals(v) ? "+" : "-"));
                        continue;
                    }
                    var neighbours = adjacent.get(v);
                    if (neighbours.size() == 1) ends.add("end/" + v);
                    for (var other : neighbours) if (seen.add(other.id)) connected.add(other);
                }
            }
            String track = key("track/" + (ends.isEmpty() ? seed.id : ends.toString()));
            if (devices.containsKey(track)) {
                warnings.add("区段边界重合 " + devices.get(track).title());
                track = key(track + "/" + seed.id);
            }
            String ownerArea = seed.area;
            if (!managedAreas.contains(ownerArea)) {
                for (var part : connected) {
                    if (managedAreas.contains(part.area)) {
                        ownerArea = part.area;
                        break;
                    }
                }
            }
            devices.put(
                    track,
                    new Device(
                            track, Kind.TRACK, ownerArea, ++number + "G", seed.rail.xyz(seed.lo)));
            trackJoints.put(track, List.copyOf(joints));
            jointEnds.put(track, List.copyOf(sides));
            for (var p : connected) {
                spans.put(p.id, new Span(p.id, p.area, track, p.shape()));
                ranges.put(p.id, new SpanRange(p.rail, p.lo, p.hi));
            }
        }
    }

    private final class Sheet {
        final RailwaySnapshot.Area doc;
        final String area;
        final Map<String, List<Step>> arcs = new LinkedHashMap<>();
        final Map<String, List<String>> gates = new LinkedHashMap<>();

        final Map<String, String> pointIds = new HashMap<>();
        final Map<String, List<Point>> cuts = new HashMap<>();
        final Map<String, String> cutVertex = new HashMap<>();
        final AreaKind kind;

        Sheet(RailwaySnapshot.Area source) {
            doc = source;
            area = doc.id().toString();
            var map = doc.map();
            byArea.put(area, this);
            for (var point : map.divisions) {
                cut(point);
                String v = cutVertex.get(point.key());
                boundary(key("division/" + v), point);
            }
            for (var gate : map.gates) cut(gate.point());
            for (var joint : map.insulators) cut(joint.point());
            for (var rail : map.rails) addRail(rail);
            boolean hasInwardEntry =
                    map.gates.stream()
                            .filter(Gate::entry)
                            .anyMatch(
                                    g -> {
                                        var v = cutVertex.get(g.point().key());
                                        return arcs.getOrDefault(v, List.of()).stream()
                                                .anyMatch(
                                                        a ->
                                                                a.forward == g.forward()
                                                                        && sameEdge(g, a));
                                    });
            kind = hasInwardEntry ? AreaKind.STATION : AreaKind.INTERVAL;
            areaKinds.put(area, kind);
            var first = map.rails.getFirst();
            var name =
                    doc.name().isBlank()
                            ? (kind == AreaKind.INTERVAL ? "区间 " : "站场 ") + area.substring(0, 6)
                            : doc.name();
            devices.put(area, new Device(area, Kind.AREA, area, name, first.xyz(first.lo())));
            if (kind == AreaKind.INTERVAL)
                for (var point : map.divisions)
                    intervalCuts
                            .computeIfAbsent(cutVertex.get(point.key()), k -> new LinkedHashSet<>())
                            .add(this);
            for (var gate : map.gates) {
                var v = cutVertex.get(gate.point().key());
                var id = key("gate/" + v + "/" + gate.kind() + "/" + gate.forward());
                sites.put(id, v);
                var previous = signals.putIfAbsent(id, gate);
                if (previous != null
                        && !gate.entry()
                        && (!Objects.equals(gate.configuration(), previous.configuration())
                                || !previous.number().equals(gate.number())))
                    warnings.add("相邻图幅设备资料不同 " + previous.number() + " / " + gate.number());
                if (!gates.computeIfAbsent(v, k -> new ArrayList<>()).contains(id))
                    gates.get(v).add(id);
                if (gate.boundary()) boundary(id, gate.point());
                if (gate.division() && kind == AreaKind.INTERVAL)
                    intervalCuts.computeIfAbsent(v, k -> new LinkedHashSet<>()).add(this);
                boolean controls =
                        arcs.getOrDefault(v, List.of()).stream()
                                .anyMatch(a -> a.forward == gate.forward() && sameEdge(gate, a));
                if (controls && !owned.add(id)) {
                    warnings.add("图幅重复覆盖 " + gate.number() + "，共用同一份点灯图");
                    controls = false;
                }
                if (controls || previous == null) {
                    signals.put(id, gate);
                    if (controls && gate.terminal() != null) {
                        var terminalId = gate.terminal().id().toString();
                        var terminal =
                                new Device(
                                        terminalId,
                                        Kind.TERMINAL,
                                        area,
                                        gate.withDirection("端子 " + gate.number()),
                                        gate.point().xyz());
                        if (devices.putIfAbsent(terminalId, terminal) != null)
                            throw new IllegalArgumentException("重复端子");
                    }
                    Vec3 tangent =
                            map.rail(gate.point()) == null
                                    ? new Vec3(1, 0, 0)
                                    : map.tangent(gate.point());
                    directions.put(id, gate.forward() ? tangent : tangent.scale(-1));
                    devices.put(
                            id,
                            new Device(
                                    id,
                                    Kind.SIGNAL,
                                    area,
                                    SurveySignalNumbers.label(gate),
                                    gate.point().xyz()));
                }
            }
            for (var joint : map.insulators) {
                var v = cutVertex.get(joint.point().key());
                var id = key("joint/" + v);
                sites.put(id, v);
                vertexJoints.put(v, id);
                jointLocations.put(id, joint.point());
                devices.putIfAbsent(
                        id,
                        new Device(
                                id,
                                Kind.JOINT,
                                area,
                                "J" + (vertexJoints.size()),
                                joint.point().xyz()));
            }
            for (var axle : map.axleCounters) {
                var id = key("axle/" + doc.dimension() + "/" + axle.point().key());
                axlePoints.putIfAbsent(id, axle);
                var rail = map.rail(axle.point());
                if (rail != null) {
                    double span = Math.min(0.5, (rail.hi() - rail.lo()) * 0.5);
                    double lo = Math.max(rail.lo(), axle.point().at() - span);
                    double hi = Math.min(rail.hi(), axle.point().at() + span);
                    var delta = rail.xyz(hi).subtract(rail.xyz(lo));
                    if (delta.lengthSqr() > 1e-9) axleTangents.putIfAbsent(id, delta.normalize());
                }
                if (!devices.containsKey(id))
                    devices.put(
                            id,
                            new Device(
                                    id,
                                    Kind.AXLE_COUNTER,
                                    area,
                                    "JZ" + axlePoints.size(),
                                    axle.point().xyz()));
            }
            for (var entry : arcs.entrySet())
                if (entry.getValue().size() > 2) {
                    var s = entry.getValue().getFirst();
                    var id = key("points/" + entry.getKey());
                    pointIds.put(entry.getKey(), id);
                    String rawNode = s.p.rail.vertex(s.leg().from());
                    nodeSites.put(doc.dimension() + "/node/" + rawNode, entry.getKey());
                    var fork = doc.map().forks.get(rawNode);
                    if (fork != null) {
                        measured.put(entry.getKey(), fork);
                        if (fork.exits().isEmpty()
                                || Integer.bitCount(fork.fitted()) != fork.exits().size() - 1)
                            warnings.add("转辙机未装齐 " + s.p.rail.xyz(s.leg().from()));
                        for (int slot = 0; slot < fork.exits().size() - 1; slot++) {
                            if (!fork.installed(slot)) continue;
                            var drive = driveId(id, slot);
                            sites.put(drive, entry.getKey());
                            machineSlots.put(drive, slot);
                            devices.put(
                                    drive,
                                    new Device(
                                            drive,
                                            Kind.POINTS,
                                            area,
                                            (arms.size() + 1) + "号岔",
                                            s.p.rail.xyz(s.leg().from())));
                            arms.put(
                                    drive,
                                    List.of(key(drive + "/normal"), key(drive + "/reverse")));
                        }
                        continue;
                    }
                    sites.put(id, entry.getKey());
                    devices.put(
                            id,
                            new Device(
                                    id,
                                    Kind.POINTS,
                                    area,
                                    (arms.size() + 1) + "号岔",
                                    s.p.rail.xyz(s.leg().from())));
                    arms.put(id, new ArrayList<>());
                }
            for (var stock : doc.stocks())
                if (!stock.pending() && stock.point() != null) {
                    var id = key(area + "/stock/" + stock.id());
                    devices.put(
                            id,
                            new Device(id, Kind.STOCK, area, stock.name() + " 股", stock.point().xyz()));
                }
        }

        boolean sameEdge(Gate gate, Step s) {
            if (gate.point().edge().equals(s.p.rail.edge())) return true;
            // A shared signal may have been surveyed before an edge split on one side.
            return doc.map().gates.stream().anyMatch(local ->
                    local.kind() == gate.kind() && local.forward() == gate.forward()
                            && local.point().key().equals(gate.point().key())
                            && local.point().edge().equals(s.p.rail.edge()));
        }

        void boundary(String id, Point point) {
            boundaryPoints.computeIfAbsent(id, k -> new HashMap<>()).put(area, point);
            boundaries.computeIfAbsent(id, k -> new ArrayList<>()).add(area);
        }

        void cut(Point p) {
            cuts.computeIfAbsent(p.edge(), k -> new ArrayList<>()).add(p);
            cutVertex.put(p.key(), doc.dimension() + "/cut/" + p.key());
        }

        String vertex(Rail r, double x) {
            for (var p : cuts.getOrDefault(r.edge(), List.of()))
                if (Math.abs(p.at() - x) < EPS) return cutVertex.get(p.key());
            return doc.dimension() + "/node/" + r.vertex(x);
        }

        void addRail(Rail r) {
            var positions = new TreeSet<Double>();
            positions.add(r.lo());
            positions.add(r.hi());
            for (var p : cuts.getOrDefault(r.edge(), List.of()))
                if (p.at() > r.lo() + EPS && p.at() < r.hi() - EPS) positions.add(p.at());
            double lo = r.lo();
            for (double hi : positions.tailSet(lo, false)) {
                var a = vertex(r, lo);
                var b = vertex(r, hi);
                var id = key(area + "/" + r.edge() + "/" + a + "/" + b);
                var p = new Piece(id, area, a, b, r, lo, hi);
                if (pieces.putIfAbsent(id, p) == null) {
                    ends.put(id, new Ends(a, b, r.edge()));
                    arcs.computeIfAbsent(a, k -> new ArrayList<>()).add(new Step(p, true));
                    arcs.computeIfAbsent(b, k -> new ArrayList<>()).add(new Step(p, false));
                    adjacent.computeIfAbsent(a, k -> new ArrayList<>()).add(p);
                    adjacent.computeIfAbsent(b, k -> new ArrayList<>()).add(p);
                }
                lo = hi;
            }
        }

        void trace() {
            for (var stock : doc.stocks())
                if (!stock.pending() && stock.point() != null) {
                    var list = new LinkedHashSet<String>();
                    var path = stock.path();
                    boolean bounded = doc.map().betweenExits(path);
                    for (var leg : path)
                        for (var p : pieces.values())
                            if (p.area.equals(area)
                                    && p.rail.edge().equals(leg.edge())
                                    && p.lo < Math.max(leg.from(), leg.to()) - EPS
                                    && p.hi > Math.min(leg.from(), leg.to()) + EPS) {
                                if (bounded) stockSpans.add(p.id);
                                list.add(spans.get(p.id).track);
                            }
                    members.put(key(area + "/stock/" + stock.id()), List.copyOf(list));
                }
            for (var entry : gates.entrySet())
                for (var from : entry.getValue()) {
                    var gate = signals.get(from);
                    if (kind == AreaKind.INTERVAL && gate.kind() == SignalKind.SHUNT) continue;
                    for (var s : arcs.getOrDefault(entry.getKey(), List.of())) {
                        if (!sameEdge(gate, s)) continue;
                        boolean outbound = gate.entry() && kind == AreaKind.INTERVAL;
                        if (s.forward != (outbound ? !gate.forward() : gate.forward())) continue;
                        follow(from, entry.getKey(), s);
                    }
                }
        }

        private record Branch(Step next, int depth) {}

        void follow(String from, String origin, Step first) {
            // Explicit stack also handles multi-kilometre chains of short Create edges.
            var pending = new ArrayDeque<Branch>();
            var path = new ArrayList<Step>();
            var visited = new HashSet<String>();
            visited.add(origin);
            pending.push(new Branch(first, 0));
            int traversed = 0;
            while (!pending.isEmpty()) {
                var branch = pending.pop();
                while (path.size() > branch.depth) visited.remove(path.removeLast().end());
                var s = branch.next;
                if (!visited.add(s.end())) continue;
                path.add(s);
                if (++traversed > 200000) throw new IllegalArgumentException("岔路过多，请检查站场回路");
                boolean stop = false;
                var current = byArea.get(s.p.area);
                for (var to : current.gates.getOrDefault(s.end(), List.of())) {
                    var end = signals.get(to);
                    boolean facing = end.forward() == s.forward && current.sameEdge(end, s);
                    // A shunt target does not truncate a train route or a block section.
                    // At the end of a stub it also terminates the reverse shunt move.
                    if (end.kind() == SignalKind.SHUNT) {
                        if (kind == AreaKind.INTERVAL || signals.get(from).entry()) continue;
                        if (facing || arcs.get(s.end()).size() == 1) {
                            addWay(from, to, path);
                            if (signals.get(from).kind() == SignalKind.SHUNT) stop = true;
                        }
                        continue;
                    }
                    if (end.entry() || facing || (kind == AreaKind.STATION && end.division())) {
                        stop = true;
                        if (kind == AreaKind.INTERVAL || !(signals.get(from).entry() && end.entry()))
                            addWay(from, to, path);
                    }
                }
                if (stop) continue;
                // A registered stub ends at the buffer stop. Use its single throat
                // button as the destination and keep the entire stock in the route.
                if (kind == AreaKind.STATION
                        && signals.get(from).entry()
                        && current.arcs.getOrDefault(s.end(), List.of()).size() == 1) {
                    String exit = receivingButton("", path);
                    if (!exit.isEmpty()) addWay(from, exit, path);
                }
                for (var next : current.arcs.getOrDefault(s.end(), List.of()))
                    if (!visited.contains(next.end()) && current.doc.map().continues(s.leg(), next.leg()))
                        pending.push(new Branch(next, path.size()));
                // Cross a bare cut or the back of a passing signal to find the next facing signal.
                if (kind == AreaKind.INTERVAL) {
                    for (var other : intervalCuts.getOrDefault(s.end(), Set.of())) {
                        if (other == current) continue;
                        for (var next : other.arcs.getOrDefault(s.end(), List.of()))
                            if (continuesAcrossCut(s, next) && !visited.contains(next.end()))
                                pending.push(new Branch(next, path.size()));
                    }
                }
            }
        }

        private static boolean continuesAcrossCut(Step arriving, Step leaving) {
            if (arriving.p.rail.edge().equals(leaving.p.rail.edge()))
                return arriving.forward == leaving.forward;
            double inEnd = arriving.forward ? arriving.p.hi : arriving.p.lo;
            double inPrev =
                    arriving.forward
                            ? Math.max(arriving.p.lo, inEnd - 0.1)
                            : Math.min(arriving.p.hi, inEnd + 0.1);
            var incoming = arriving.p.rail.xyz(inEnd).subtract(arriving.p.rail.xyz(inPrev));
            double outStart = leaving.forward ? leaving.p.lo : leaving.p.hi;
            double outNext =
                    leaving.forward
                            ? Math.min(leaving.p.hi, outStart + 0.1)
                            : Math.max(leaving.p.lo, outStart - 0.1);
            var outgoing = leaving.p.rail.xyz(outNext).subtract(leaving.p.rail.xyz(outStart));
            return incoming.lengthSqr() > EPS
                    && outgoing.lengthSqr() > EPS
                    && incoming.normalize().dot(outgoing.normalize()) > 0;
        }

        private String receivingButton(String to, List<Step> path) {
            var last = spans.get(path.getLast().p.id).track;
            // Follow the actual route back through the registered stock. Numbering and
            // drawing coordinates are not reliable ways of pairing the two exit signals.
            var stock = new HashSet<String>();
            for (var s : doc.stocks()) {
                var tracks = members.getOrDefault(key(area + "/stock/" + s.id()), List.of());
                if (!tracks.contains(last)) continue;
                if (!stock.isEmpty()) return to;
                stock.addAll(tracks);
            }
            if (stock.isEmpty()) return to;
            for (int i = path.size() - 2; i >= 0; --i) {
                var step = path.get(i);
                var next = path.get(i + 1);
                String found = null;
                for (var signal : gates.getOrDefault(step.end(), List.of())) {
                    var gate = signals.get(signal);
                    if (gate.kind() != SignalKind.EXIT) continue;
                    if (!(sameEdge(gate, step) && gate.forward() != step.forward)
                            && !(sameEdge(gate, next) && gate.forward() != next.forward)) continue;
                    if (found != null) return to;
                    found = signal;
                }
                if (found != null) return found;
                if (!stock.contains(spans.get(step.p.id).track)) break;
            }
            return to;
        }

        void addWay(String from, String to, List<Step> path) {
            var tracks = new ArrayList<String>();
            var parts = new ArrayList<String>();
            var geometry = new LinkedHashMap<String, String>();
            boolean incomplete = false;
            var exits = new LinkedHashMap<String, Integer>();
            var points = new LinkedHashMap<String, String>();
            double length = 0;
            Step prev = null;
            for (var s : path) {
                parts.add(s.p.id);
                var track = spans.get(s.p.id).track;
                if (tracks.isEmpty() || !tracks.getLast().equals(track)) tracks.add(track);
                length += s.p.hi - s.p.lo;
                var localPoints = byArea.get(s.p.area).pointIds;
                if (prev != null && localPoints.containsKey(prev.end())) {
                    var point = localPoints.get(prev.end());
                    var uniquePieces = new LinkedHashMap<String, String>();
                    for (var st : byArea.get(s.p.area).arcs.getOrDefault(prev.end(), List.of()))
                        uniquePieces.putIfAbsent(st.p.id, st.p.rail.edge());
                    boolean sharedRail =
                            new HashSet<>(uniquePieces.values()).size() < uniquePieces.size();
                    String arm =
                            key(
                                    new TreeSet<>(
                                                    sharedRail
                                                            ? List.of(prev.p.id, s.p.id)
                                                            : List.of(
                                                                    prev.p.rail.edge(),
                                                                    s.p.rail.edge()))
                                            .toString());
                    geometry.put(point, arm);
                    var fork = measured.get(prev.end());
                    if (fork == null) {
                        if (!arms.get(point).contains(arm)) arms.get(point).add(arm);
                        points.put(point, arm);
                    } else {
                        exits.put(
                                prev.end(),
                                Math.max(
                                        fork.exits().indexOf(prev.p.rail.edge()),
                                        fork.exits().indexOf(s.p.rail.edge())));
                        if (fork.exits().isEmpty()) incomplete = true;
                        for (int i = 0; i < fork.exits().size() - 1; i++) {
                            if (!fork.installed(i)) {
                                incomplete = true;
                                continue;
                            }
                            var drive = driveId(point, i);
                            points.put(
                                    drive,
                                    arms.get(drive)
                                            .get(
                                                    fork.reverse(
                                                                    i,
                                                                    prev.p.rail.edge(),
                                                                    s.p.rail.edge())
                                                            ? 1
                                                            : 0));
                        }
                    }
                }
                prev = s;
            }
            boolean block = kind == AreaKind.INTERVAL;
            String id = key(area + "/" + from + "/" + to + "/" + geometry);
            if (ways.containsKey(id)) id = key(id + "/" + parts);
            if (block) blockPaths.put(id, path.stream().map(Step::leg).toList());
            if (!exits.isEmpty()) wayExits.put(id, Map.copyOf(exits));
            if (incomplete) incompleteWays.add(id);
            boolean shunt =
                    signals.get(from).kind() == SignalKind.SHUNT
                            || signals.get(to).kind() == SignalKind.SHUNT;
            String button = to;
            if (!block && signals.get(from).entry() && signals.get(to).kind() == SignalKind.EXIT) {
                button = receivingButton(to, path);
                if (!button.equals(to)) receivingButtons.put(id, button);
            }
            String title =
                    (block ? "分区 " : shunt ? "调车 " : signals.get(from).entry() ? "接车 " : "发车 ")
                            + signals.get(from).number()
                            + " → "
                            + signals.get(button).number();
            devices.put(
                    id,
                    new Device(
                            id,
                            block ? Kind.BLOCK : Kind.ROUTE,
                            area,
                            title,
                            path.getFirst().p.rail.xyz(path.getFirst().leg().from())));
            ways.put(
                    id,
                    new Way(
                            id,
                            area,
                            from,
                            to,
                            List.copyOf(parts),
                            List.copyOf(tracks),
                            Collections.unmodifiableMap(points),
                            block,
                            length));
            members.put(id, List.copyOf(new LinkedHashSet<>(tracks)));
        }
    }
}
