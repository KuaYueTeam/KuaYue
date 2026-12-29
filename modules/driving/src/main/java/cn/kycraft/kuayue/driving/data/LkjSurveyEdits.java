package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjData.SurveyField.*;

import java.util.*;
import java.util.function.Function;

/** Track manual changes separately from the adopted survey drawings. */
public final class LkjSurveyEdits {
    private LkjSurveyEdits() {}

    static List<SurveyEdit> changed(Project project, Route a, Route b) {
        var edits = new LinkedHashSet<>(project.surveyEdits());
        UUID id = a.id();
        if (a.length() != b.length()) edits.add(new SurveyEdit(id, LENGTH, null));
        if (a.direction() != b.direction()) edits.add(new SurveyEdit(id, DIRECTION, null));
        if (!a.mileage().equals(b.mileage())) edits.add(new SurveyEdit(id, MILEAGE, null));
        if (!a.grades().equals(b.grades())) edits.add(new SurveyEdit(id, GRADE, null));
        if (!a.curves().equals(b.curves())) edits.add(new SurveyEdit(id, CURVE, null));
        recordChanges(edits, id, SIGNAL, a.signals(), b.signals(), Signal::id);
        recordChanges(edits, id, STATION, a.stations(), b.stations(), StationPoint::stationId);
        recordChanges(edits, id, TRACK, a.tracks(), b.tracks(), Track::id);
        recordChanges(edits, id, CONNECTION, a.connections(), b.connections(), Connection::id);
        return List.copyOf(edits);
    }

    private static <T> void recordChanges(Set<SurveyEdit> edits, UUID route, SurveyField field,
            List<T> before, List<T> after, Function<T, UUID> key) {
        if (before.equals(after)) return;
        var previous = new LinkedHashMap<UUID, T>();
        for (var row : before) previous.put(key.apply(row), row);
        for (var row : after) {
            var id = key.apply(row);
            if (!row.equals(previous.remove(id))) edits.add(new SurveyEdit(route, field, id));
        }
        for (var id : previous.keySet()) edits.add(new SurveyEdit(route, field, id));
    }

    private static <T> List<T> overlay(Set<SurveyEdit> edits, UUID route, SurveyField field,
            List<T> before, List<T> fresh, Function<T, UUID> key) {
        var result = new ArrayList<T>();
        for (var row : fresh)
            if (!edits.contains(new SurveyEdit(route, field, key.apply(row)))) result.add(row);
        for (var row : before)
            if (edits.contains(new SurveyEdit(route, field, key.apply(row)))) result.add(row);
        return result;
    }

    /** Refuse an update that would silently send an existing branch to a different signal. */
    public static void checkBranchReferences(Project before, Project after) {
        for (var owner : after.routes()) {
            for (var c : owner.connections()) {
                if (c.kind() != ChoiceKind.BRANCH) continue;
                var source = before.route(owner.id()).orElse(null);
                if (source != owner && (owner.signals().stream().noneMatch(s -> s.id().equals(c.switchSignalId()))
                        || owner.signals().stream().noneMatch(s -> s.id().equals(c.previousSignalId()))))
                    throw new IllegalArgumentException("交路 " + owner.number() + " 的支线分区信号机已不在所选径路内");
                for (var choice : c.choices()) {
                    var old = before.route(choice.routeId()).orElse(null);
                    var current = after.route(choice.routeId()).orElse(null);
                    if (old == null || old == current) continue;
                    var exits = LkjBranches.at(old, null, choice.entryAt());
                    var exit = LkjBranches.named(exits, choice.name())
                            .orElse(exits.size() == 1 ? exits.getFirst() : null);
                    if (current == null || exit != null && LkjBranches.at(current, exit.stationId(), choice.entryAt())
                            .stream().noneMatch(s -> s.id().equals(exit.id())))
                        throw new IllegalArgumentException("交路 " + owner.number() + " 的支线 " + choice.number()
                                + " 接入位置已改变，请先核对支线记录");
                }
            }
        }
    }

    /** Refresh measured rows only. Operator-entered limits, branches and corrections stay local. */
    public static Route refresh(Route a, Route b, Set<SurveyEdit> edits) {
        UUID id = a.id();
        if (!id.equals(b.id()) || (!Objects.equals(a.lineId(), b.lineId())
                && !Objects.equals(a.startStationId(), b.startStationId())
                && !Objects.equals(a.endStationId(), b.endStationId())))
            throw new IllegalArgumentException("线路及起终站均已改变，请为新径路另建交路");
        var connections = overlay(edits, id, CONNECTION, a.connections(), b.connections(), Connection::id);
        // The dedicated branch editor also manages branches outside the ordinary record forms.
        for (var c : a.connections())
            if (c.kind() == ChoiceKind.BRANCH && !connections.contains(c)) connections.add(c);
        return new Route(id, a.number(), b.name(),
                edits.contains(new SurveyEdit(id, LENGTH, null)) ? a.length() : b.length(),
                edits.contains(new SurveyEdit(id, DIRECTION, null)) ? a.direction() : b.direction(),
                b.startStationId(), b.endStationId(),
                edits.contains(new SurveyEdit(id, MILEAGE, null)) ? a.mileage() : b.mileage(),
                edits.contains(new SurveyEdit(id, GRADE, null)) ? a.grades() : b.grades(),
                a.limits(), overlay(edits, id, SIGNAL, a.signals(), b.signals(), Signal::id),
                overlay(edits, id, STATION, a.stations(), b.stations(), StationPoint::stationId),
                a.boundaries(), a.neutralSections(),
                edits.contains(new SurveyEdit(id, CURVE, null)) ? a.curves() : b.curves(),
                a.facilities(), a.corrections(), connections, a.journeyId(), a.lineDirection(),
                b.lineId(), b.lineName(), overlay(edits, id, TRACK, a.tracks(), b.tracks(), Track::id),
                a.combinations());
    }
}
