package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import java.util.*;

/** Editable diagram paths and train-number assignments shared by F7, F2 and 改变列车径路. */
public final class DeskRoutes {
    public record Via(int row, int entrance, int exit) {}

    public record Route(int id, String name, List<Via> stops, boolean network) {
        public Route(int id, String name, List<Via> stops) {
            this(id, name, stops, false);
        }

        public Route {
            stops = List.copyOf(stops);
            if (id < 1
                    || id > 9999
                    || name == null
                    || name.isBlank()
                    || name.contains("|")
                    || stops.size() < 2
                    || stops.size() > 512) throw new IllegalArgumentException("请填写径路号、名称和经由站");
            var previous = stops.getFirst();
            boolean up = stops.getLast().row < previous.row;
            for (int i = 0; i < stops.size(); i++) {
                var c = stops.get(i);
                if (c.entrance < 1
                        || c.exit < 1
                        || c.row < 0
                        || c.row >= 512
                        || !network && (c.row >= ROWS.size() || first(c.row) != first(previous.row))
                        || i > 0 && (c.row == previous.row || up != (c.row < previous.row)))
                    throw new IllegalArgumentException("请检查经由站顺序");
                previous = c;
            }
        }

        public boolean up() {
            return stops.getLast().row < stops.getFirst().row;
        }

        public boolean passes(int row) {
            return stops.stream().anyMatch(v -> v.row == row);
        }
    }

    public record Assignment(int route, boolean origin, boolean terminal) {}

    public final List<Route> paths = new ArrayList<>();
    public final Map<String, Assignment> assigned = new TreeMap<>();

    public static DeskRoutes example() {
        DeskRoutes r = new DeskRoutes();
        int[][] ends = {
            {6, 18}, {18, 6}, {0, 4}, {4, 0}, {0, 5}, {5, 0}, {0, 3}, {3, 0}, {3, 5}, {5, 3}
        };
        for (var pair : ends) {
            boolean up = pair[0] > pair[1];
            List<Via> stops = new ArrayList<>();
            for (int i = pair[0]; ; i += up ? -1 : 1) {
                stops.add(new Via(i, up ? 3 : 1, up ? 1 : 3));
                if (i == pair[1]) break;
            }
            String name =
                    (up ? "上行" : "下行")
                            + (pair[0] >= MAIN ? "客货车" : "货车")
                            + "("
                            + ROWS.get(pair[0])
                            + "-"
                            + ROWS.get(pair[1])
                            + ")";
            r.paths.add(new Route(r.paths.size() + 1, name, stops));
        }
        return r;
    }

    public Route byId(int id) {
        return paths.stream()
                .filter(r -> r.id == id)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("请选择本台径路"));
    }

    public Route byName(String name) {
        return paths.stream()
                .filter(r -> r.name.equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("请选择本台径路"));
    }

    public List<String> names() {
        return paths.stream().map(Route::name).toList();
    }

    public void replace(int old, Route next) {
        for (var r : paths)
            if (r.id != old && (r.id == next.id || r.name.equals(next.name)))
                throw new IllegalArgumentException("径路号或名称重复");
        if (old == 0) paths.add(next);
        else {
            paths.set(paths.indexOf(byId(old)), next);
            assigned.replaceAll(
                    (key, value) ->
                            value.route == old
                                    ? new Assignment(next.id, value.origin, value.terminal)
                                    : value);
        }
    }

    public void delete(int id) {
        paths.remove(byId(id));
        assigned.values().removeIf(v -> v.route == id);
    }

    public void validate() {
        var ids = new HashSet<Integer>();
        var names = new HashSet<String>();
        for (var r : paths)
            if (!ids.add(r.id) || !names.add(r.name)) throw new IllegalArgumentException();
        assigned.forEach(
                (n, a) -> {
                    trainNumber(n);
                    byId(a.route);
                });
    }

    public static Train draw(
            DispatchPlan plan,
            Route path,
            String number,
            int time,
            boolean origin,
            boolean terminal) {
        Train t = new Train(number);
        t.origin = origin;
        t.terminal = terminal;
        for (var v : path.stops) {
            if (!t.calls.isEmpty()) {
                int prior = t.end().row;
                for (int i = Math.min(prior, v.row); i < Math.max(prior, v.row); i++)
                    time += plan.times[i];
            }
            t.add(v.row, time, plan.online());
            Call c = t.end();
            c.track = plan.online() ? plan.tracks(c.row).getFirst() : path.up() ? "Ⅱ" : "Ⅰ";
            c.entrance = v.entrance;
            c.exit = v.exit;
        }
        return t;
    }
}
