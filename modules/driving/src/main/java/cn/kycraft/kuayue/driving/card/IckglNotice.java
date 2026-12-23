package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.driving.data.LkjData;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

/** Session notice data, not a description of the vendor's binary IC-card format. */
public record IckglNotice(
        int command,
        int line,
        Direction direction,
        Point start,
        Point end,
        BigDecimal length,
        LocalDateTime begins,
        LocalDateTime ends,
        int passengerSpeed,
        int freightSpeed,
        boolean reverse,
        Kind kind,
        String text) {
    public enum Kind {
        LIMIT("临时限速"),
        ADVISORY("提示类揭示"),
        HALT("乘降所揭示");
        public final String label;

        Kind(String label) {
            this.label = label;
        }
    }

    public IckglNotice(
            int command,
            int line,
            Direction direction,
            Point start,
            Point end,
            BigDecimal length,
            LocalDateTime begins,
            LocalDateTime ends,
            int passengerSpeed,
            int freightSpeed,
            boolean reverse) {
        this(
                command,
                line,
                direction,
                start,
                end,
                length,
                begins,
                ends,
                passengerSpeed,
                freightSpeed,
                reverse,
                Kind.LIMIT,
                "");
    }

    public String encode() {
        return String.join("\t", cells());
    }

    public static IckglNotice decode(String row) {
        return parse(List.of(row.split("\t", -1)));
    }

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yy-MM-dd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    public enum Direction {
        DOWN("下行"),
        UP("上行"),
        BOTH("上下行");
        final String label;

        Direction(String label) {
            this.label = label;
        }

        static Direction parse(String text) {
            for (var value : values()) if (value.label.equals(text)) return value;
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.invalid_direction"));
        }
    }

    public record Point(BigDecimal kilometre, boolean longChain, String sequence) {
        /** The unmarked occurrence comes first. A, B, ... identify successive repeats. */
        public OptionalDouble resolve(LkjData.Route route) {
            int index = longChain ? 1 : 0;
            if (!sequence.isEmpty()) {
                if (sequence.matches("[A-Za-z]"))
                    index = Character.toUpperCase(sequence.charAt(0)) - 'A' + 1;
                else if (sequence.matches("[0-9]+")) index = Integer.parseInt(sequence);
                else throw new IllegalArgumentException("公里标序号请用 A、B 或数字");
            }
            var hits = route.positionsAt(kilometre.doubleValue());
            return index < hits.size()
                    ? OptionalDouble.of(Math.rint(hits.get(index) * 1000) / 1000)
                    : OptionalDouble.empty();
        }

        public String display() {
            String suffix = sequence.isEmpty() && longChain ? "A" : sequence;
            return decimal(kilometre) + (suffix.isEmpty() ? "" : "[" + suffix + "]");
        }

        public static Point at(LkjData.Route route, double metres) {
            var segment =
                    route.mileageAt(metres)
                            .orElseThrow(() -> new IllegalArgumentException("此处没有公里标"));
            double km = route.kilometre(metres);
            // The grid stores whole metres. At a fractional seam round towards the same segment.
            long nearest = Math.round(km * 1000);
            for (long mark : new long[] {nearest, nearest - 1, nearest + 1}) {
                var label = BigDecimal.valueOf(mark, 3);
                var hits = route.positionsAt(label.doubleValue());
                for (int i = 0; i < hits.size(); i++) {
                    if (Math.abs(hits.get(i) - metres) > 1.000001) continue;
                    if (route.mileageAt(hits.get(i)).orElseThrow() != segment) continue;
                    String seq =
                            i == 0
                                    ? ""
                                    : i <= 26
                                            ? Character.toString('A' + i - 1)
                                            : Integer.toString(i);
                    return new Point(label, i > 0, seq);
                }
            }
            throw new IllegalArgumentException("此段没有可用的整米公里标");
        }

        public Point {
            if (kilometre == null
                    || kilometre.scale() > 3
                    || kilometre.precision() - (long) kilometre.scale() > 9)
                throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                        net.minecraft.network.chat.Component.translatable(
                                "screen.kuayue.notice.invalid_kilometre"));
            if (sequence == null || !sequence.matches("[A-Za-z0-9]{0,8}"))
                throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                        net.minecraft.network.chat.Component.translatable(
                                "screen.kuayue.notice.invalid_sequence"));
        }
    }

    public IckglNotice {
        if (kind == null
                || text == null
                || text.length() > 64
                || text.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("揭示内容有误");
        if (command < 0 || line < 0 || passengerSpeed < 0 || freightSpeed < 0)
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.nonnegative_numbers"));
        if (direction == null
                || start == null
                || end == null
                || length == null
                || begins == null
                || ends == null)
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.incomplete"));
        if (length.signum() < 0
                || length.scale() > 3
                || length.precision() - (long) length.scale() > 9)
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.invalid_length"));
        if (!representableTime(begins) || !representableTime(ends))
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.invalid_time_range"));
        if (ends.isBefore(begins))
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.end_before_start"));
        // Opposite directions and broken chainage may have decreasing kilometre marks.
        // Length is an independent field; never derive it from a subtraction here.
    }

    public List<String> cells() {
        return List.of(
                "" + command,
                "" + line,
                direction.label,
                kind.label,
                "昼夜",
                decimal(start.kilometre),
                start.longChain ? "长链" : "",
                start.sequence,
                decimal(end.kilometre),
                end.longChain ? "长链" : "",
                end.sequence,
                decimal(length),
                DATE.format(begins),
                TIME.format(begins),
                DATE.format(ends),
                TIME.format(ends),
                "" + passengerSpeed,
                "" + freightSpeed,
                reverse ? "反向" : "正向",
                kind == Kind.LIMIT ? "主线" : text);
    }

    public IckglNotice withRange(LkjData.Route route, double first, double last) {
        var a = Point.at(route, first);
        var b = Point.at(route, last);
        double distance = Math.abs(a.resolve(route).orElseThrow() - b.resolve(route).orElseThrow());
        if (kind == Kind.LIMIT && distance < 1e-6) throw new IllegalArgumentException("限速起止点不能相同");
        return new IckglNotice(
                command,
                line,
                direction,
                a,
                b,
                BigDecimal.valueOf(Math.round(distance), 3),
                begins,
                ends,
                passengerSpeed,
                freightSpeed,
                reverse,
                kind,
                text);
    }

    public IckglNotice edit(int column, String value) {
        if (!editable(column))
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.unsupported_option"));
        var cells = new ArrayList<>(cells());
        cells.set(column, value.strip());
        return parse(cells);
    }

    private static IckglNotice parse(List<String> cells) {
        if (cells.size() != 20 || !cells.get(4).equals("昼夜"))
            throw new IllegalArgumentException("揭示格式有误");
        var kind =
                java.util.Arrays.stream(Kind.values())
                        .filter(k -> k.label.equals(cells.get(3)))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("揭示类型有误"));
        try {
            return new IckglNotice(
                    Integer.parseInt(cells.get(0)),
                    Integer.parseInt(cells.get(1)),
                    Direction.parse(cells.get(2)),
                    point(cells, 5),
                    point(cells, 8),
                    new BigDecimal(cells.get(11)),
                    dateTime(cells, 12),
                    dateTime(cells, 14),
                    Integer.parseInt(cells.get(16)),
                    Integer.parseInt(cells.get(17)),
                    orientation(cells.get(18)),
                    kind,
                    kind == Kind.LIMIT ? "" : cells.get(19));
        } catch (java.time.DateTimeException | NumberFormatException e) {
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.invalid_number_or_time"));
        }
    }

    static boolean editable(int column) {
        return column >= 0 && column < 20 && column != 3 && column != 4;
    }

    private static Point point(List<String> cells, int at) {
        String chain = cells.get(at + 1);
        if (!chain.isEmpty() && !chain.equals("长链"))
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.invalid_chain"));
        return new Point(new BigDecimal(cells.get(at)), chain.equals("长链"), cells.get(at + 2));
    }

    private static boolean orientation(String text) {
        if (!text.equals("正向") && !text.equals("反向"))
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.invalid_orientation"));
        return text.equals("反向");
    }

    private static LocalDateTime dateTime(List<String> cells, int at) {
        // ISO parsing rejects dates such as February 30 instead of normalizing them.
        String text = cells.get(at);
        if (!text.matches("(?:[0-9]{2}|[0-9]{4})-[0-9]{2}-[0-9]{2}")
                || !cells.get(at + 1).matches("[0-9]{2}:[0-9]{2}"))
            throw new cn.kycraft.kuayue.driving.data.LkjWorkspace.Failure(
                    net.minecraft.network.chat.Component.translatable(
                            "screen.kuayue.notice.invalid_date_format"));
        LocalDate date = LocalDate.parse(text.length() == 8 ? "20" + text : text);
        return LocalDateTime.of(date, LocalTime.parse(cells.get(at + 1)));
    }

    private static boolean representableTime(LocalDateTime time) {
        // The reference grid has two-digit years and no seconds. Reject lossy round trips.
        return time.getYear() >= 2000
                && time.getYear() <= 2099
                && time.getSecond() == 0
                && time.getNano() == 0;
    }

    static String decimal(BigDecimal value) {
        return value.setScale(3).toPlainString();
    }
}
