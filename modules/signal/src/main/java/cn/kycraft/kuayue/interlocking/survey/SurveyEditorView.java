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

    RouteService intervalService(UUID line) {
        var selection = sheet.selection;
        if (line.equals(selection.line)) return new RouteService(line, selection.singleTrack, selection.pass);
        var services = sheet.routes.stream().map(r -> r.service).filter(s -> line.equals(s.line()))
                .distinct().limit(2).toList();
        return services.size() == 1 ? services.getFirst() : new RouteService(line, false, 0);
    }

    Row current() {
        return rows.stream().filter(r -> r.id.equals(active)).findFirst().orElse(null);
    }
}
