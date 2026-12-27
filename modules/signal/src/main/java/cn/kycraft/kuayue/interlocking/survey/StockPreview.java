package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Immutable geometry from a saved drawing plus the current, uncommitted edit. */
record StockPreview(
        String dimension,
        SurveyRails map,
        List<Leg> path,
        boolean oneWay,
        List<Leg> base,
        Point turnout,
        List<Path> paths,
        List<Marker> markers,
        Role activeRole) {
    enum Role {
        ACTIVE(0xFFCA72),
        MAINLINE(0x76E2CF),
        STOCK(0x429BF0),
        SURVEY(0x5BE599);
        final int color;

        Role(int color) {
            this.color = color;
        }
    }

    enum MarkerKind {
        SIGNAL,
        MILEAGE,
        STATION,
        DIVISION
    }

    record Path(UUID id, String label, Role role, List<Leg> legs) {
        Path {
            legs = List.copyOf(legs);
        }
    }

    record Marker(UUID id, MarkerKind kind, Point anchor, Vec3 tangent, String label, Role role) {}

    StockPreview {
        path = List.copyOf(path);
        base = base == null ? null : List.copyOf(base);
        paths = List.copyOf(paths);
        markers = List.copyOf(markers);
    }

    StockPreview(
            String dimension,
            SurveyRails map,
            List<Leg> path,
            boolean oneWay,
            List<Leg> base,
            Point turnout) {
        this(
                dimension,
                map,
                path,
                oneWay,
                base,
                turnout,
                List.of(new Path(new UUID(0, 0), "股道", Role.STOCK, path)),
                List.of(),
                Role.STOCK);
    }

    static StockPreview addition(SurveyDocument doc, SurveyRails captured) {
        var preview = of(doc, null, null, null, null, null);
        var paths = new ArrayList<>(preview.paths);
        int i = 0;
        for (var rail : captured.rails)
            paths.add(
                    new Path(
                            new UUID(0, ++i),
                            "",
                            Role.SURVEY,
                            List.of(new Leg(rail.edge(), rail.lo(), rail.hi()))));
        return new StockPreview(
                doc.dimension,
                doc.map,
                List.of(),
                false,
                null,
                null,
                paths,
                preview.markers,
                Role.SURVEY);
    }

    static StockPreview of(
            SurveyDocument document,
            UUID activeLine,
            UUID activeTrack,
            List<Leg> draftPath,
            List<Leg> base,
            Point turnout) {
        var map = document.map == null ? SurveyRails.EMPTY : document.map;
        var paths = new ArrayList<Path>();
        var markers = new LinkedHashMap<UUID, Marker>();
        boolean editing = draftPath != null;
        for (var stock : document.stocks) {
            if (stock.pending || stock.id.equals(activeTrack)) continue;
            paths.add(new Path(stock.id, stock.name, Role.STOCK, stock.path));
        }
        if (activeTrack != null) {
            var stock =
                    document.stocks.stream()
                            .filter(value -> value.id.equals(activeTrack))
                            .findFirst()
                            .orElse(null);
            paths.add(
                    new Path(
                            activeTrack,
                            stock == null ? "股道草稿" : stock.name,
                            Role.STOCK,
                            editing ? draftPath : stock == null ? List.of() : stock.path));
        }
        for (var route : document.routes) {
            String line =
                    document.lines.stream()
                            .filter(value -> value.id().equals(route.service.line()))
                            .map(SurveyDocument.Line::name)
                            .findFirst()
                            .orElse("正线");
            boolean active =
                    editing && activeTrack == null && route.id.equals(document.selection.route);
            paths.add(
                    new Path(
                            route.id,
                            line + " · " + route.service.direction().title,
                            active ? Role.ACTIVE : Role.MAINLINE,
                            active ? draftPath : route.path()));
            for (var mark : route.mileage) {
                if (mark.pending
                        || mark.point == null
                        || route.centres.stream()
                                .anyMatch(
                                        c ->
                                                !c.pending
                                                        && c.point != null
                                                        && c.point.key().equals(mark.point.key())))
                    continue;
                markers.putIfAbsent(
                        mark.id,
                        new Marker(
                                mark.id,
                                MarkerKind.MILEAGE,
                                mark.point,
                                map.tangent(mark.point),
                                PaperMileage.format(mark.millimetres),
                                Role.MAINLINE));
            }
            for (var centre : route.centres) {
                if (centre.pending || centre.point == null) continue;
                markers.putIfAbsent(
                        centre.id,
                        new Marker(
                                centre.id,
                                MarkerKind.STATION,
                                centre.point,
                                map.tangent(centre.point),
                                document.name
                                        + "站中心"
                                        + route.mileage.stream()
                                                .filter(
                                                        m ->
                                                                !m.pending
                                                                        && m.point != null
                                                                        && m.point
                                                                                .key()
                                                                                .equals(
                                                                                        centre.point
                                                                                                .key()))
                                                .map(
                                                        m ->
                                                                " · "
                                                                        + PaperMileage.format(
                                                                                m.millimetres))
                                                .findFirst()
                                                .orElse(""),
                                Role.MAINLINE));
            }
        }
        if (editing
                && activeTrack == null
                && paths.stream().noneMatch(p -> p.role == Role.ACTIVE)) {
            String line =
                    document.lines.stream()
                            .filter(value -> value.id().equals(activeLine))
                            .map(SurveyDocument.Line::name)
                            .findFirst()
                            .orElse("正线草稿");
            paths.add(
                    new Path(
                            activeLine == null ? new UUID(0, 1) : activeLine,
                            line,
                            Role.ACTIVE,
                            draftPath));
        }
        for (var gate : map.gates) {
            Vec3 tangent = map.tangent(gate.point()).scale(gate.forward() ? 1 : -1);
            Role role =
                    paths.stream()
                                    .anyMatch(
                                            p ->
                                                    (p.role == Role.MAINLINE
                                                                    || p.role == Role.ACTIVE)
                                                            && p.legs.stream()
                                                                    .anyMatch(
                                                                            leg ->
                                                                                    leg.contains(
                                                                                            gate
                                                                                                    .point())))
                            ? Role.MAINLINE
                            : Role.STOCK;
            markers.put(
                    gate.id(),
                    new Marker(
                            gate.id(),
                            MarkerKind.SIGNAL,
                            gate.point(),
                            tangent,
                            SurveySignalNumbers.label(gate),
                            role));
        }
        for (var cut : map.divisions) {
            var id =
                    UUID.nameUUIDFromBytes(
                            cut.key().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            markers.put(
                    id,
                    new Marker(id, MarkerKind.DIVISION, cut, map.tangent(cut), "管界", Role.SURVEY));
        }
        return new StockPreview(
                document.dimension,
                map,
                editing ? draftPath : List.of(),
                false,
                base,
                turnout,
                paths,
                List.copyOf(markers.values()),
                activeTrack == null ? editing ? Role.ACTIVE : Role.MAINLINE : Role.STOCK);
    }
}
