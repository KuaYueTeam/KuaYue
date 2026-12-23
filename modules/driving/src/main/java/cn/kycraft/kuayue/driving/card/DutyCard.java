package cn.kycraft.kuayue.driving.card;

import static cn.kycraft.kuayue.driving.LkjSettings.Field.*;

import cn.kycraft.kuayue.driving.LkjSettings;
import cn.kycraft.kuayue.driving.data.LkjData;

import net.minecraft.nbt.*;

import java.util.*;

/** A single duty issue. The ID survives re-reading the card, but changes on a new issue. */
public record DutyCard(UUID id, Duty duty, List<Entry> notices) {
    public static final int MAX_NOTICES = 512;

    public DutyCard {
        notices = List.copyOf(notices);
        if (notices.size() > MAX_NOTICES) throw new IllegalArgumentException("揭示超过 512 条");
    }

    public record Entry(UUID line, String name, IckglNotice notice) {}

    /** IDs and train numbers keep leading zeroes. Length is stored in tenths of a 计长. */
    public record Duty(
            String train,
            String driver,
            String assistant,
            int section,
            int station,
            LkjData.LineDirection direction,
            boolean freight,
            boolean helper,
            String weight,
            String cars,
            String length) {
        public Duty {
            train = train.strip().toUpperCase(Locale.ROOT);
            if (direction == null) throw new IllegalArgumentException("请选择行别");
            if (!train.matches("(C|D|K|G|DJ|Z|T)?[0-9]{1,8}"))
                throw new IllegalArgumentException("车次有误");
            if (!driver.matches("[0-9]{3,8}") || !assistant.matches("[0-9]{0,8}"))
                throw new IllegalArgumentException("司机号或副司机号有误");
            if (section < 0 || station < 0 || section > 99999999 || station > 99999999)
                throw new IllegalArgumentException("交路号或车站号有误");
            for (String s : List.of(weight, cars, length))
                if (!s.isEmpty() && (!s.matches("[0-9]{1,8}") || Integer.parseInt(s) <= 0))
                    throw new IllegalArgumentException("编组数据有误");
            if (length.length() > 4) throw new IllegalArgumentException("计长超出范围");
        }

        public boolean sameTrip(Duty d) {
            return train.equals(d.train)
                    && section == d.section
                    && station == d.station
                    && direction == d.direction;
        }

        public LkjSettings settings() {
            var s = new LkjSettings();
            String prefix = train.replaceAll("[0-9]", "");
            s.set(TRAIN_TYPE, "" + TRAIN_TYPE.choices.indexOf(prefix.isEmpty() ? "无" : prefix));
            s.set(TRAIN_NUMBER, train.substring(prefix.length()));
            s.set(DRIVER, driver);
            s.set(ASSISTANT, assistant);
            s.set(SECTION, "" + section);
            s.set(STATION, "" + station);
            s.direction(direction);
            s.set(CATEGORY, freight ? "1" : "0");
            s.set(DUTY, helper ? "1" : "0");
            s.set(WEIGHT, weight);
            s.set(CARS, cars);
            s.set(LENGTH, length);
            return s;
        }

        public String encode() {
            return String.join(
                    "\t",
                    train,
                    driver,
                    assistant,
                    "" + section,
                    "" + station,
                    direction.name(),
                    freight ? "1" : "0",
                    helper ? "1" : "0",
                    weight,
                    cars,
                    length);
        }

        public static Duty decode(String row) {
            var v = row.split("\t", -1);
            if (v.length != 11 || !v[6].matches("[01]") || !v[7].matches("[01]"))
                throw new IllegalArgumentException("出勤信息有误");
            return new Duty(
                    v[0],
                    v[1],
                    v[2],
                    Integer.parseInt(v[3]),
                    Integer.parseInt(v[4]),
                    LkjData.LineDirection.valueOf(v[5]),
                    v[6].equals("1"),
                    v[7].equals("1"),
                    v[8],
                    v[9],
                    v[10]);
        }
    }

    public CompoundTag save() {
        var t = new CompoundTag();
        t.putUUID("Issue", id);
        t.putString("Crew", duty.encode());
        var list = new ListTag();
        for (var e : notices) {
            var item = new CompoundTag();
            if (e.line != null) item.putUUID("Line", e.line);
            item.putString("Name", e.name);
            item.putString("Notice", e.notice.encode());
            list.add(item);
        }
        t.put("Notices", list);
        return t;
    }

    public static DutyCard read(CompoundTag t) {
        var entries = new ArrayList<Entry>();
        if (!(t.get("Notices") instanceof ListTag rows) || rows.size() > MAX_NOTICES)
            throw new IllegalArgumentException("卡内揭示有误");
        for (Tag row : rows) {
            if (!(row instanceof CompoundTag item)) throw new IllegalArgumentException("卡内揭示有误");
            entries.add(
                    new Entry(
                            item.hasUUID("Line") ? item.getUUID("Line") : null,
                            item.getString("Name"),
                            IckglNotice.decode(item.getString("Notice"))));
        }
        return new DutyCard(t.getUUID("Issue"), Duty.decode(t.getString("Crew")), entries);
    }
}
