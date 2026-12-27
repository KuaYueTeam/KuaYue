package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjData.SurveyField.*;

import java.util.*;
import java.util.function.Function;

/** Keep manual changes across surveys without storing a second copy of the survey. */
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

    /** Refresh measured rows only. Operator-entered limits, branches and corrections stay local. */
    public static Route refresh(Route a, Route b, Set<SurveyEdit> edits) {
        UUID id = a.id();
        if (!id.equals(b.id()) || !a.lineId().equals(b.lineId())
                || !Objects.equals(a.startStationId(), b.startStationId())
                || !Objects.equals(a.endStationId(), b.endStationId()))
            throw new IllegalArgumentException("线路或起终站已改变，请为新径路另建交路");
        var connections = overlay(edits, id, CONNECTION, a.connections(), b.connections(), Connection::id);
        // The dedicated branch editor also manages branches outside the ordinary record forms.
        for (var c : a.connections())
            if (c.kind() == ChoiceKind.BRANCH && !connections.contains(c)) connections.add(c);
        return new Route(id, a.number(), a.name(),
                edits.contains(new SurveyEdit(id, LENGTH, null)) ? a.length() : b.length(),
                edits.contains(new SurveyEdit(id, DIRECTION, null)) ? a.direction() : b.direction(),
                a.startStationId(), a.endStationId(),
                edits.contains(new SurveyEdit(id, MILEAGE, null)) ? a.mileage() : b.mileage(),
                edits.contains(new SurveyEdit(id, GRADE, null)) ? a.grades() : b.grades(),
                a.limits(), overlay(edits, id, SIGNAL, a.signals(), b.signals(), Signal::id),
                overlay(edits, id, STATION, a.stations(), b.stations(), StationPoint::stationId),
                a.boundaries(), a.neutralSections(),
                edits.contains(new SurveyEdit(id, CURVE, null)) ? a.curves() : b.curves(),
                a.facilities(), a.corrections(), connections, a.journeyId(), a.lineDirection(),
                a.lineId(), b.lineName(), overlay(edits, id, TRACK, a.tracks(), b.tracks(), Track::id),
                a.combinations());
    }
}
