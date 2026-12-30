package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.data.LkjData.ChoiceKind;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.util.*;

/** Display workflows only. These menus never actuate the train or claim a hardware test passed. */
public final class LkjPanels {
    public enum Page {
        NONE,
        CURRENT_NOTICE,
        NOTICES,
        CONDITIONS,
        STATUS,
        MAINTENANCE_QUERY,
        SETTINGS_QUERY,
        TESTS,
        KEYBOARD,
        NEEDLE,
        MILEAGE,
        FILES,
        CARD_FILES,
        SYSTEM_PASSWORD,
        SYSTEM_FILES,
        MAINTENANCE_PASSWORD,
        MAINTENANCE,
        CLOCK,
        ROUTE,
        MESSAGE
    }

    public record View(
            Page page,
            int focus,
            List<String> values,
            String message,
            int flags,
            LkjNoticePanel.Screen notices,
            LkjSettings.Confirmation confirmation) {
        public View(Page page, int focus, List<String> values, String message, int flags) {
            this(page, focus, values, message, flags, LkjNoticePanel.Screen.EMPTY,
                    LkjSettings.Confirmation.NONE);
        }

        public View {
            values = List.copyOf(values);
        }

        public boolean showsEquipment() {
            return confirmation.visible() && equipmentVisibleOn(page);
        }

        public static View empty() {
            return new View(Page.NONE, 0, List.of(), "", 0);
        }
    }

    public static final String[] MAINTENANCE_LABELS = {
        "装置号", "机车型号", "机车号", "重联车", "主轴轮径", "备轴轮径",
        "最大总重", "最大计长", "最大辆数", "柴油机脉冲", "双针表量程", "初始音量"
    };
    public static final String[] TEST_LABELS = {
        "1 A机常用试验",
        "2 A机紧急试验",
        "3 B机常用试验",
        "4 B机紧急试验",
        "5 自动制动试验",
        "6 键盘检测",
        "7 双针表试验",
        "8 里程计试验",
        "9 扩展盒检测",
        "0 返回"
    };
    public static final List<String> KEY_NAMES =
            List.of(
                    "confirmAlarm",
                    "unlock",
                    "resetBreak",
                    "1",
                    "2",
                    "3",
                    "4",
                    "5",
                    "6",
                    "7",
                    "8",
                    "9",
                    "0",
                    "query",
                    "up",
                    "store",
                    "settings",
                    "left",
                    "down",
                    "right");
    private final Map<ChoiceKind, UUID> routeContext = new EnumMap<>(ChoiceKind.class);
    private Page page = Page.NONE;
    private int focus, flags;
    private String message = "";
    private boolean startupFileError;
    private final ArrayList<String> values = new ArrayList<>();
    // Per-menu drafts; no invented machine calibration is installed in CabState.
    private List<String> maintenance = LkjPerformance.defaults();
    private String source = "基础车型估算";

    void loadMaintenance(List<String> fields) {
        maintenance = List.copyOf(fields.subList(0, LkjPerformance.SIZE));
        source = fields.get(LkjPerformance.SIZE);
        if (page == Page.MAINTENANCE || page == Page.MAINTENANCE_QUERY) {
            values.clear();
            values.addAll(maintenance);
        }
    }
    private List<String> clock = List.of("", "", "", "", "", "");

    final LkjNoticePanel notices = new LkjNoticePanel(this);
    LkjSettings.Confirmation confirmation = LkjSettings.Confirmation.NONE;

    Page page() {
        return page;
    }

    int focus() {
        return focus;
    }

    boolean messageVisible() {
        return !message.isEmpty();
    }

    private static boolean equipmentVisibleOn(Page page) {
        return page == Page.NONE || page == Page.CONDITIONS;
    }

    public View view() {
        // Only the three equipment fields on the parameter window are visible on the main page.
        var fields = equipmentVisibleOn(page) && confirmation.visible()
                ? List.of(maintenance.get(1), maintenance.get(2), maintenance.get(4))
                : values;
        if (page == Page.MAINTENANCE || page == Page.MAINTENANCE_QUERY) {
            fields = new ArrayList<>(values);
            fields.add(source);
        }
        return new View(page, focus, fields, message, flags, notices.screen(), confirmation);
    }

    public boolean active() {
        return page != Page.NONE;
    }

    public void open(Page next) {
        startupFileError = false;
        routeContext.clear();
        notices.reset();
        page = next;
        focus = 0;
        flags = 0;
        message = "";
        values.clear();
        if (next == Page.MAINTENANCE || next == Page.MAINTENANCE_QUERY) values.addAll(maintenance);
        if (next == Page.CLOCK) values.addAll(clock);
        if (next == Page.SYSTEM_PASSWORD || next == Page.MAINTENANCE_PASSWORD) values.add("");
        if (next == Page.ROUTE) {
            values.addAll(List.of("", ""));
            flags = 3;
        }
    }

    /** Display-only layout helper; physical requests use the captured permissions below. */
    public void openRoute(boolean siding, boolean branch) {
        if (!siding && !branch) {
            open(Page.NONE);
            return;
        }
        open(Page.ROUTE);
        flags = (siding ? 1 : 0) | (branch ? 2 : 0);
        if (!(siding && branch)) values.removeLast();
    }

    public void openRoute(List<LkjRuntime.Permission> permissions) {
        var context = new EnumMap<ChoiceKind, UUID>(ChoiceKind.class);
        for (var permission : permissions)
            if (context.put(permission.kind(), permission.connectionId()) != null) {
                open(Page.MESSAGE);
                notice("当前分区进路选择不唯一");
                return;
            }
        openRoute(context.containsKey(ChoiceKind.SIDING),
                context.containsKey(ChoiceKind.BRANCH));
        routeContext.putAll(context);
    }

    /** Parse the entire shared draft before any state-changing request is emitted. */
    public Map<UUID, Integer> routeSelection() {
        if (page != Page.ROUTE || routeContext.isEmpty()) throw new IllegalArgumentException("进路窗口无效");
        Map<UUID, Integer> selected = new LinkedHashMap<>();
        int index = 0;
        for (var kind : List.of(ChoiceKind.SIDING,
                ChoiceKind.BRANCH)) {
            UUID connection = routeContext.get(kind);
            if (connection != null) selected.put(connection, Integer.parseInt(values.get(index++)));
        }
        return Map.copyOf(selected);
    }

    public void notice(String text) {
        startupFileError = false;
        message = text;
    }

    /** A later successful startup dismisses only the previous file loading notice. */
    public boolean startup(boolean filesValid, String gpsLoadError) {
        if (!filesValid || !gpsLoadError.isEmpty()) {
            open(Page.MESSAGE);
            notice(filesValid ? gpsLoadError : "未装载有效线路信息！");
            startupFileError = true;
            return true;
        }
        if (startupFileError && page == Page.MESSAGE) {
            open(Page.NONE);
            return true;
        }
        return false;
    }

    public void focus(int index) {
        if (index >= 0 && index < values.size()) focus = index;
        else if (page == Page.TESTS && index >= 0 && index < 10) focus = index;
    }

    private void back() {
        Page parent =
                switch (page) {
                    case KEYBOARD, NEEDLE, MILEAGE -> Page.TESTS;
                    case CARD_FILES -> Page.FILES;
                    case SYSTEM_FILES -> Page.SYSTEM_PASSWORD;
                    default -> Page.NONE;
                };
        open(parent);
    }

    public void key(String key, int speed) {
        if (!message.isEmpty()) {
            if (key.equals("confirm") || key.equals("cancel") || key.equals("0")) {
                if (page == Page.MESSAGE) open(Page.NONE);
                else message = "";
            }
            return;
        }
        if (page == Page.NOTICES || page == Page.CURRENT_NOTICE) {
            notices.key(key, 0, speed != 0, release -> notice("未连接主机"));
            return;
        }
        if (page == Page.KEYBOARD) {
            if (key.equals("confirm") || key.equals("cancel")) back();
            else {
                int i = KEY_NAMES.indexOf(key);
                if (i >= 0) flags |= 1 << i;
            }
            return;
        }
        if (key.equals("cancel")) {
            back();
            return;
        }
        if (page == Page.SYSTEM_PASSWORD || page == Page.MAINTENANCE_PASSWORD) {
            if (key.equals("confirm")) {
                if (page == Page.SYSTEM_PASSWORD && !values.getFirst().equals("831"))
                    notice("密码输入有误");
                else {
                    boolean system = page == Page.SYSTEM_PASSWORD;
                    open(system ? Page.SYSTEM_FILES : Page.MAINTENANCE);
                    if (!system) notice("界面预览：检修密码未见公开资料，未执行设备鉴权");
                }
            } else edit(key, 6);
            return;
        }
        if (page == Page.CLOCK || page == Page.MAINTENANCE || page == Page.ROUTE) {
            if (key.equals("confirm")) {
                if (page == Page.CLOCK) {
                    try {
                        LocalDateTime.of(
                                number(0), number(1), number(2), number(3), number(4), number(5));
                        if (number(0) < 2000 || number(0) > 2099)
                            throw new DateTimeException("year");
                        clock = List.copyOf(values);
                        open(Page.NONE);
                    } catch (RuntimeException e) {
                        notice("日期或时间输入有误");
                    }
                } else if (page == Page.MAINTENANCE) {
                    notice("未连接主机");
                } else notice("未接入径路数据，不能确认进路号");
            } else edit(key, page == Page.ROUTE ? 3 : 6);
            return;
        }
        if (page == Page.TESTS) {
            if (key.equals("up")
                    || key.equals("down")
                    || key.equals("left")
                    || key.equals("right")) {
                focus =
                        Math.clamp(
                                focus
                                        + (key.equals("up")
                                                ? -2
                                                : key.equals("down")
                                                        ? 2
                                                        : key.equals("left") ? -1 : 1),
                                0,
                                9);
                return;
            }
            int index = key.equals("confirm") ? focus : digitIndex(key);
            if (index == 9) open(Page.NONE);
            else if (index >= 0) {
                if (speed != 0) {
                    notice("运行中不能进行库内试验");
                    return;
                }
                switch (index) {
                    case 5 -> open(Page.KEYBOARD);
                    case 6 -> open(Page.NEEDLE);
                    case 7 -> open(Page.MILEAGE);
                    default -> notice("未接入试验设备，未执行试验");
                }
            }
            return;
        }
        if (key.equals("0")) {
            back();
            return;
        }
        if (page == Page.FILES || page == Page.CARD_FILES) {
            if (key.equals("8")) open(page == Page.FILES ? Page.CARD_FILES : Page.FILES);
            else if (key.equals("6") || key.equals("7"))
                notice(speed < 0 ? "速度输入不可用" : speed == 0 ? "没有可转储的运行记录或存储卡" : "运行中不能转储");
            return;
        }
        if (page == Page.SYSTEM_FILES) {
            if (key.equals("1") || key.equals("2")) flags = key.equals("1") ? 0 : 1;
            else if (key.equals("6") || key.equals("7")) notice("未选择文件，未执行文件操作");
            return;
        }
        if (page == Page.STATUS && key.matches("[123]")) notice("当前没有可查询的设备数据");
        else if (page == Page.NEEDLE || page == Page.MILEAGE) {
            if (key.equals("confirm") || key.equals("1")) notice("未接入输出设备，未执行试验");
        } else if (key.equals("confirm")) back();
    }

    private int number(int i) {
        return Integer.parseInt(values.get(i));
    }

    private void edit(String key, int limit) {
        if (page == Page.MAINTENANCE && focus == LkjPerformance.MODE && key.matches("[01]")) {
            values.set(focus, key);
            return;
        }
        if (key.equals("up")) focus = Math.max(0, focus - 1);
        else if (key.equals("down") || key.equals("right"))
            focus = Math.min(values.size() - 1, focus + 1);
        else if (!values.isEmpty()) {
            String value = values.get(focus);
            if (key.equals("left") && !value.isEmpty())
                values.set(focus, value.substring(0, value.length() - 1));
            else if (key.matches("[0-9]") && value.length() < limit) values.set(focus, value + key);
        }
    }

    private static int digitIndex(String key) {
        return key.matches("[0-9]") ? (Integer.parseInt(key) + 9) % 10 : -1;
    }
}
