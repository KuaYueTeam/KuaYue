package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.content.scheduling.diagram.TrainDiagram.*;

import java.util.*;

/** Local timetable rows stay local. Only drawing and hit testing use the shared vertical axis. */
final class DiagramProjection {
    private final List<Row> rows = new ArrayList<>();
    private final List<int[]> rowMap = new ArrayList<>();
    private final List<Map<UUID, Integer>> tracks = new ArrayList<>();
    private final List<Route> routes;

    private DiagramProjection(List<Route> routes) {
        this.routes = routes;
        var orders = new LinkedHashMap<List<UUID>, int[]>();
        for (int i = 0; i < routes.size(); i++) {
            var line = routes.get(i).line();
            var ids = line.stations().stream().map(Station::id).toList();
            var indices = orders.get(ids);
            if (indices == null) {
                var reverse = orders.get(ids.reversed());
                indices = new int[ids.size()];
                if (reverse != null) {
                    for (int j = 0; j < indices.length; j++)
                        indices[j] = reverse[indices.length - 1 - j];
                } else {
                    double offset = rows.isEmpty() ? 0 : rows.getLast().distance();
                    double metres = 0;
                    boolean up = !line.available(false);
                    for (int j = 0; j < indices.length; j++) {
                        if (j > 0) metres += line.sections().get(j - 1).metres(up);
                        indices[j] = rows.size();
                        var heading = routes.size() > 1 && j == 0 ? "图距 · " + line.pathName() : "";
                        rows.add(
                                new Row(
                                        line.stations().get(j).name(),
                                        offset + metres,
                                        new ArrayList<>(),
                                        metres,
                                        heading));
                        tracks.add(new HashMap<>());
                    }
                }
                orders.put(ids, indices);
            }
            rowMap.add(indices);
            for (int j = 0; j < indices.length; j++) {
                int row = indices[j];
                var names = rows.get(row).tracks();
                for (var track : line.stations().get(j).tracks()) {
                    if (tracks.get(row).putIfAbsent(track.id(), names.size()) == null)
                        names.add(track.name());
                }
            }
        }
    }

    private String label(int index) {
        if (routes.size() == 1) return "";
        var line = routes.get(index).line();
        return routes.stream().filter(r -> r.line().name().equals(line.name())).count() > 1
                ? line.pathName() : line.name();
    }

    private List<Point> points(Request request, Run run) {
        var points = new ArrayList<Point>();
        for (int i = 0; i < run.calls().size(); i++) {
            var call = run.calls().get(i);
            var in = request.legs().get(Math.max(0, i - 1));
            int row = rowMap.get(in.route())[call.row()];
            var track = request.station(routes, i).tracks().get(call.track()).id();
            Exit exit = null;
            if (i < request.legs().size()) {
                var out = request.legs().get(i);
                int other = rowMap.get(out.route())[out.from()];
                if (other != row || !out.number().equals(in.number())) {
                    int slot = tracks.get(other).getOrDefault(track, -1);
                    exit = new Exit(other, slot, out.number());
                }
            }
            points.add(
                    new Point(
                            row,
                            tracks.get(row).get(track),
                            call.arrival(),
                            call.departure(),
                            false,
                            false,
                            exit));
        }
        return List.copyOf(points);
    }

    static TrainDiagram plot(Result result) {
        var view = new DiagramProjection(result.routes());
        var trains = new ArrayList<Series>();
        int left = 0, right = CALENDAR_DAYS * DAY_SECONDS;
        for (var run : result.runs()) {
            var req = result.request(run);
            left = Math.min(left, run.calls().getFirst().departure());
            right = Math.max(right, run.calls().getLast().arrival());
            trains.add(
                    new Series(
                            run.number(),
                            req.passenger(),
                            req.origin(),
                            req.terminal(),
                            view.points(req, run)));
        }
        var closures = new ArrayList<Closure>();
        for (int i = 0; i < result.job().works().size(); i++) {
            var w = result.job().works().get(i);
            int index = i;
            var indices = view.rowMap.get(w.route());
            int a = indices[w.from()], b = indices[w.to()];
            String label = view.label(w.route());
            String direction = (label.isEmpty() ? "" : label + " ") + w.side().label;
            w.occurrences(
                    result.windowDay(),
                    result.job().weekday(),
                    left,
                    right,
                    start ->
                            closures.add(
                                    new Closure(
                                            index,
                                            Math.min(a, b),
                                            Math.max(a, b),
                                            start,
                                            start + w.duration().railwaySeconds(),
                                            direction)));
        }
        return new TrainDiagram(List.copyOf(view.rows), List.copyOf(trains), List.copyOf(closures));
    }
}
