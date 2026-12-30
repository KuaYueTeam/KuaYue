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
        WORK("施工天窗"),
        /** Positive overlap in railway seconds on one measured station-to-station track. */
        OPPOSING("区间相向");
        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public record Position(Entry entry, int call) {}

    private sealed interface Resource {}

    private record Platform(UUID station, UUID track) implements Resource {}

    private record SectionKey(int route, int row) implements Resource {}

    // The survey orders station rows by increasing mileage, independent of normal running direction.
    private record MeasuredSection(UUID path, UUID low, UUID high) implements Resource {}

    private record Slot(Position at, int start, int end, boolean up, boolean visible, SectionKey section) {}

    private static final Comparator<Conflict> ORDER = Comparator.comparingInt(Conflict::time)
            .thenComparing(Conflict::kind).thenComparingInt(c -> c.first.entry.requestIndex())
            .thenComparingInt(c -> c.first.call);

    static List<Conflict> check(Result page) {
        var list = new ArrayList<Conflict>();
        scan(page, list::add, () -> false);
        list.sort(ORDER);
        return List.copyOf(list);
    }

    /** Stop at the first conflict without building the full list. */
    public static Conflict first(Result page) {
        return first(page, c -> true);
    }

    /** Opposing runs go to dispatcher review at issue time. Other publication checks still apply. */
    public static Conflict firstPublicationBlocker(Result page) {
        return first(page, c -> c.kind() != Kind.OPPOSING);
    }

    private static Conflict first(Result page, java.util.function.Predicate<Conflict> matches) {
        var found = new Conflict[1];
        scan(page, c -> {
            if (found[0] == null && matches.test(c)) found[0] = c;
        }, () -> found[0] != null);
        return found[0];
    }

    /** Per-call counts and the first observation suffice to draw the chart. */
    public static final class Index {
        private final Result result;
        private final Map<Position, Detail> calls = new HashMap<>();
        private final Detail all = new Detail(null);

        public Index(Result result) {
            this.result = result;
            scan(result, c -> {
                all.addConflict(c);
                calls.computeIfAbsent(c.first, Detail::new).addConflict(c);
                if (c.second != null) calls.computeIfAbsent(c.second, Detail::new).addConflict(c);
            }, () -> false);
        }

        public List<Conflict> all() { return all; }
        public List<Conflict> at(Position at) { return calls.get(at); }

        // Only the selected report needs detail. Retain one page per open report.
        private final class Detail extends AbstractList<Conflict> {
            private final Position at;
            private int count, from = -1;
            private Conflict first;
            private final List<Conflict> cache = new ArrayList<>();
            Detail(Position at) { this.at = at; }
            void addConflict(Conflict c) {
                if (count++ == 0) first = c;
            }
            public int size() { return count; }
            public Conflict get(int index) {
                Objects.checkIndex(index, count);
                if (index == 0) return first;
                if (from < 0 || index < from || index >= from + cache.size()) {
                    from = Math.max(0, index - 16);
                    cache.clear();
                    int[] skip = {from};
                    scan(result, c -> {
                        if ((at == null || at.equals(c.first) || at.equals(c.second)) && skip[0]-- <= 0)
                            cache.add(c);
                    }, () -> cache.size() >= 64);
                }
                return cache.get(index - from);
            }
        }
    }

    private static void scan(Result page, java.util.function.Consumer<Conflict> list,
            java.util.function.BooleanSupplier done) {
        if (page.runs().isEmpty()) return;
        var usage = new Usage(page.routes());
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
            int earliest = Math.max(0, base + Math.floorDiv(first, DAY_SECONDS) - CALENDAR_DAYS);
            int until = base + Math.ceilDiv(last, DAY_SECONDS);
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
        usage.inspect(job, base, list, done);
    }

    /** Actual desk order and times may differ from the original request and its stock model. */
    public static final class Usage {
        private final Map<Resource, List<Slot>> slots = new LinkedHashMap<>();
        private final Map<SectionKey, MeasuredSection> measured = new HashMap<>();

        /** Index the same survey identities for the editor and the adjusted dispatch plan. */
        public Usage(List<Route> routes) {
            for (int route = 0; route < routes.size(); route++) {
                var line = routes.get(route).line();
                if (line.path() == null) continue;
                for (int row = 0; row < line.sections().size(); row++)
                    measured.put(new SectionKey(route, row), new MeasuredSection(line.path().id(),
                            line.stations().get(row).id(), line.stations().get(row + 1).id()));
            }
        }

        public void platform(UUID station, UUID track, Position at, int arrival, int departure, boolean selected) {
            slots.computeIfAbsent(new Platform(station, track), unused -> new ArrayList<>())
                    .add(new Slot(at, arrival, departure, false, selected, null));
        }

        public void section(int route, int row, Position at, int departure, int arrival, boolean up, boolean selected) {
            var section = new SectionKey(route, row);
            var physical = measured.get(section);
            // A worksheet without a physical path may combine two independent directions.
            Resource resource = physical == null ? section : physical;
            slots.computeIfAbsent(resource, unused -> new ArrayList<>())
                    .add(new Slot(at, departure, arrival, up, selected, section));
        }

        public void inspect(Job job, int base, java.util.function.Consumer<Conflict> report,
                java.util.function.BooleanSupplier done) {
            scanUsage(slots, job, base, report, done);
        }
    }

    private static void scanUsage(Map<Resource, List<Slot>> usage, Job job, int base,
            java.util.function.Consumer<Conflict> list, java.util.function.BooleanSupplier done) {
        var rules = job.rules();
        int weekday = job.weekday();
        for (var item : usage.entrySet()) {
            var slots = item.getValue();
            if (slots.stream().noneMatch(Slot::visible)) continue;
            slots.sort(Comparator.comparingInt(Slot::start).thenComparingInt(Slot::end));
            boolean station = item.getKey() instanceof Platform;
            for (int i = 0; i < slots.size(); i++) {
                var a = slots.get(i);
                if (a.visible && a.section != null)
                    windows(list, job.works(), base, weekday, a.section, a);
                if (done.getAsBoolean()) return;
                int end =
                        station
                                ? a.end + rules.platform().railwaySeconds()
                                : Math.max(
                                        a.start + rules.departureGap().railwaySeconds(),
                                        a.end + rules.arrivalGap().railwaySeconds());
                for (int j = i + 1; j < slots.size(); j++) {
                    if (done.getAsBoolean()) return;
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
                    } else if (item.getKey() instanceof MeasuredSection) {
                        // [departure, arrival) permits entering at the instant the other run clears.
                        int overlap = Math.min(a.end, b.end) - b.start;
                        if (overlap > 0)
                            list.accept(new Conflict(Kind.OPPOSING, a.at, b.at, -1, b.start, overlap, 0));
                    }
                }
            }
        }
    }

    private static void windows(
            java.util.function.Consumer<Conflict> out,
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
                        out.accept(new Conflict(Kind.WORK, slot.at, null, index, at, overlap, 0));
                    });
        }
    }

    private static void gap(
            java.util.function.Consumer<Conflict> out,
            Kind kind,
            Slot a,
            Slot b,
            int time,
            int actual,
            Interval required) {
        if (actual < required.railwaySeconds())
            out.accept(new Conflict(kind, a.at, b.at, -1, time, actual, required.railwaySeconds()));
    }

    private static void add(
            Usage usage, Result page, Run run, boolean visible) {
        var request = page.request(run);
        var calls = run.calls();
        for (int i = 0; i < calls.size(); i++) {
            var here = calls.get(i);
            var at = new Position(run.entry(), i);
            var station = request.station(page.routes(), i);
            usage.platform(station.id(), station.tracks().get(here.track()).id(), at,
                    here.arrival(), here.departure(), visible);
            if (i + 1 == calls.size()) continue;
            var leg = request.legs().get(i);
            usage.section(leg.route(), leg.section(), at, here.departure(), calls.get(i + 1).arrival(),
                    leg.up(), visible);
        }
    }
}
