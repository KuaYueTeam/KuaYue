package cn.kycraft.kuayue.driving.data;

import cn.kycraft.kuayue.driving.data.LkjSurveyData.Drawing;
import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;

import java.util.*;

/** A single review of a scan against the project library. Journey drawings never enter this merge. */
public final class LkjSurveyUpdate {
    /** A missing sheet stays in the project until explicitly removed. */
    public enum Change { RETAINED, UNCHANGED, UPDATED, ADDED }

    /** The operator can skip a replacement independently of removing an existing sheet. */
    public enum Decision {
        KEEP('='), USE_SCAN('+'), REMOVE('-');

        private final char code;
        Decision(char code) { this.code = code; }

        /** One character per ordered row keeps a large atlas within the menu payload limit. */
        public char code() { return code; }

        static Decision read(int code) {
            for (var decision : values()) if (decision.code == code) return decision;
            throw new IllegalArgumentException("底图选择无效");
        }
    }

    /** The only drawing data sent to the table client during review. */
    public record Row(UUID id, String name, boolean station, Change change) {
        /** Existing sheets stay selected. New sheets and replacements are proposed by default. */
        public Decision proposed() {
            return switch (change) {
                case RETAINED, UNCHANGED -> Decision.KEEP;
                case UPDATED, ADDED -> Decision.USE_SCAN;
            };
        }
    }

    private final Map<UUID, Drawing> existing = new LinkedHashMap<>();
    private final Map<UUID, Drawing> incoming;
    private final List<Row> rows;

    /** Bind row order to the original papers so an identically named station cannot replace another. */
    public LkjSurveyUpdate(LkjSurveyData survey, List<SurveyDocument> scan) {
        for (var drawing : survey.library()) existing.put(drawing.id(), drawing);
        incoming = index(scan);
        var ids = new LinkedHashSet<>(existing.keySet());
        ids.addAll(incoming.keySet());
        var preview = new ArrayList<Row>();
        for (var id : ids) {
            var old = existing.get(id);
            var next = incoming.get(id);
            Change change = old == null ? Change.ADDED : next == null ? Change.RETAINED
                    : old.equals(next) ? Change.UNCHANGED : Change.UPDATED;
            var drawing = next == null ? old : next;
            String name = drawing.name();
            if (old != null && !old.name().equals(name)) name = old.name() + " → " + name;
            preview.add(new Row(id, name, drawing.station(), change));
        }
        rows = List.copyOf(preview);
    }

    /** Collapse identical copies of one sheet, rejecting contradictory copies in the same scan. */
    private static Map<UUID, Drawing> index(List<SurveyDocument> papers) {
        var result = new LinkedHashMap<UUID, Drawing>();
        for (var document : papers) {
            var drawing = new Drawing(document);
            var previous = result.putIfAbsent(drawing.id(), drawing);
            if (previous != null && !previous.equals(drawing))
                throw new IllegalArgumentException("同一扫描件含有内容不同的同号测绘图 " + drawing.name());
        }
        return Collections.unmodifiableMap(result);
    }

    /** Return the ordered checklist without track geometry. */
    public List<Row> rows() { return rows; }

    /** Resolve all choices against the reviewed drawings before replacing any project data. */
    public List<Drawing> apply(List<Decision> decisions) {
        if (decisions.size() != rows.size()) throw new IllegalArgumentException("底图选择不完整，请重新核对");
        var result = new ArrayList<Drawing>();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            var old = existing.get(row.id());
            switch (decisions.get(i)) {
                case KEEP -> {
                    if (old != null) result.add(old);
                }
                case USE_SCAN -> {
                    var scanned = incoming.get(row.id());
                    if (scanned == null) throw new IllegalArgumentException("扫描件没有这张图纸");
                    result.add(scanned);
                }
                case REMOVE -> {
                    if (old == null) throw new IllegalArgumentException("工程中没有这张图纸");
                }
            }
        }
        return List.copyOf(result);
    }
}
