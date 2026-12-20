package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Immutable geometry from a saved drawing plus the current, uncommitted edit. */
record StockPreview(String dimension, SurveyRails map, List<Leg> path, boolean oneWay,
        List<Leg> base, Point turnout, List<Path> paths, List<Marker> markers, Role activeRole) {
    enum Role {
        MAINLINE(0xF04444), STOCK(0x429BF0);
        final int color;
        Role(int color) { this.color = color; }
    }
    enum MarkerKind { SIGNAL, MILEAGE, STATION }
    record Path(UUID id, String label, Role role, List<Leg> legs) {
        Path { legs = List.copyOf(legs); }
    }
    record Marker(UUID id, MarkerKind kind, Point anchor, Vec3 tangent, String label, Role role) {}

    StockPreview {
        path = List.copyOf(path);
        base = base == null ? null : List.copyOf(base);
        paths = List.copyOf(paths);
        markers = List.copyOf(markers);
    }

    StockPreview(String dimension, SurveyRails map, List<Leg> path, boolean oneWay, List<Leg> base, Point turnout) {
        this(dimension, map, path, oneWay, base, turnout,
                List.of(new Path(new UUID(0, 0), "股道", Role.STOCK, path)), List.of(), Role.STOCK);
    }

    static StockPreview of(SurveyDocument document, UUID activeLine, UUID activeTrack,
            List<Leg> draftPath, List<Leg> base, Point turnout) {
        var map = document.map == null ? SurveyRails.EMPTY : document.map;
        var paths = new ArrayList<Path>();
        var markers = new LinkedHashMap<UUID, Marker>();
        boolean editing = draftPath != null;
        for (var stock : document.stocks) {
            if (stock.pending || stock.id.equals(activeTrack)) continue;
            paths.add(new Path(stock.id, stock.name, Role.STOCK, stock.path));
        }
        if (activeTrack != null) {
            var stock = document.stocks.stream().filter(value -> value.id.equals(activeTrack)).findFirst().orElse(null);
            paths.add(new Path(activeTrack, stock == null ? "股道草稿" : stock.name, Role.STOCK,
                    editing ? draftPath : stock == null ? List.of() : stock.path));
        }
        for (var route : document.routes) {
            if (activeLine != null && (!route.service.line().equals(activeLine) || route.service.up() != document.selection.up)) continue;
            String line = document.lines.stream().filter(value -> value.id().equals(route.service.line()))
                    .map(SurveyDocument.Line::name).findFirst().orElse("正线");
            var legs = editing && activeTrack == null && route.id.equals(document.selection.route)
                    ? draftPath : route.path();
            paths.add(new Path(route.id, line, Role.MAINLINE, legs));
            for (var mark : route.mileage) {
                if (mark.pending || mark.point == null) continue;
                markers.putIfAbsent(mark.id, new Marker(mark.id, MarkerKind.MILEAGE, mark.point,
                        map.tangent(mark.point), String.format(Locale.ROOT, "K%.3f", mark.millimetres / 1_000_000.0), Role.MAINLINE));
            }
            for (var centre : route.centres) {
                if (centre.pending || centre.point == null) continue;
                markers.putIfAbsent(centre.id, new Marker(centre.id, MarkerKind.STATION, centre.point,
                        map.tangent(centre.point), document.name + "站中心", Role.MAINLINE));
            }
        }
        if (editing && activeTrack == null && paths.stream().noneMatch(p -> p.role == Role.MAINLINE && p.legs.equals(draftPath))) {
            String line = document.lines.stream().filter(value -> value.id().equals(activeLine))
                    .map(SurveyDocument.Line::name).findFirst().orElse("正线草稿");
            paths.add(new Path(activeLine == null ? new UUID(0, 1) : activeLine, line, Role.MAINLINE, draftPath));
        }
        for (var gate : map.gates) {
            Vec3 tangent = map.tangent(gate.point()).scale(gate.forward() ? 1 : -1);
            Role role = paths.stream().anyMatch(p -> p.role == Role.MAINLINE && p.legs.stream().anyMatch(leg -> leg.contains(gate.point())))
                    ? Role.MAINLINE : Role.STOCK;
            markers.put(gate.id(), new Marker(gate.id(), MarkerKind.SIGNAL, gate.point(), tangent,
                    SurveySignalNumbers.label(gate), role));
        }
        return new StockPreview(document.dimension, map, editing ? draftPath : List.of(), false, base, turnout,
                paths, List.copyOf(markers.values()), activeTrack == null ? Role.MAINLINE : Role.STOCK);
    }
}
