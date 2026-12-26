package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.CALENDAR_DAYS;
import static cn.kycraft.kuayue.content.scheduling.diagram.client.DeskPaint.*;

import cn.kycraft.kuayue.content.scheduling.diagram.Timetable.Fixed;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Date cells edit individual days. Weekday headings also select the repeat pattern. */
final class OperatingCalendar {
    private static final DateTimeFormatter SHORT =
            DateTimeFormatter.ofPattern("MM-dd", Locale.ROOT);
    static final List<Integer> SPANS = List.of(7, 14, CALENDAR_DAYS);
    private final LocalDate base;
    private final int weekday;
    private final NavigableSet<Integer> selected = new TreeSet<>();
    private final Set<Integer> suspended = new HashSet<>();
    private int span = SPANS.getFirst();
    private Fixed fixed;
    private int anchor, page;
    private int lastInterval = 1;
    private String intervalText = "1";
    private int weekdaySelection;
    private boolean chooseStart;

    OperatingCalendar(LocalDate base, List<Integer> days) {
        this(base, days, null, 0);
    }

    OperatingCalendar(LocalDate base, List<Integer> days, Fixed fixed, int page) {
        this(base, days, fixed, page, Set.of());
    }

    OperatingCalendar(
            LocalDate base, List<Integer> days, Fixed fixed, int page, Set<Integer> suspendedDays) {
        suspended.addAll(suspendedDays);
        this.base = base;
        this.fixed = fixed;
        if (fixed != null && fixed.weekdays() == 0) lastInterval = fixed.period();
        intervalText = Integer.toString(lastInterval);
        anchor = days.isEmpty() ? 0 : days.getFirst();
        this.page = fixed == null ? 0 : page;
        this.weekday = base.getDayOfWeek().getValue() - 1;
        selected.addAll(days);
        if (!selected.isEmpty()) {
            for (int n : SPANS) {
                span = n;
                if (n > selected.last() - selected.first()) break;
            }
        }
    }

    void presentation(net.minecraft.nbt.CompoundTag tag, boolean restore) {
        if (!restore) {
            tag.putIntArray("calendar", new int[] {spanIndex(), anchor, page, lastInterval,
                    weekdaySelection, chooseStart ? 1 : 0, fixed == null ? 0 : fixed.period(),
                    fixed == null ? 0 : fixed.weekdays()});
            tag.putString("calendar.interval", intervalText);
            tag.putIntArray("calendar.days", selected.stream().mapToInt(i -> i).toArray());
            tag.putIntArray("calendar.suspended", suspended.stream().mapToInt(i -> i).sorted().toArray());
            tag.putIntArray("calendar.exceptions", fixed == null ? new int[0] : fixed.exceptions().entrySet()
                    .stream().mapToInt(e -> e.getValue() ? e.getKey() : ~e.getKey()).sorted().toArray());
            return;
        }
        var state = tag.getIntArray("calendar");
        if (state.length != 8 || state[0] < 0 || state[0] >= SPANS.size() || state[1] < 0
                || state[1] >= CALENDAR_DAYS || state[2] < 0 || state[2] > Integer.MAX_VALUE - CALENDAR_DAYS
                || state[3] <= 0 || state[4] < 0 || state[4] >= 128 || state[6] < 0
                || state[7] != 0 && (state[6] != 7 || state[7] < 0 || state[7] >= 128)) return;
        var days = tag.getIntArray("calendar.days");
        var skipped = tag.getIntArray("calendar.suspended");
        for (int day : days) if (day < 0 || day >= CALENDAR_DAYS) return;
        for (int day : skipped) if (day < 0 || day >= CALENDAR_DAYS) return;
        if (days.length == 0 && skipped.length > 0) return;
        var exceptions = new HashMap<Integer, Boolean>();
        for (int key : tag.getIntArray("calendar.exceptions"))
            exceptions.put(key < 0 ? ~key : key, key >= 0);
        fixed = state[6] == 0 ? null : new Fixed(state[6], state[7], exceptions);
        span = SPANS.get(state[0]);
        anchor = state[1];
        page = state[2];
        lastInterval = state[3];
        weekdaySelection = state[4];
        chooseStart = state[5] != 0;
        intervalText = tag.getString("calendar.interval");
        selected.clear();
        suspended.clear();
        for (int day : days) selected.add(day);
        for (int day : skipped) suspended.add(day);
    }

    Set<Integer> suspendedDays() {
        return Set.copyOf(suspended);
    }

    Fixed fixed() {
        return fixed;
    }

    void permanent() {
        if (fixed == null) {
            anchor = selected.isEmpty() ? 0 : selected.first();
            fixed =
                    weekdaySelection == 0
                            ? new Fixed(lastInterval, 0, Map.of())
                            : new Fixed(7, weekdaySelection, Map.of());
            // Keep individually added or removed days inside the edited range.
            if (selected.size() > 1 || !suspended.isEmpty()) {
                for (int i = anchor; i <= selected.last(); i++) {
                    if (active(i) != (selected.contains(i) && !suspended.contains(i)))
                        fixed = fixed.toggle(anchor, i, weekday);
                }
                suspended.clear();
            }
        } else {
            intervalText = Integer.toString(lastInterval);
            weekdaySelection = fixed.weekdays();
            selected.clear();
            for (int i = 0; i < CALENDAR_DAYS; i++) if (active(i)) selected.add(i);
            fixed = null;
        }
        page = 0;
        chooseStart = false;
    }

    boolean active(int day) {
        return fixed == null
                ? selected.contains(day) && !suspended.contains(day)
                : fixed.runs(anchor, day, weekday);
    }

    List<Integer> dates() {
        if (fixed != null) {
            if (fixed.weekdays() == 0 && !validPeriod())
                throw new IllegalArgumentException("重复周期请填正整数");
            return List.of(anchor);
        }
        if (selected.isEmpty()) throw new IllegalArgumentException("请至少选择一天");
        return List.copyOf(selected);
    }

    void toggle(int day) {
        if (fixed == null) {
            if (suspended.remove(day)) return;
            if (!selected.remove(day)) selected.add(day);
        } else if (chooseStart) {
            anchor = day;
            chooseStart = false;
        } else fixed = fixed.toggle(anchor, day, weekday);
    }

    String intervalText() {
        return intervalText;
    }

    private boolean validPeriod() {
        try {
            return Integer.parseInt(intervalText) > 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    void editInterval(String value) {
        if (fixed == null) return;
        intervalText = value;
        if (validPeriod()) {
            lastInterval = Integer.parseInt(value);
        }
        fixed = new Fixed(lastInterval, 0, fixed.exceptions());
    }

    void fill(int interval) {
        if (interval < 1) throw new IllegalArgumentException("重复周期请填正整数");
        intervalText = Integer.toString(interval);
        lastInterval = interval;
        if (fixed != null) {
            fixed = new Fixed(interval, 0, fixed.exceptions());
            return;
        }
        weekdaySelection = 0;
        int first = selected.isEmpty() ? 0 : selected.first();
        selected.clear();
        suspended.clear();
        for (long d = first; d < Math.min(first + span, CALENDAR_DAYS); d += interval)
            selected.add((int) d);
    }

    void weekday(int column) {
        if (fixed != null) {
            int mask = fixed.weekdays() ^ (1 << column);
            if (mask != 0) fixed = new Fixed(7, mask, fixed.exceptions());
            return;
        }
        int start = Math.floorMod(column - weekday, 7);
        boolean all = true;
        for (int d = start; d < CALENDAR_DAYS; d += 7) all &= active(d);
        weekdaySelection =
                all ? weekdaySelection & ~(1 << column) : weekdaySelection | (1 << column);
        for (int d = start; d < CALENDAR_DAYS; d += 7) {
            suspended.remove(d);
            if (all) selected.remove(d);
            else selected.add(d);
        }
    }

    int spanIndex() {
        return SPANS.indexOf(span);
    }

    void selectSpan(int index) {
        span = SPANS.get(index);
    }

    void draw(
            DeskPaint p,
            String title,
            int top,
            boolean work,
            Runnable periodField,
            Runnable spanField) {
        int x = p.ox, y = p.oy;
        p.translate(x, y + top - 525);
        try {
            drawCalendar(p, title, work, periodField, spanField);
        } finally {
            p.translate(x, y);
        }
    }

    private void drawCalendar(
            DeskPaint p, String title, boolean work, Runnable periodField, Runnable spanField) {
        p.group(
                title
                        + "   "
                        + base.plusDays(page)
                        + " 至 "
                        + base.plusDays(page + CALENDAR_DAYS - 1),
                13,
                525,
                622,
                176);
        for (int i = 0; i < 7; i++) {
            int column = i;
            p.button("周" + "一二三四五六日".charAt(i), 24 + 53 * i, 537, 53, 22, () -> weekday(column));
            if (fixed != null && (fixed.weekdays() & (1 << i)) != 0)
                p.fill(28 + 53 * i, 555, 45, 2, NAVY);
        }
        p.well(23, 559, 373, 136, WHITE);
        for (int day = page; day < page + CALENDAR_DAYS; day++) {
            int index = day - page + (weekday + page) % 7;
            int x = 25 + 53 * (index % 7), y = 561 + 22 * (index / 7);
            boolean on = active(day);
            if (on) p.fill(x, y, 51, 21, NAVY);
            if (fixed == null ? suspended.contains(day) : fixed.exceptions().containsKey(day))
                p.fill(x, y + 18, 51, 2, 0xffd46c00);
            if (p.hover(x, y, 51, 21)) p.box(x, y, 51, 21, TEAL);
            p.center(
                    SHORT.format(base.plusDays(day)),
                    x,
                    y,
                    51,
                    21,
                    on ? WHITE : index % 7 >= 5 ? TEAL : BLACK);
            int d = day;
            p.hit(x, y, 51, 21, () -> toggle(d));
        }
        p.check(
                work ? "固定天窗（无终止日）" : "固定开行（无终止日）",
                412,
                537,
                209,
                fixed != null,
                false,
                this::permanent);
        if (fixed != null) {
            p.button("<", 411, 559, 26, 23, page == 0 ? null : () -> page -= CALENDAR_DAYS);
            p.button(
                    chooseStart ? "请点日历选首日" : base.plusDays(anchor) + " 起",
                    439,
                    559,
                    156,
                    23,
                    () -> {
                        chooseStart = !chooseStart;
                        page = 0;
                    });
            p.button(">", 597, 559, 26, 23, chooseStart ? null : () -> page += CALENDAR_DAYS);
            p.check("每", 412, 595, 33, fixed.weekdays() == 0, true, () -> fill(lastInterval));
            periodField.run();
            p.text("日", 508, 596);
            p.button("每日", 531, 590, 44, 24, () -> fill(1));
            p.button("隔日", 578, 590, 45, 24, () -> fill(2));
            p.check(
                    "按星期",
                    412,
                    626,
                    75,
                    fixed.weekdays() != 0,
                    true,
                    () -> {
                        if (fixed.weekdays() == 0) weekday((anchor + weekday) % 7);
                    });
            p.text("点日历表头选择", 492, 627, DARK);
            if (fixed.weekdays() == 0 && !validPeriod()) p.text("重复周期请填正整数", 412, 658, RED);
            else p.text(work ? "点日期单独增减" : "点日期单独加开或停开", 412, 658, DARK);
            return;
        }
        p.text(
                suspended.isEmpty()
                        ? "已选 " + selected.size() + " 日"
                        : "开 "
                                + (selected.size() - suspended.size())
                                + " 日  停 "
                                + suspended.size()
                                + " 日",
                412,
                567,
                NAVY,
                128);
        p.button(
                "清空",
                546,
                560,
                76,
                24,
                () -> {
                    selected.clear();
                    suspended.clear();
                    weekdaySelection = 0;
                    lastInterval = 1;
                    intervalText = "1";
                });
        p.text("从首个选中日填入", 412, 596);
        spanField.run();
        p.button("每日", 411, 619, 100, 25, () -> fill(1));
        p.button("隔日", 522, 619, 100, 25, () -> fill(2));
        p.text("点周几整列选取", 412, 653, DARK);
        p.text(suspended.isEmpty() ? "点日期单独增减" : "点橙线停运日恢复开行", 412, 674, DARK);
    }
}
