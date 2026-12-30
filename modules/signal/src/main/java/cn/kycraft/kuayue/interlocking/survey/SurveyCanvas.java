package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import com.mojang.math.Axis;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Projection of the actual sampled survey. A stroke remembers its rail and the distance at each
 * vertex.
 */
final class SurveyCanvas {
    static final int BG = 0xff0d171d,
            MAIN = 0xff76e2cf,
            GOLD = 0xffffca72,
            TEXT = 0xffe1eeee,
            MUTED = 0xffa1b7bf;

    private record Hit(double distance, Point point) {}

    private record Label(int x, int y, int w) {}

    private final List<Label> labels = new ArrayList<>();
    private final Map<UUID, Label> gates = new LinkedHashMap<>();
    private final Map<UUID, List<Label>> lenses = new LinkedHashMap<>();
    private final Map<Label, Point> stockLabels = new LinkedHashMap<>();
    private final SurveyRails map;
    private final SurveyRails comparison;
    private final Set<UUID> compact = new HashSet<>();
    private double lastScaleX, lastScaleY;
    UUID searchHit;
    UUID highlight;
    boolean comparing;
    SurveyLinePreview stroke;
    SurveyCentreLine centreLine;
    private record Arrow(int x, int y, double angle) {}
    private final List<Arrow> arrows = new ArrayList<>();
    private List<List<Leg>> displayedArms = List.of();
    boolean markPoint;

    private final Map<String, List<Rail>> edges = new HashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private final Font font;
    private final double cx, cz, dx, dz;
    private double sx, sy, offsetX, offsetY;
    boolean signals = true, joints, mileage = true;
    double panX, panY, zoom = 1;
    int width, top, bottom;
    private int inset;
    private GuiGraphics g;
    private SurveyEditorView traced;
    private SurveyEditorView resolved;
    private final Map<UUID, List<Leg>> inferred = new HashMap<>();
    private List<Branch> branches = List.of();

    SurveyCanvas(SurveyRails map, Font font, SurveyRails comparison) {
        this.map = map;
        this.comparison = comparison;
        this.font = font;
        var xs = new DoubleSummaryStatistics();
        var zs = new DoubleSummaryStatistics();
        for (var rail : map.rails) {
            edges.computeIfAbsent(rail.edge(), k -> new ArrayList<>()).add(rail);
            for (var p : rail.shape()) {
                xs.accept(p.x);
                zs.accept(p.z);
            }
        }
        if (comparison != null) {
            for (var rail : comparison.rails) for (var p : rail.shape()) {
                xs.accept(p.x);
                zs.accept(p.z);
            }
        }
        dx = Math.max(20, xs.getMax() - xs.getMin());
        dz = Math.max(20, zs.getMax() - zs.getMin());
        cx = (xs.getMax() + xs.getMin()) * .5;
        cz = (zs.getMax() + zs.getMin()) * .5;
    }

    void copyViewport(SurveyCanvas from) {
        zoom = from.zoom;
        panX = from.panX;
        panY = from.panY;
        signals = from.signals;
        joints = from.joints;
        mileage = from.mileage;
    }

    boolean mapEquals(SurveyRails other) {
        return map.equals(other);
    }

    void fit() {
        panX = panY = 0;
        zoom = 1;
    }

    void reveal(Point point) {
        if (point == null) return;
        int u = x(point.xyz()), v = y(point.xyz());
        if (u < inset + 16 || u > width - 16 || v < top + 16 || v > bottom - 16) {
            panX += (width + inset) * .5 - u;
            panY += (top + bottom) * .5 - v;
        }
    }

    void zoom(double delta, double x, double y) {
        double next = Math.clamp(zoom * Math.pow(1.22, delta), .5, 128);
        panX += (x - offsetX) * (1 - next / zoom);
        panY += (y - offsetY) * (1 - next / zoom);
        zoom = next;
    }

    void centre(Point point) {
        panX = -(point.xyz().x - cx) * sx;
        panY = -(point.xyz().z - cz) * sy;
    }

    void frame(List<Leg> path) {
        if (path.isEmpty() || width <= 0 || bottom <= top) return;
        var xs = new DoubleSummaryStatistics();
        var zs = new DoubleSummaryStatistics();
        for (var leg : path) {
            for (var rail : edges.getOrDefault(leg.edge(), List.of())) {
                double lo = Math.max(rail.lo(), Math.min(leg.from(), leg.to()));
                double hi = Math.min(rail.hi(), Math.max(leg.from(), leg.to()));
                if (lo > hi) continue;
                for (double at : new double[]{lo, hi}) {
                    var p = rail.point(at).xyz();
                    xs.accept(p.x);
                    zs.accept(p.z);
                }
            }
        }
        if (xs.getCount() == 0) return;
        double zx = (width - inset - 48) / Math.max(1, (xs.getMax() - xs.getMin()) * sx);
        double zy = (bottom - top - 42) / Math.max(1, (zs.getMax() - zs.getMin()) * sy);
        double next = Math.clamp(zoom * Math.min(zx, zy), .5, 128);
        panX = (cx - (xs.getMin() + xs.getMax()) / 2) * sx * next / zoom;
        panY = (cz - (zs.getMin() + zs.getMax()) / 2) * sy * next / zoom;
        zoom = next;
    }

    int x(Vec3 p) {
        return (int) Math.round(offsetX + (p.x - cx) * sx);
    }

    int y(Vec3 p) {
        return (int) Math.round(offsetY + (p.z - cz) * sy);
    }

    Vec3 plan(double x, double y) {
        return new Vec3(cx + (x - offsetX) / sx, 0, cz + (y - offsetY) / sy);
    }

    Point stockAt(double x, double y) {
        for (var e : stockLabels.entrySet()) {
            var l = e.getKey();
            if (Math.abs(l.x - x) < l.w / 2. && Math.abs(l.y - y) < 6) return e.getValue();
        }
        return null;
    }

    private boolean visible(Point p) {
        return stroke == null || stroke.visible(p);
    }

    UUID gateAt(double x, double y) {
        for (var e : gates.entrySet()) {
            var l = e.getValue();
            if (Math.abs(l.x - x) < l.w / 2. + 2 && Math.abs(l.y - y) < 6) return e.getKey();
        }
        for (var e : lenses.entrySet())
            for (var l : e.getValue())
                if (Math.abs(l.x - x) < 3 && Math.abs(l.y - y) < 3) return e.getKey();
        // The drawn signal square represents the exact surveyed position. Do not convert
        // a click just inside it into an arbitrary short leg on the approach track.
        UUID candidate = null;
        for (var gate : map.gates) {
            if (!visible(gate.point()) || !signals && !gate.boundary()) continue;
            var point = gate.point().xyz();
            int radius = gate.boundary() ? 3 : 2;
            if (Math.abs(x(point) - x) > radius || Math.abs(y(point) - y) > radius) continue;
            if (candidate != null) return null;
            candidate = gate.id();
        }
        return candidate;
    }

    Point endpointAt(SurveyDocument doc, double mx, double my) {
        UUID symbol = gateAt(mx, my);
        if (symbol != null) return map.gates.stream().filter(g -> g.id().equals(symbol) && g.entry())
                .map(Gate::point).findFirst().orElse(null);
        var hits = new LinkedHashMap<String, Point>();
        for (var gate : map.gates)
            if (gate.entry() && visible(gate.point()) && Math.hypot(x(gate.point().xyz()) - mx, y(gate.point().xyz()) - my) <= 6)
                hits.put(gate.point().key(), gate.point());
        var centre = centreAt(doc, mx, my);
        if (centre != null) hits.put(centre.key(), centre);
        return hits.size() == 1 ? hits.values().iterator().next() : null;
    }

    Point centreAt(SurveyDocument doc, double mx, double my) {
        Point candidate = null;
        for (var c : doc.centres) {
            if (c.pending || !near(c.point, mx, my, 5) || !visible(c.point)) continue;
            // At low zoom the pick radius can cover the neighbouring track.
            var rails = hitsAt(mx, my);
            if (rails.size() != 1 || !rails.getFirst().edge().equals(c.point.edge())) continue;
            if (candidate != null) return null;
            candidate = c.point;
        }
        return candidate;
    }

    List<Point> hitsAt(double x, double y) {
        // A division marker represents a surveyed cut. Projecting the click onto a nearby
        // rail instead moves it a fraction away from the exact address required by the server.
        var divisions = map.divisions.stream().filter(this::visible).filter(p -> Math.abs(x(p.xyz()) - x) <= 4
                && Math.abs(y(p.xyz()) - y) <= 4).distinct().toList();
        if (!divisions.isEmpty()) return divisions;
        // Input may arrive between two frames, especially at high GUI scales.
        hits.clear();
        for (var rail : map.rails) {
            var shape = rail.shape();
            for (int i = 1; i < shape.size(); i++)
                pick(rail, i, shape.get(i - 1), shape.get(i), x, y);
        }
        return hits();
    }

    private List<Point> hits() {
        if (stroke != null) hits.removeIf(h -> !visible(h.point));
        if (hits.isEmpty()) return List.of();
        hits.sort(Comparator.comparingDouble(Hit::distance));
        var choices = new LinkedHashMap<String, Point>();
        for (var h : hits) {
            if (h.distance > hits.getFirst().distance + .7) break;
            choices.putIfAbsent(h.point.edge(), h.point);
        }
        return List.copyOf(choices.values());
    }

    private void pick(Rail r, int i, Vec3 a, Vec3 b, double mx, double my) {
        double ax = offsetX + (a.x - cx) * sx, az = offsetY + (a.z - cz) * sy;
        double vx = (b.x - a.x) * sx, vy = (b.z - a.z) * sy;
        double fract =
                Math.clamp(
                        ((mx - ax) * vx + (my - az) * vy) / Math.max(1e-9, vx * vx + vy * vy),
                        0,
                        1);
        double dist = Math.hypot(mx - ax - vx * fract, my - az - vy * fract);
        if (dist <= 5)
            hits.add(
                    new Hit(
                            dist,
                            r.point(
                                    r.lo()
                                            + (i - 1 + fract)
                                                    * (r.hi() - r.lo())
                                                    / (r.shape().size() - 1))));
    }

    private void line(int x, int y, int xx, int yy, float stroke, int color) {
        if (Math.max(x, xx) < 0
                || Math.min(x, xx) > width
                || Math.max(y, yy) < top
                || Math.min(y, yy) > bottom) return;
        if (x == xx && y == yy) return;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(Axis.ZP.rotation((float) Math.atan2(yy - y, xx - x)));
        pose.scale((float) Math.hypot(xx - x, yy - y), stroke, 1);
        pose.translate(0, -.5, 0);
        g.fill(0, 0, 1, 1, color);
        pose.popPose();
    }

    boolean near(Point p, double mx, double my, double radius) {
        return p != null && Math.hypot(x(p.xyz()) - mx, y(p.xyz()) - my) <= radius;
    }

    int arrowAt(SurveyLinePreview current, double mx, double my) {
        if (displayedArms != current.arms()) return -1;
        double best = 8;
        int index = -1;
        for (int i = 0; i < arrows.size(); i++) {
            var a = arrows.get(i);
            double distance = Math.hypot(mx - a.x, my - a.y);
            if (distance < best) {
                index = i;
                best = distance;
            }
        }
        return index;
    }

    /** Follow each outgoing curve, keeping the two pencil targets apart at the current zoom. */
    private void drawArrows(double mx, double my) {
        arrows.clear();
        displayedArms = stroke == null ? List.of() : stroke.arms();
        for (var arm : displayedArms) {
            double extent = length(arm);
            double target = 24;
            Arrow selected = null;
            for (int i = 0; i < 5; i++) {
                var point = map.along(arm, Math.min(extent * .8, target / Math.max(sx, sy)));
                var leg = arm.stream().filter(l -> l.contains(point)).findFirst().orElseThrow();
                var tangent = map.tangent(point).scale(Math.signum(leg.to() - leg.from()));
                var next = new Arrow(x(point.xyz()), y(point.xyz()), Math.atan2(tangent.z * sy, tangent.x * sx));
                selected = next;
                if (arrows.stream().noneMatch(a -> Math.hypot(a.x - next.x, a.y - next.y) < 14)) break;
                target += 16;
            }
            arrows.add(selected);
        }
        int hovered = stroke == null ? -1 : arrowAt(stroke, mx, my);
        for (int i = 0; i < arrows.size(); i++) {
            var a = arrows.get(i);
            for (int width : new int[]{5, 2}) {
                int color = width == 5 ? BG : i == hovered ? TEXT : GOLD;
                for (double angle : new double[]{a.angle - .58, a.angle + .58}) {
                    line(a.x, a.y, a.x - (int) (9 * Math.cos(angle)), a.y - (int) (9 * Math.sin(angle)), width, color);
                }
            }
        }
    }

    private void path(List<Leg> path, int color, float stroke, boolean arrows) {
        path(path, color, stroke, arrows, false);
    }

    private void path(List<Leg> path, int color, float stroke, boolean arrows, boolean dashed) {
        if (this.stroke != null) path = this.stroke.clip(path);
        double phase = 0;
        for (var leg : path) {
            for (var r : edges.getOrDefault(leg.edge(), List.of())) {
                double lo = Math.max(r.lo(), Math.min(leg.from(), leg.to()));
                double hi = Math.min(r.hi(), Math.max(leg.from(), leg.to()));
                if (hi - lo < EPS) continue;
                Vec3 a = r.xyz(lo);
                for (int i = 1; i < r.shape().size(); i++) {
                    double at = r.lo() + (r.hi() - r.lo()) * i / (r.shape().size() - 1);
                    if (at <= lo) continue;
                    Vec3 b = r.xyz(Math.min(hi, at));
                    if (!dashed) line(x(a), y(a), x(b), y(b), stroke, color);
                    else phase = dash(x(a), y(a), x(b), y(b), stroke, color, phase);
                    a = b;
                    if (at >= hi) break;
                }
            }
        }
        if (!arrows || path.isEmpty()) return;
        for (double f : new double[] {.24, .76}) {
            double remain = length(path) * f;
            for (var l : path) {
                if (remain > l.length()) {
                    remain -= l.length();
                    continue;
                }
                var p = map.pointAt(l.edge(), l.from() + Math.copySign(remain, l.to() - l.from()));
                if (p == null) break;
                var v = map.tangent(p).scale(Math.signum(l.to() - l.from()));
                double angle = Math.atan2(v.z * sy, v.x * sx);
                for (double t : new double[] {angle - .58, angle + .58})
                    line(
                            x(p.xyz()),
                            y(p.xyz()),
                            x(p.xyz()) - (int) (8 * Math.cos(t)),
                            y(p.xyz()) - (int) (8 * Math.sin(t)),
                            2,
                            color);
                break;
            }
        }
    }

    // Carry the phase across short rail segments so sampled curves do not turn solid.
    private double dash(int ax, int ay, int bx, int by, float stroke, int color, double phase) {
        double length = Math.hypot(bx - ax, by - ay);
        if (length == 0 || Math.max(ax, bx) < 0 || Math.min(ax, bx) > width
                || Math.max(ay, by) < top || Math.min(ay, by) > bottom) return (phase + length) % 12;
        double ux = (bx - ax) / length, uy = (by - ay) / length;
        for (double p = -phase; p < length; p += 12) {
            double a = Math.max(0, p), b = Math.min(length, p + 8);
            if (b > a) line((int) Math.round(ax + ux * a), (int) Math.round(ay + uy * a),
                    (int) Math.round(ax + ux * b), (int) Math.round(ay + uy * b), stroke, color);
        }
        return (phase + length) % 12;
    }

    private Label label(int x, int y, String text, int color, int background) {
        int w = font.width(text) + 7;
        if (x - w / 2 < 0 || x + w / 2 >= width || y - 6 < top || y + 6 >= bottom) return null;
        for (var other : labels)
            if (Math.abs(other.x - x) < (other.w + w) / 2 + 1 && Math.abs(other.y - y) < 13)
                return null;
        var loc = new Label(x, y, w);
        labels.add(loc);
        g.fill(x - w / 2, y - 6, x + w / 2, y + 6, background);
        g.drawString(font, text, x - font.width(text) / 2, y - 4, color, false);
        return loc;
    }

    private void dot(Point p, int color, int size) {
        if (!visible(p)) return;
        int x = x(p.xyz()), y = y(p.xyz());
        g.fill(x - size, y - size, x + size, y + size, color);
        if (size > 2) g.fill(x - size + 1, y - size + 1, x + size - 1, y + size - 1, BG);
    }

    // Index projected signal positions only on zoom or resize. Panning cannot change spacing.
    private void layoutSignals() {
        if (sx == lastScaleX && sy == lastScaleY) return;
        lastScaleX = sx;
        lastScaleY = sy;
        compact.clear();
        var columns = new HashMap<Integer, NavigableSet<Integer>>();
        for (var gate : map.gates) {
            var p = gate.point().xyz();
            columns.computeIfAbsent(Math.floorDiv(x(p), 18), k -> new TreeSet<>()).add(y(p));
        }
        for (var gate : map.gates) {
            var p = gate.point().xyz();
            int col = Math.floorDiv(x(p), 18), row = y(p);
            for (int i = col - 1; i <= col + 1; i++) {
                var rows = columns.get(i);
                if (rows == null) continue;
                var above = rows.lower(row);
                var below = rows.higher(row);
                if (above != null && row - above < 23 || below != null && below - row < 23)
                    compact.add(gate.id());
            }
        }
    }

    private void extent(List<Leg> path) {
        if (path.isEmpty()) return;
        for (boolean start : List.of(true, false)) {
            var leg = start ? path.getFirst() : path.getLast();
            var pt = map.pointAt(leg.edge(), start ? leg.from() : leg.to());
            if (pt == null || !visible(pt)) continue;
            var t = map.tangent(pt);
            double angle = Math.atan2(t.z * sy, t.x * sx);
            int u = (int) Math.round(Math.sin(angle) * 5), v = (int) Math.round(Math.cos(angle) * 5);
            int x = x(pt.xyz()), y = y(pt.xyz());
            line(x - u, y + v, x + u, y - v, 2, GOLD);
        }
    }

    private void cursor(Point point, int color) {
        int u = x(point.xyz()), v = y(point.xyz());
        g.fill(u - 1, v - 10, u + 1, v - 5, color);
        g.fill(u - 1, v + 5, u + 1, v + 10, color);
    }

    private void gate(Gate gate) {
        if (!visible(gate.point())) return;
        int x = x(gate.point().xyz()), y = y(gate.point().xyz());
        if (x < -72 || x >= width + 72 || y < top - 72 || y >= bottom + 72) return;
        boolean small = compact.contains(gate.id()) && !gate.id().equals(highlight)
                && !gate.id().equals(searchHit);
        var direction = map.tangent(gate.point()).scale(gate.forward() ? 1 : -1);
        int sign = direction.x >= 0 ? 1 : -1;
        var color = gate.id().equals(highlight) ? GOLD : gate.id().equals(searchHit) ? TEXT
                : gate.boundary() ? MAIN : MUTED;
        var name = gate.number();
        dot(gate.point(), color, gate.boundary() ? 3 : 2);
        if (small) {
            if (!gate.boundary()) {
                // Keep the pick target at the mast location even when there is no room for lamps.
                line(x, y, x, y + sign * 4, 1, color);
                line(x, y + sign * 4, x + sign * 5, y + sign * 4, 2, color);
                return;
            }
        } else if (signals && zoom >= .9) {
            var hit = new ArrayList<Label>();
            PaperSymbolRenderer.installed(g, gate, direction.multiply(sx, 1, sy), x, y,
                    color, (u, v) -> hit.add(new Label(u, v, 6)));
            lenses.put(gate.id(), hit);
        }
        for (int off : new int[] {0, 16, -16, 28, -28}) {
            var l = label(x + off + (small ? (x < width / 2 ? -16 : 16) : 0),
                    small ? y : y + sign * 11, name, color, BG);
            if (l != null) {
                gates.put(gate.id(), l);
                break;
            }
        }
    }

    void render(
            GuiGraphics graphics,
            SurveyEditorView view,
            StationSheet sheet,
            int w,
            int t,
            int b,
            int toolWidth,
            int mx,
            int my,
            Point selected,
            UUID focus) {
        g = graphics;
        width = w;
        inset = Math.min(toolWidth, w / 3);
        top = t;
        bottom = b;
        hits.clear();
        gates.clear();
        lenses.clear();
        stockLabels.clear();
        labels.clear();
        double fitX = Math.max(20, w - inset - 52) / dx, fitY = Math.max(20, b - t - 78) / dz;
        sx = Math.min(fitX, fitY * 4) * zoom;
        sy = Math.min(fitY, fitX * 5) * zoom;
        offsetX = (w + inset) * .5 + panX;
        offsetY = (t + b) * .5 + panY;
        layoutSignals();
        g.fill(0, t, w, b, BG);
        if (comparison != null && !view.addition().isEmpty()) {
            for (var rail : comparison.rails) {
                var shape = rail.shape();
                for (int i = 1; i < shape.size(); i++) {
                    var a = shape.get(i - 1);
                    var z = shape.get(i);
                    line(x(a), y(a), x(z), y(z), 1, 0xff354451);
                }
            }
        }
        for (int u = 10; u < w; u += 16)
            for (int v = t + 8; v < b; v += 16) g.fill(u, v, u + 1, v + 1, 0xff1b2c34);
        boolean filtered = stroke != null && stroke.target() != null;
        for (var rail : map.rails) {
            var shape = rail.shape();
            if (filtered) path(List.of(new Leg(rail.edge(), rail.lo(), rail.hi())), 0xff6f858f, 1.4f, false);
            for (int i = 1; i < shape.size(); i++) {
                var a = shape.get(i - 1);
                var q = shape.get(i);
                if (!filtered) line(x(a), y(a), x(q), y(q), 1.4f, 0xff6f858f);
                pick(rail, i, a, q, mx, my);
            }
        }
        var d = view.sheet();
        if (resolved != view) {
            resolved = view;
            inferred.clear();
            for (var route : d.routes) if (route.automatic())
                RouteSection.of(route).ifPresent(section -> inferred.put(route.id, section.inferredPath(map)));
        }
        var routes = new LinkedHashMap<UUID, List<Leg>>();
        var directions = new HashMap<UUID, String>();
        var undirected = new HashSet<UUID>();
        for (var r : d.routes) {
            if (r.pending() || r.draft != null && !r.draft.preview.isEmpty()) continue;
            routes.put(r.id, inferred.getOrDefault(r.id, r.path()));
            directions.put(r.id, r.title());
            if (r.service.singleTrack()) undirected.add(r.id);
        }
        for (var stock : d.stocks) if (!stock.pending) path(stock.path, 0xffb8cbd4, 2, false);
        for (var row : view.rows()) {
            routes.put(row.id(), row.path());
            if (row.service() != null) directions.put(row.id(), row.service().layout());
        }
        var current = view.active() != null ? view.active() : focus;
        var drafting = new HashSet<UUID>();
        for (var row : view.rows()) {
            drafting.add(row.id());
            if (!row.directed()) undirected.add(row.id());
        }
        for (var e : routes.entrySet())
            if (!e.getKey().equals(current))
                path(
                        e.getValue(),
                        MAIN,
                        2.4f,
                        !undirected.contains(e.getKey()), drafting.contains(e.getKey()));
        if (routes.containsKey(current))
            path(
                    routes.get(current),
                    GOLD,
                    3,
                    !undirected.contains(current)
                            && directions.get(current) != null, drafting.contains(current));
        for (var stock : d.stocks)
            if (stock.id.equals(highlight) && !stock.pending && view.current() == null)
                path(stock.path, GOLD, 3, false, drafting.contains(stock.id));
        path(view.addition(), GOLD, 2, false);
        if (stroke != null) {
            path(stroke.path(), GOLD, 3, true, true);
            dot(stroke.tip(), GOLD, 4);
            if (stroke.target() != null) dot(stroke.target(), GOLD, 4);
        }
        for (var r : d.routes) if (r.draft != null) path(r.draft.preview, GOLD, 2.5f,
                !r.service.singleTrack(), true);
        var draft = view.current();
        if (draft != null && !draft.complete() && !draft.path().isEmpty()) {
            for (boolean first : List.of(true, false)) {
                var l = first ? draft.path().getFirst() : draft.path().getLast();
                var tip = map.pointAt(l.edge(), first ? l.from() : l.to());
                if (tip != null
                        && (draft.service() == null
                                ? !map.atExit(tip.edge(), tip.at())
                                : !map.boundaryAt(tip))) dot(tip, GOLD, 5);
            }
            if (view != traced) {
                traced = view;
                branches =
                        draft.service() == null
                                ? map.branches(draft.path(), false)
                                : map.approaches(draft.path());
            }
            for (var branch : branches) path(branch.tail(), 0xffdb9d54, 1.7f, false);
        }
        if (joints)
            for (var ins : map.insulators) {
                var p = ins.point();
                if (!visible(p)) continue;
                var n = map.tangent(p);
                double a = Math.atan2(n.z * sy, n.x * sx);
                int u = (int) Math.round(5 * Math.sin(a)), v = (int) Math.round(5 * Math.cos(a));
                line(x(p.xyz()) - u, y(p.xyz()) + v, x(p.xyz()) + u, y(p.xyz()) - v, 2, 0xffffdda2);
            }
        for (var gate : map.gates) if (gate.boundary()) gate(gate);
        for (var p : map.divisions) dot(p, TEXT, 3);
        for (var route : d.routes) {
            var plan = route.draft;
            if (plan == null) continue;
            if (plan.start != null && plan.start.point != null) dot(plan.start.point, GOLD, 4);
            if (plan.end != null && plan.end.point != null) dot(plan.end.point, GOLD, 4);
            for (var pin : plan.via) if (pin.point != null) dot(pin.point, GOLD, 4);
        }
        for (var stock : d.stocks) {
            if (stock.pending || stock.point == null) continue;
            var dirs = new LinkedHashSet<String>();
            boolean chosen = stock.id.equals(highlight);
            for (var e : routes.entrySet())
                if (directions.containsKey(e.getKey())
                        && overlaps(e.getValue(), stock.path)) {
                    dirs.add(directions.get(e.getKey()));
                    if (e.getKey().equals(current)) chosen = true;
                }
            var pt = stock.point.xyz();
            var shown = stroke == null ? stock.path : stroke.clip(stock.path);
            if (shown.isEmpty() && !visible(stock.point)) continue;
            if (!shown.isEmpty() && !stock.pending) {
                var mid = map.along(shown, length(shown) / 2);
                if (mid != null) pt = mid.xyz();
            }
            var text =
                    stock.name
                            + (stock.pending
                                    ? " · 待核对"
                                    : dirs.isEmpty() ? "" : " · " + String.join("/", dirs));
            int anchor = x(pt), row = y(pt);
            boolean shift = comparing && selected != null && Math.abs(x(selected.xyz()) - anchor) < 25
                    && Math.abs(y(selected.xyz()) - row) < 9;
            if (mileage && d.centres.stream().anyMatch(c -> !c.pending && c.point != null && visible(c.point)
                    && Math.abs(x(c.point.xyz()) - anchor) < 25 && Math.abs(y(c.point.xyz()) - row) < 9))
                shift = true;
            var tag = label(
                    shift ? anchor + 32 : anchor,
                    row,
                    text,
                    stock.pending ? 0xffff936f : chosen ? GOLD : dirs.isEmpty() ? TEXT : MAIN,
                    chosen ? 0xff49391e : dirs.isEmpty() ? 0xff233741 : 0xff153836);
            if (tag != null && !stock.pending) stockLabels.put(tag, stock.point);
        }
        if (mileage) {
            for (var c : d.centres) {
                if (c.pending || c.point == null || !visible(c.point)) continue;
                int xx = x(c.point.xyz()), yy = y(c.point.xyz());
                var name = c.name.isBlank() ? "站中心" : c.name;
                dot(c.point, GOLD, 3);
                if (label(xx, yy - 13, name, GOLD, 0xff203841) == null)
                    label(xx, yy + 13, name, GOLD, 0xff203841);
            }
            for (var route : d.routes)
                if (!route.pending()) {
                    for (var m : route.mileage)
                        if (!m.pending && m.point != null && visible(m.point))
                            label(
                                    x(m.point.xyz()),
                                    y(m.point.xyz()) + 13,
                                    m.name,
                                    TEXT,
                                    0xff203841);
                }
        }
        for (var gate : map.gates) if (!gate.boundary() && (signals || gate.id().equals(highlight))) gate(gate);
        for (var stock : d.stocks)
            if (stock.id.equals(highlight) && !stock.pending) extent(stock.path);
        if (draft != null && draft.service() == null) extent(draft.path());
        drawArrows(mx, my);
        if (comparing && selected != null) {
            for (var route : d.routes) for (var ref : route.references) {
                if (ref.pending || ref.point == null || ref.source == null
                        || ref.source.pending || ref.source.point == null) continue;
                var from = ref.source.point;
                if (!PaperNetwork.matches(selected, from) && !PaperNetwork.matches(selected, ref.point)) continue;
                dash(x(from.xyz()), y(from.xyz()), x(ref.point.xyz()), y(ref.point.xyz()), 1, MAIN, 0);
                cursor(from, MAIN);
                cursor(ref.point, MAIN);
            }
        }
        if (comparing && d.base != null && d.base.point != null && !d.base.pending)
            cursor(d.base.point, MAIN);
        if (centreLine != null) {
            var first = centreLine.first().xyz();
            var end = centreLine.end();
            dash(x(first), y(first), x(end), y(end), 1, GOLD, 0);
            for (var p : centreLine.points()) dot(p, GOLD, 3);
            return;
        }
        if (markPoint && selected != null && view.current() == null) cursor(selected, GOLD);
        if (!hits.isEmpty() && mx < w && my >= t && my < b) {
            var points = hits();
            if (points.isEmpty()) return;
            var pick = points.getFirst();
            if (stockAt(mx, my) == null && gateAt(mx, my) == null) dot(pick, TEXT, 3);
        }
    }
}
