package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import cn.kycraft.kuayue.content.scheduling.diagram.Timetable;

import java.util.*;

/** The order of rows on a desk is independent of the physical station graph. */
public final class StationNetwork {
    /** A single physical, directed interval. Parallel paths can have different timings. */
    public record Link(UUID from, UUID to, UUID path, String line, boolean up, boolean reverse,
                int minutes, Set<UUID> leaving, Set<UUID> entering) {
        public String key() {
            return path + "/" + from + "/" + to;
        }
    }

    public List<Link> links() {
        return exits.values().stream().flatMap(Collection::stream).toList();
    }
    private final Map<UUID, List<Link>> exits = new LinkedHashMap<>();

    static UUID id(Timetable.Line line) {
        return line.path() == null ? line.id() : line.path().id();
    }

    void add(Timetable.Route route, double speed) {
        var line = route.line();
        for (int i = 0; i < line.sections().size(); i++) {
            for (boolean up : List.of(false, true)) {
                double metres = line.sections().get(i).metres(up);
                if (metres <= 0) continue;
                var a = line.stations().get(up ? i + 1 : i);
                var b = line.stations().get(up ? i : i + 1);
                int minutes = Math.max(1, (int) Math.ceil(metres * .06 * cn.kycraft.kuayue.time.RailwayClock.SECONDS_PER_SIM_SECOND / speed));
                add(new Link(a.id(), b.id(), id(line), line.pathName(), up, route.reverse(up),
                        minutes, main(a, up), main(b, up)));
            }
        }
    }

    private static Set<UUID> main(Timetable.Station s, boolean up) {
        return s.main(up) < 0 ? Set.of() : Set.copyOf(s.mainTracks());
    }

    void add(Link link) {
        var list = exits.computeIfAbsent(link.from, key -> new ArrayList<>());
        if (list.stream().noneMatch(l -> l.to.equals(link.to) && l.path.equals(link.path))) list.add(link);
    }

    private List<Link> exits(UUID site) {
        return exits.getOrDefault(site, List.of());
    }

    Map<String, UUID> neighbours(DispatchPlan plan, UUID from) {
        var result = new LinkedHashMap<String, UUID>();
        var names = plan.names();
        for (var l : exits(from)) {
            int i = plan.row(l.to);
            if (i >= 0) result.put((l.up ? "上行 " : "下行 ") + names.get(i) + " " + l.line, l.to);
        }
        return result;
    }

    static Site merge(Site a, Site b, String source) {
        var names = new ArrayList<>(a.tracks());
        var ids = new ArrayList<>(a.trackIds());
        for (int i = 0; i < b.tracks().size(); i++) {
            var name = b.tracks().get(i);
            var id = b.trackIds().get(i);
            int j = ids.indexOf(id);
            if (j != names.indexOf(name))
                throw new IllegalArgumentException(source + " " + a.name() + " 股道 " + name
                        + " 的名称与测绘编号冲突，请核对径路");
            if (j < 0) {
                names.add(name);
                ids.add(id);
            }
        }
        return new Site(a.id(), a.name(), names, ids);
    }

    Link next(UUID from, boolean up) {
        var options = exits(from).stream().filter(l -> l.up == up).toList();
        if (options.size() > 1) {
            var normal = options.stream().filter(l -> !l.reverse).toList();
            if (normal.size() == 1) return normal.getFirst();
            throw new IllegalArgumentException("有多条可用线路，请选择径路");
        }
        return options.isEmpty() ? null : options.getFirst();
    }

    // A hand-drawn segment can skip stations. Never infer a path across disconnected rows.
    List<Link> resolve(DispatchPlan plan, int a, int b, UUID path) {
        UUID from = plan.sites.get(a).id(), to = plan.sites.get(b).id();
        if (path != null) {
            for (var link : exits(from))
                if (link.to.equals(to) && link.path.equals(path)) return List.of(link);
        }
        var distance = new HashMap<UUID, Integer>();
        var via = new HashMap<UUID, Link>();
        var ambiguous = new HashSet<UUID>();
        var queue = new ArrayDeque<UUID>();
        distance.put(from, 0);
        queue.add(from);
        while (!queue.isEmpty()) {
            var site = queue.remove();
            if (site.equals(to)) break;
            int d = distance.get(site) + 1;
            for (var l : exits(site)) {
                if (path != null && !l.path.equals(path)) continue;
                var known = distance.putIfAbsent(l.to, d);
                if (known == null) {
                    queue.add(l.to);
                    via.put(l.to, l);
                    if (ambiguous.contains(site)) ambiguous.add(l.to);
                } else if (known == d) ambiguous.add(l.to);
            }
        }
        var label = plan.sites.get(a).name() + "—" + plan.sites.get(b).name();
        if (!via.containsKey(to)) throw new IllegalArgumentException(label + " 径路不通");
        if (ambiguous.contains(to)) throw new IllegalArgumentException(label + " 请指定径路或增加经由站");
        var links = new ArrayList<Link>();
        while (!to.equals(from)) {
            var link = via.get(to);
            links.add(link);
            to = link.from;
        }
        return links.reversed();
    }

    void bind(DispatchPlan plan, Train train) {
        Link incoming = null;
        for (int i = 0; i < train.calls.size(); i++) {
            var c = train.calls.get(i);
            c.mainTracks = Set.of();
            c.outgoing = null;
            c.stock = plan.sites.get(c.row).stock(c.track);
            if (i == train.calls.size() - 1) {
                c.path = null;
                if (incoming != null) {
                    c.up = incoming.up;
                    c.line = incoming.line;
                }
                break;
            }
            var next = train.calls.get(i + 1);
            var links = resolve(plan, c.row, next.row, c.path);
            var first = links.getFirst();
            if (incoming != null && !incoming.entering.isEmpty() && !first.leaving.isEmpty()) {
                var tracks = new LinkedHashSet<>(incoming.entering);
                tracks.addAll(first.leaving);
                c.mainTracks = tracks;
            }
            c.up = first.up;
            c.line = first.line;
            c.path = links.size() == 1 ? first.path : null;
            if (c.path != null) c.outgoing = new IntervalPath(c.path, next.key, first.reverse);
            incoming = links.getLast();
        }
    }
}
