package cn.kycraft.kuayue.content.scheduling.diagram;

import cn.kycraft.kuayue.train.TrainNumber;

import static cn.kycraft.kuayue.time.RailwayClock.SECONDS_PER_SIM_SECOND;

import java.time.LocalDate;
import java.util.*;

/**
 * Down runs first row to last. All times are in railway seconds, including durations. Timestamps
 * count from book-date midnight and do not wrap. Stock parameters use physical units.
 */
public final class Timetable {
    private Timetable() {}

    public static final int DAY_SECONDS = 86400;
    public static final int CALENDAR_DAYS = 31;

    public record Track(UUID id, String name) {}

    /** A main track remains a main track even when another parallel path is used for the interval. */
    public record Station(UUID id, String name, List<Track> tracks, int downTrack, int upTrack,
            Set<UUID> mainTracks) {
        public Station(UUID id, String name, List<Track> tracks, int downTrack, int upTrack) {
            this(id, name, tracks, downTrack, upTrack, null);
        }

        public Station {
            tracks = List.copyOf(tracks);
            var mains = new LinkedHashSet<UUID>();
            if (mainTracks != null) mains.addAll(mainTracks);
            for (int track : new int[] {downTrack, upTrack})
                if (track >= 0 && track < tracks.size()) mains.add(tracks.get(track).id());
            mainTracks = Set.copyOf(mains);
        }

        public int main(boolean up) {
            return up ? upTrack : downTrack;
        }
    }

    /** A measured physical path has the same centre-to-centre distance in either direction. */
    public record Section(double downMetres, double upMetres) {
        public double metres(boolean up) {
            return up ? upMetres : downMetres;
        }
    }

    /** The normal use of a path does not restrict the direction of a scheduled train. */
    public enum Primary {
        INCREASING("增里程"), DECREASING("减里程"), BOTH("双向正常");

        public final String label;

        Primary(String label) { this.label = label; }

        /** The row order follows increasing mileage, even for a path surveyed in the opposite direction. */
        public boolean reverse(boolean up) {
            return this != BOTH && up != (this == DECREASING);
        }
    }

    /** Stable survey identity, independent of the editable operating preference in the book. */
    public record PhysicalPath(UUID id, Primary surveyed) {
        public PhysicalPath {
            Objects.requireNonNull(id);
            Objects.requireNonNull(surveyed);
        }
    }

    /** The card ID can be shared by several physical paths. */
    public record Line(UUID id, String name, List<Station> stations, List<Section> sections, PhysicalPath path) {
        public Line(UUID id, String name, List<Station> stations, List<Section> sections) {
            this(id, name, stations, sections, null);
        }

        public Line {
            stations = List.copyOf(stations);
            sections = List.copyOf(sections);
            if (sections.isEmpty() || sections.size() + 1 != stations.size())
                throw new IllegalArgumentException("线路缺少相邻站");
        }

        public boolean available(boolean up) {
            return sections.stream().allMatch(s -> s.metres(up) > 0);
        }

        /** Identify the physical line even after its primary direction has been changed. */
        public String pathName() {
            return path == null ? name : name + switch (path.surveyed()) {
                case INCREASING -> "·下行线";
                case DECREASING -> "·上行线";
                case BOTH -> "·单线";
            };
        }

        public String title() {
            return pathName() + "   " + stations.getFirst().name + " — " + stations.getLast().name;
        }
    }

    /** One imported path and its book-specific primary direction. */
    public record Route(String source, Line line, Primary primary) {
        public Route(String source, Line line) {
            this(source, line, null);
        }

        public Route {
            if (primary == null) primary = line.path() == null ? Primary.BOTH : line.path().surveyed();
        }

        /** Editing the primary direction does not change the selected survey snapshot. */
        public int indexIn(List<Route> options) {
            for (int i = 0; i < options.size(); i++)
                if (options.get(i).line().equals(line)) return i;
            return -1;
        }

        /** The selected traversal is reverse running on this physical line. */
        public boolean reverse(boolean up) {
            return line.path() != null && primary.reverse(up);
        }

        public String label(int index) {
            return (index + 1) + " " + line.pathName();
        }
    }

    /** Speed in km/h, accelerations in m/s², positive magnitudes. */
    public record Stock(String name, double speed, double acceleration, double braking) {
        public void validate(String label) {
            check(
                    name != null && !name.isBlank() && name.length() <= 32,
                    label + " 请填写 1 至 32 字的车型名称");
            check(speed >= 1 && speed <= 600, label + " 最高速度范围 1 至 600 km/h");
            check(acceleration >= .01 && acceleration <= 10, label + " 加速度范围 0.01 至 10 m/s²");
            check(braking >= .01 && braking <= 10, label + " 减速度范围 0.01 至 10 m/s²");
        }
    }

    /** An exact timetable interval. Older diagrams used whole seconds at 20 TPS. */
    public record Interval(int railwaySeconds) {
        public static final int MAX = DAY_SECONDS * SECONDS_PER_SIM_SECOND;

        public Interval {
            check(railwaySeconds >= 0 && railwaySeconds <= MAX, "用时超出范围");
        }

        public static Interval real(int seconds) {
            return new Interval(Math.multiplyExact(seconds, SECONDS_PER_SIM_SECOND));
        }
    }

    /** Optional standard for the section ending at this row. */
    public record Standard(Interval through, Interval startExtra, Interval stopExtra) {
        int additions(boolean starts, boolean stops) {
            return (starts ? startExtra.railwaySeconds() : 0)
                    + (stops ? stopExtra.railwaySeconds() : 0);
        }

        int running(boolean starts, boolean stops) {
            return through.railwaySeconds() + additions(starts, stops);
        }

        public static Standard pure(int seconds) {
            return new Standard(new Interval(seconds), new Interval(0), new Interval(0));
        }

        public Standard(int through, int startExtra, int stopExtra) {
            this(Interval.real(through), Interval.real(startExtra), Interval.real(stopExtra));
        }
    }

    public record Stop(int row, int track, Interval dwell, Standard standard) {
        Stop withThrough(int seconds) {
            var next =
                    standard == null
                            ? Standard.pure(seconds)
                            : new Standard(
                                    new Interval(seconds),
                                    standard.startExtra(),
                                    standard.stopExtra());
            return new Stop(row, track, dwell, next);
        }

        Stop withDwell(int seconds) {
            return new Stop(row, track, new Interval(seconds), standard);
        }

        public int throughSeconds(int running) {
            return standard == null ? running : standard.through().railwaySeconds();
        }

        public Stop(int row, int track, int dwell, Standard standard) {
            this(row, track, Interval.real(dwell), standard);
        }

        public Stop(int row, int track, int dwell) {
            this(row, track, dwell, null);
        }
    }

    /**
     * Repeats from the requested first day, without an end date. Exceptions are individual calendar
     * offsets, not a change of phase. Bit 0 is Monday.
     */
    public record Fixed(int period, int weekdays, Map<Integer, Boolean> exceptions) {
        public Fixed {
            check(period > 0, "重复周期请填正整数");
            check(weekdays == 0 || (period == 7 && weekdays > 0 && weekdays < 128), "请选择开行星期");
            exceptions = Map.copyOf(exceptions);
            check(exceptions.keySet().stream().allMatch(d -> d >= 0), "开行日期无效");
        }

        private boolean scheduled(int start, int day, int firstWeekday) {
            return weekdays != 0
                    ? (weekdays & (1 << ((firstWeekday + day) % 7))) != 0
                    : (day - start) % period == 0;
        }

        public boolean runs(int start, int day, int firstWeekday) {
            return exceptions.getOrDefault(day, day >= start && scheduled(start, day, firstWeekday));
        }

        public Fixed toggle(int start, int day, int firstWeekday) {
            var changes = new HashMap<>(exceptions);
            boolean on = !runs(start, day, firstWeekday);
            if ((day >= start && scheduled(start, day, firstWeekday)) == on) changes.remove(day);
            else changes.put(day, on);
            return new Fixed(period, weekdays, changes);
        }
    }

    /** One directed interval. The two row numbers are local to this particular survey. */
    public record Leg(int route, int from, int to, String number) {
        public Leg {
            number = TrainNumber.normalize(number);
        }

        public boolean up() {
            return from > to;
        }

        public int section() {
            return Math.min(from, to);
        }

        public double metres(Line line) {
            return line.sections().get(section()).metres(up());
        }
    }

    /** Each stop is recorded once, in the incoming survey (the first stop uses the first leg). */
    public record Request(
            String number,
            boolean passenger,
            Stock stock,
            int departure,
            List<Stop> stops,
            boolean origin,
            boolean terminal,
            List<Integer> days,
            Fixed fixed,
            int route,
            List<Leg> legs,
            Set<Integer> suspendedDays) {
        public Request(
                String number,
                boolean passenger,
                Stock stock,
                int departure,
                List<Stop> stops,
                boolean origin,
                boolean terminal,
                List<Integer> days,
                Fixed fixed,
                int route,
                List<Leg> legs) {
            this(
                    number, passenger, stock, departure, stops, origin, terminal, days, fixed,
                    route, legs, Set.of());
        }

        public Request(
                String number,
                boolean passenger,
                Stock stock,
                int departure,
                List<Stop> stops,
                boolean origin,
                boolean terminal,
                List<Integer> days,
                Fixed fixed,
                int route) {
            this(
                    number, passenger, stock, departure, stops, origin, terminal, days, fixed,
                    route, null);
        }

        public Request(
                String number,
                boolean passenger,
                Stock stock,
                int departure,
                List<Stop> stops,
                boolean origin,
                boolean terminal,
                List<Integer> days,
                Fixed fixed) {
            this(number, passenger, stock, departure, stops, origin, terminal, days, fixed, 0);
        }

        public Request(
                String number,
                boolean passenger,
                Stock stock,
                int departure,
                List<Stop> stops,
                boolean origin,
                boolean terminal,
                List<Integer> days) {
            this(number, passenger, stock, departure, stops, origin, terminal, days, null);
        }

        public Request(
                String number,
                boolean passenger,
                Stock stock,
                int departure,
                List<Stop> stops,
                boolean origin,
                boolean terminal) {
            this(number, passenger, stock, departure, stops, origin, terminal, null);
        }

        public Request(
                String number, boolean passenger, Stock stock, int departure, List<Stop> stops) {

            this(number, passenger, stock, departure, stops, true, true);
        }

        public Request {
            number = TrainNumber.normalize(number);
            stops = List.copyOf(stops);
            if (legs == null) {
                // Single-line worksheets only stored the first route and the station rows.
                var direct = new ArrayList<Leg>();
                for (int i = 1; i < stops.size(); i++)
                    direct.add(new Leg(route, stops.get(i - 1).row, stops.get(i).row, number));
                legs = direct;
            }
            legs = List.copyOf(legs);
            check(!legs.isEmpty() && legs.size() + 1 == stops.size(), number + " 请核对经由站与区间");
            var first = legs.getFirst();
            check(
                    first.route == route
                            && first.from == stops.getFirst().row
                            && number.equals(first.number),
                    "请核对首段车次及径路");
            // The calendar records exact offsets from the diagram date. An old single request
            // may contain an extended hour, e.g. 24:10. Count its day exactly once.
            days = days == null ? List.of(Math.floorDiv(departure, DAY_SECONDS)) : List.copyOf(days);
            // A dated plan keeps its original dates even when the last run is suspended.
            // Recurring plans use the existing exception calendar as their only override.
            suspendedDays = suspendedDays == null ? Set.of() : Set.copyOf(suspendedDays);
            check(
                    suspendedDays.isEmpty() || (fixed == null && days.containsAll(suspendedDays)),
                    number + " 停运日不在开行计划内");
            check(!days.isEmpty(), number + " 请选开行日期");
            check(fixed == null || days.size() == 1, number + " 固定开行只需一个起始日");
            int previous = -1;
            for (int d : days) {
                check(d > previous && d < CALENDAR_DAYS, number + " 开行日期超出范围或重复");
                previous = d;
            }
            check(departure >= 0 && departure / DAY_SECONDS == days.getFirst(), number + " 请核对首日开车时间");
        }

        public int departureOn(int day) {
            return day * DAY_SECONDS + departure % DAY_SECONDS;
        }

        public boolean runsOn(int day, int firstWeekday) {
            return fixed == null
                    ? days.contains(day) && !suspendedDays.contains(day)
                    : fixed.runs(days.getFirst(), day, firstWeekday);
        }

        private Request suspend(int day, int weekday) {
            if (!runsOn(day, weekday)) return this;
            if (fixed != null) return withFixed(fixed.toggle(days.getFirst(), day, weekday));
            var suspended = new HashSet<>(suspendedDays);
            suspended.add(day);
            return new Request(
                    number, passenger, stock, departure, stops, origin, terminal, days, null, route,
                    legs, suspended);
        }

        public Request withFixed(Fixed rule) {
            return new Request(
                    number,
                    passenger,
                    stock,
                    departure,
                    stops,
                    origin,
                    terminal,
                    List.of(days.getFirst()),
                    rule,
                    route,
                    legs);
        }

        public Request withDays(List<Integer> dates) {
            check(!dates.isEmpty(), number + " 请选开行日期");
            return new Request(
                    number,
                    passenger,
                    stock,
                    departureOn(dates.getFirst()),
                    stops,
                    origin,
                    terminal,
                    dates,
                    null,
                    route,
                    legs);
        }

        public Request onRoute(int index) {
            return remap(i -> i == route ? index : i);
        }

        private Request remap(java.util.function.IntUnaryOperator map) {
            var mapped =
                    legs.stream()
                            .map(l -> new Leg(map.applyAsInt(l.route), l.from, l.to, l.number))
                            .toList();
            return new Request(
                    number,
                    passenger,
                    stock,
                    departure,
                    stops,
                    origin,
                    terminal,
                    days,
                    fixed,
                    mapped.getFirst().route,
                    mapped,
                    suspendedDays);
        }

        public Station station(List<Route> routes, int call) {
            return selected(routes, legs.get(Math.max(0, call - 1)).route)
                    .stations
                    .get(stops.get(call).row);
        }

        public String numberAt(int call) {
            return legs.get(Math.min(call, legs.size() - 1)).number;
        }

        public List<String> numbers() {
            return legs.stream().map(Leg::number).distinct().toList();
        }

        public boolean stopped(int i) {
            if (i == 0) return origin;
            if (i == stops.size() - 1) return terminal;
            return stops.get(i).dwell().railwaySeconds() > 0;
        }

        public boolean up() {
            return legs.getFirst().up();
        }
    }

    public record Rules(
            double speed,
            Interval departureGap,
            Interval arrivalGap,
            Interval platform,
            Map<Integer, Double> routeSpeeds) {
        public Rules {
            routeSpeeds = routeSpeeds == null ? Map.of() : Map.copyOf(routeSpeeds);
        }

        public Rules(double speed, Interval departureGap, Interval arrivalGap, Interval platform) {
            this(speed, departureGap, arrivalGap, platform, Map.of());
        }

        public double speed(int route) {
            return routeSpeeds.getOrDefault(route, speed);
        }

        private Rules remap(int[] mapping) {
            var limits = new HashMap<Integer, Double>();
            routeSpeeds.forEach(
                    (i, limit) -> {
                        if (mapping[i] >= 0) limits.put(mapping[i], limit);
                    });
            return new Rules(speed, departureGap, arrivalGap, platform, limits);
        }

        public Rules(double speed, int departureGap, int arrivalGap, int platform) {
            this(
                    speed,
                    Interval.real(departureGap),
                    Interval.real(arrivalGap),
                    Interval.real(platform));
        }
    }

    public record Job(String date, Rules rules, List<Request> trains, List<WorkWindow> works) {
        public Job(String date, Rules rules, List<Request> trains) {
            this(date, rules, trains, List.of());
        }

        public Job {
            LocalDate.parse(date);
            trains = List.copyOf(trains);
            works = works == null ? List.of() : List.copyOf(works);
        }

        public Job withTrains(List<Request> edited) {
            return new Job(date, rules, edited, works);
        }

        /** An entry identifies the departure at the first station, including on a later page. */
        public Job suspend(Entry entry) {
            var edited = new ArrayList<>(trains);
            int index = entry.requestIndex();
            edited.set(index, trains.get(index).suspend(entry.day(), weekday()));
            return withTrains(edited);
        }

        public Job deletePlan(int index) {
            var edited = new ArrayList<>(trains);
            edited.remove(index);
            return withTrains(edited);
        }

        public Job withWorks(List<WorkWindow> edited) {
            return new Job(date, rules, trains, edited);
        }

        /** Keep each service and possession attached to its snapshot when the selection changes. */
        public Job reindex(List<Route> before, List<Route> after) {
            var mapping = before.stream().mapToInt(route -> route.indexIn(after)).toArray();
            var services =
                    trains.stream()
                            .filter(t -> t.legs.stream().allMatch(l -> mapping[l.route] >= 0))
                            .map(t -> t.remap(i -> mapping[i]))
                            .toList();
            var windows =
                    works.stream()
                            .filter(w -> mapping[w.route()] >= 0)
                            .map(w -> w.onRoute(mapping[w.route()]))
                            .toList();
            return new Job(date, rules.remap(mapping), services, windows);
        }

        int weekday() {
            return LocalDate.parse(date).getDayOfWeek().getValue() - 1;
        }

        public LocalDate dateAt(int second) {
            return LocalDate.parse(date).plusDays(Math.floorDiv(second, DAY_SECONDS));
        }

        public boolean hasFixed() {
            return trains.stream().anyMatch(t -> t.fixed != null)
                    || works.stream().anyMatch(w -> w.fixed() != null || w.calendarBase() > 0);
        }

        public int windowFor(LocalDate target) {
            long elapsed = target.toEpochDay() - LocalDate.parse(date).toEpochDay();
            return !hasFixed() || elapsed <= 0
                    ? 0
                    : Math.toIntExact(elapsed / CALENDAR_DAYS * CALENDAR_DAYS);
        }

        List<Entry> entries() {
            return entries(0, 0, CALENDAR_DAYS);
        }

        // All seconds in one rendering are relative to its first midnight. This also keeps
        // timestamps small when reopening a permanent diagram after many Minecraft years.
        List<Entry> entries(int window, int from, int until) {
            int weekday = weekday();
            var list = new ArrayList<Entry>();
            var occupied = new HashMap<String, Set<Integer>>();
            var calls = new HashMap<Integer, Integer>();
            for (int i = 0; i < trains.size(); i++) {
                var t = trains.get(i);
                var numbers = t.numbers();
                for (int day = from; day < until; day++) {
                    if (!t.runsOn(day, weekday)) continue;
                    int start = t.departureOn(day - window);
                    for (String number : numbers)
                        if (!occupied.computeIfAbsent(number, k -> new HashSet<>()).add(day))
                            throw new IllegalArgumentException(
                                    number + " 在 " + LocalDate.parse(date).plusDays(day) + " 重复开行");
                    int count = calls.merge(day / CALENDAR_DAYS, t.stops.size(), Integer::sum);
                    check(count <= 4096, "图幅过大，请缩短开行日期范围");
                    list.add(new Entry(i, start, window));
                }
            }
            return list;
        }
    }

    public record Call(int row, int track, int arrival, int departure, int running) {}

    public record Entry(int requestIndex, int requestedDeparture, int windowDay) {
        public int day() {
            return windowDay + Math.floorDiv(requestedDeparture, DAY_SECONDS);
        }
    }

    public record Run(String number, List<Call> calls, Entry entry) {
        public Run {
            calls = List.copyOf(calls);
        }
    }

    public record Boarding(Run run, int call) {
        public int time() {
            return run.calls.get(call).departure;
        }
    }

    public record Result(
            List<Route> routes, Job job, List<Run> runs, int secondsPerSimSecond, int windowDay) {
        public Result {
            routes = List.copyOf(routes);
            runs = List.copyOf(runs);
        }

        public Line line(Run run) {
            return routes.get(request(run).route()).line();
        }

        public List<Conflict> conflicts() {
            return Conflict.check(this);
        }

        public LocalDate startDate() {
            return LocalDate.parse(job.date).plusDays(windowDay);
        }

        public Result forDate(LocalDate date) {
            int window = job.windowFor(date);
            if (window == windowDay) return this;
            return TrainPlanner.planWindow(routes, job, window);
        }

        public Request request(Run run) {
            return job.trains.get(run.entry.requestIndex);
        }

        public LocalDate firstDate(Run run) {
            return job.dateAt(run.calls.getFirst().departure).plusDays(run.entry.windowDay);
        }

        /** Local planned boarding date. A train may have started several days earlier. */
        public List<Run> departures(int stationRow, LocalDate date) {
            return departures(routes.getFirst().line().stations().get(stationRow).id(), date);
        }

        public List<Run> departures(UUID station, LocalDate date) {
            return boardings(station, date).stream().map(Boarding::run).toList();
        }

        public List<Boarding> boardings(UUID station, LocalDate date) {
            var page = forDate(date);
            if (page != this) return page.boardings(station, date);
            long day = date.toEpochDay() - startDate().toEpochDay();
            var departures = new ArrayList<Boarding>();
            for (var run : runs) {
                var t = request(run);
                if (!t.passenger) continue;
                for (int i = 0; i < run.calls.size() - 1; i++) {
                    var c = run.calls.get(i);
                    if (t.station(routes, i).id().equals(station)
                            && t.stopped(i)
                            && Math.floorDiv(c.departure, DAY_SECONDS) == day)
                        departures.add(new Boarding(run, i));
                }
            }
            departures.sort(Comparator.comparingInt(Boarding::time));
            return List.copyOf(departures);
        }
    }

    static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalArgumentException(reason);
    }

    private static Line selected(List<Route> routes, int i) {
        check(i >= 0 && i < routes.size(), "请重新选择测绘径路");
        return routes.get(i).line();
    }

    static void validate(List<Route> routes, Job job) {
        check(!routes.isEmpty(), "请至少选择一条测绘径路");
        var r = job.rules;
        check(r.speed > 0 && r.speed <= 600, "线路限速须在 0～600 km/h 之间");
        r.routeSpeeds.forEach(
                (index, speed) -> {
                    var line = selected(routes, index);
                    check(speed > 0 && speed <= 600, line.name + " 线路限速须在 0～600 km/h 之间");
                });
        for (var gap : List.of(r.departureGap, r.arrivalGap, r.platform))
            check(gap.railwaySeconds() > 0, "最小间隔须大于 00:00:00");
        for (var w : job.works) w.validate(selected(routes, w.route()));
        check(job.trains.size() <= 128, "一张图最多编入 128 份车次计划");
        for (var t : job.trains) {
            check(!t.number.isBlank() && t.number.length() <= 16, "车次为空或过长 " + t.number);
            t.stock.validate(t.number);
            check(t.stops.size() >= 2, t.number + " 请核对开车时间与起讫站");
            for (int i = 0; i < t.legs.size(); i++) {
                var leg = t.legs.get(i);
                var line = selected(routes, leg.route);
                check(!leg.number.isBlank() && leg.number.length() <= 16, "车次为空或过长 " + leg.number);
                check(
                        leg.from >= 0
                                && leg.from < line.stations.size()
                                && leg.to >= 0
                                && leg.to < line.stations.size()
                                && Math.abs(leg.from - leg.to) == 1
                                && leg.to == t.stops.get(i + 1).row,
                        leg.number + " 经由站顺序错误");
                check(leg.metres(line) > 0, leg.number + " 缺少该行别测绘径路");
                if (i > 0) {
                    var prev = t.legs.get(i - 1);
                    var from = line.stations.get(leg.from);
                    check(
                            t.station(routes, i).id.equals(from.id),
                            leg.number + " " + from.name + " 与前段未在同一车站接续");
                    check(
                            leg.route != prev.route
                                    || (leg.from == prev.to && leg.up() == prev.up()),
                            leg.number + " 经由站顺序错误");
                }
            }
            for (int i = 0; i < t.stops.size(); i++) {
                var s = t.stops.get(i);
                var station = t.station(routes, i);
                check(s.track >= 0 && s.track < station.tracks.size(), station.name + " 股道未登记");
                if (s.standard != null)
                    check(
                            s != t.stops.getFirst() && s.standard.through.railwaySeconds() > 0,
                            station.name + " 请核对纯运行时分");
                if (s == t.stops.getFirst() || s == t.stops.getLast())
                    check(s.dwell.railwaySeconds() == 0, "起讫站不填停时");
            }
        }
    }
}
