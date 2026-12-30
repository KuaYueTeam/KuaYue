package cn.kycraft.kuayue.interlocking.survey;

import java.util.*;

/** A searchable index of a single drawing revision. Entries reference the original survey objects. */
final class SurveyDirectory {
    enum Group {
        DRAW("正在绘制"), REPAIR("待重新定位"), LINES("线路与正线"), STOCKS("股道"), MARKS("里程与站中心"), GATES("信号机");

        final String label;

        Group(String label) {
            this.label = label;
        }
    }

    record Entry(Group group, UUID id, String name, String detail, boolean pending, Object target) {
        boolean matches(String query) {
            return (name + " " + detail).toLowerCase(Locale.ROOT).contains(query);
        }
    }

    record Mark(SurveyDocument.Route route, SurveyDocument.Located location) {}

    static List<SurveyDocument.Stock> orderedStocks(SurveyDocument sheet) {
        return sheet.stocks.stream().sorted(Comparator
                .comparingDouble((SurveyDocument.Stock s) -> s.point == null ? Double.MAX_VALUE : s.point.xyz().z)
                .thenComparingDouble(s -> s.point == null ? Double.MAX_VALUE : s.point.xyz().x)).toList();
    }

    record Repair(UUID id, String title, boolean boundary, UUID routeId) {}

    Optional<Repair> nextOnRoute(Repair previous) {
        if (previous.routeId() == null) return Optional.empty();
        return repairs.stream().filter(r -> previous.routeId().equals(r.routeId())).findFirst();
    }

    final List<Repair> repairs = new ArrayList<>();

    private void repair(SurveyDocument.Located mark, String title, boolean boundary, boolean separate, UUID routeId) {
        if (mark == null || !mark.pending || mark.id == null) return;
        var fix = new Repair(mark.id, title, boundary, routeId);
        repairs.add(fix);
        if (separate) add(Group.REPAIR, fix.id(), title, "", true, fix);
    }

    private final Map<Group, List<Entry>> groups = new EnumMap<>(Group.class);

    SurveyDirectory(SurveyEditorView view) {
        var doc = view.sheet();
        var names = new HashMap<UUID, String>();
        for (var stock : orderedStocks(doc)) {
            names.put(stock.id, stock.name);
            repair(stock, "股道 " + stock.name, false, false, null);
            add(Group.STOCKS, stock.id, stock.name,
                    stock.pending ? "待核对" : Math.round(SurveyRails.length(stock.path)) + " 格",
                    stock.pending, stock);
        }
        for (var centre : doc.centres) {
            repair(centre, centre.name, false, false, null);
            add(Group.MARKS, centre.id, centre.name, doc.name(), centre.pending, new Mark(null, centre));
        }
        var editing = new HashSet<UUID>();
        for (var row : view.rows()) {
            editing.add(row.id());
            String dir = row.service() == null ? "股道" : row.service().layout();
            add(Group.DRAW, row.id(), dir + "  " + names.getOrDefault(row.stock(), ""),
                    row.complete() ? "已接通" : "待接线", !row.complete(), row);
        }
        for (var line : doc.lines) {
            add(Group.LINES, line.id(), line.name(), "", false, line);
            for (var r : doc.routes) {
                if (!line.id().equals(r.service.line())) continue;
                String dir = r.title()
                        + (r.service.pass() == 0 ? "" : " #" + (r.service.pass() + 1));
                String key = line.name() + " · " + dir + " · ";
                repair(r.start(), key + "起端", true, true, r.id);
                repair(r.end(), key + "终端", true, true, r.id);
                int i = 0;
                for (var via : r.via()) {
                    String label = via.stock == null ? (via.reverse ? "折返" : "经由")
                            : "经由 " + names.getOrDefault(via.stock, via.name);
                    repair(via, key + label + " (" + (++i) + ")", false, true, r.id);
                }
                i = 0;
                for (var ref : r.references) repair(ref, key + "对应断面 " + (++i), false, true, r.id);
                for (var m : r.mileage) repair(m, key + PaperMileage.format(m.millimetres), false, false, r.id);
                String via = doc.station == null ? "区间" : doc.stocks.stream()
                        .filter(s -> !s.pending && SurveyRails.overlaps(r.path(), s.path))
                        .map(s -> s.name).collect(java.util.stream.Collectors.joining("、"));
                if (!editing.contains(r.id))
                    add(Group.LINES, r.id, dir, r.pending() ? "待核对" : via, r.pending(), r);
                for (var m : r.mileage)
                    add(Group.MARKS, m.id, PaperMileage.format(m.millimetres), dir, m.pending, new Mark(r, m));
            }
        }
        for (var g : doc.map.gates.stream()
                .sorted(Comparator.comparing((SurveyRails.Gate gate) -> !gate.entry())
                        .thenComparingDouble(gate -> gate.point().xyz().z)
                        .thenComparingDouble(gate -> gate.point().xyz().x)).toList())
            add(Group.GATES, g.id(), g.number(), g.kind().label, false, g);
    }

    private void add(Group g, UUID id, String name, String detail, boolean pending, Object target) {
        groups.computeIfAbsent(g, k -> new ArrayList<>())
                .add(new Entry(g, id, name, detail, pending, target));
    }

    List<Entry> entries(Group group, String query) {
        var all = groups.getOrDefault(group, List.of());
        if (query.isBlank()) return all;
        String term = query.strip().toLowerCase(Locale.ROOT);
        if (group != Group.LINES) return all.stream().filter(e -> e.matches(term)).toList();
        // Retain the parent of a matching route, or every child when the line itself matches.
        var result = new ArrayList<Entry>();
        Entry parent = null;
        boolean whole = false, included = false;
        for (var entry : all) {
            if (entry.target instanceof SurveyDocument.Line) {
                parent = entry;
                whole = included = entry.matches(term);
                if (included) result.add(entry);
            } else if (whole || entry.matches(term)) {
                if (!included) result.add(parent);
                included = true;
                result.add(entry);
            }
        }
        return result;
    }
}
