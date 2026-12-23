package cn.kycraft.kuayue.interlocking.signal.line;

import static cn.kycraft.kuayue.interlocking.signal.SignalModule.*;

import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounter;
import cn.kycraft.kuayue.interlocking.signal.entry.StationEntry;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.*;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.common.NeoForge;

import java.util.*;

/** Per-level physical cabinet inventory. The two socket indexes are rebuilt on load. */
public final class TerminalLines extends SavedData {
    private ServerLevel level;

    public static TerminalLines get(ServerLevel level) {
        var data =
                level.getDataStorage()
                        .computeIfAbsent(
                                new Factory<>(TerminalLines::new, TerminalLines::load),
                                "kuayue_outside_lines");
        data.level = level;
        return data;
    }

    public record Card(UUID pair, boolean b, String label) {
        CompoundTag save() {
            var t = new CompoundTag();
            t.putUUID("Pair", pair);
            t.putBoolean("B", b);
            if (!label.isEmpty()) t.putString("Label", label);
            return t;
        }

        static Card read(CompoundTag t) {
            return t.hasUUID("Pair") && t.contains("B", Tag.TAG_BYTE)
                    ? new Card(t.getUUID("Pair"), t.getBoolean("B"), t.getString("Label"))
                    : null;
        }

        public String name() {
            return (label.isBlank() ? "" : label + " · ")
                    + pair.toString().substring(0, 8)
                    + (b ? " B" : " A");
        }
    }

    public static final class Row {
        final BlockPos box;
        Terminal terminal;
        final String address;
        final boolean forward;
        Card card, spare;
        private CompoundTag counter = new CompoundTag();
        private long change;
        private String state = "等待接入";
        private long confirmed = -1;
        private long lastSample = -1;
        private List<Long> counts = List.of();

        public boolean sampled(long now) {
            if (lastSample >= now) return false;
            lastSample = now;
            return true;
        }

        Row(BlockPos pos, Terminal terminal, String address, boolean forward) {
            this.box = pos.immutable();
            this.terminal = terminal;
            this.address = address;
            this.forward = forward;
        }

        public Terminal terminal() {
            return terminal;
        }

        public UUID id() {
            return terminal.id();
        }

        public long change() {
            return change;
        }

        public CompoundTag counter() {
            return counter.copy();
        }

        public boolean confirmed(long now) {
            return confirmed >= 0 && confirmed <= now && now - confirmed < 200;
        }

        public void consume() {
            confirmed = -1;
            counts = List.of();
        }

        public void state(String text) {
            state = text;
        }

        public String status() {
            return state;
        }

        public String title() {
            return location() + (terminal.directionName().isEmpty() ? "" : " · " + terminal.directionName());
        }

        String location() {
            var site = find(terminal.gate());
            var label = site == null ? "进站机失效" : site.gate.number();
            return label + " " + box.toShortString() + " · " + id().toString().substring(0, 8);
        }
    }

    public void counter(Row r, CompoundTag data) {
        if (!r.counter.equals(data)) {
            r.counter = data.copy();
            setDirty();
        }
    }

    final Map<UUID, Row> rows = new LinkedHashMap<>();
    private final Map<UUID, List<Row>> cards = new HashMap<>();
    private final Map<UUID, Route> paths = new HashMap<>(), headPaths = new HashMap<>();
    private long generation;

    public Row row(UUID id) {
        return rows.get(id);
    }

    List<Row> at(BlockPos pos) {
        return rows.values().stream().filter(r -> r.box.equals(pos)).toList();
    }

    public boolean inUse(UUID head) {
        return rows.values().stream()
                .anyMatch(r -> r.terminal.head() != null && r.terminal.head().id().equals(head));
    }

    void changed(Row row) {
        cards.clear();
        for (var r : rows.values())
            if (r.card != null) cards.computeIfAbsent(r.card.pair(), k -> new ArrayList<>()).add(r);
        for (var r : rows.values())
            if (r.confirmed >= 0 && (peer(r) == null || peer(r) == row)) r.consume();
        invalidatePaths();
        row.state = "等待接入";
        row.consume();
        row.change = ++generation;
        setDirty();
    }

    List<Row> slots(Card card) {
        return card == null ? List.of() : cards.getOrDefault(card.pair(), List.of());
    }

    public Row peer(Row r) {
        if (r == null || r.card == null || rows.get(r.id()) != r) return null;
        var found = slots(r.card);
        if (found.size() != 2 || found.getFirst().card.b() == found.getLast().card.b()) return null;
        var peer = found.getFirst() == r ? found.getLast() : found.getFirst();
        return peer.box.equals(r.box) ? null : peer;
    }

    public String diagnose(Row r) {
        if (!valid(find(r.terminal.gate()), r)) return "进站机或端子已变动，请重新安装";
        if (r.card == null) return "未插模块";
        var other = peer(r);
        if (other == null) return slots(r.card).size() > 1 ? "模块冲突" : "等待互补模块";
        return connected(r, other) ? r.state : "线路或端子核对失败";
    }

    record Site(TrackGraph graph, TrackEdge edge, StationEntry gate) {
        Point point() {
            return CreateSurveyRails.point(edge, gate.getLocationOn(edge));
        }

        boolean forward() {
            return gate.isPrimary(edge.node2) == CreateSurveyRails.positive(edge);
        }
    }

    static Site find(UUID gate) {
        Site site = null;
        if (Create.RAILWAYS == null) return null;
        for (var g : Create.RAILWAYS.trackNetworks.values()) {
            var p = g.getPoint(STATION_ENTRY.getEdgePoint().getEntry(), gate);
            if (p == null) continue;
            var nodes = p.edgeLocation.map(g::locateNode);
            if (site != null || nodes.getFirst() == null || nodes.getSecond() == null) return null;
            var e = g.getConnection(nodes);
            if (e == null || e.isInterDimensional()) return null;
            site = new Site(g, e, p);
        }
        return site;
    }

    private static boolean valid(Site s, Row r) {
        if (s == null || !s.point().key().equals(r.address) || s.forward() != r.forward)
            return false;
        var point = s.graph.getPoint(TERMINAL.getEntry(), r.id());
        return point != null
                && r.terminal.sameWiring(point.wiring)
                && point.edgeLocation.equals(s.gate.edgeLocation)
                && Math.abs(point.position - s.gate.position) < SurveyRails.EPS;
    }

    /**
     * Follow the outward leg, keeping orientation through node reversals. No geographic
     * nearest-neighbour search.
     */
    static Boolean trace(Site s, UUID destination, boolean axle) {
        return trace(s, destination, axle, null);
    }

    private static Boolean trace(
            Site s, UUID destination, boolean axle, Map<TrackEdge, List<Double>> vehicles) {
        TrackEdge edge = s.graph.getConnectionsFrom(s.edge.node2).get(s.edge.node1);
        if (edge == null) return null;
        double from = s.gate.getLocationOn(edge);
        var seen = new HashSet<TrackEdge>();
        while (edge != null && !edge.isInterDimensional() && seen.add(edge)) {
            TrackEdgePoint match = null;
            double first = Double.POSITIVE_INFINITY;
            for (var p : edge.getEdgeData().getPoints()) {
                if (!(p instanceof StationEntry
                        || axle && p instanceof AxleCounter && p.id.equals(destination))) continue;
                double d = p.getLocationOn(edge);
                if (d <= from + SurveyRails.EPS || d >= first) continue;
                first = d;
                match = p;
            }
            if (vehicles != null) {
                double end = Math.min(first, edge.getLength());
                for (double pos : vehicles.getOrDefault(edge, List.of()))
                    if (pos >= from - SurveyRails.EPS && pos <= end + SurveyRails.EPS) return null;
                var reverse = s.graph.getConnectionsFrom(edge.node2).get(edge.node1);
                for (double pos : vehicles.getOrDefault(reverse, List.of())) {
                    double x = edge.getLength() - pos;
                    if (x >= from - SurveyRails.EPS && x <= end + SurveyRails.EPS) return null;
                }
            }
            if (match != null) {
                if (!match.id.equals(destination)) return null;
                return match.isPrimary(edge.node2);
            }
            TrackEdge next = null;
            for (var candidate : s.graph.getConnectionsFrom(edge.node2).values()) {
                if (candidate.node2 == edge.node1 || !edge.canTravelTo(candidate)) continue;
                if (next != null) return null;
                next = candidate;
            }
            edge = next;
            from = -1;
        }
        return null;
    }

    public void invalidatePaths() {
        paths.clear();
        headPaths.clear();
    }

    private record Route(TrackGraph graph, int checksum, int count, UUID peer, boolean valid) {}

    public boolean connected(Row r, Row other) {
        if (r == null || other == null || peer(r) != other) return false;
        var a = find(r.terminal.gate());
        var b = find(other.terminal.gate());
        if (!valid(a, r) || !valid(b, other) || a.graph != b.graph) return false;
        var graph = a.graph;
        var count = graph.getPoints(STATION_ENTRY.getEdgePoint().getEntry()).size();
        var cached = paths.get(r.id());
        if (cached == null
                || cached.graph != graph
                || cached.checksum != graph.getChecksum()
                || cached.count != count
                || !cached.peer.equals(other.id())) {
            boolean ok =
                    Boolean.TRUE.equals(trace(a, b.gate.id, false))
                            && Boolean.TRUE.equals(trace(b, a.gate.id, false));
            cached = new Route(graph, graph.getChecksum(), count, other.id(), ok);
            paths.put(r.id(), cached);
        }
        return cached.valid;
    }

    static AxlePoint measure(TrackGraph graph, UUID id) {
        var p = graph.getPoint(AXLE_COUNTER.getEdgePoint().getEntry(), id);
        if (p == null) return null;
        var nodes = p.edgeLocation.map(graph::locateNode);
        if (nodes.getFirst() == null || nodes.getSecond() == null) return null;
        var e = graph.getConnection(nodes);
        return e == null
                ? null
                : new AxlePoint(
                        CreateSurveyRails.point(e, p.getLocationOn(e)),
                        p.isPrimary(e.node2) == CreateSurveyRails.positive(e),
                        id);
    }

    public AxleCounter head(Row r) {
        if (r == null || r.terminal.head() == null) return null;
        var site = find(r.terminal.gate());
        var id = r.terminal.head().id();
        if (!valid(site, r) || !r.terminal.head().equals(measure(site.graph, id))) return null;
        var graph = site.graph;
        var path = headPaths.get(r.id());
        int count = graph.getPoints(STATION_ENTRY.getEdgePoint().getEntry()).size();
        if (path == null
                || path.graph != graph
                || path.checksum != graph.getChecksum()
                || path.count != count
                || !path.peer.equals(id)) {
            var outward = trace(site, id, true);
            path =
                    new Route(
                            graph,
                            graph.getChecksum(),
                            count,
                            id,
                            outward != null && outward == r.terminal.intoPositive());
            headPaths.put(r.id(), path);
        }
        return path.valid ? graph.getPoint(AXLE_COUNTER.getEdgePoint().getEntry(), id) : null;
    }

    Terminal preview(ServerLevel level, BlockPos box, UUID gate, UUID head) {
        var site = find(gate);
        if (site == null || site.edge.node1.getLocation().dimension != level.dimension())
            throw new IllegalArgumentException("请选定本站已安装的进站信号机");
        UUID id = UUID.randomUUID();
        String directionName = "";
        for (var r : rows.values()) {
            if (r.terminal.gate().equals(gate)) {
                if (!valid(site, r)) throw new IllegalArgumentException("端子已失效，请先移除旧排");
                if (!r.box.equals(box)) throw new IllegalArgumentException("进站机已有端子");
                id = r.id();
                directionName = r.terminal.directionName();
            } else if (head != null
                    && r.terminal.head() != null
                    && r.terminal.head().id().equals(head))
                throw new IllegalArgumentException("计轴头已接其他端子");
        }
        var point = head == null ? null : measure(site.graph, head);
        var into = head == null ? Boolean.FALSE : trace(site, head, true);
        if (head != null && (point == null || into == null))
            throw new IllegalArgumentException("计轴头须在同股外方且轨向唯一");
        return new Terminal(id, gate, point, into, directionName);
    }

    Row install(ServerLevel level, BlockPos box, UUID gate, UUID head) {
        var snapshot = preview(level, box, gate, head);
        var site = find(gate);
        var row = rows.get(snapshot.id());
        var type = TERMINAL.getEntry();
        var p = site.graph.getPoint(type, snapshot.id());
        if (row == null) {
            row = new Row(box, snapshot, site.point().key(), site.forward());
            rows.put(row.id(), row);
        } else if (!valid(site, row)) {
            throw new IllegalArgumentException("端子已失效，请移除该排后重新安装");
        }
        if (p == null) {
            p = type.create();
            p.setId(snapshot.id());
            p.setLocation(site.gate.edgeLocation, site.gate.position);
            p.wiring = snapshot;
            site.graph.addPoint(type, p);
        }
        if (!snapshot.sameWiring(row.terminal)) row.counter = new CompoundTag();
        row.terminal = p.wiring = snapshot;
        Create.RAILWAYS.markTracksDirty();
        changed(row);
        NeoForge.EVENT_BUS.post(new TerminalLinesChangedEvent(level));
        return row;
    }

    /** Update just the local row and its survey point. No line or axle reset. */
    public boolean rename(Row row, String name) {
        if (row == null || rows.get(row.id()) != row) return false;
        var site = find(row.terminal.gate());
        if (!valid(site, row)) return false;
        var point = site.graph.getPoint(TERMINAL.getEntry(), row.id());
        row.terminal = point.wiring = row.terminal.named(name);
        Create.RAILWAYS.markTracksDirty();
        setDirty();
        return true;
    }

    void remove(Row r) {
        if (!rows.remove(r.id(), r)) return;
        var type = TERMINAL.getEntry();
        for (var graph : Create.RAILWAYS.trackNetworks.values())
            if (graph.getPoint(type, r.id()) != null) graph.removePoint(type, r.id());
        Create.RAILWAYS.markTracksDirty();
        changed(r);
        if (level != null) NeoForge.EVENT_BUS.post(new TerminalLinesChangedEvent(level));
    }

    private List<Long> clearCounts(Row r) {
        var other = peer(r);
        if (other == null || !connected(r, other)) return List.of();
        var a = head(r);
        var b = head(other);
        if (a == null || b == null) return List.of();
        var vehicles = new IdentityHashMap<TrackEdge, List<Double>>();
        for (var train : Create.RAILWAYS.trains.values())
            train.forEachTravellingPoint(
                    tp -> {
                        if (tp.edge != null)
                            vehicles.computeIfAbsent(tp.edge, k -> new ArrayList<>())
                                    .add(tp.position);
                    });
        if (!Boolean.TRUE.equals(
                trace(find(r.terminal.gate()), other.terminal.gate(), false, vehicles)))
            return List.of();
        return List.of(a.forward(), a.reverse(), b.forward(), b.reverse(), r.change, other.change);
    }

    boolean confirm(Row r, long now) {
        r.consume();
        r.counts = clearCounts(r);
        if (r.counts.isEmpty()) return false;
        r.confirmed = now;
        return true;
    }

    public boolean unchanged(Row r, long now) {
        return r.confirmed(now) && !r.counts.isEmpty() && r.counts.equals(clearCounts(r));
    }

    @Override
    public CompoundTag save(CompoundTag root, HolderLookup.Provider provider) {
        var list = new ListTag();
        for (var r : rows.values()) {
            var t = SurveyDocumentCodec.terminal(r.terminal);
            t.putLong("Box", r.box.asLong());
            t.putString("At", r.address);
            t.putBoolean("Forward", r.forward);
            if (r.card != null) t.put("Working", r.card.save());
            if (r.spare != null) t.put("Spare", r.spare.save());
            t.put("Counter", r.counter.copy());
            list.add(t);
        }
        root.put("Rows", list);
        return root;
    }

    public static TerminalLines load(CompoundTag root, HolderLookup.Provider provider) {
        var n = new TerminalLines();
        for (var a : root.getList("Rows", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) a;
            var r =
                    new Row(
                            BlockPos.of(t.getLong("Box")),
                            SurveyDocumentCodec.terminal(t),
                            t.getString("At"),
                            t.getBoolean("Forward"));
            r.card = Card.read(t.getCompound("Working"));
            r.spare = Card.read(t.getCompound("Spare"));
            r.counter = t.getCompound("Counter").copy();
            if (n.rows.putIfAbsent(r.id(), r) != null) throw new IllegalArgumentException("重复端子");
            if (r.card != null)
                n.cards.computeIfAbsent(r.card.pair(), k -> new ArrayList<>()).add(r);
        }
        n.setDirty(false);
        return n;
    }
}
