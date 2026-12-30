package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjData.SurveyField.*;

import java.util.*;
import java.util.function.Function;

/** Track manual changes separately from the adopted survey drawings. */
final class LkjSurveyEdits {
    private LkjSurveyEdits() {}

    static List<SurveyEdit> changed(Project project, Route a, Route b) {
        var edits = new LinkedHashSet<>(project.surveyEdits());
        UUID id = a.id();
        if (a.length() != b.length()) edits.add(new SurveyEdit(id, LENGTH, null));
        if (a.direction() != b.direction()) edits.add(new SurveyEdit(id, DIRECTION, null));
        ranges(edits, id, MILEAGE, a.mileage(), b.mileage(), Mileage::from, Mileage::to);
        ranges(edits, id, GRADE, a.grades(), b.grades(), Grade::from, Grade::to);
        ranges(edits, id, CURVE, a.curves(), b.curves(), Curve::from, Curve::to);
        for (var signal : a.signals()) {
            var next = b.signals().stream().filter(s -> s.id().equals(signal.id())).findFirst();
            if (next.isPresent() && next.get().at() != signal.at())
                edits.add(new SurveyEdit(id, SIGNAL_POSITION, signal.id()));
            if (next.isEmpty() && signal.sourceSignalId() != null)
                edits.add(new SurveyEdit(id, SIGNAL, signal.sourceSignalId()));
        }
        // A change in HU handling must not freeze the name, type or facing from the survey.
        if (!a.signals().equals(b.signals()))
            recordChanges(edits, id, SIGNAL, surveyedSignals(a), surveyedSignals(b), Signal::id);
        recordChanges(edits, id, STATION, a.stations(), b.stations(), StationPoint::stationId);
        recordChanges(edits, id, TRACK, a.tracks(), b.tracks(), Track::id);
        recordChanges(edits, id, CONNECTION, a.connections(), b.connections(), Connection::id);
        return List.copyOf(edits);
    }

    private static List<Signal> surveyedSignals(Route route) {
        return route.signals().stream().map(s -> new Signal(s.id(), s.number(), s.kind(), s.direction(),
                s.at(), s.stationId(), s.sourceSignalId())).toList();
    }

    private static <T> void ranges(Set<SurveyEdit> edits, UUID id, SurveyField field, List<T> old, List<T> fresh,
            java.util.function.ToDoubleFunction<T> from, java.util.function.ToDoubleFunction<T> to) {
        if (old.equals(fresh)) return;
        for (var values : List.of(old, fresh)) {
            var other = values == old ? fresh : old;
            for (var row : values)
                if (!other.contains(row))
                    edits.add(new SurveyEdit(id, field, null, from.applyAsDouble(row), to.applyAsDouble(row)));
        }
    }

    static UUID target(Route route, double at, String number) {
        var candidates = route.signals().stream().filter(s -> s.direction() == route.direction()
                && Math.abs(s.at() - at) <= LkjBranches.EPSILON).toList();
        if (candidates.size() == 1) return candidates.getFirst().id();
        return LkjBranches.named(candidates, number).map(Signal::id).orElse(null);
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

    static <T> List<T> overlay(Set<SurveyEdit> edits, UUID route, SurveyField field,
            List<T> before, List<T> fresh, Function<T, UUID> key) {
        var result = new ArrayList<T>();
        for (var row : fresh)
            if (!edits.contains(new SurveyEdit(route, field, key.apply(row)))) result.add(row);
        for (var row : before)
            if (edits.contains(new SurveyEdit(route, field, key.apply(row)))) result.add(row);
        return result;
    }
}
