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
