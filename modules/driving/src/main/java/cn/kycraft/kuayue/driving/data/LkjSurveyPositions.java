package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.EPS;

import cn.kycraft.kuayue.interlocking.survey.SurveyRails;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.ToDoubleFunction;

/** Map an operator's edits through the old and new directed traversals, in metres. */
final class LkjSurveyPositions {
    private final LkjSurveyData.Path before, after;
    private final String route;

    LkjSurveyPositions(Route route, LkjSurveyData old, LkjSurveyData next) {
        this.route = route.number() + " " + route.name();
        before = old.path(route.id()).orElseThrow(() -> new IllegalArgumentException("缺少交路测绘副本"));
        after = next.path(route.id()).orElseThrow(() -> new IllegalArgumentException("缺少新测绘径路"));
    }

    double at(double at) { return move(at, false); }
    Double optional(Double at) { return at == null ? null : at(at); }

    // At a sheet joint the start of a range belongs to the outgoing leg, its end to the incoming leg.
    double move(double at, boolean outgoing) {
        double base = 0;
        for (var section : before.sections()) {
            double length = SurveyRails.length(section.legs());
            if (at < base + length - EPS || at <= base + length + EPS
                    && (!outgoing || section == before.sections().getLast())) {
                double offset = at - base;
                var point = section.drawing().geometry().along(section.legs(), offset);
                if (point == null) break;
                var hits = after.positionsOf(new LkjSurveyData.Location(section.drawing().id(), point));
                if (hits.size() == 1) return hits.getFirst();
                if (hits.size() > 1) {
                    double start = 0;
                    for (var next : after.sections()) {
                        if (next.visitId().equals(section.visitId())) {
                            var local = SurveyRails.offsets(next.legs(), point);
                            if (local.size() == 1) return start + local.getFirst();
                            if (local.contains(offset) && section.legs().equals(next.legs())) return start + offset;
                        }
                        start += SurveyRails.length(next.legs());
                    }
                }
                break;
            }
            base += length;
        }
        throw new IllegalArgumentException("交路 " + route + " 的 " + at + " m 标注所依附的钢轨已消失或不唯一，请重新定位");
    }

    double start(double from, double to) {
        double start = move(from, true);
        if (start >= at(to)) throw new IllegalArgumentException("交路 " + route + " 的标注起止顺序已改变，请重新定位");
        return start;
    }

    SurveyEdit remap(SurveyEdit edit) {
        if (edit.from() == null) return edit;
        return new SurveyEdit(edit.route(), edit.field(), edit.recordId(), start(edit.from(), edit.to()), at(edit.to()));
    }

    @FunctionalInterface
    interface Clip<T> {
        T slice(T value, double a, double b, double newFrom, double newTo);
    }

    /** Apply only edited portions, including deliberate gaps. Survey changes elsewhere remain visible. */
    <T> List<T> merge(List<T> old, List<T> fresh, List<SurveyEdit> edits, SurveyField field,
            ToDoubleFunction<T> from, ToDoubleFunction<T> to, Clip<T> clip) {
        var ranges = edits.stream().filter(e -> e.field() == field).toList();
        if (ranges.isEmpty()) return fresh;
        var mapped = ranges.stream().map(this::remap).toList();
        var result = new ArrayList<T>();
        slice(result, old, ranges, true, from, to, clip);
        slice(result, fresh, mapped, false, from, to, clip);
        return result;
    }

    private <T> void slice(List<T> result, List<T> rows, List<SurveyEdit> ranges, boolean manual,
            ToDoubleFunction<T> from, ToDoubleFunction<T> to, Clip<T> clip) {
        for (var row : rows) {
            double a = from.applyAsDouble(row), b = to.applyAsDouble(row);
            var cuts = new TreeSet<Double>();
            cuts.add(a);
            cuts.add(b);
            for (var edit : ranges) {
                if (edit.from() > a && edit.from() < b) cuts.add(edit.from());
                if (edit.to() > a && edit.to() < b) cuts.add(edit.to());
            }
            Double begin = null;
            for (var right : cuts.tailSet(a, false)) {
                double left = cuts.lower(right);
                boolean inside = ranges.stream().anyMatch(e -> e.from() <= left && e.to() >= right);
                if (inside == manual && begin == null) begin = left;
                if (begin != null && (inside != manual || right == b)) {
                    double end = inside == manual ? right : left;
                    result.add(clip.slice(row, begin, end, manual ? start(begin, end) : begin, manual ? at(end) : end));
                    begin = null;
                }
            }
        }
    }

    static Curve curve(Curve v, double from, double to, double start, double end) {
        UUID id = from == v.from() ? v.id()
                : UUID.nameUUIDFromBytes((v.id() + "/" + from).getBytes(StandardCharsets.UTF_8));
        return new Curve(id, start, end, v.radius(), v.right());
    }
}
