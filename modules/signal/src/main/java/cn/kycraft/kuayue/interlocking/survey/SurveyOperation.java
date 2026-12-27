package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/** One edit across both views. A line can include several independently routed passages. */
final class SurveyOperation {
    private record Change(SurveyDraft row, boolean added, SurveyDraft previous) {}

    private final Deque<Change> history = new ArrayDeque<>();
    private final Map<RouteService, SurveyDraft> rows = new LinkedHashMap<>();

    Collection<SurveyDraft> rows() {
        return Collections.unmodifiableCollection(rows.values());
    }

    SurveyDraft begin(StationSheet sheet, Point location, SurveyDraft previous) {
        var service = sheet.selectedService();
        if (previous != null
                && (!previous.mainline || !previous.route.service.line().equals(service.line())))
            throw new IllegalArgumentException("请先保存或取消当前操作");
        var existing = rows.get(service);
        if (existing != null) {
            if (offsets(existing.stock.path, location).isEmpty())
                throw new IllegalArgumentException("此行别已有草稿，请选择其他行别或经过次数");
            return existing;
        }
        var next = SurveyDraft.mainline(sheet.document, location);
        rows.put(service, next);
        if (previous != null) history.push(new Change(next, true, previous));
        return next;
    }

    /** Start all selected services together. A failed choice must leave no partial session. */
    SurveyDraft beginLine(
            StationSheet sheet,
            UUID line,
            int pass,
            Map<RouteService.Direction, UUID> assignments) {
        if (!rows.isEmpty() || assignments.isEmpty()) throw new IllegalArgumentException("请选择正线股道");
        if (sheet.document.lines.stream().noneMatch(l -> l.id().equals(line))
                || pass < 0
                || pass == Integer.MAX_VALUE) throw new IllegalArgumentException("请核对线路和经过次数");
        var batch = new LinkedHashMap<RouteService, SurveyDraft>();
        for (var entry : assignments.entrySet()) {
            var stock =
                    sheet.document.stocks.stream()
                            .filter(t -> !t.pending && t.id.equals(entry.getValue()))
                            .findFirst()
                            .orElseThrow(() -> new IllegalArgumentException("请重新选择股道"));
            var service = new RouteService(line, entry.getKey(), pass);
            sheet.restoreChoice(service);
            sheet.document.selection.route = null;
            var draft = SurveyDraft.mainline(sheet.document, stock.point);
            if (!draft.stock.id.equals(stock.id)) throw new IllegalArgumentException("股道选点有重叠");
            batch.put(service, draft);
        }
        // The UI sends the active service first. Keep the table in its natural direction order.
        var preferred = batch.values().iterator().next();
        batch.entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().direction()))
                .forEach(e -> rows.put(e.getKey(), e.getValue()));
        return batch.values().stream().filter(row -> !row.complete()).findFirst().orElse(preferred);
    }

    String select(SurveyDraft row, Point target) {
        int before = row.steps();
        String result = row.select(target);
        if (row.mainline && row.steps() != before) history.push(new Change(row, false, row));
        return result;
    }

    void change(SurveyDraft row, String side) {
        switch (side) {
            case "start" -> row.reopen(true);
            case "end" -> row.reopen(false);
            case "reverse" -> row.reverseDirection();
            default -> throw new IllegalArgumentException("请选择起端或终端");
        }
        history.push(new Change(row, false, row));
    }

    SurveyDraft undo(SurveyDraft row) {
        var step = history.poll();
        if (step == null) return row.undo() ? row : null;
        if (step.added) rows.remove(step.row.route.service);
        else step.row.undo();
        return step.previous;
    }

    String rebase(SurveyDraft active, SurveyDocument latest) {
        var messages = new ArrayList<String>();
        for (var row : active.mainline ? rows.values() : List.of(active)) {
            if (SurveyCapture.trackChanged(row.original.map, latest.map)) history.clear();
            var note = row.rebase(latest);
            if (!note.isEmpty()) messages.add(note);
        }
        return String.join("、", messages);
    }

    boolean ready() {
        return !rows.isEmpty() && rows.values().stream().allMatch(SurveyDraft::complete);
    }

    StationSheet commit(SurveyDocument latest) {
        if (!ready()) throw new IllegalArgumentException("请补齐各股道的待选接线");
        var result = new StationSheet(latest);
        for (var row : rows.values()) result = row.commit(result.document, "");
        return result;
    }

    void clear() {
        rows.clear();
        history.clear();
    }
}
