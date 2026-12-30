package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.client.DeskPaint.*;

import cn.kycraft.kuayue.content.scheduling.diagram.StockLibrary;
import cn.kycraft.kuayue.content.scheduling.diagram.Timetable.Stock;

import java.util.*;
import java.util.function.BiConsumer;

/** The library draft is separate from the schedule and the train that opened it. */
final class StockEditor {
    static final int ROWS = 10;
    private final List<Stock> entries;
    private int selected, first;

    StockEditor(StockLibrary library, Stock current) {
        entries = new ArrayList<>(library.entries());
        select(Math.max(0, entries.indexOf(current)));
    }

    void presentation(net.minecraft.nbt.CompoundTag view, boolean restore) {
        if (!restore) {
            var items = new net.minecraft.nbt.ListTag();
            for (var stock : entries) {
                items.add(net.minecraft.nbt.StringTag.valueOf(stock.name()));
                items.add(net.minecraft.nbt.StringTag.valueOf(Double.toString(stock.speed())));
                items.add(net.minecraft.nbt.StringTag.valueOf(Double.toString(stock.acceleration())));
                items.add(net.minecraft.nbt.StringTag.valueOf(Double.toString(stock.braking())));
            }
            view.put("stock.entries", items);
            view.putInt("stock.selected", selected);
            view.putInt("stock.first", first);
            return;
        }
        var items = view.getList("stock.entries", net.minecraft.nbt.Tag.TAG_STRING);
        if (items.size() % 4 != 0) return;
        var next = new ArrayList<Stock>();
        try {
            for (int i = 0; i < items.size(); i += 4)
                next.add(new Stock(items.getString(i), Double.parseDouble(items.getString(i + 1)),
                        Double.parseDouble(items.getString(i + 2)), Double.parseDouble(items.getString(i + 3))));
            new StockLibrary(next);
        } catch (IllegalArgumentException invalid) { return; }
        entries.clear();
        entries.addAll(next);
        first = view.getInt("stock.first");
        select(view.getInt("stock.selected"));
    }

    private void select(int row) {
        selected = entries.isEmpty() ? -1 : Math.clamp(row, 0, entries.size() - 1);
        first = Math.clamp(first, Math.max(0, selected - ROWS + 1), Math.max(0, selected));
        scroll(0);
    }

    void scroll(int delta) {
        first = Math.clamp(first + delta, 0, Math.max(0, entries.size() - ROWS));
        if (!entries.isEmpty())
            selected = Math.clamp(selected, first, Math.min(first + ROWS, entries.size()) - 1);
    }

    void move(int delta) {
        select(selected + delta);
    }

    Stock selected() {
        return selected < 0 ? null : entries.get(selected);
    }

    StockLibrary library() {
        return new StockLibrary(entries);
    }

    void put(boolean add, Stock value) {
        value.validate(value.name());
        int duplicate = entries.indexOf(value);
        if (duplicate >= 0 && (add || duplicate != selected))
            throw new IllegalArgumentException("库中已有相同的车型和参数");
        if (add) {
            entries.add(value);
            select(entries.size() - 1);
        } else entries.set(selected, value);
    }

    void remove() {
        entries.remove(selected);
        select(selected);
    }

    static String number(double value) {
        return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    static String label(Stock v) {
        return v.name()
                + "    "
                + number(v.speed())
                + " km/h    "
                + number(v.acceleration())
                + " / "
                + number(v.braking())
                + " m/s²";
    }

    void draw(DeskPaint p, BiConsumer<Boolean, Stock> edit, Runnable fromTrain) {
        p.well(12, 32, 626, 310, WHITE);
        int[] columns = {14, 258, 380, 512, 636};
        String[] names = {"车型", "最高速度 km/h", "加速度 m/s²", "减速度 m/s²"};
        for (int c = 0; c < names.length; c++) {
            int x = columns[c], w = columns[c + 1] - x;
            p.bevel(x, 34, w, 26, false);
            p.center(names[c], x, 34, w, 26, BLACK);
        }
        for (int i = first; i < Math.min(entries.size(), first + ROWS); i++) {
            int row = i, y = 60 + (i - first) * 28;
            var stock = entries.get(i);
            boolean active = i == selected;
            if (active || p.hover(14, y, 622, 28))
                p.fill(14, y, 622, 28, active ? NAVY : 0xffddeaff);
            int color = active ? WHITE : BLACK;
            p.text(stock.name(), 22, y + 7, color, 229);
            p.center(number(stock.speed()), 258, y, 122, 28, color);
            p.center(number(stock.acceleration()), 380, y, 132, 28, color);
            p.center(number(stock.braking()), 512, y, 124, 28, color);
            p.hit(14, y, 622, 28, () -> select(row));
        }
        if (entries.isEmpty()) p.center("暂无车型", 14, 180, 622, 24, GRAY);
        var stock = selected();
        p.button("新增", 14, 353, 76, 26, () -> edit.accept(true, null));
        p.button("修改", 95, 353, 76, 26, stock == null ? null : () -> edit.accept(false, stock));
        p.button("复制", 176, 353, 76, 26, stock == null ? null : () -> edit.accept(true, stock));
        p.button("删除", 257, 353, 76, 26, stock == null ? null : this::remove);
        if (fromTrain != null) p.button("从本车添加", 338, 353, 104, 26, fromTrain);
        if (entries.size() > ROWS) {
            p.button("<", 455, 353, 25, 26, first == 0 ? null : () -> scroll(-ROWS));
            p.button(
                    ">",
                    609,
                    353,
                    25,
                    26,
                    first + ROWS >= entries.size() ? null : () -> scroll(ROWS));
        }
        p.center(
                entries.size() > ROWS
                        ? (first + 1)
                                + "–"
                                + Math.min(first + ROWS, entries.size())
                                + " / "
                                + entries.size()
                        : "共 " + entries.size() + " 种",
                481,
                353,
                127,
                26,
                DARK);
    }
}
