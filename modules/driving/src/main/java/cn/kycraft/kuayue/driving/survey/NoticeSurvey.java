package cn.kycraft.kuayue.driving.survey;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.survey.RailwaySnapshot.Part;

import java.util.*;
import java.util.stream.Collectors;

/**
 * One open drawing. Preserve physical alternatives, without requiring a journey or a return path.
 */
public final class NoticeSurvey {
    public record Point(double metres, double x, double z) {}

    public record Stroke(double x, double z, double endX, double endZ) {}

    public record Chart(
            LkjData.Route route,
            List<LkjData.Station> stations,
            List<Point> path,
            List<Stroke> rails) {
        public Chart {
            stations = List.copyOf(stations);
            path = List.copyOf(path);
            rails = List.copyOf(rails);
        }
    }

    private final Map<UUID, LkjSurveyImport.Candidate> paths = new LinkedHashMap<>();

    public NoticeSurvey(List<SurveyDocument> pages) {
        var parts = new ArrayList<>(SurveySnapshots.resolved(pages));
        // A loose interval drawing can have its own adopted, calibrated line.
        var ids = new HashSet<UUID>();
        for (var p : parts) ids.add(p.source().id());
        for (var page : pages)
            if (page.stationId() == null && page.map() != null) {
                var area = SurveySnapshots.area(page);
                for (var r : area.routes()) if (ids.add(r.id())) parts.add(new Part(area, r));
            }
        var next = new LinkedHashMap<UUID, List<Part>>();
        var incoming = new HashSet<UUID>();
        for (var a : parts) {
            var links =
                    parts.stream().filter(b -> a != b && LkjSurveyImport.connects(a, b)).toList();
            next.put(a.source().id(), links);
            links.forEach(b -> incoming.add(b.source().id()));
        }
        var covered = new HashSet<UUID>();
        for (var p : parts)
            if (!incoming.contains(p.source().id())) extend(p, new ArrayList<>(), next, covered);
        // A loop has no first sheet.
        for (var p : parts)
            if (!covered.contains(p.source().id())) extend(p, new ArrayList<>(), next, covered);
        if (paths.isEmpty()) throw new IllegalArgumentException("图上没有已选定的正线，请先定正线并标定公里标");
    }

    private void extend(Part p, List<Part> chain, Map<UUID, List<Part>> next, Set<UUID> covered) {
        chain.add(p);
        covered.add(p.source().id());
        boolean terminal = true;
        for (var b : next.get(p.source().id())) {
            if (chain.stream().anyMatch(a -> a.source().id().equals(b.source().id()))) continue;
            terminal = false;
            extend(b, chain, next, covered);
        }
        if (terminal) {
            var first = chain.getFirst();
            var service = first.source().service();
            String line =
                    first.document().lines().stream()
                            .filter(l -> l.id().equals(service.line()))
                            .map(RailwaySnapshot.Line::name)
                            .findFirst()
                            .orElse(first.document().name());
            String labels =
                    chain.stream()
                            .filter(a -> chain.size() == 1 || a.document().stationId() != null)
                            .map(a -> a.document().name())
                            .collect(Collectors.joining(" → "));
            UUID id = UUID.randomUUID();
            var option =
                    new LkjSurveyImport.ImportOption(
                            id,
                            service.line(),
                            line,
                            service.direction() == RouteService.Direction.UP ? LkjData.LineDirection.UP : LkjData.LineDirection.DOWN,
                            first.document().stationId(),
                            first.document().name(),
                            p.document().stationId(),
                            p.document().name(),
                            labels,
                            chain.stream()
                                    .mapToDouble(a -> StationSheet.length(a.source().path()))
                                    .sum());
            paths.put(id, new LkjSurveyImport.Candidate(option, List.copyOf(chain)));
            if (paths.size() > 1024) throw new IllegalArgumentException("测绘图走向过多，请分图选点");
        }
        chain.removeLast();
    }

    public List<String> options() {
        return paths.values().stream()
                .map(
                        path -> {
                            var o = path.option();
                            return o.id()
                                    + "\t"
                                    + o.lineName()
                                    + "  "
                                    + (o.direction() == LkjData.LineDirection.UP ? "上行" : "下行")
                                    + "  "
                                    + o.pathName()
                                    + String.format(Locale.ROOT, "   %.1f m", o.length());
                        })
                .sorted(Comparator.comparing(s -> s.substring(s.indexOf('\t'))))
                .toList();
    }

    public Chart chart(UUID id) {
        var path = paths.get(id);
        if (path == null) throw new IllegalArgumentException("请重新选择测绘走向");
        // Share calibration and sheet-boundary rules with DMKF. No project or compiled files are
        // read.
        var route = LkjSurveyImport.compose(path, id, 1);
        if (route.mileage().isEmpty()) throw new IllegalArgumentException("这条正线还没有标定公里标");
        var points = new ArrayList<Point>();
        var context = new LinkedHashSet<Stroke>();
        var stations = new LinkedHashMap<UUID, LkjData.Station>();
        double metres = 0;
        for (var part : path.parts()) {
            var doc = part.document();
            if (doc.stationId() != null)
                stations.computeIfAbsent(
                        doc.stationId(),
                        key -> new LkjData.Station(key, stations.size() + 1, doc.name()));
            for (var rail : doc.map().rails) {
                var shape = rail.shape();
                for (int j = 1; j < shape.size(); j++) {
                    var a = shape.get(j - 1);
                    var b = shape.get(j);
                    context.add(new Stroke(a.x, a.z, b.x, b.z));
                }
            }
            for (var leg : part.source().path()) {
                var rail = LkjSurveyImport.railFor(doc, leg);
                if (points.isEmpty()) {
                    var start = rail.xyz(leg.from());
                    points.add(new Point(0, start.x, start.z));
                }
                int n = rail.shape().size() - 1;
                for (int j = 1; j < n; j++) {
                    int index = leg.to() > leg.from() ? j : n - j;
                    double at = rail.lo() + (rail.hi() - rail.lo()) * index / n;
                    if (at <= Math.min(leg.from(), leg.to())
                            || at >= Math.max(leg.from(), leg.to())) continue;
                    var v = rail.xyz(at);
                    points.add(new Point(metres + Math.abs(at - leg.from()), v.x, v.z));
                }
                metres += leg.length();
                var end = rail.xyz(leg.to());
                points.add(new Point(metres, end.x, end.z));
            }
        }
        return new Chart(route, List.copyOf(stations.values()), points, List.copyOf(context));
    }
}
