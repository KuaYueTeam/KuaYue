package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/** Online-only edit. Nothing in this object aliases the archived document's mutable records. */
final class SurveyDraft {
    final SurveyDocument original;
    final boolean mainline;
    final Stock stock;
    final Route route;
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
                if (next.isEmpty()) { history.clear(); break; }
                history.push(new State(List.copyOf(prior), List.copyOf(stock.pins.subList(0, i)), false));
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
        var hits = document.stocks.stream().filter(s -> !s.pending && !offsets(s.path, point).isEmpty()).toList();
        if (hits.size() != 1) throw new IllegalArgumentException("请点一条已登记股道的独有钢轨");
        if (document.selection.line == null) throw new IllegalArgumentException("请先选择线路和行别");
        var sheet = new StationSheet(document);
        var route = sheet.visit(true);
        if (route == null) throw new IllegalArgumentException("此线路有多次经过，请先在图纸中选择对应径路");
        return new SurveyDraft(document, hits.getFirst(), route, hits.getFirst().path);
    }

    List<Leg> path() { return path; }
    UUID identity() { return mainline ? route.id : stock.id; }
    String name() { return stock.name; }
    boolean complete() {
        if (path.isEmpty()) return false;
        var first = path.getFirst(); var last = path.getLast();
        return mainline
                ? startChosen && original.map.boundaryAt(original.map.pointAt(first.edge(), first.from()))
                    && original.map.boundaryAt(original.map.pointAt(last.edge(), last.to()))
                : original.map.betweenExits(path);
    }

    String select(Point point) {
        if (original.map.rail(point) == null) return "未测绘";
        if (!offsets(path, point).isEmpty()) {
            if (mainline && !startChosen && original.map.boundaryAt(point)) {
                var first = path.getFirst(); var last = path.getLast();
                boolean front = first.edge().equals(point.edge()) && Math.abs(first.from()-point.at()) < EPS;
                boolean back = last.edge().equals(point.edge()) && Math.abs(last.to()-point.at()) < EPS;
                if (front || back) {
                    undo.push(new State(path,pins,startChosen));
                    if (back) path=reverse(path);
                    startChosen=true;
                    return complete()?"两端已连接，可选择完成":"起端已选，请选择另一端接线";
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
                // Extend only in the existing travel direction and never retrace the selected stock.
                java.util.function.Predicate<Leg> first = l ->
                        original.map.continues(last, l);
                var all = original.map.paths(tip, point, first, l -> true).stream()
                        .filter(p -> p.stream().noneMatch(l -> overlaps(path, l))).toList();
                for (var tail : all) {
                    var joined = new ArrayList<>(oriented); joined.addAll(tail);
                    candidates.add(back ? reverse(joined) : List.copyOf(joined)); backwards.add(back);
                }
            }
            if (candidates.size() != 1) return candidates.isEmpty()
                    ? "所点轨道不是当前正线的接线" : "存在多条接线，请先点要经过的岔后钢轨";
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
        var nextPins = new ArrayList<>(pins); nextPins.add(point); pins = List.copyOf(nextPins);
        if (mainline) startChosen = true;
        return complete() ? "两端已到达边界，可选择完成" : "草稿已延续 · 请选择下一段接线";
    }

    private static boolean overlaps(List<Leg> old, Leg next) {
        return old.stream().anyMatch(l -> l.edge().equals(next.edge())
                && Math.min(Math.max(l.from(), l.to()), Math.max(next.from(), next.to()))
                    - Math.max(Math.min(l.from(), l.to()), Math.min(next.from(), next.to())) > 1e-5);
    }

    boolean undo() {
        if (undo.isEmpty()) return false;
        var state = undo.pop(); path = state.path; pins = state.pins; startChosen = state.startChosen;
        return true;
    }

    /** Commit only this object into the latest archive, rejecting concurrent changes to its inputs. */
    StationSheet commit(SurveyDocument latest, String name) {
        if (!Objects.equals(original.map, latest.map)) throw new IllegalArgumentException("底图已变化，请取消草稿后重新选择");
        var before = original.stocks.stream().filter(s -> stock.id.equals(s.id)).findFirst().orElse(null);
        var now = latest.stocks.stream().filter(s -> stock.id.equals(s.id)).findFirst().orElse(null);
        if (!Objects.equals(before, now)) throw new IllegalArgumentException("股道已被修改，请取消草稿后重新选择");
        var sheet = new StationSheet(latest);
        if (!mainline) {
            String label = name.strip();
            if (label.isEmpty() || label.length() > 60) throw new IllegalArgumentException("名称须为 1–60 个字符");
            var saved = sheet.document.stocks.stream().filter(s -> stock.id.equals(s.id)).findFirst().orElse(null);
            if (saved == null) { saved = stock.copy(); sheet.document.stocks.add(saved); }
            StockEdits.replacePath(sheet, saved, pins, path);
            StockEdits.rename(sheet, saved, label);
        } else {
            if (!complete()) throw new IllegalArgumentException("正线尚未连接两端进站边界");
            var beforeRoute = original.routes.stream().filter(r -> route.id.equals(r.id)).findFirst().orElse(null);
            var nowRoute = latest.routes.stream().filter(r -> route.id.equals(r.id)).findFirst().orElse(null);
            if (!Objects.equals(beforeRoute, nowRoute)) throw new IllegalArgumentException("正线已被修改，请取消草稿后重新选择");
            var saved = route.copy();
            var plan = new RoutePlan(); plan.path = path;
            var first = path.getFirst(); var last = path.getLast();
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
            saved.adopted = plan; saved.draft = null; saved.section = null;
            var measured = RouteMileage.orient(saved, latest.map);
            if (measured.conflict()) throw new IllegalArgumentException(measured.problem());
            sheet.document.routes.removeIf(r -> route.id.equals(r.id)); sheet.document.routes.add(saved);
            sheet.document.selection = original.selection.copy(); sheet.document.selection.route = saved.id;
        }
        return sheet;
    }

    private Waypoint waypoint(Point point) {
        var w = new Waypoint(point); w.tangent = original.map.tangent(point); return w;
    }
}
