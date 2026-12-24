package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.time.RailwayClock;

import java.time.*;
import java.util.*;

/**
 * One desk's editable working sheet. All times are elapsed minutes from the start of the reference
 * day. The two occurrences of 新郑 are separate diagram rows.
 */
public final class DispatchPlan {
    public static final List<String> ROWS =
            List.of(
                    "新郑", "新郑北", "尚庄", "宋寨", "裴沟", "新密", "郑州南", "小李庄", "谢庄", "薛店", "新郑", "官亭", "长葛",
                    "苏桥", "许昌", "石桥", "临颍", "小商桥", "孟庙");
    public static final List<String> TRACKS =
            List.of("Ⅰ", "Ⅱ", "3", "4", "5", "6", "7", "8", "9", "10", "11", "13");
    public static final List<String> STATIONS =
            java.util.stream.IntStream.range(0, ROWS.size())
                    .mapToObj(i -> i == 0 ? "新郑（新密线）" : ROWS.get(i))
                    .toList();
    public static final int MAIN = 6, CLOCK = 19 * 60 + 32, LIMIT = 48 * 60;
    public static final String BRAND = "kuayue";
    public static final String SECTION = "郑州--孟庙(郑南台)";

    public static int first(int row) {
        return row < MAIN ? 0 : MAIN;
    }

    public static int last(int row) {
        return row < MAIN ? MAIN - 1 : ROWS.size() - 1;
    }

    public static int minute(String input) {
        var split = input.strip().split("[:.：]", -1);
        try {
            int h = Integer.parseInt(split[0]),
                    m = split.length == 2 ? Integer.parseInt(split[1]) : 0;
            if (split.length <= 2 && h >= 0 && h < 48 && m >= 0 && m < 60) return h * 60 + m;
        } catch (NumberFormatException ignored) {
        }
        throw new IllegalArgumentException("请输入时分，如 18.30");
    }

    /** A time of day alongside a separate date, or an elapsed hours/minutes field. */
    public static String time(int min) {
        int t = Math.floorMod(min, 1440);
        return two(t / 60) + ":" + two(t % 60);
    }

    /** Display the full day of a point on this sheet, including carried and next-day calls. */
    public String moment(int minutes) {
        return RailwayClock.DISPLAY_MINUTE.format(firstDay().atStartOfDay().plusMinutes(minutes));
    }

    private LocalDate firstDay() {
        return date.isEmpty() ? LocalDate.of(2004, 11, 6) : LocalDate.parse(date);
    }

    /** Accept the original time shortcuts as well as the dated values shown in the editor. */
    public int parseMoment(String input, int reference) {
        if (!input.contains("/")) return near(minute(input), reference);
        var base = firstDay().atStartOfDay();
        var point = DispatchTime.read(input, base.plusMinutes(reference).toLocalDate());
        if (point.getSecond() != 0) throw new IllegalArgumentException("本栏时间精确到分");
        return Math.toIntExact(Duration.between(base, point).toMinutes());
    }

    private static String two(int n) {
        return n < 10 ? "0" + n : "" + n;
    }

    public static int near(int min, int ref) {
        return min < 720 && ref >= 1080 ? min + 1440 : min;
    }

    public static String trainNumber(String value) {
        String n = value.strip();
        if (!n.matches("[A-Za-z0-9一-龥/]{1,10}")) throw new IllegalArgumentException("请填写车次号（最多十位）");
        return n;
    }

    /** A network sheet has its own axis. No static changes leak to the local example. */
    public record Site(UUID id, String name, List<String> tracks, List<UUID> trackIds) {
        public Site {
            tracks = List.copyOf(tracks);
            trackIds = List.copyOf(trackIds);
            if (tracks.isEmpty()
                    || tracks.size() != trackIds.size()
                    || new HashSet<>(tracks).size() != tracks.size()
                    || new HashSet<>(trackIds).size() != trackIds.size())
                throw new IllegalArgumentException(name + " 股道资料不完整或重名");
        }

        public UUID stock(String name) {
            int index = tracks.indexOf(name);
            if (index < 0) throw new IllegalArgumentException("本站没有该股道");
            return trackIds.get(index);
        }
    }

    public List<Site> sites = List.of();
    public String date = "", section = SECTION;
    public long revision;

    public boolean online() {
        return !sites.isEmpty();
    }

    public List<String> names() {
        if (!online()) return STATIONS;
        var names = new ArrayList<String>();
        for (int i = 0; i < sites.size(); i++) {
            String label = sites.get(i).name;
            names.add(
                    sites.stream().filter(v -> v.name.equals(label)).count() > 1
                            ? label + " (" + (i + 1) + ")"
                            : label);
        }
        return names;
    }

    public List<String> tracks(int row) {
        return online() ? sites.get(row).tracks : TRACKS;
    }

    public int firstRow(int row) {
        return online() ? 0 : first(row);
    }

    public int lastRow(int row) {
        return online() ? sites.size() - 1 : last(row);
    }

    public static final class Call {
        public String key = "", arrivalNumber = "", departureNumber = "";
        public int arrSecond, depSecond;
        public Boolean up;
        public String line = "";
        public long actualArrived, actualDeparted;
        public int row, arr, dep, plannedArr, plannedDep, entrance, exit;
        public boolean actualArrival, actualDeparture, locked, adjustFailed;
        public int dwellMinimum, runMinutes, earlyLimit;
        public boolean fixedTrack,
                fixedRun,
                manualStart,
                nonstop,
                allowSiding = true,
                unlimited = true,
                allowEarly = true;
        public String track = "Ⅰ", note = "", sectionNote = "", halt = "";

        public Call(int row, int minute) {
            this.row = row;
            arr = dep = plannedArr = plannedDep = minute;
        }

        public void move(int dt) {
            arr += dt;
            dep += dt;
        }

        public void actual(boolean value) {
            actualArrival = actualDeparture = value;
        }

        public boolean fixed() {
            return locked || actualArrival || actualDeparture;
        }
    }

    public static final class Train {
        public String runKey = "", initialNumber = "";
        public String number, engine = "", hat = "";
        public boolean passenger, origin, terminal, temporary, exclude;
        public List<Engine> engines = new ArrayList<>();
        public String enginePosition = "上方", category = "", runningClass = "", timingClass = "";
        public int priority;
        public List<Call> calls = new ArrayList<>();

        public Train(String n) {
            number = trainNumber(n);
            passenger = Character.isLetter(number.charAt(0)) || number.matches("\\d{1,4}");
            priority = passenger ? 1 : 3;
        }

        public Call start() {
            return calls.getFirst();
        }

        public Call end() {
            return calls.getLast();
        }

        public boolean up() {
            return calls.size() > 1 ? end().row < start().row : even(number);
        }

        public boolean shown(int direction, int kind) {
            return (direction == 2 || up() == (direction == 0))
                    && (kind == 2 || passenger == (kind == 0));
        }

        public void actualThrough(int index) {
            for (int i = 0; i <= index; i++) calls.get(i).actual(true);
        }

        public void add(int row, int t) {
            add(row, t, false);
        }

        public void add(int row, int t, boolean network) {
            if (!network
                    && (row >= ROWS.size() || !calls.isEmpty() && first(row) != first(end().row)))
                throw new IllegalArgumentException("该站不在当前区段");
            if (row < 0 || row >= 512 || t < 0 || t > LIMIT)
                throw new IllegalArgumentException("超出运行图范围");
            if (!calls.isEmpty()) {
                var p = end();
                if (t < p.dep) throw new IllegalArgumentException("到达时刻早于上一点");
                if (p.row == row) {
                    p.plannedDep = p.dep = t;
                    return;
                }
                if (calls.size() > 1 && (row < p.row) != up())
                    throw new IllegalArgumentException("请沿同一径路继续画线");
            }
            calls.add(new Call(row, t));
        }

        /**
         * Single-point edit or translate the following, unpublished section by the departure delta.
         */
        public void change(int i, int arr, int dep, boolean follow) {
            change(i, arr, dep, follow, false);
        }

        public void change(int i, int arr, int dep, boolean follow, boolean online) {
            var p = calls.get(i);
            int minArr = online || (!calls.isEmpty() && calls.getFirst().arr < 0) ? -1440 : 0;
            if (dep < arr || arr < minArr || dep > LIMIT || i > 0 && arr < calls.get(i - 1).dep)
                throw new IllegalArgumentException("请检查到发时刻");
            int shift = dep - p.dep, edge = i + 1;
            if (follow) while (edge < calls.size() && !calls.get(edge).fixed()) edge++;
            int until = edge == i + 1 ? dep : calls.get(edge - 1).dep + shift;
            if (until > LIMIT
                    || edge < calls.size() && until > calls.get(edge).arr
                    || edge > i + 1 && calls.get(i + 1).arr + shift < dep)
                throw new IllegalArgumentException("与后续时刻冲突");
            for (int k = i + 1; k < edge; k++) calls.get(k).move(shift);
            p.arr = arr;
            p.dep = dep;
        }

        public Call at(int row) {
            for (var c : calls) if (c.row == row) return c;
            return null;
        }
    }

    public static final class Mark {
        public String type,
                text,
                direction = "上下行",
                position = "中",
                label = "上",
                fromKm = "",
                toKm = "",
                speed = "";
        public int row, from, to, extendedTo, extraMinutes;

        public Mark(String type, int row, int a, int b, String text) {
            this.type = type;
            this.row = row;
            from = Math.min(a, b);
            to = Math.max(a, b);
            this.text = text;
        }

        public int until() {
            return Math.max(to, extendedTo);
        }

        public boolean applies(boolean up) {
            return direction.equals("上下行") || direction.equals(up ? "上行" : "下行");
        }

        public boolean station() {
            return type.startsWith("站内");
        }

        public boolean annotation() {
            return type.endsWith("注解");
        }
    }

    public record Period(String start, String end) {
        public Period {
            if (date(start).isAfter(date(end))) throw new IllegalArgumentException("结束日期早于开始日期");
        }

        private static LocalDate date(String value) {
            try {
                return LocalDate.parse(
                        value,
                        java.time.format.DateTimeFormatter.ofPattern("MM/dd/uuuu")
                                .withResolverStyle(java.time.format.ResolverStyle.STRICT));
            } catch (java.time.DateTimeException ex) {
                throw new IllegalArgumentException("日期格式为 MM/dd/yyyy");
            }
        }

        public boolean active(String serviceDate) {
            var shift =
                    serviceDate.isEmpty()
                            ? LocalDate.of(2004, 11, 7)
                            : LocalDate.parse(serviceDate);
            return !date(start).isAfter(shift) && !date(end).isBefore(shift);
        }
    }

    public record Extra(Period dates, Train train) {}

    public Map<String, Extra> extra = new TreeMap<>();
    public Map<String, Period> suspended = new TreeMap<>();

    public boolean suspended(String n) {
        return suspended.containsKey(n) && suspended.get(n).active(date);
    }

    public record Engine(String number, String mode, String type, String from, String to) {}

    public record Work(String train, String station, String kind, String text, String track) {}

    public record Stock(
            String station,
            String track,
            String kind,
            String model,
            int count,
            String job,
            String direction) {}

    public List<Work> work = new ArrayList<>();
    public List<Stock> stock = new ArrayList<>();

    public record Order(
            int number,
            String type,
            String text,
            List<String> receivers,
            String dispatcher,
            String train,
            String engine,
            boolean work,
            UUID id) {
        /** Create a separately issued order, even when its number and text repeat on another day. */
        public Order(
                int number,
                String type,
                String text,
                List<String> receivers,
                String dispatcher,
                String train,
                String engine,
                boolean work) {
            this(number, type, text, receivers, dispatcher, train, engine, work, UUID.randomUUID());
        }

        /** Keep the issuance identity while editing; a changed payload still needs fresh receipts. */
        public Order withId(UUID id) {
            return new Order(number, type, text, receivers, dispatcher, train, engine, work, id);
        }

        /** Identity and contents together identify a delivery and its acknowledgement. */
        public java.util.UUID revision() {
            return java.util.UUID.nameUUIDFromBytes(
                    ORDER_JSON.toJson(this).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static final com.google.gson.Gson ORDER_JSON = new com.google.gson.Gson();

    public DeskRoutes routes = DeskRoutes.example();
    public List<Train> trains = new ArrayList<>();
    public List<Mark> marks = new ArrayList<>();
    public List<Order> orders = new ArrayList<>();
    public List<String> words =
            new ArrayList<>(
                    List.of(
                            "限速", "换轨", "线路检修", "列车晚点", "施工", "天窗修", "信号故障", "上行", "下行", "分钟",
                            "公里"));
    public Map<String, String> labels = new TreeMap<>();
    public Map<String, String> notes = new TreeMap<>();
    public Set<String> options = new TreeSet<>(List.of("显示机车号", "显示工具条", "自动接受车站报点", "多点调整", "连线"));
    public int[] times = {15, 17, 19, 11, 15, 0, 9, 9, 10, 9, 12, 9, 10, 12, 11, 9, 12, 10, 0};
    public int interval = 5, shift = 0;
    public int platformSeconds = -1;
    public String operator = BRAND;

    public static boolean even(String train) {
        for (int i = train.length() - 1; i >= 0; i--)
            if (Character.isDigit(train.charAt(i))) return train.charAt(i) % 2 == 0;
        return false;
    }

    public Train generate(
            String number, int start, int at, boolean up, boolean origin, boolean terminal) {
        var train = new Train(number);
        train.origin = origin;
        train.terminal = terminal;
        int limit = up ? firstRow(start) : lastRow(start);
        if (start == limit) throw new IllegalArgumentException("请检查站名和运行方向");
        for (int i = start; ; i += up ? -1 : 1) {
            train.add(i, at, online());
            train.end().track = online() ? tracks(i).getFirst() : up ? "Ⅱ" : "Ⅰ";
            if (i == limit) break;
            at += times[up ? i - 1 : i];
        }
        return train;
    }

    public boolean conflict(Train train, Call point) {
        for (var other : trains)
            if (other != train && (!online() || !suspended(other.number))) {
                long gap = online() && platformSeconds >= 0 ? platformSeconds : 60L * interval;
                for (var stop : other.calls) {
                    if (stop.row != point.row || !stop.track.equals(point.track)) continue;
                    if (point.arr * 60L + point.arrSecond < stop.dep * 60L + stop.depSecond + gap
                            && point.dep * 60L + point.depSecond + gap
                                    > stop.arr * 60L + stop.arrSecond) return true;
                }
            }
        return false;
    }

    /** Desk-local adjustment for the sample. Never rewrite a reported or locked call. */
    public int adjust(Train only, int firstCall, int lastCall, int from, int to, boolean yield) {
        var ordered = new ArrayList<>(trains);
        ordered.sort(Comparator.comparingInt(t -> t.priority));
        int changes = 0;
        Set<Train> prior = new LinkedHashSet<>();
        for (Train t : ordered) {
            int begin = firstCall;
            if (only == null)
                for (int k = 0; k < t.calls.size(); k++) if (t.calls.get(k).manualStart) begin = k;
            if ((only == null && !t.exclude) || t == only)
                for (int i = begin; i < t.calls.size() && i <= lastCall; i++) {
                    var c = t.calls.get(i);
                    if (c.arr < from || c.arr > to || c.fixed()) continue;
                    c.adjustFailed = false;
                    int target = c.arr;
                    if (i > begin) {
                        var prev = t.calls.get(i - 1);
                        int travel = 0;
                        for (int r = Math.min(c.row, prev.row); r < Math.max(c.row, prev.row); r++)
                            travel += times[r];
                        if (prev.fixedRun) travel = prev.runMinutes;
                        target = Math.max(target, prev.dep + travel);
                        for (var m : marks)
                            if (m.extraMinutes > 0
                                    && m.applies(t.up())
                                    && m.row == Math.min(prev.row, c.row)
                                    && prev.dep < m.until()
                                    && target >= m.from)
                                target = Math.max(target, prev.dep + travel + m.extraMinutes);
                    }
                    int oldDwell = c.dep - c.arr, dwell = Math.max(oldDwell, c.dwellMinimum);
                    if (!c.unlimited || !c.allowEarly)
                        target =
                                Math.max(
                                        target,
                                        c.plannedDep - (c.allowEarly ? c.earlyLimit : 0) - dwell);
                    if (yield) {
                        int before;
                        do {
                            before = target;
                            for (var other : ordered)
                                if (other != t) {
                                    var at = other.at(c.row);
                                    if (at != null
                                            && (only != null || prior.contains(other) || at.fixed())
                                            && at.track.equals(c.track)
                                            && target < at.dep + interval
                                            && target + dwell + interval > at.arr)
                                        target = at.dep + interval;
                                }
                            for (var mark : marks)
                                if (mark.type.endsWith("封锁")
                                        && mark.row == c.row
                                        && mark.applies(t.up())
                                        && target < mark.until()
                                        && target + dwell >= mark.from) target = mark.until();
                        } while (target != before && target <= LIMIT);
                    }
                    if (target != c.arr || dwell != oldDwell) {
                        int boundary = i + 1;
                        while (boundary < t.calls.size()
                                && boundary <= lastCall
                                && t.calls.get(boundary).arr <= to
                                && !t.calls.get(boundary).fixed()) boundary++;
                        if (c.nonstop && dwell > 0) {
                            c.adjustFailed = true;
                            continue;
                        }
                        int dt = target + dwell - c.dep;
                        if (t.calls.get(boundary - 1).dep + dt
                                > (boundary < t.calls.size() ? t.calls.get(boundary).arr : LIMIT)) {
                            c.adjustFailed = true;
                            continue;
                        }
                        c.arr = target;
                        c.dep = target + dwell;
                        for (int k = i + 1; k < boundary; k++) t.calls.get(k).move(dt);
                        changes++;
                    }
                }
            prior.add(t);
        }
        return changes;
    }
}
