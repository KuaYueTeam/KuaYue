package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import java.util.*;
import java.util.function.Predicate;

/** The same mapping is used by the trial, printed relay plan and dispatch readout. */
record DepartureDisplay(List<Page> indicated, Map<Page, String> exits, int directions) {
    DepartureDisplay {
        indicated = List.copyOf(indicated);
        exits = RelayPlan.ordered(exits);
    }

    static final DepartureDisplay EMPTY = new DepartureDisplay(List.of(), Map.of(), 0);

    record Selection(String outlet, int selected, boolean conflict) {
        static final Selection NONE = new Selection("", 0, false);
        static final Selection CONFLICT = new Selection("", 0, true);
    }

    int selection(Page page) {
        int index = indicated.indexOf(page);
        return index < 0 ? 0 : 1 << index;
    }

    Selection select(Predicate<Page> active) {
        Selection result = Selection.NONE;
        for (var e : exits.entrySet()) {
            if (!active.test(e.getKey())) continue;
            if (result != Selection.NONE) return Selection.CONFLICT;
            result = new Selection(e.getValue(), selection(e.getKey()), false);
        }
        return result;
    }

    static DepartureDisplay resolve(InterlockingProject p, String id) {
        var plan = p.plan;
        var gate = plan.signals.get(id);
        if (gate == null || gate.kind() != SignalKind.EXIT) return EMPTY;
        Map<Page, String> exits = new LinkedHashMap<>();
        List<Page> indicated = new ArrayList<>();
        for (var field : p.fields(id)) {
            if (field.type() != LogicGraph.Op.RESULT) continue;
            var page = new Page(id, field.key());
            String outlet = p.edits.directionOutlets.get(page.id());
            String ordinary = p.edits.departureOutlets.get(page.id());
            // The first direction drawings only stored a generated route_<gate> attribute.
            if (outlet == null && ordinary == null && field.id().startsWith("route_"))
                for (var e : plan.signals.entrySet())
                    if (e.getValue().kind() == SignalKind.ENTRY
                            && StationWiring6502.directionId(e.getKey()).equals(field.id())) {
                        outlet = e.getKey();
                        break;
                    }
            if (outlet != null) indicated.add(page);
            else outlet = ordinary;
            if (outlet != null) exits.put(page, outlet);
        }
        int configured = gate.configuration() == null ? 0 : gate.configuration().indicator();
        int directions = RouteIndicator.directions(configured, indicated.size());
        if (exits.isEmpty() && directions == 0) return EMPTY;
        var dir = plan.directions.get(id);
        indicated.sort(
                Comparator.comparingDouble(
                                (Page page) -> {
                                    var target = plan.devices.get(exits.get(page));
                                    if (target == null) return Double.POSITIVE_INFINITY;
                                    var pos = target.point().subtract(plan.devices.get(id).point());
                                    return dir.x * pos.z - dir.z * pos.x;
                                })
                        .thenComparing(exits::get));
        return new DepartureDisplay(
                List.copyOf(indicated), Collections.unmodifiableMap(exits), directions);
    }

    void check(InterlockingProject p, String id) {
        if (!indicated.isEmpty() && directions() != indicated.size())
            throw new IllegalArgumentException(p.name(id) + " · 表示器方向数与发车口不符");
        if (directions() > RouteIndicator.MAX_DIRECTIONS)
            throw new IllegalArgumentException(p.name(id) + " · 进路表示器最多区分七个方向");
        for (var e : exits.entrySet())
            if (!p.plan.signals.containsKey(e.getValue()))
                throw new IllegalArgumentException(
                        p.name(id) + " · 找不到对应的发车口 " + p.definition(e.getKey()).name());
    }
}
