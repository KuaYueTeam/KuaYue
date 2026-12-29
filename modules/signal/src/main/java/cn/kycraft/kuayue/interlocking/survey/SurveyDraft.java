package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/** Online-only edit. Nothing in this object aliases the archived document's mutable records. */
final class SurveyDraft {
    SurveyDocument original;
    final boolean mainline;
    Stock stock;
    Route route;
    private final Deque<State> undo = new ArrayDeque<>();
    private List<Leg> path;
    private List<Point> pins;
    private boolean startChosen;

    private record State(List<Leg> path, List<Point> pins, boolean startChosen) {}

    private SurveyDraft(SurveyDocument document, Stock stock, Route route, List<Leg> path) {
        original = document.copy();
        this.stock = stock.copy();
        this.route = route == null ? null : route.copy();
        mainline = route != null;
        this.path = List.copyOf(path);
        pins = mainline ? List.of() : List.copyOf(stock.pins);
        // Rebuild saved branch choices so an existing stock can undo and replace its last branch.
        if (!mainline && stock.pins.size() > 1) {
            var prior = original.map.track(stock.pins.getFirst());
            var history = new ArrayDeque<State>();
            for (int i = 1; i < stock.pins.size(); i++) {
                var next = original.map.extend(prior, stock.pins.get(i), false);
                if (next.isEmpty()) {
                    history.clear();
                    break;
                }
                history.push(
                        new State(
                                List.copyOf(prior), List.copyOf(stock.pins.subList(0, i)), false));
                prior = next;
            }
            if (continuousLegs(prior).equals(continuousLegs(path))) undo.addAll(history);
        }
    }

    static SurveyDraft stock(SurveyDocument document, Point point) {
        var hits = document.stocks.stream().filter(s -> !offsets(s.path, point).isEmpty()).toList();
        if (hits.size() > 1) throw new IllegalArgumentException("此处有多条股道，请点股道独有的钢轨");
        Stock stock;
        if (hits.isEmpty()) {
            stock = new Stock();
            stock.point = point;
            stock.tangent = document.map.tangent(point);
            stock.pins = List.of(point);
            stock.path = document.map.track(point);
            if (stock.path.isEmpty()) throw new IllegalArgumentException("请点股道内部钢轨");
        } else stock = hits.getFirst();
        return new SurveyDraft(document, stock, null, stock.path);
    }

    static SurveyDraft mainline(SurveyDocument document, Point point) {
        var hits =
                document.stocks.stream()
                        .filter(s -> !s.pending && !offsets(s.path, point).isEmpty())
                        .toList();
        if (hits.size() != 1) throw new IllegalArgumentException("请点一条已登记股道的独有钢轨");
        if (document.selection.line == null) throw new IllegalArgumentException("请先选择线路和行别");
        var sheet = new StationSheet(document);
        var route = sheet.visit(true);
        if (route == null) throw new IllegalArgumentException("此线路有多次经过，请先在图纸中选择对应径路");
        var stock = hits.getFirst();
        if (!route.path().isEmpty()
                && route.via().stream().anyMatch(v -> stock.id.equals(v.stock))) {
            var edit = new SurveyDraft(document, stock, route, route.path());
            edit.startChosen = true;
            edit.pins =
                    route.via().stream().filter(v -> v.stock == null).map(v -> v.point).toList();
            return edit;
        }
        return new SurveyDraft(document, stock, route, stock.path);
    }

    List<Leg> path() {
        return path;
    }

    UUID identity() {
        return mainline ? route.id : stock.id;
    }

    String name() {
        return stock.name;
    }

    boolean complete() {
        if (path.isEmpty()) return false;
        var first = path.getFirst();
        var last = path.getLast();
        return mainline
                ? startChosen
                        && original.map.boundaryAt(original.map.pointAt(first.edge(), first.from()))
                        && original.map.boundaryAt(original.map.pointAt(last.edge(), last.to()))
                : original.map.betweenExits(path);
    }

    int steps() {
        return undo.size();
    }

    boolean directed() {
        return startChosen;
    }

    Point tip(boolean first) {
        var edge = first ? path.getFirst() : path.getLast();
        return original.map.pointAt(edge.edge(), first ? edge.from() : edge.to());
    }

    String end(boolean first) {
        var p = tip(first);
        if (!mainline)
            return original.map.gates.stream()
                    .filter(g -> g.exit() && g.point().key().equals(p.key()))
                    .map(Gate::number)
                    .findFirst()
                    .orElse("待选");
        if (!original.map.boundaryAt(p)) return "待选";
        return original.map.gates.stream()
                .filter(g -> g.boundary() && g.point().key().equals(p.key()))
                .map(Gate::number)
                .findFirst()
                .orElse("管界");
    }

    String instruction() {
        if (!mainline)
            return "股道 "
                    + end(true)
                    + " — "
                    + end(false)
                    + (complete() ? " · 两端已到出站机" : " · 未到出站机，请点岔后接线");
        if (!startChosen) return "先选起端接线，再选另一端";
        return "起端 "
                + end(true)
                + "  ·  终端 "
                + end(false)
                + (complete() ? "  ·  已贯通" : "  ·  请选择待接一端");
    }

    void reverseDirection() {
        undo.push(new State(path, pins, startChosen));
        path = reverse(path);
        startChosen = true;
    }

    // Keep the opposite throat exactly as chosen, including its manual via points.
    void reopen(boolean first) {
        if (!mainline || !startChosen) throw new IllegalArgumentException("请先选起端");
        var kept = keepSide(first);
        if (kept.isEmpty()) throw new IllegalArgumentException("无法保留对侧接线");
        undo.push(new State(path, pins, startChosen));
        path = List.copyOf(kept);
        pins = pins.stream().filter(p -> !offsets(path, p).isEmpty()).toList();
    }

    private List<Leg> keepSide(boolean stripFirst) {
        var segment = stock.path;
        if (segment.isEmpty()) throw new IllegalArgumentException("股道范围已失效");
        var a = segment.getFirst();
        var b = segment.getLast();
        var i = offsets(path, original.map.pointAt(a.edge(), a.from()));
        var j = offsets(path, original.map.pointAt(b.edge(), b.to()));
        if (i.isEmpty() || j.isEmpty()) throw new IllegalArgumentException("请核对股道两端");
        double cut =
                stripFirst
                        ? Math.min(i.getFirst(), j.getFirst())
                        : Math.max(i.getFirst(), j.getFirst());
        var kept = new ArrayList<Leg>();
        double at = 0;
        for (var l : path) {
            double lo = stripFirst ? Math.max(0, cut - at) : 0;
            double hi = stripFirst ? l.length() : Math.min(l.length(), cut - at);
            if (hi > lo + EPS) {
                double sign = Math.signum(l.to() - l.from());
                kept.add(new Leg(l.edge(), l.from() + sign * lo, l.from() + sign * hi));
            }
            at += l.length();
        }
        return List.copyOf(kept);
    }

    /**
     * Reproject only physically identical paths. Never accept an alternative connection implicitly.
     */
    private List<Leg> project(SurveyRails next, List<Leg> legs) {
        var old = original.map;
        var first = legs.getFirst();
        var last = legs.getLast();
        var a = old.pointAt(first.edge(), first.from());
        var b = old.pointAt(last.edge(), last.to());
        var from = next.rebind(a, old.tangent(a));
        var to = next.rebind(b, old.tangent(b));
        if (from == null || to == null) return List.of();
        return next.paths(from, to, l -> true, l -> true).stream()
                .filter(candidate -> samePath(old, legs, next, candidate))
                .findFirst()
                .orElse(List.of());
    }

    String rebase(SurveyDocument latest) {
        var old = original.map;
        var next = latest.map;
        if (!SurveyCapture.trackChanged(old, next)) {
            original.map = next;
            return "";
        }
        // Revalidate our own baseline too. Replacing it with the latest document would lose
        // the concurrent-modification check for changes another player made to the same stock.
        var baseline = new StationSheet(original);
        baseline.document.map = next;
        baseline.revalidate(next, old);
        var updated =
                baseline.document.stocks.stream()
                        .filter(s -> s.id.equals(stock.id))
                        .findFirst()
                        .orElse(null);
        if (updated == null) {
            updated = stock.copy();
            updated.point = next.rebind(stock.point, old.tangent(stock.point));
        }
        if (updated.pending || updated.point == null || mainline && updated.path.isEmpty())
            throw new IllegalArgumentException("原股道已中断，请取消草稿并核对股道");
        var projected = project(next, path);
        String message = "";
        if (projected.isEmpty() && mainline) {
            projected = project(next, keepSide(true));
            if (!projected.isEmpty()) message = "请重选起端接线";
            else {
                projected = project(next, keepSide(false));
                message = "请重选终端接线";
            }
            if (projected.isEmpty()) {
                projected = updated.path;
                startChosen = false;
                message = "请重选两端接线";
            }
        }
        if (projected.isEmpty()) throw new IllegalArgumentException("所选股道已变化，请取消草稿重新选取");
        var preserved = projected;
        pins =
                pins.stream()
                        .map(p -> next.rebind(p, old.tangent(p)))
                        .filter(p -> p != null && !offsets(preserved, p).isEmpty())
                        .toList();
        original = baseline.document;
        stock = updated.copy();
        if (mainline)
            route =
                    original.routes.stream()
                            .filter(r -> r.id.equals(route.id))
                            .findFirst()
                            .map(Route::copy)
                            .orElse(route);
        path = projected;
        undo.clear();
        return message.isEmpty() ? "" : stock.name + " · " + message;
    }

    String select(Point point) {
        if (original.map.rail(point) == null) return "未测绘";
        if (!offsets(path, point).isEmpty()) {
            if (mainline && !startChosen && original.map.boundaryAt(point)) {
                var first = path.getFirst();
                var last = path.getLast();
                boolean front =
                        first.edge().equals(point.edge())
                                && Math.abs(first.from() - point.at()) < EPS;
                boolean back =
                        last.edge().equals(point.edge()) && Math.abs(last.to() - point.at()) < EPS;
                if (front || back) {
                    undo.push(new State(path, pins, startChosen));
                    if (back) path = reverse(path);
                    startChosen = true;
                    return complete() ? "两端已连接，可选择完成" : "起端已选，请选择另一端接线";
                }
            }
            return "所点钢轨已在草稿中";
        }
        List<Leg> next;
        boolean reversed = false;
        if (!mainline) {
            next = original.map.extend(path, point, false);
            if (next.isEmpty()) return "请点当前岔后的候选钢轨";
        } else {
            var candidates = new ArrayList<List<Leg>>();
            var backwards = new ArrayList<Boolean>();
            for (boolean back : List.of(true, false)) {
                var oriented = back ? reverse(path) : path;
                var last = oriented.getLast();
                var tip = original.map.pointAt(last.edge(), last.to());
                if (original.map.boundaryAt(tip)) continue;
                // Extend only in the existing travel direction and never retrace the selected
                // stock.
                java.util.function.Predicate<Leg> first = l -> original.map.continues(last, l);
                var all =
                        original.map.paths(tip, point, first, l -> true).stream()
                                .filter(p -> p.stream().noneMatch(l -> overlaps(path, l)))
                                .toList();
                for (var tail : all) {
                    var joined = new ArrayList<>(oriented);
                    joined.addAll(tail);
                    candidates.add(back ? reverse(joined) : List.copyOf(joined));
                    backwards.add(back);
                }
            }
            if (candidates.size() != 1)
                return candidates.isEmpty() ? "所点轨道不是当前正线的接线" : "存在多条接线，请先点要经过的岔后钢轨";
            next = candidates.getFirst();
            boolean back = backwards.getFirst();
            var completed = original.map.extendUnique(back ? reverse(next) : next);
            next = back ? reverse(completed) : completed;
            // The first connection selected is the starting end; subsequent choices retain it.
            reversed = !startChosen && !backwards.getFirst();
            if (reversed) next = reverse(next);
        }
        undo.push(new State(path, pins, startChosen));
        path = List.copyOf(next);
        var nextPins = new ArrayList<>(pins);
        nextPins.add(point);
        pins = List.copyOf(nextPins);
        if (mainline) startChosen = true;
        return instruction();
    }

    boolean undo() {
        if (undo.isEmpty()) return false;
        var state = undo.pop();
        path = state.path;
        pins = state.pins;
        startChosen = state.startChosen;
        return true;
    }

    /**
     * Commit only this object into the latest archive, rejecting concurrent changes to its inputs.
     */
    StationSheet commit(SurveyDocument latest, String name) {
        if (latest.sealed) throw new IllegalArgumentException("图纸已封装");
        if (SurveyCapture.trackChanged(original.map, latest.map))
            throw new IllegalArgumentException("轨道已改变，请核对选线");
        var before =
                original.stocks.stream()
                        .filter(s -> stock.id.equals(s.id))
                        .findFirst()
                        .orElse(null);
        var now =
                latest.stocks.stream().filter(s -> stock.id.equals(s.id)).findFirst().orElse(null);
        if (!Objects.equals(before, now)) throw new IllegalArgumentException("股道已被修改，请取消草稿后重新选择");
        var sheet = new StationSheet(latest);
        if (!mainline) {
            String label = name.strip();
            if (label.isEmpty() || label.length() > 60)
                throw new IllegalArgumentException("名称须为 1–60 个字符");
            if (latest.stocks.stream()
                    .anyMatch(s -> !s.id.equals(stock.id) && s.name.equals(label)))
                throw new IllegalArgumentException("股道号已存在");
            var saved =
                    sheet.document.stocks.stream()
                            .filter(s -> stock.id.equals(s.id))
                            .findFirst()
                            .orElse(null);
            if (saved == null) {
                saved = stock.copy();
                sheet.document.stocks.add(saved);
            }
            StockEdits.replacePath(sheet, saved, pins, path);
            StockEdits.rename(sheet, saved, label);
        } else {
            if (!complete()) throw new IllegalArgumentException("正线尚未连接两端进站边界");
            var beforeRoute =
                    original.routes.stream()
                            .filter(r -> route.id.equals(r.id))
                            .findFirst()
                            .orElse(null);
            var nowRoute =
                    latest.routes.stream()
                            .filter(r -> route.id.equals(r.id))
                            .findFirst()
                            .orElse(null);
            if (!Objects.equals(beforeRoute, nowRoute))
                throw new IllegalArgumentException("正线已被修改，请取消草稿后重新选择");
            if (beforeRoute == null
                    && latest.routes.stream().anyMatch(r -> r.service.equals(route.service)))
                throw new IllegalArgumentException("该行别已被修改，请重新确认");
            if (beforeRoute != null
                    && beforeRoute.path().equals(path)
                    && beforeRoute.via().stream().anyMatch(v -> stock.id.equals(v.stock)))
                return sheet;
            var saved = route.copy();
            var plan = new RoutePlan();
            plan.path = path;
            var first = path.getFirst();
            var last = path.getLast();
            plan.start = waypoint(original.map.pointAt(first.edge(), first.from()));
            plan.end = waypoint(original.map.pointAt(last.edge(), last.to()));
            // The two throats can be picked in either order. Retain the player's branch
            // choices in travel order, independently of the pins used to register the stock.
            var selected = new TreeMap<Double, Waypoint>();
            var via = waypoint(stock.point);
            via.stock = stock.id;
            via.name = stock.name;
            selected.put(offsets(path, stock.point).getFirst(), via);
            double end = length(path);
            for (var pin : pins) {
                double at = offsets(path, pin).getFirst();
                if (at > EPS && at < end - EPS) selected.putIfAbsent(at, waypoint(pin));
            }
            plan.via.addAll(selected.values());
            saved.adopted = plan;
            saved.draft = null;
            saved.section = null;
            var measured = RouteMileage.resolve(saved, latest.map);
            if (measured.conflict()) throw new IllegalArgumentException(measured.problem());
            sheet.document.routes.removeIf(r -> route.id.equals(r.id));
            sheet.document.routes.add(saved);
            sheet.document.selection = original.selection.copy();
            sheet.document.selection.route = saved.id;
        }
        return sheet;
    }

    private Waypoint waypoint(Point point) {
        var w = new Waypoint(point);
        w.tangent = original.map.tangent(point);
        return w;
    }
}
