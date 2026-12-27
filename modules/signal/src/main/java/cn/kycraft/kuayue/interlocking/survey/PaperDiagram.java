package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.StationSheet.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Render primitives shared by the small container preview and the developer SVG export. */
public final class PaperDiagram {
    record Stroke(List<Vec3> points, int color, double width) {}

    enum LabelKind {
        TRACK,
        STATION,
        LINE,
        MILEAGE,
        CENTRE
    }

    record Caption(
            Vec3 point,
            String text,
            int color,
            LabelKind kind,
            String beforeBreak,
            String afterBreak) {
        Caption(Vec3 point, String text, int color, LabelKind kind) {
            this(point, text, color, kind, null, null);
        }

        boolean priority() {
            return kind == LabelKind.STATION
                    || kind == LabelKind.MILEAGE
                    || kind == LabelKind.CENTRE;
        }
    }

    final Map<Stroke, UUID> owners = new IdentityHashMap<>();
    final Map<UUID, String> origins = new LinkedHashMap<>();
    final Map<UUID, Integer> slots = new HashMap<>();
    final Map<UUID, List<Vec3>> ends = new LinkedHashMap<>();
    final List<Stroke> strokes = new ArrayList<>();
    final List<Caption> labels = new ArrayList<>();
    final List<Vec3> bounds = new ArrayList<>();
    final List<Caption> stationNames = new ArrayList<>();
    final Map<String, Vec3> openBoundaries = new LinkedHashMap<>();
    final Map<String, PaperSymbols.Marker> markers = new LinkedHashMap<>();
    static final int OPEN_BOUNDARY = 0xffda38;
    static final int RAIL = 0x87898e, TRACK = 0x508fff, MAIN = 0xff5151, WHITE = 0xf5f5ed;

    static PaperDiagram of(Collection<StationSheet> sheets, PaperNetwork network) {
        return of(sheets, network, null);
    }

    static PaperDiagram of(Collection<StationSheet> sheets, PaperNetwork network, UUID filter) {
        var diagram = new PaperDiagram();
        var maps = new ArrayList<SurveyRails>();
        for (var sheet : sheets) {
            var map = sheet.map();
            int first = diagram.strokes.size();
            diagram.add(sheet, map, network, filter);
            for (int i = first; i < diagram.strokes.size(); i++)
                diagram.owners.put(diagram.strokes.get(i), sheet.document.id);
            diagram.ends.put(
                    sheet.document.id,
                    map.boundaries().stream().map(Point::xyz).toList());
            if (network == null) maps.add(map);
        }
        if (network == null)
            diagram.openBoundaries.keySet().removeAll(SurveyRails.joinedBoundaries(maps));
        diagram.strokes.sort(
                Comparator.comparingInt(
                        s -> s.color == RAIL ? 0 : s.color == TRACK ? 1 : s.color == MAIN ? 2 : 3));
        return diagram;
    }

    void index(List<net.minecraft.world.item.component.ItemContainerContents> pages) {
        for (int p = 0; p < pages.size(); p++) {
            var page = pages.get(p);
            for (int i = 0; i < page.getSlots(); i++) {
                var stack = page.getStackInSlot(i);
                if (stack.isEmpty()) continue;
                var doc = PaperArchive.get(stack);
                if (doc == null || doc.sheet.id == null) continue;
                int slot = p * AtlasPages.SIZE + i;
                slots.put(doc.sheet.id, slot);
                origins.put(
                        doc.sheet.id, (p + 1) + " 页 " + (i + 1) + " 格 · " + describe(doc.sheet));
            }
        }
    }

    static String describe(SurveyDocument d) {
        if (d.map == null) return "未测绘";
        var bounds =
                d.map.gates.stream()
                        .filter(Gate::boundary)
                        .map(g -> g.number() + (g.division() ? "(分管)" : ""))
                        .distinct()
                        .toList();
        var lines = d.lines.stream().map(SurveyDocument.Line::name).distinct().toList();
        var dirs = d.routes.stream().map(r -> r.service.direction().title).distinct().toList();
        return (d.name.isBlank() ? "区间" : d.name)
                + " "
                + String.join("/", lines)
                + String.join("/", dirs)
                + " "
                + String.join(" — ", bounds)
                + (d.map.divisions.isEmpty() ? "" : " 管界×" + d.map.divisions.size())
                + " · "
                + Math.round(d.map.rails.stream().mapToDouble(r -> r.hi() - r.lo()).sum())
                + " m(轨长)";
    }

    private void add(StationSheet s, SurveyRails snap, PaperNetwork network, UUID filter) {
        var routes = network == null ? s.document.routes : network.routes(s);
        if (filter != null)
            routes = routes.stream().filter(r -> filter.equals(r.service.line())).toList();
        for (var r : snap.rails) {
            strokes.add(new Stroke(r.shape(), RAIL, 1));
            bounds.addAll(r.shape());
        }
        for (var t : s.document.stocks) {
            if (t.pending) continue;
            draw(snap, t.path, TRACK, 5);
            labels.add(new Caption(t.point.xyz(), t.name, TRACK, LabelKind.TRACK));
        }
        for (var g : snap.gates) {
            var rail = snap.rail(g.point());
            if (rail == null) continue;
            boolean down = g.forward();
            var p = g.point().xyz();
            var tangent = snap.tangent(g.point()).scale(down ? 1 : -1);
            if (g.boundary()) {
                var cut = g.point().key();
                if (network == null || network.openBoundary(cut, filter))
                    openBoundaries.putIfAbsent(cut, p);
            }
            var dirs = new LinkedHashSet<String>();
            for (var v : routes)
                for (var l : pathOf(v))
                    if (l.contains(g.point()) && ((l.to() > l.from()) == g.forward()))
                        dirs.add(v.service.direction().title);
            String label = g.withDirection(SurveySignalNumbers.label(g)) + (g.division() ? "〔分管〕" : "");
            if (!dirs.isEmpty()) label += " " + String.join("/", dirs);
            markers.putIfAbsent(
                    "signal/" + g.id() + "/" + g.forward(),
                    new PaperSymbols.Marker(
                            p, tangent, PaperSymbols.Kind.SIGNAL, label, g.configuration()));
        }
        for (var cut : snap.divisions) {
            if (snap.rail(cut) == null) continue;
            if (network == null || network.openBoundary(cut.key(), filter))
                openBoundaries.putIfAbsent(cut.key(), cut.xyz());
            markers.putIfAbsent("division/" + cut.key(), new PaperSymbols.Marker(
                    cut.xyz(), snap.tangent(cut), PaperSymbols.Kind.DIVISION, "管界"));
        }
        for (var joint : snap.insulators) {
            if (snap.rail(joint.point()) == null) continue;
            markers.putIfAbsent(
                    "joint/" + joint.id(),
                    new PaperSymbols.Marker(
                            joint.point().xyz(),
                            snap.tangent(joint.point()),
                            PaperSymbols.Kind.ELECTRICAL_JOINT,
                            ""));
        }
        if (s.isStation() && s.document.seed != null) {
            var centre = s.document.seed.xyz();
            labels.add(new Caption(centre, s.name(), WHITE, LabelKind.STATION));
            double top =
                    snap.rails.stream()
                            .flatMap(r -> r.shape().stream())
                            .mapToDouble(Vec3::z)
                            .min()
                            .orElse(centre.z);
            stationNames.add(
                    new Caption(
                            new Vec3(centre.x, centre.y, top), s.name(), WHITE, LabelKind.STATION));
        }
        for (var r : routes) {
            var path = pathOf(r);
            draw(snap, path, network != null && network.disputed(s, r) ? 0xffbe54 : MAIN, 2.5);
            var line =
                    s.document.lines.stream()
                            .filter(l -> l.id().equals(r.service.line()))
                            .map(l -> l.name())
                            .findFirst()
                            .orElse("");
            if (network != null) line = network.lines.getOrDefault(r.service.line(), line);
            String name = line + " " + r.service.direction().title;
            double next = SurveyRails.length(path) / 2;
            for (var leg : path) {
                var rail = part(snap, leg);
                if (next < leg.length()) {
                    if (rail != null)
                        labels.add(
                                new Caption(
                                        rail.xyz(
                                                leg.from()
                                                        + Math.copySign(
                                                                next, leg.to() - leg.from())),
                                        name,
                                        0xffaaaa,
                                        LabelKind.LINE));
                    break;
                }
                next -= leg.length();
            }
            var miles =
                    network == null
                            ? s.mileage(r)
                            : network.mileage(new PaperNetwork.VisitId(s.id(), r.id));
            for (var mark :
                    java.util.stream.Stream.<SurveyDocument.Located>concat(
                                    r.mileage.stream(), r.centres.stream())
                            .toList()) {
                var p = mark.point;
                var offsets = offsets(path, p);
                if (mark instanceof SurveyDocument.MileageMark && offsets.isEmpty()) continue;
                var reading = offsets.isEmpty() ? null : miles.at(offsets.getFirst());
                String value = reading == null ? "待核对" : reading.display();
                String prefix =
                        !(mark instanceof SurveyDocument.MileageMark) ? mark.name + " " : "";
                String before =
                        reading != null
                                        && reading.before() != null
                                        && reading.after() != null
                                        && !reading.before().equals(reading.after())
                                ? prefix + PaperMileage.format(reading.before())
                                : null;
                labels.add(
                        new Caption(
                                p.xyz(),
                                prefix + value,
                                WHITE,
                                !(mark instanceof SurveyDocument.MileageMark)
                                        ? LabelKind.CENTRE
                                        : LabelKind.MILEAGE,
                                before,
                                before == null ? null : PaperMileage.format(reading.after())));
            }
            draw(snap, r.draft == null ? List.of() : r.draft.preview, 0xffbe54, 1.5);
        }
    }

    private static Rail part(SurveyRails snap, Leg l) {
        return snap.rails.stream()
                .filter(
                        r ->
                                r.edge().equals(l.edge())
                                        && r.lo() <= Math.min(l.from(), l.to()) + EPS
                                        && r.hi() >= Math.max(l.from(), l.to()) - EPS)
                .findFirst()
                .orElse(null);
    }

    private void draw(SurveyRails snap, List<Leg> path, int color, double width) {
        for (var l : path) {
            var r = part(snap, l);
            if (r == null) continue;
            int count =
                    Math.max(
                            1,
                            (int)
                                    Math.ceil(
                                            (r.shape().size() - 1)
                                                    * l.length()
                                                    / (r.hi() - r.lo())));
            var pts = new ArrayList<Vec3>();
            for (int i = 0; i <= count; i++)
                pts.add(r.xyz(l.from() + (l.to() - l.from()) * i / count));
            strokes.add(new Stroke(pts, color, width));
        }
    }

    record View(double x, double z, double scaleX, double scaleZ, double padX, double padY) {
        double x(Vec3 p) {
            return padX + (p.x - x) * scaleX;
        }

        double y(Vec3 p) {
            return padY + (p.z - z) * scaleZ;
        }
    }

    View view(double w, double h, double pad) {
        return view(w, h, pad, false);
    }

    View view(double w, double h, double pad, boolean fullscreen) {
        var x = bounds.stream().mapToDouble(Vec3::x).summaryStatistics();
        var z = bounds.stream().mapToDouble(Vec3::z).summaryStatistics();
        if (bounds.isEmpty()) return new View(0, 0, 1, 1, 0, 0);
        double dx = x.getMax() - x.getMin(), dz = z.getMax() - z.getMin();
        double scale = Math.min((w - 2 * pad) / Math.max(1, dx), (h - 2 * pad) / Math.max(1, dz));
        // A long network overview needs space between parallel tracks as well as room for its
        // length.
        double sx = scale, sz = scale;
        if (fullscreen && stationNames.size() > 1) {
            sx = Math.min((w - 2 * pad) / Math.max(1, dx), scale * 9);
            sz = Math.min((h - 2 * pad) / Math.max(1, dz), scale * 9);
        }
        return new View(x.getMin(), z.getMin(), sx, sz, (w - dx * sx) / 2, (h - dz * sz) / 2);
    }

    public String svg(String title) {
        var v = view(1440, 400, 64);
        var s =
                new StringBuilder(
                        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"1440\" height=\"480\""
                                + " viewBox=\"0 0 1440 480\"><rect width=\"1440\" height=\"480\""
                                + " fill=\"#111\"/>");
        s.append("<text x=\"20\" y=\"30\" fill=\"white\" font-size=\"22\">")
                .append(escape(title))
                .append("</text><g transform=\"translate(0,40)\">");
        for (var stroke : strokes) {
            s.append("<polyline fill=\"none\" stroke=\"")
                    .append(hex(stroke.color))
                    .append("\" stroke-width=\"")
                    .append(stroke.width)
                    .append("\" points=\"");
            for (var p : stroke.points)
                s.append(Math.round(v.x(p))).append(',').append(Math.round(v.y(p))).append(' ');
            s.append("\"/>");
        }
        for (var p : openBoundaries.values())
            s.append("<circle cx=\"")
                    .append(Math.round(v.x(p)))
                    .append("\" cy=\"")
                    .append(Math.round(v.y(p)))
                    .append("\" r=\"9\" fill=\"none\" stroke=\"")
                    .append(hex(OPEN_BOUNDARY))
                    .append("\" stroke-width=\"2\"/>");
        record LabelBox(int left, int right, int baseline) {
            boolean intersects(LabelBox other) {
                return left < other.right + 4
                        && other.left < right + 4
                        && Math.abs(baseline - other.baseline) < 16;
            }
        }
        var occupied = new ArrayList<LabelBox>();
        for (var marker : markers.values()) {
            var glyph = marker.project(v, 0, 0, 1);
            s.append("<g stroke=\"").append(hex(WHITE)).append("\" stroke-width=\"1\">");
            if (marker.configuration() != null)
                s.append("<title>")
                        .append(
                                escape(
                                        marker.label()
                                                + " "
                                                + String.join(
                                                        " / ",
                                                        marker.configuration().columns().stream()
                                                                .map(c -> c.codes())
                                                                .toList())))
                        .append("</title>");
            for (var line : glyph.lines())
                s.append("<path fill=\"none\" d=\"M")
                        .append(line.a().x())
                        .append(' ')
                        .append(line.a().y())
                        .append(" L")
                        .append(line.b().x())
                        .append(' ')
                        .append(line.b().y())
                        .append("\"/>");
            for (var circle : glyph.circles())
                s.append("<circle cx=\"")
                        .append(circle.centre().x())
                        .append("\" cy=\"")
                        .append(circle.centre().y())
                        .append("\" r=\"")
                        .append(circle.radius())
                        .append("\" fill=\"")
                        .append(circle.filled() ? hex(WHITE) : "none")
                        .append("\"/>");
            s.append("</g>");
            if (!marker.label().isEmpty()) {
                int width = textWidth(marker.label());
                int left = Math.clamp((int) glyph.caption().x() - width / 2, 4, 1440 - width - 4);
                int y = (int) glyph.caption().y() + 5;
                for (int step = 0; step <= 12; step++) {
                    int baseline = y + (step % 2 == 0 ? 1 : -1) * ((step + 1) / 2) * 16;
                    if (baseline < 12 || baseline > 424) continue;
                    var box = new LabelBox(left, left + width, baseline);
                    if (occupied.stream().anyMatch(box::intersects)) continue;
                    labelText(s, left, baseline, "start", marker.label(), WHITE);
                    occupied.add(box);
                    break;
                }
            }
        }
        // Shared track and two-sided signals often contribute the same caption on adjoining sheets.
        for (var label : new LinkedHashSet<>(labels)) {
            int x = (int) Math.round(v.x(label.point)), y = (int) Math.round(v.y(label.point));
            int width = textWidth(label.text);
            int left =
                    label.beforeBreak == null
                            ? Math.clamp(x + 2, 4, 1440 - width - 4)
                            : x - textWidth(label.beforeBreak) - 5;
            LabelBox box = null;
            for (int i = 0; i < 52; i++) {
                int baseline = y + (i % 2 == 0 ? -1 : 1) * (12 + 16 * (i / 2));
                if (baseline < 12 || baseline > 424) continue;
                var candidate = new LabelBox(left, left + width, baseline);
                if (occupied.stream().noneMatch(candidate::intersects)) {
                    box = candidate;
                    break;
                }
            }
            if (box == null) box = new LabelBox(left, left + width, Math.clamp(y - 12, 12, 424));
            occupied.add(box);
            int ly = box.baseline();
            s.append("<path stroke=\"#777\" d=\"M")
                    .append(x)
                    .append(' ')
                    .append(y)
                    .append(" V")
                    .append(ly > y ? ly - 12 : ly + 2)
                    .append("\"/>");
            if (label.beforeBreak == null) labelText(s, left, ly, "start", label.text, label.color);
            else {
                labelText(s, x - 5, ly, "end", label.beforeBreak, label.color);
                labelText(s, x, ly, "middle", "|", label.color);
                labelText(s, x + 5, ly, "start", label.afterBreak, label.color);
            }
        }
        return s.append("</g></svg>").toString();
    }

    private static int textWidth(String text) {
        return text.codePoints().map(c -> c < 128 ? 8 : 14).sum();
    }

    private static void labelText(
            StringBuilder s, int x, int y, String anchor, String text, int color) {
        s.append("<text x=\"")
                .append(x)
                .append("\" y=\"")
                .append(y)
                .append("\" text-anchor=\"")
                .append(anchor)
                .append("\" fill=\"")
                .append(hex(color))
                .append("\" font-family=\"sans-serif\" font-size=\"13\">")
                .append(escape(text))
                .append("</text>");
    }

    private static String hex(int color) {
        return String.format(Locale.ROOT, "#%06x", color);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
