package cn.kycraft.kuayue.interlocking.signal;

import java.util.*;

/** Front view of the installed lenses. A layout carries no live aspect or route authority. */
public record SignalConfiguration(
        List<Column> columns,
        boolean highPost,
        boolean alignTop,
        int lift,
        int yaw,
        boolean division,
        int indicator) {
    /** Automatic uses the installed 6502 drawing. A fixed layout is visible even before wiring. */
    public static final int AUTO = 0, NONE = -1;

    public SignalConfiguration(
            List<Column> columns,
            boolean highPost,
            boolean alignTop,
            int lift,
            int yaw,
            boolean division) {
        this(columns, highPost, alignTop, lift, yaw, division, AUTO);
    }

    public SignalConfiguration(
            List<Column> columns, boolean highPost, boolean alignTop, int lift, int yaw) {
        this(columns, highPost, alignTop, lift, yaw, false);
    }

    /** Electrical fit ignores mast height, tilt, yaw, and cosmetic spacing. */
    public boolean sameInstallation(SignalConfiguration other) {
        return other != null && division == other.division && indicator == other.indicator
                && (columns.equals(other.columns)
                || columns.stream().flatMap(c -> c.lamps().stream()).toList()
                        .equals(other.columns.stream().flatMap(c -> c.lamps().stream()).toList()));
    }

    public SignalConfiguration withDivision(boolean value) {
        return new SignalConfiguration(columns, highPost, alignTop, lift, yaw, value, indicator);
    }

    public static final int MAX_LAMPS = 8;

    public enum Color {
        L("绿", 0x49c95b),
        U("黄", 0xf5d84d),
        H("红", 0xe64b48),
        B("月白", 0xe2f4ff),
        A("蓝", 0x598aef),
        Z("紫", 0xbe82ee),
        K("封灯", 0x777777);
        public final String title;
        public final int rgb;

        Color(String title, int rgb) {
            this.title = title;
            this.rgb = rgb;
        }
    }

    public record Lamp(String code) {
        public Lamp {
            code = code.strip().toUpperCase(Locale.ROOT).replace('X', 'K');
            boolean flashing = code.endsWith("S");
            String id = flashing ? code.substring(0, code.length() - 1) : code;
            // Circuit drawings may put the number first (2U or 2US).
            if (id.matches("[1-9][0-9]?[LUHBAZK]"))
                id = id.substring(id.length() - 1) + id.substring(0, id.length() - 1);
            if (!id.matches("[LUHBAZK]([1-9][0-9]?)?") || (flashing && id.startsWith("K")))
                throw new IllegalArgumentException("无效灯位代码 " + code);
            code = id + (flashing ? "S" : "");
        }

        public boolean flashing() {
            return code.endsWith("S");
        }

        public String id() {
            return flashing() ? code.substring(0, code.length() - 1) : code;
        }

        public String number() {
            return id().substring(1);
        }

        public Lamp withFlashing(boolean value) {
            return new Lamp(id() + (value ? "S" : ""));
        }

        public Lamp withNumber(String number) {
            return new Lamp(color().name() + number + (flashing() ? "S" : ""));
        }

        public Color color() {
            return Color.valueOf(code.substring(0, 1));
        }
    }

    /** Break indices identify the first lamp of each subsequent housing in this column. */
    public record Column(List<Lamp> lamps, Set<Integer> breaks) {
        public Column(List<Lamp> lamps) {
            this(lamps, Set.of());
        }

        public Column {
            lamps = List.copyOf(lamps);
            // Housing boundaries follow the order of the lamps, including in saved survey comparisons.
            breaks = Collections.unmodifiableSortedSet(new TreeSet<>(breaks));
            if (lamps.isEmpty() || lamps.size() > MAX_LAMPS)
                throw new IllegalArgumentException("每柱需要 1—8 个灯位");
            for (int i : breaks)
                if (i < 1 || i >= lamps.size()) throw new IllegalArgumentException("机构之间必须有灯位");
        }

        public static Column parse(String codes) {
            var lamps = new ArrayList<Lamp>();
            var breaks = new HashSet<Integer>();
            for (String group : codes.split("\\|", -1)) {
                if (!lamps.isEmpty()) breaks.add(lamps.size());
                for (String code : group.strip().split("[\\s,，]+")) lamps.add(new Lamp(code));
            }
            return new Column(lamps, breaks);
        }

        public String codes() {
            var result = new StringJoiner(" ");
            for (int i = 0; i < lamps.size(); i++) {
                if (breaks.contains(i)) result.add("|");
                result.add(lamps.get(i).code());
            }
            return result.toString();
        }

        public int groupsAbove(int index) {
            int count = 0;
            for (int split : breaks) if (split <= index) count++;
            return count;
        }
    }

    public SignalConfiguration {
        columns = List.copyOf(columns);
        if (columns.isEmpty() || columns.size() > 2) throw new IllegalArgumentException("请选择一柱或两柱");
        if (indicator < NONE || indicator > RouteIndicator.MAX_DIRECTIONS)
            throw new IllegalArgumentException("进路表示器方向数无效");
        if (lift < 0 || lift > 128) throw new IllegalArgumentException("附加抬高范围为 0—128 像素");
        yaw = Math.floorMod(yaw, 360);
        var used = new HashSet<String>();
        for (var c : columns)
            for (var lamp : c.lamps())
                if (lamp.color() != Color.K && !used.add(lamp.id()))
                    throw new IllegalArgumentException("灯位代码不能重复，同色灯请编号，如 H1、H2");
    }

    public record Template(String title, SignalConfiguration layout) {
        public static final Template DUAL_EXIT =
                new Template("四显示自动闭塞 · 高柱出站（双绿）", true, "L1 H | U L2");
        public static final Template DUAL_EXIT_SHUNT =
                new Template("四显示自动闭塞 · 高柱出站兼调车（双绿）", true, "L1 H | U L2 | B");

        Template(String title, boolean high, String... columns) {
            this(
                    title,
                    new SignalConfiguration(
                            Arrays.stream(columns).map(Column::parse).toList(), high, false, 0, 0));
        }

        public boolean matches(SignalConfiguration other) {
            return other.highPost == layout.highPost
                    && other.columns.equals(layout.columns)
                    && (other.columns.size() == 1 || other.alignTop == layout.alignTop);
        }

        public SignalConfiguration applyTo(SignalConfiguration installed) {
            return new SignalConfiguration(
                    layout.columns,
                    layout.highPost,
                    layout.alignTop,
                    installed.lift,
                    installed.yaw,
                    installed.division,
                    installed.indicator);
        }
    }

    /**
     * 第一项为默认灯型。按闭塞制式和用途标注适用范围，不能由灯位数推断显示制式。 对照普速《技规》415–419、426 条和高速《技规》66、70、469–475 条，见
     * SIGNAL-PLAN-LAYOUTS.md。
     */
    public enum Preset {
        ENTRY("进站", new Template("五灯位高柱进站（含引导）", true, "U1 L | H U2 | B")),
        EXIT(
                "出站",
                new Template("四显示自动闭塞 · 高柱出站", true, "L H U"),
                new Template("[普速] 三显示自动闭塞 · 高柱出站", true, "U L H"),
                new Template("[普速] 三显示自动闭塞 · 矮型出站", false, "U L H"),
                new Template("[普速] 二显示 · 半自动/自动站间闭塞 · 高柱出站", true, "L H"),
                new Template("[普速] 二显示 · 半自动/自动站间闭塞 · 矮型出站", false, "L H"),
                Template.DUAL_EXIT,
                new Template("[普速] 三显示自动闭塞 · 高柱出站（双绿）", true, "U L1 | H L2"),
                new Template("[普速] 二显示 · 半自动/自动站间闭塞 · 矮型出站（双绿）", false, "L1 H L2")),
        PASSING(
                "通过",
                new Template("四显示自动闭塞 · 高柱通过", true, "L H U"),
                new Template("[普速] 三显示自动闭塞 · 高柱通过", true, "U L H"),
                new Template("[普速] 二显示 · 半自动/自动站间闭塞 · 高柱通过", true, "L H")),
        SHUNT(
                "调车",
                new Template("二显示矮型调车（月白、蓝）", false, "B A"),
                new Template("二显示高柱调车（月白、蓝）", true, "B A")),
        EXIT_SHUNT(
                "出站兼调车",
                new Template("四显示自动闭塞 · 高柱出站兼调车", true, "L H | U B"),
                new Template("四显示自动闭塞 · 矮型出站兼调车", false, "L K U", "B H"),
                new Template("[普速] 三显示自动闭塞 · 高柱出站兼调车", true, "U L | H B"),
                new Template("[普速] 三显示自动闭塞 · 矮型出站兼调车", false, "U L", "B H"),
                new Template("[普速] 二显示 · 半自动/自动站间闭塞 · 高柱出站兼调车", true, "L H B"),
                new Template("[普速] 二显示 · 半自动/自动站间闭塞 · 矮型出站兼调车", false, "L H B"),
                Template.DUAL_EXIT_SHUNT);
        public final String title;
        public final List<Template> templates;

        Preset(String title, Template... templates) {
            this.title = title;
            this.templates = List.of(templates);
        }

        public SignalConfiguration configuration() {
            return templates.getFirst().layout;
        }

        public boolean exit() {
            return this == EXIT || this == EXIT_SHUNT;
        }

        /** Both exit families use the same block and keep the same surveyed identity. */
        public List<Preset> choices() {
            return exit() ? List.of(EXIT, EXIT_SHUNT) : List.of(this);
        }

        public String describe(SignalConfiguration installed) {
            for (var choice : choices())
                for (var template : choice.templates)
                    if (template.matches(installed)) return template.title;
            return title + "信号机 · 自定义";
        }
    }
}
