package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Owned editable survey state. Persistence belongs exclusively to SurveyDocumentCodec. */
public final class SurveyDocument {
    UUID id, station;
    String stationCode = "", name = "", dimension = "";
    SurveyRails map;
    Point seed;
    final List<Point> extensions = new ArrayList<>();
    boolean sealed;

    SurveyDocument copyForRevision() {
        var result = copy();
        result.sealed = false;
        return result;
    }

    SurveyDocument freeze() {
        var snapshot = copy();
        snapshot.sealed = true;
        snapshot.base = null;
        snapshot.routes.forEach(RouteEdits::cancelPreview);
        return snapshot;
    }
    Selection selection = new Selection();
    final List<Line> lines = new ArrayList<>();
    final List<Located> centres = new ArrayList<>();
    final List<Stock> stocks = new ArrayList<>();
    final List<Route> routes = new ArrayList<>();
    MileageSource base;

    public UUID id() {
        return id;
    }

    public UUID stationId() {
        return station;
    }

    public String name() {
        return name;
    }

    public String dimension() {
        return dimension;
    }

    public SurveyRails map() {
        return map;
    }

    /** Acquisition order affects default equipment numbers. Reuse the previous
     * enumeration only for an exact permutation, never for a changed observation. */
    public SurveyDocument inScanOrderOf(SurveyDocument previous) {
        var old = previous.map;
        if (old == null || map == null || !Objects.equals(id, previous.id)) return this;
        var result = copy();
        result.map = new SurveyRails(
                orderLike(map.rails, old.rails), orderLike(map.gates, old.gates),
                orderLike(map.insulators, old.insulators), map.turns, map.forks,
                orderLike(map.divisions, old.divisions), orderLike(map.axleCounters, old.axleCounters));
        return result;
    }

    private static <T> List<T> orderLike(List<T> incoming, List<T> previous) {
        if (incoming.size() != previous.size() || incoming.equals(previous)) return incoming;
        var counts = new HashMap<T, Integer>();
        for (var item : incoming) counts.merge(item, 1, Integer::sum);
        for (var item : previous) if (counts.merge(item, -1, Integer::sum) < 0) return incoming;
        return previous;
    }

    public List<Line> lines() {
        return List.copyOf(lines);
    }

    public List<Route> routes() {
        return routes.stream().map(Route::copy).toList();
    }

    public List<Located> centres() {
        return centres.stream().map(Located::copy).toList();
    }

    /** Intersect the sheet's transverse station sections with this actual path. */
    public List<Located> centresOn(List<Leg> path) {
        if (map == null || path.isEmpty()) return List.of();
        var hits = new LinkedHashMap<String, Located>();
        for (var c : centres) {
            if (c.pending || c.point == null) continue;
            for (var p : map.crossings(c.point, path)) {
                var hit = c.copy();
                hit.point = p;
                hits.putIfAbsent(p.key(), hit);
            }
        }
        return List.copyOf(hits.values());
    }

    public List<Stock> stocks() {
        return stocks.stream().map(Stock::copy).toList();
    }

    /**
     * Detach atlas routing decisions before any interlocking edits, history or print data are
     * created.
     */
    public static List<SurveyDocument> localDrawings(List<SurveyDocument> papers) {
        var local = papers.stream().map(SurveyDocument::copy).toList();
        for (var x : local) {
            x.routes.forEach(r -> r.declarations.clear());
            x.selection = new Selection();
            var map = x.map;
            if (map == null) continue;
            // The interval knows its cut, never the equipment attached on the other sheet.
            var gates = new ArrayList<Gate>();
            var heads = new LinkedHashSet<AxlePoint>();
            for (var gate : map.gates) {
                if (gate.entry() && !inward(map, gate)) {
                    var id = gate.cutId();
                    gates.add(new Gate(gate.point(), gate.forward(), gate.kind(), id,
                            "界" + id.toString().substring(0, 6), null));
                } else {
                    gates.add(gate);
                    var terminal = gate.terminal();
                    if (terminal != null && terminal.head() != null) heads.add(terminal.head());
                }
            }
            // A raw map may include other cabinets' heads on the same piece of rail.
            // Keep only heads attached to inward entries on this sheet. Heads beyond
            // its perimeter travel on the terminal snapshot, never as extra sites.
            var axles = map.axleCounters.stream().filter(heads::contains).distinct().toList();
            if (!gates.equals(map.gates) || !axles.equals(map.axleCounters))
                x.map = new SurveyRails(map.rails, gates, map.insulators, map.turns, map.forks,
                        map.divisions, axles);
        }
        return local;
    }

    private static boolean inward(SurveyRails map, Gate gate) {
        double at = gate.point().at();
        return map.rails.stream().anyMatch(r -> r.edge().equals(gate.point().edge())
                && at >= r.lo() - EPS && at <= r.hi() + EPS
                && (gate.forward() ? at < r.hi() - EPS : at > r.lo() + EPS));
    }

    public boolean hasDeclarations() {
        return routes.stream().anyMatch(r -> !r.declarations.isEmpty());
    }

    public SurveyDocument copy() {
        var d = new SurveyDocument();
        d.id = id;
        d.station = station;
        d.stationCode = stationCode;
        d.name = name;
        d.dimension = dimension;
        d.map = map;
        d.seed = seed;
        d.extensions.addAll(extensions);
        d.sealed = sealed;
        d.selection = selection.copy();
        d.lines.addAll(lines);
        centres.forEach(p -> d.centres.add(p.copy()));
        stocks.forEach(s -> d.stocks.add(s.copy()));
        routes.forEach(r -> d.routes.add(r.copy()));
        d.base = base == null ? null : base.copy();
        return d;
    }

    boolean isEmpty() {
        return equals(new SurveyDocument());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SurveyDocument d
                && Objects.equals(id, d.id)
                && Objects.equals(station, d.station)
                && stationCode.equals(d.stationCode)
                && name.equals(d.name)
                && dimension.equals(d.dimension)
                && Objects.equals(map, d.map)
                && sealed == d.sealed && extensions.equals(d.extensions)
                && Objects.equals(seed, d.seed)
                && selection.equals(d.selection)
                && lines.equals(d.lines)
                && centres.equals(d.centres)
                && stocks.equals(d.stocks)
                && routes.equals(d.routes)
                && Objects.equals(base, d.base);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                id,
                station,
                stationCode,
                name,
                dimension,
                map,
                seed, sealed, extensions,
                selection,
                lines,
                centres,
                stocks,
                routes,
                base);
    }

    public record Line(UUID id, String name, UUID approvalId, String approvalName) {
        public Line {
            name = name == null ? "" : name;
            approvalName = approvalName == null ? "" : approvalName;
        }

        public Line(UUID id, String name) {
            this(id, name, null, "");
        }

        public UUID directionKey() {
            return approvalId != null ? approvalId : id;
        }

        public String directionName() {
            return approvalName.isBlank() ? name : approvalName;
        }
    }

    static final class Selection {
        UUID line, route, filter;
        boolean singleTrack;
        int pass, page, pageCount;
        StationSheet.Mode mode = StationSheet.Mode.SURVEY;

        Selection copy() {
            var s = new Selection();
            s.line = line;
            s.route = route;
            s.filter = filter;
            s.singleTrack = singleTrack;
            s.pass = pass;
            s.page = page;
            s.pageCount = pageCount;
            s.mode = mode;
            return s;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Selection s
                    && Objects.equals(line, s.line)
                    && Objects.equals(route, s.route)
                    && Objects.equals(filter, s.filter)
                    && singleTrack == s.singleTrack
                    && pass == s.pass
                    && page == s.page
                    && pageCount == s.pageCount
                    && mode == s.mode;
        }

        @Override
        public int hashCode() {
            return Objects.hash(line, route, filter, singleTrack, pass, page, pageCount, mode);
        }
    }

    /** A captured point, including whether it can still be placed on the current drawing. */
    public static class Located {
        public UUID id() {
            return id;
        }

        public String name() {
            return name;
        }

        public Point point() {
            return point;
        }

        public boolean pending() {
            return pending;
        }

        public Vec3 tangent() { return tangent; }

        UUID id = UUID.randomUUID();
        String name = "";
        Point point;
        Vec3 tangent;
        boolean pending;

        Located() {}

        Located(Point point) {
            this.point = point;
        }

        void copyTo(Located target) {
            target.id = id;
            target.name = name;
            target.point = point;
            target.tangent = tangent;
            target.pending = pending;
        }

        Located copy() {
            var p = new Located();
            copyTo(p);
            return p;
        }

        @Override
        public boolean equals(Object o) {
            return o != null
                    && getClass() == o.getClass()
                    && o instanceof Located p
                    && Objects.equals(id, p.id)
                    && name.equals(p.name)
                    && Objects.equals(point, p.point)
                    && Objects.equals(tangent, p.tangent)
                    && pending == p.pending;
        }

        @Override
        public int hashCode() {
            return Objects.hash(id, name, point, tangent, pending);
        }
    }

    public static final class Stock extends Located {
        public List<Point> pins() {
            return List.copyOf(pins);
        }

        public List<Leg> path() {
            return List.copyOf(path);
        }

        List<Point> pins = List.of();
        List<Leg> path = List.of();
        boolean alongTangent;

        @Override
        Stock copy() {
            var s = new Stock();
            copyTo(s);
            s.pins = List.copyOf(pins);
            s.path = List.copyOf(path);
            s.alongTangent = alongTangent;
            return s;
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o)
                    && o instanceof Stock s
                    && pins.equals(s.pins)
                    && path.equals(s.path)
                    && alongTangent == s.alongTangent;
        }

        @Override
        public int hashCode() {
            return Objects.hash(super.hashCode(), pins, path, alongTangent);
        }
    }

    public static final class Waypoint extends Located {
        public UUID stockId() { return stock; }
        UUID stock;
        boolean reverse;

        Waypoint() {}

        Waypoint(Point point) {
            super(point);
        }

        @Override
        Waypoint copy() {
            var p = new Waypoint();
            copyTo(p);
            p.stock = stock;
            p.reverse = reverse;
            return p;
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o)
                    && o instanceof Waypoint p
                    && Objects.equals(stock, p.stock)
                    && reverse == p.reverse;
        }

        @Override
        public int hashCode() {
            return Objects.hash(super.hashCode(), stock, reverse);
        }
    }

    public static final class MileageMark extends Located {
        public long millimetres() {
            return millimetres;
        }

        long millimetres;
        Long after;

        public Long after() { return after; }

        @Override
        MileageMark copy() {
            var p = new MileageMark();
            copyTo(p);
            p.millimetres = millimetres;
            p.after = after;
            return p;
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o) && o instanceof MileageMark p && millimetres == p.millimetres
                    && Objects.equals(after, p.after);
        }

        @Override
        public int hashCode() {
            return Objects.hash(super.hashCode(), millimetres, after);
        }
    }

    public static final class MileageSource extends Located {
        UUID visit;

        @Override
        MileageSource copy() {
            var p = new MileageSource();
            copyTo(p);
            p.visit = visit;
            return p;
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o)
                    && o instanceof MileageSource p
                    && Objects.equals(visit, p.visit);
        }

        @Override
        public int hashCode() {
            return Objects.hash(super.hashCode(), visit);
        }
    }

    public static final class MileageReference extends Located {
        MileageSource source;

        @Override
        MileageReference copy() {
            var p = new MileageReference();
            copyTo(p);
            p.source = source == null ? null : source.copy();
            return p;
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o)
                    && o instanceof MileageReference p
                    && Objects.equals(source, p.source);
        }

        @Override
        public int hashCode() {
            return Objects.hash(super.hashCode(), source);
        }
    }

    public static final class Declaration {
        UUID id = UUID.randomUUID(), station;
        int remotePass;
        Located local, remote;

        Declaration copy() {
            var d = new Declaration();
            d.id = id;
            d.station = station;
            d.remotePass = remotePass;
            d.local = local == null ? null : local.copy();
            d.remote = remote == null ? null : remote.copy();
            return d;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Declaration d
                    && Objects.equals(id, d.id)
                    && Objects.equals(station, d.station)
                    && remotePass == d.remotePass
                    && Objects.equals(local, d.local)
                    && Objects.equals(remote, d.remote);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id, station, remotePass, local, remote);
        }
    }

    static class RouteChoices {
        Waypoint start, end;
        final List<Waypoint> via = new ArrayList<>();

        void copyTo(RouteChoices c) {
            c.start = start == null ? null : start.copy();
            c.end = end == null ? null : end.copy();
            via.forEach(p -> c.via.add(p.copy()));
        }

        @Override
        public boolean equals(Object o) {
            return o != null
                    && getClass() == o.getClass()
                    && o instanceof RouteChoices c
                    && Objects.equals(start, c.start)
                    && Objects.equals(end, c.end)
                    && via.equals(c.via);
        }

        @Override
        public int hashCode() {
            return Objects.hash(start, end, via);
        }
    }

    static final class RoutePlan extends RouteChoices {
        List<Leg> path = List.of();
        boolean pending;

        RoutePlan copy() {
            var p = new RoutePlan();
            copyTo(p);
            p.path = List.copyOf(path);
            p.pending = pending;
            return p;
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o)
                    && o instanceof RoutePlan p
                    && path.equals(p.path)
                    && pending == p.pending;
        }

        @Override
        public int hashCode() {
            return Objects.hash(super.hashCode(), path, pending);
        }
    }

    static final class RouteDraft extends RouteChoices {
        List<Leg> preview = List.of();

        RouteDraft copy() {
            var p = new RouteDraft();
            copyTo(p);
            p.preview = List.copyOf(preview);
            return p;
        }

        @Override
        public boolean equals(Object o) {
            return super.equals(o) && o instanceof RouteDraft p && preview.equals(p.preview);
        }

        @Override
        public int hashCode() {
            return Objects.hash(super.hashCode(), preview);
        }
    }

    public static final class Route {
        public UUID id() {
            return id;
        }

        public RouteService service() {
            return service;
        }

        public boolean automatic() {
            return adopted == null;
        }

        public boolean editing() {
            return draft != null;
        }

        public Point startPoint() {
            return start() == null ? null : start().point;
        }

        public Point endPoint() {
            return end() == null ? null : end().point;
        }

        public List<MileageMark> mileage() {
            return mileage.stream().map(MileageMark::copy).toList();
        }

        UUID id = UUID.randomUUID();
        RouteService service;
        // Only a detached atlas view has a resolved sign. Never written to a drawing.
        int projectedSign;

        public int sign() {
            return projectedSign != 0 ? projectedSign : RouteMileage.measure(path(), mileage).sign();
        }

        public String title() {
            if (service.singleTrack() && projectedSign == 0) return "单线";
            return RouteMileage.title(sign());
        }
        RoutePlan adopted;
        RouteDraft draft;
        RouteSection section;
        final List<MileageMark> mileage = new ArrayList<>();
        final List<MileageReference> references = new ArrayList<>();
        final List<Declaration> declarations = new ArrayList<>();

        Route(RouteService service) {
            this.service = Objects.requireNonNull(service);
        }

        public boolean pending() {
            return adopted != null && adopted.pending;
        }

        Waypoint start() {
            return adopted == null ? null : adopted.start;
        }

        Waypoint end() {
            return adopted == null ? null : adopted.end;
        }

        List<Waypoint> via() {
            return adopted == null ? List.of() : adopted.via;
        }

        public List<Waypoint> waypoints() {
            return via().stream().map(Waypoint::copy).toList();
        }

        public List<MileageReference> references() {
            return references.stream().map(MileageReference::copy).toList();
        }

        public List<Leg> path() {
            return adopted == null || adopted.pending ? List.of() : List.copyOf(adopted.path);
        }

        Route copy() {
            var r = new Route(service);
            r.id = id;
            r.projectedSign = projectedSign;
            r.adopted = adopted == null ? null : adopted.copy();
            r.draft = draft == null ? null : draft.copy();
            r.section = section;
            mileage.forEach(p -> r.mileage.add(p.copy()));
            references.forEach(p -> r.references.add(p.copy()));
            declarations.forEach(d -> r.declarations.add(d.copy()));
            return r;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Route r
                    && Objects.equals(id, r.id)
                    && service.equals(r.service)
                    && Objects.equals(adopted, r.adopted)
                    && Objects.equals(draft, r.draft)
                    && Objects.equals(section, r.section)
                    && mileage.equals(r.mileage)
                    && references.equals(r.references)
                    && declarations.equals(r.declarations);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    id,
                    service,
                    adopted,
                    draft,
                    section,
                    mileage,
                    references,
                    declarations);
        }
    }
}
