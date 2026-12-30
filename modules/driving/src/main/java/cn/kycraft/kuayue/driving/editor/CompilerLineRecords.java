package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjProjectEdits.*;

import cn.kycraft.kuayue.driving.data.LkjRecordSchema;

import java.util.*;
import java.util.stream.Collectors;

/** Positions and edit drafts use the same record indices and field schema as the table. */
final class CompilerLineRecords {
    private CompilerLineRecords() {}

    enum Tool {
        SELECT, MOVE, SIGNAL, TRACK, LIMIT, GRADE, CURVE, BRIDGE, TUNNEL, CROSSING, NEUTRAL, CORRECTION,
        MILEAGE, BOUNDARY, BRANCH, TRANSFER;

        Kind kind() {
            return switch (this) {
                case BRIDGE, TUNNEL, CROSSING -> Kind.FACILITY;
                case SELECT, MOVE -> null;
                case TRANSFER, BRANCH -> Kind.CONNECTION;
                default -> Kind.valueOf(name());
            };
        }

        boolean range() {
            return switch (this) {
                case LIMIT, GRADE, CURVE, BRIDGE, TUNNEL, NEUTRAL, MILEAGE, TRACK -> true;
                default -> false;
            };
        }
    }

    record Mark(Row row, UUID path, double from, double to, String label) {
        boolean same(Row selected) {
            return selected != null && row.kind() == selected.kind() && row.index() == selected.index();
        }
    }

    static List<Mark> marks(Route route, List<Row> rows) {
        var result = new ArrayList<Mark>();
        for (var row : rows) {
            var path = route.id();
            var values = LkjRecordSchema.displayFields(row.kind(), row.values());
            double from = CompilerRows.position(route, row) * route.direction().sign(), to = from;
            String label = "";
            if (row.kind() == Kind.SIGNAL) label = route.signals().get(row.index()).number();
            if (row.kind() == Kind.STATION) label = values.get("name");
            if (row.kind() == Kind.TRACK) {
                var track = route.tracks().get(row.index());
                if (track.pathRouteId() != null) path = track.pathRouteId();
                label = track.name();
            }
            if (values.containsKey("from") && !values.get("from").isBlank() && !values.get("to").isBlank()) {
                from = Double.parseDouble(values.get("from"));
                to = Double.parseDouble(values.get("to"));
                if ("CROSSING".equals(values.get("kind"))) to = from;
            }
            if (row.kind() == Kind.NEUTRAL) {
                var section = route.neutralSections().get(row.index());
                for (double at : section.markers()) result.add(new Mark(row, path, at, at, ""));
                if (section.from() == null) continue;
            }
            if (Double.isFinite(from) && Double.isFinite(to)) result.add(new Mark(row, path, from, to, label));
        }
        return List.copyOf(result);
    }

    static String metres(double at) {
        return java.math.BigDecimal.valueOf(at).setScale(3, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }

    /** Build an unsaved edit. Only the standard properties form submits the change. */
    static Row draft(Route route, Tool tool, Row moving, List<Double> picks, UUID signal) {
        var kind = moving == null ? tool.kind() : moving.kind();
        if (kind == Kind.CORRECTION) {
            for (int i = 0; i < route.corrections().size(); i++) {
                var point = route.corrections().get(i);
                if (point.signalId().equals(signal))
                    return new Row(kind, i, kind.label, List.of(signal.toString(), Boolean.toString(point.automatic())));
            }
            return new Row(kind, -1, kind.label, List.of(signal.toString(), "false"));
        }
        var fields = LkjRecordSchema.fields(kind);
        var values = new LinkedHashMap<String, String>();
        if (moving == null) {
            for (var f : fields) values.put(f.id(), f.initial());
            values.replace("direction", route.direction().name());
            if (kind == Kind.FACILITY) values.put("kind", tool.name());
            if (kind == Kind.SIGNAL) values.put("kind", "BLOCK");
        } else values.putAll(LkjRecordSchema.displayFields(kind, moving.values()));
        double from = picks.getFirst(), to = from;
        if (picks.size() >= 2) {
            to = Math.max(from, picks.get(1));
            from = Math.min(from, picks.get(1));
        }
        if (values.containsKey("from")) {
            values.put("from", metres(from));
            values.put("to", metres(to));
        } else values.replace("at", metres(from));
        if (kind == Kind.NEUTRAL)
            values.put("markers", picks.stream().skip(2).map(CompilerLineRecords::metres).collect(Collectors.joining(" ")));
        if (kind == Kind.MILEAGE && moving == null) {
            double km = route.kilometre(from);
            if (Double.isFinite(km)) values.put("kilometreAtFrom", Double.toString(km));
            route.mileageAt(from).ifPresent(m -> values.put("sign", Integer.toString(m.sign())));
        }
        return new Row(kind, moving == null ? -1 : moving.index(), moving == null ? kind.label : moving.title(),
                fields.stream().map(f -> values.get(f.id())).toList());
    }

    static Tool moveTool(Row row) {
        if (row == null) return null;
        return switch (row.kind()) {
            case FACILITY -> Tool.valueOf(row.values().getFirst());
            case SIGNAL, TRACK, GRADE, CURVE, LIMIT, MILEAGE, NEUTRAL, BOUNDARY ->
                    Tool.valueOf(row.kind().name());
            default -> null;
        };
    }
}
