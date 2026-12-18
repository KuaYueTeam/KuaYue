package cn.kycraft.kuayue.driving.card;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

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
        boolean reverse) {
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
            throw new IllegalArgumentException("行别应为下行、上行或上下行");
        }
    }

    public record Point(BigDecimal kilometre, boolean longChain, String sequence) {
        public Point {
            if (kilometre == null
                    || kilometre.scale() > 3
                    || kilometre.precision() - (long) kilometre.scale() > 9)
                throw new IllegalArgumentException("公里标最多九位整数、三位小数");
            if (sequence == null || !sequence.matches("[A-Za-z0-9]{0,8}"))
                throw new IllegalArgumentException("公里标序号应为字母或数字");
        }
    }

    public IckglNotice {
        if (command < 0 || line < 0 || passengerSpeed < 0 || freightSpeed < 0)
            throw new IllegalArgumentException("命令号、线路号与限速应为非负整数");
        if (direction == null
                || start == null
                || end == null
                || length == null
                || begins == null
                || ends == null) throw new IllegalArgumentException("字段不完整");
        if (length.signum() < 0
                || length.scale() > 3
                || length.precision() - (long) length.scale() > 9)
            throw new IllegalArgumentException("限速长度应为非负数，最多九位整数、三位小数");
        if (!representableTime(begins) || !representableTime(ends))
            throw new IllegalArgumentException("参考会话支持 2000—2099 年，时间精确到分钟");
        if (ends.isBefore(begins)) throw new IllegalArgumentException("终止时间早于开始时间");
        // Opposite directions and broken chainage may have decreasing kilometre marks.
        // Length is an independent field; never derive it from a subtraction here.
    }

    public List<String> cells() {
        return List.of(
                "" + command,
                "" + line,
                direction.label,
                "临时限速",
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
                "主线");
    }

    public IckglNotice edit(int column, String value) {
        if (!editable(column)) throw new IllegalArgumentException("该字段的其他选项尚无原图依据");
        var cells = new ArrayList<>(cells());
        cells.set(column, value.strip());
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
                    orientation(cells.get(18)));
        } catch (java.time.DateTimeException | NumberFormatException e) {
            throw new IllegalArgumentException("请检查数字或日期时间格式（年-月-日、时:分）");
        }
    }

    static boolean editable(int column) {
        return column >= 0 && column < 19 && column != 3 && column != 4;
    }

    private static Point point(List<String> cells, int at) {
        String chain = cells.get(at + 1);
        if (!chain.isEmpty() && !chain.equals("长链"))
            throw new IllegalArgumentException("长链栏应为空或“长链”");
        return new Point(new BigDecimal(cells.get(at)), chain.equals("长链"), cells.get(at + 2));
    }

    private static boolean orientation(String text) {
        if (!text.equals("正向") && !text.equals("反向"))
            throw new IllegalArgumentException("方向应为正向或反向");
        return text.equals("反向");
    }

    private static LocalDateTime dateTime(List<String> cells, int at) {
        // ISO parsing rejects dates such as February 30 instead of normalizing them.
        String text = cells.get(at);
        if (!text.matches("(?:[0-9]{2}|[0-9]{4})-[0-9]{2}-[0-9]{2}")
                || !cells.get(at + 1).matches("[0-9]{2}:[0-9]{2}"))
            throw new IllegalArgumentException("日期格式为年-月-日，时间格式为时:分");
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
