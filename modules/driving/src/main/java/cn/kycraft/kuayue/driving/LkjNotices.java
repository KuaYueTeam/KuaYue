package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.card.*;
import cn.kycraft.kuayue.driving.data.LkjData;

import java.time.*;
import java.util.*;

/** One host's issued orders. Only topology changes re-project kilometres to the running axis. */
public final class LkjNotices {
    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    public static final int PREVIEW = 4000;

    public record Row(
            int index, DutyCard.Entry entry, String cancelledBy, boolean passed, double from) {}

    public record View(UUID issue, List<Row> all, List<Row> current) {
        static final View EMPTY = new View(null, List.of(), List.of());

        public View {
            all = List.copyOf(all);
            current = List.copyOf(current);
        }
    }

    public record Release(UUID issue, List<Integer> indices, String order, boolean shortcut) {
        public Release {
            indices = List.copyOf(indices);
        }
    }

    private record Span(int index, double from, double to) {}

    private final DutyCard card;
    private final Map<Integer, String> released = new HashMap<>();
    private List<Span> spans = List.of();
    private List<Span> active = List.of();
    private boolean freight;
    private LocalDateTime time;
    private boolean dirty = true;
    private View view = View.EMPTY;
    private List<Integer> preview = List.of();
    private BitSet passed = new BitSet();
    private LkjRuntime runtime;
    private long revision = -1;

    public LkjNotices(DutyCard card) {
        this.card = card;
    }

    public DutyCard card() {
        return card;
    }

    public Map<Integer, String> released() {
        return Map.copyOf(released);
    }

    public View view() {
        return view;
    }

    public static boolean applies(IckglNotice n, LkjData.LineDirection d) {
        return n.direction() == IckglNotice.Direction.BOTH
                || (n.direction() == IckglNotice.Direction.DOWN)
                        == (d == LkjData.LineDirection.DOWN);
    }

    private static List<double[]> intervals(LkjData.Route r, IckglNotice n) {
        var a = n.start().resolve(r);
        var b = n.end().resolve(r);
        var intervals = new ArrayList<double[]>();
        if (a.isPresent() && b.isPresent()) {
            double x = a.getAsDouble(), y = b.getAsDouble();
            intervals.add(new double[] {Math.min(x, y), Math.max(x, y)});
        } else if (!n.start().longChain()
                && !n.end().longChain()
                && n.start().sequence().isEmpty()
                && n.end().sequence().isEmpty()) {
            // One order can extend beyond either end of the route or across a branch boundary.
            for (var m : r.mileage()) {
                double x =
                        m.from()
                                + (n.start().kilometre().doubleValue() - m.kilometreAtFrom())
                                        * 1000
                                        * m.sign();
                double y =
                        m.from()
                                + (n.end().kilometre().doubleValue() - m.kilometreAtFrom())
                                        * 1000
                                        * m.sign();
                double from = Math.max(m.from(), Math.min(x, y)),
                        to = Math.min(m.to(), Math.max(x, y));
                if (to > from) intervals.add(new double[] {from, to});
            }
        }
        return intervals;
    }

    /** Match the order to the physical track and direction, independently of file coordinates. */
    public static boolean matches(LkjData.LoadedData data, LkjData.Route route,
            IckglNotice notice, int travel) {
        boolean reverse = data.reverse(route);
        var line = reverse ? route.lineDirection().opposite() : route.lineDirection();
        return applies(notice, line)
                && notice.reverse() == (reverse ^ (travel != route.direction().sign()));
    }

    private void project(LkjRuntime rt) {
        var result = new ArrayList<Span>();
        for (var p : rt.pieces()) {
            var r = rt.data().route(p.routeId()).orElseThrow();
            for (int i = 0; i < card.notices().size(); i++) {
                var e = card.notices().get(i);
                var n = e.notice();
                if (!r.lineId().equals(e.line())
                        || !matches(rt.data(), r, n, p.direction())) continue;
                for (var interval : intervals(r, n)) {
                    double a = p.axis(interval[0]), b = p.axis(interval[1]);
                    double from = Math.max(p.start(), Math.min(a, b)),
                            to = Math.min(p.end(), Math.max(a, b));
                    if (to > from || (to == from && a == b)) result.add(new Span(i, from, to));
                }
            }
        }
        result.sort(Comparator.comparingDouble(Span::from));
        spans = List.copyOf(result);
        runtime = rt;
        revision = rt.pathRevision();
        dirty = true;
    }

    void update(LkjRuntime rt, boolean freight, LocalDateTime now) {
        if (card == null) return;
        if (rt != runtime || revision != rt.pathRevision()) project(rt);
        this.freight = freight;
        var minute = now.withSecond(0).withNano(0);
        if (dirty || !minute.equals(time)) {
            time = minute;
            active =
                    spans.stream()
                            .filter(
                                    s -> {
                                        var n = card.notices().get(s.index).notice();
                                        return !released.containsKey(s.index)
                                                && !time.isBefore(n.begins())
                                                && time.isBefore(n.ends());
                                    })
                            .toList();
        }
        var past = new BitSet();
        var visible = new LinkedHashSet<Integer>();
        if (rt.positioned()) {
            double tail = rt.position() - rt.trainLength();
            for (var s : spans) past.set(s.index, s.to < tail);
            for (var s : active)
                if (s.to >= tail && s.from <= rt.position() + PREVIEW) visible.add(s.index);
        }
        var indices = List.copyOf(visible);
        if (!dirty && past.equals(passed) && preview.equals(indices)) return;
        passed = past;
        preview = indices;
        var rows = new ArrayList<Row>();
        for (int i = 0; i < card.notices().size(); i++)
            rows.add(
                    new Row(
                            i,
                            card.notices().get(i),
                            released.getOrDefault(i, ""),
                            past.get(i),
                            next(i, rt)));
        view = new View(card.id(), rows, preview.stream().map(rows::get).toList());
        dirty = false;
    }

    private double next(int index, LkjRuntime rt) {
        for (var s : spans)
            if (s.index == index && s.to >= rt.position() - rt.trainLength()) return s.from;
        return 0;
    }

    public LkjRuntime.Result release(Release change) {
        if (card == null
                || change == null
                || !card.id().equals(change.issue)
                || change.indices.isEmpty()) return LkjRuntime.Result.no("揭示已更新，请重新选择");
        if (!change.order.matches("[0-9]{1,8}") || Integer.parseInt(change.order) == 0)
            return LkjRuntime.Result.no("请输入取消调度命令号");
        for (int i : change.indices) {
            if (i < 0
                    || i >= card.notices().size()
                    || released.containsKey(i)
                    || passed.get(i)
                    || change.shortcut && !preview.contains(i))
                return LkjRuntime.Result.no("所选揭示已失效");
            if (card.notices().get(i).notice().command() == Integer.parseInt(change.order))
                return LkjRuntime.Result.no("请填写新发调度命令号");
        }
        for (int i : change.indices) released.put(i, change.order);
        dirty = true;
        return LkjRuntime.Result.yes();
    }

    private double limit(Span span) {
        var n = card.notices().get(span.index).notice();
        if (n.kind() != IckglNotice.Kind.LIMIT) return Double.POSITIVE_INFINITY;
        return freight ? n.freightSpeed() : n.passengerSpeed();
    }

    double occupied(double tail, double head) {
        double limit = Double.POSITIVE_INFINITY;
        for (var s : active) if (s.to >= tail && s.from <= head) limit = Math.min(limit, limit(s));
        return limit;
    }

    void addTargets(List<LkjCurve.Target> targets, double position, double horizon) {
        for (var s : active)
            if (s.from > position && s.from <= position + horizon && Double.isFinite(limit(s)))
                targets.add(
                        new LkjCurve.Target(
                                "notice/" + s.index + "/" + s.from, s.from, limit(s), true));
    }
}
