package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.data.LkjData.LineDirection;

import java.util.*;

/** The fields of NeoKuayue's LKJ menu, independent of Minecraft's storage format. */
public final class LkjSettings {
    public enum Field {
        DRIVER("司机号"),
        ASSISTANT("副司机号"),
        SECTION("区段号"),
        STATION("车站号"),
        TRAIN_TYPE("车次种类", "C", "D", "K", "G", "DJ", "Z", "T", "无"),
        TRAIN_NUMBER("车次号"),
        CATEGORY("列车种类", "客车", "货车"),
        DUTY("本/补", "本务", "补机"),
        WEIGHT("总重"),
        CARS("辆数"),
        LENGTH("计长"),
        SPEED_CLASS("车速等级", "客1:160", "客2:140", "客3:120", "客4:100", "客5:80"),
        LOAD("载重"),
        PASSENGER("客车"),
        HEAVY("重车"),
        EMPTY("空车"),
        INACTIVE("非运用车"),
        SUBSTITUTE("代客车"),
        GUARD("守车"),
        DIRECTION("行别", "下行", "上行");
        public final String label;
        public final List<String> choices;

        Field(String label, String... choices) {
            this.label = label;
            this.choices = List.of(choices);
        }
    }

    private final EnumMap<Field, String> values = new EnumMap<>(Field.class);

    public LkjSettings() {
        for (var f : Field.values()) values.put(f, f.choices.isEmpty() ? "" : "0");
    }

    public LkjSettings(LkjSettings source) {
        values.putAll(source.values);
    }

    public String get(Field field) {
        return values.get(field);
    }

    public List<String> values() {
        return Arrays.stream(Field.values()).map(this::get).toList();
    }

    public List<String> choices(Field f) {
        return f == Field.SPEED_CLASS && get(Field.CATEGORY).equals("1")
                ? List.of("货车80")
                : f.choices;
    }

    public boolean set(Field field, String value) {
        if (value == null || value.length() > 8 || !value.matches("[0-9]*")) return false;
        if (!field.choices.isEmpty()
                && (value.isEmpty() || Integer.parseInt(value) >= choices(field).size()))
            return false;
        values.put(field, value);
        if (field == Field.CATEGORY) values.put(Field.SPEED_CLASS, "0");
        return true;
    }

    public LineDirection direction() {
        return "1".equals(get(Field.DIRECTION)) ? LineDirection.UP : LineDirection.DOWN;
    }

    public void direction(LineDirection direction) {
        set(Field.DIRECTION, Objects.requireNonNull(direction) == LineDirection.DOWN ? "0" : "1");
    }

    /** The accepted departure settings are independent of any IC card transfer. */
    public record Confirmation(String station, int changed) {
        public static final Confirmation NONE = new Confirmation("", 0);

        public boolean visible() {
            return !station.isEmpty();
        }

        public boolean changed(Field field) {
            return (changed & (1 << field.ordinal())) != 0;
        }
    }

    Confirmation compareWith(LkjSettings previous, String station) {
        int changed = 0;
        for (var f : Field.values())
            if (!display(f).equals(previous.display(f))) changed |= 1 << f.ordinal();
        return new Confirmation(station, changed);
    }

    public String display(Field f) {
        var v = get(f);
        if (!f.choices.isEmpty()) return choices(f).get(Integer.parseInt(v));
        if (f == Field.LENGTH && !v.isEmpty())
            return (v.length() == 1 ? "0" : v.substring(0, v.length() - 1))
                    + "."
                    + v.charAt(v.length() - 1);
        return v;
    }

    /** Configured 计长 uses 11 m units, stored as tenths; no live train geometry is used. */
    public double trainLengthMeters() {
        var value = get(Field.LENGTH);
        if (value.isEmpty()) return Double.NaN;
        int tenths = Integer.parseInt(value);
        return tenths > 0 && tenths < 10000 ? tenths * 11 / 10.0 : Double.NaN;
    }

    public Optional<Field> invalidField() {
        if (get(Field.DRIVER).length() < 3) return Optional.of(Field.DRIVER);

        for (var f :
                List.of(
                        Field.SECTION,
                        Field.STATION,
                        Field.TRAIN_NUMBER,
                        Field.WEIGHT,
                        Field.CARS,
                        Field.LENGTH)) if (get(f).isEmpty()) return Optional.of(f);
        if (!Double.isFinite(trainLengthMeters())) return Optional.of(Field.LENGTH);
        return Optional.empty();
    }
}
