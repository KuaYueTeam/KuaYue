package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import java.util.*;

/**
 * One observed conflict. All times, including shortfalls, are in railway seconds. A position points
 * to a station or to the departure end of a section.
 */
public record Conflict(
        Kind kind,
        Position first,
        Position second,
        int workIndex,
        int time,
        int actual,
        int required) {
    public enum Kind {
        PLATFORM("同股间隔"),
        DEPARTURE("出发追踪"),
        ARRIVAL("到达追踪"),
        PASS("区间追越"),
        WORK("施工天窗");
        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public record Position(Entry entry, int call) {}

    private sealed interface Resource {}

    private record Platform(UUID station, UUID track) implements Resource {}

    private record SectionKey(int route, int row) implements Resource {}

    private record Slot(Position at, int start, int end, boolean up, boolean visible) {}

    static List<Conflict> check(Result page) {
        if (page.runs().isEmpty()) return List.of();
        var list = new ArrayList<Conflict>();
        var usage = new HashMap<Resource, List<Slot>>();
        var job = page.job();
        int base = page.windowDay();
        // Outside-page services may conflict with a visible train even when only the
        // minimum interval extends across midnight. Never report a pair wholly off-page.
        var rules = job.rules();
        if (job.hasFixed()) {
            int next = base + CALENDAR_DAYS;
            int gap =
                    Math.max(
                            Math.max(
                                    rules.departureGap().railwaySeconds(),
                                    rules.arrivalGap().railwaySeconds()),
                            rules.platform().railwaySeconds());
            int first =
                    page.runs().stream()
                                    .mapToInt(r -> r.calls().getFirst().departure())
                                    .min()
                                    .orElseThrow()
                            - gap;
            int last =
                    page.runs().stream()
                                    .mapToInt(r -> r.calls().getLast().arrival())
                                    .max()
                                    .orElseThrow()
                            + gap;
            int earliest = Math.max(0, base + Math.floorDiv(first, DAY) - CALENDAR_DAYS);
            int until = base + Math.ceilDiv(last, DAY);
            if (base > 0) {
                for (var run : TrainPlanner.project(page.routes(), job, base, earliest, base)) {
                    int end = run.calls().getLast().arrival();
                    if (end >= first && end < 0) add(usage, page, run, false);
                }
            }
            if (until > next) {
                for (var run : TrainPlanner.project(page.routes(), job, base, next, until)) {
                    if (run.calls().getFirst().departure() < last) add(usage, page, run, false);
                }
            }
        }
        for (var r : page.runs()) add(usage, page, r, true);
        int weekday = job.weekday();
        for (var item : usage.entrySet()) {
            var slots = item.getValue();
            if (slots.stream().noneMatch(Slot::visible)) continue;
            slots.sort(Comparator.comparingInt(Slot::start).thenComparingInt(Slot::end));
            boolean station = item.getKey() instanceof Platform;
            for (int i = 0; i < slots.size(); i++) {
                var a = slots.get(i);
                if (a.visible && item.getKey() instanceof SectionKey section)
                    windows(list, job.works(), base, weekday, section, a);
                int end =
                        station
                                ? a.end + rules.platform().railwaySeconds()
                                : Math.max(
                                        a.start + rules.departureGap().railwaySeconds(),
                                        a.end + rules.arrivalGap().railwaySeconds());
                for (int j = i + 1; j < slots.size(); j++) {
                    var b = slots.get(j);
                    if (b.start >= end) break;
                    if (!a.visible && !b.visible) continue;
                    if (station)
                        gap(list, Kind.PLATFORM, a, b, b.start, b.start - a.end, rules.platform());
                    else if (a.up == b.up) {
                        gap(
                                list,
                                Kind.DEPARTURE,
                                a,
                                b,
                                b.start,
                                b.start - a.start,
                                rules.departureGap());
                        gap(
                                list,
                                b.end < a.end ? Kind.PASS : Kind.ARRIVAL,
                                a,
                                b,
                                b.end,
                                b.end - a.end,
                                rules.arrivalGap());
                    }
                }
            }
        }
        list.sort(
                Comparator.comparingInt(Conflict::time)
                        .thenComparing(Conflict::kind)
                        .thenComparingInt(c -> c.first.entry.requestIndex())
                        .thenComparingInt(c -> c.first.call));
        return List.copyOf(list);
    }

    private static void windows(
            List<Conflict> out,
            List<WorkWindow> works,
            int base,
            int weekday,
            SectionKey section,
            Slot slot) {
        for (int i = 0; i < works.size(); i++) {
            var work = works.get(i);
            if (section.route != work.route()
                    || section.row < work.from()
                    || section.row >= work.to()) continue;
            var side = work.side();
            if (side != WorkWindow.Side.BOTH && slot.up != (side == WorkWindow.Side.UP)) continue;
            int index = i, duration = work.duration().railwaySeconds();
            work.occurrences(
                    base,
                    weekday,
                    slot.start,
                    slot.end,
                    start -> {
                        int at = Math.max(start, slot.start);
                        int overlap = Math.min(slot.end, start + duration) - at;
                        out.add(new Conflict(Kind.WORK, slot.at, null, index, at, overlap, 0));
                    });
        }
    }

    private static void gap(
            List<Conflict> out,
            Kind kind,
            Slot a,
            Slot b,
            int time,
            int actual,
            Interval required) {
        if (actual < required.railwaySeconds())
            out.add(new Conflict(kind, a.at, b.at, -1, time, actual, required.railwaySeconds()));
    }

    private static void add(
            Map<Resource, List<Slot>> usage, Result page, Run run, boolean visible) {
        var request = page.request(run);
        var calls = run.calls();
        for (int i = 0; i < calls.size(); i++) {
            var here = calls.get(i);
            var at = new Position(run.entry(), i);
            var station = request.station(page.routes(), i);
            usage.computeIfAbsent(
                            new Platform(station.id(), station.tracks().get(here.track()).id()),
                            k -> new ArrayList<>())
                    .add(new Slot(at, here.arrival(), here.departure(), false, visible));
            if (i + 1 == calls.size()) continue;
            var next = calls.get(i + 1);
            var leg = request.legs().get(i);
            usage.computeIfAbsent(
                            new SectionKey(leg.route(), leg.section()), k -> new ArrayList<>())
                    .add(new Slot(at, here.departure(), next.arrival(), leg.up(), visible));
        }
    }
}
