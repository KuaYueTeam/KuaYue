package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import java.util.*;
import java.util.function.IntConsumer;

/** A section possession, indexed by the day work starts. Stations at either end remain usable. */
public record WorkWindow(
        int from,
        int to,
        Side side,
        int start,
        Interval duration,
        int calendarBase,
        List<Integer> days,
        Fixed fixed,
        int route) {
    public WorkWindow(
            int from,
            int to,
            Side side,
            int start,
            Interval duration,
            int calendarBase,
            List<Integer> days,
            Fixed fixed) {
        this(from, to, side, start, duration, calendarBase, days, fixed, 0);
    }

    public WorkWindow onRoute(int index) {
        return new WorkWindow(from, to, side, start, duration, calendarBase, days, fixed, index);
    }

    public enum Side {
        BOTH("上下行"),
        DOWN("下行"),
        UP("上行");
        public final String label;

        Side(String label) {
            this.label = label;
        }
    }

    public WorkWindow {
        check(from >= 0 && from < to, "请选择不同的起讫站");
        Objects.requireNonNull(side);
        check(start >= 0 && start < DAY_SECONDS, "开始时刻请填 00:00:00 至 23:59:59");
        check(
                duration.railwaySeconds() > 0 && duration.railwaySeconds() <= DAY_SECONDS,
                "单次天窗时长须大于零且不超过 24 小时");
        check(calendarBase >= 0 && calendarBase % CALENDAR_DAYS == 0, "天窗日历无效");
        days = List.copyOf(days);
        check(!days.isEmpty() && (fixed == null || days.size() == 1), "请选择天窗开始日");
        int previous = -1;
        for (var day : days) {
            check(day > previous && day < CALENDAR_DAYS, "天窗日期超出范围或重复");
            previous = day;
        }
    }

    void validate(Line line) {
        check(to < line.stations().size(), "天窗区间超出线路范围");
        if (side != Side.BOTH) check(line.available(side == Side.UP), "天窗所选行别没有测绘径路");
    }

    public int end() {
        return start + duration.railwaySeconds();
    }

    // Compare half-open intervals. Include work started before midnight when it ends today.
    private boolean applies(int day, int weekday) {
        int index = day - calendarBase;
        return fixed == null
                ? days.contains(index)
                : fixed.runs(days.getFirst(), index, (weekday + calendarBase % 7) % 7);
    }

    public void occurrences(int page, int weekday, int left, int right, IntConsumer draw) {
        int first = Math.floorDiv(left - end(), DAY_SECONDS) + 1;
        int last = Math.floorDiv(right - 1 - start, DAY_SECONDS);
        for (int day = first; day <= last; day++) {
            if (applies(page + day, weekday)) draw.accept(day * DAY_SECONDS + start);
        }
    }
}
