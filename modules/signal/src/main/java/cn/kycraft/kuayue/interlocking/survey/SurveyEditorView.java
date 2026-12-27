package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/** Detached read model, delivered with the same chunked transport as the field overlay. */
record SurveyEditorView(
        long session,
        long revision,
        SurveyDocument sheet,
        List<Row> rows,
        Point target,
        UUID active,
        String notice,
        String warning,
        List<Leg> addition,
        SurveyDocument previousArea) {
    SurveyEditorView(long session, long revision, SurveyDocument sheet, List<Row> rows,
            Point target, UUID active, String notice, String warning, List<Leg> addition) {
        this(session, revision, sheet, rows, target, active, notice, warning, addition, null);
    }

    record Row(
            UUID id,
            UUID stock,
            RouteService service,
            List<Leg> path,
            String start,
            String end,
            boolean complete,
            boolean directed) {}

    Row current() {
        return rows.stream().filter(r -> r.id.equals(active)).findFirst().orElse(null);
    }
}
