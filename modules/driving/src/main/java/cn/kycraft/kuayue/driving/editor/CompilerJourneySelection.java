package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjData.LineDirection.*;

import cn.kycraft.kuayue.driving.data.LkjData.*;
import cn.kycraft.kuayue.driving.survey.LkjJourneyPlan;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport.ImportOption;

import java.util.*;

/** Local map draft. Start and end are in up order, each direction has its own ordered via points. */
final class CompilerJourneySelection {
    enum Tool { BROWSE, SELECT, START, END, VIA }
    private final List<ImportOption> options;
    private final LkjJourneyPlan plan;
    private final Map<UUID, UUID> stations = new HashMap<>();
    private final EnumMap<LineDirection, List<UUID>> via = new EnumMap<>(LineDirection.class);
    private final EnumMap<LineDirection, UUID> chosen = new EnumMap<>(LineDirection.class);
    private final Route original;
    private final UUID downId;
    final UUID normal;
    UUID start, end;
    LineDirection direction = UP;
    Tool tool = Tool.SELECT;
    boolean compare;

    CompilerJourneySelection(Project project, UUID journeyId, List<ImportOption> options, LkjJourneyPlan plan) {
        this.options = options;
        this.plan = plan;
        normal = project.journey(journeyId).map(j -> j.reverse() ? j.reverseOf() : j.id())
                .filter(plan.adopted()::containsKey).orElse(null);
        downId = project.journey(normal).map(Journey::downRouteId).orElse(null);
        original = project.journey(normal).flatMap(j -> project.route(j.upRouteId())).orElse(null);
        for (var stroke : plan.map().strokes())
            if (stroke.visit() != null && stroke.station() != null) stations.put(stroke.visit(), stroke.station());
        restore();
    }

    void clear() {
        start = end = null;
        compare = false;
        via.put(UP, new ArrayList<>());
        via.put(DOWN, new ArrayList<>());
        chosen.clear();
        tool = Tool.SELECT;
    }

    void restore() {
        clear();
        if (original == null) return;
        start = original.startStationId();
        end = original.endStationId();
        var pair = plan.adopted().get(normal);
        // Keep an unresolved old ID visible as invalid. Never silently replace a removed path.
        chosen.put(UP, pair.up());
        chosen.put(DOWN, pair.down());
        tool = Tool.BROWSE;
    }

    UUID choice(LineDirection d) { return chosen.get(d); }
    List<UUID> via() { return List.copyOf(via.get(direction)); }

    void choose(LineDirection d, UUID id) {
        compare = false;
        direction = d;
        chosen.put(d, id);
    }

    void pick(UUID id) {
        if (tool != Tool.BROWSE) compare = false;
        switch (tool) {
            case BROWSE -> { return; }
            case SELECT -> {
                if (start == null || end != null) {
                    clear();
                    start = id;
                } else if (!start.equals(id)) {
                    end = id;
                    if (!hasPair(start, end) && hasPair(end, start)) {
                        end = start;
                        start = id;
                    }
                    tool = Tool.VIA;
                }
            }
            case START -> { if (!id.equals(end)) start = id; }
            case END -> { if (!id.equals(start)) end = id; }
            case VIA -> {
                if (start == null || end == null || id.equals(start) || id.equals(end)) return;
                var points = via.get(direction);
                if (!points.remove(id)) points.add(id);
                chosen.remove(direction);
                resolve(direction);
                return;
            }
        }
        for (var d : LineDirection.values()) {
            via.get(d).clear();
            chosen.remove(d);
            resolve(d);
        }
    }

    private boolean hasPair(UUID a, UUID b) {
        return options.stream().anyMatch(o -> matches(o, UP, a, b))
                && options.stream().anyMatch(o -> matches(o, DOWN, a, b));
    }

    private static boolean matches(ImportOption o, LineDirection d, UUID a, UUID b) {
        return o.direction() == d && o.startStationId().equals(d == UP ? a : b)
                && o.endStationId().equals(d == UP ? b : a);
    }

    private void resolve(LineDirection d) {
        var available = paths(d);
        if (available.size() == 1) chosen.put(d, available.getFirst().id());
    }

    private boolean through(ImportOption option, List<UUID> points) {
        if (points.isEmpty()) return true;
        int i = 0;
        for (var visit : plan.visits().get(option.id()))
            if (points.get(i).equals(stations.get(visit)) && ++i == points.size()) return true;
        return false;
    }

    List<ImportOption> paths(LineDirection d) {
        return options.stream().filter(o -> matches(o, d, start, end) && through(o, via.get(d))).toList();
    }

    boolean ready() {
        return paths(UP).stream().anyMatch(o -> o.id().equals(choice(UP)))
                && paths(DOWN).stream().anyMatch(o -> o.id().equals(choice(DOWN)));
    }

    Map<UUID, Integer> colors() {
        var colors = new HashMap<UUID, Integer>();
        if (compare) return Map.of(direction == UP ? original.id() : downId, 0xffda38);
        if (choice(direction) != null)
            for (var id : plan.visits().getOrDefault(choice(direction), List.of()))
                colors.put(id, direction == UP ? 0x61bdff : 0xff8057);
        if (start != null) colors.put(start, 0x63ef8b);
        if (end != null) colors.put(end, 0xff8771);
        for (var id : via()) colors.put(id, 0xffda38);
        return colors;
    }
}
