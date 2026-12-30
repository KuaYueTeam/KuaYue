package cn.kycraft.kuayue.driving;

/** Shared physical display interaction state. Only explicit confirmation submits a draft. */
public final class LkjSession {
    public enum Page {
        MAIN,
        SETTINGS,
        QUERY,
        SPECIAL
    }

    // Existing button IDs 19..25 are used by physical displays and example controls.
    public static final int DIRECTION_FOCUS = 26;

    public static int fieldIndex(int focus) {
        return focus == DIRECTION_FOCUS
                ? LkjSettings.Field.DIRECTION.ordinal()
                : focus >= 19 ? -1 : focus;
    }

    cn.kycraft.kuayue.driving.card.DutyCard duty;
    int pendingCount = -1;
    public long epoch;
    public Page page = Page.MAIN;

    String navigationTarget() {
        if (panels.active() || maintenance.view().active() || page == Page.MAIN) return null;
        return selecting ? page + "/" + focus : page.name();
    }

    public String context() {
        return page
                + ":"
                + focus
                + ":"
                + selecting
                + ":"
                + panels.notices.context()
                + ":"
                + panels.page()
                + ":"
                + panels.focus();
    }

    public final LkjPanels panels = new LkjPanels();
    public final LkjMaintenance maintenance = new LkjMaintenance();
    public int speed;
    public int focus;
    public boolean selecting, invalid;
    public LkjSettings draft = new LkjSettings();
    public static final String[] QUERY = {
        "1.当前揭示", "2.工况显示", "3.全部揭示", "4.设备状态", "5.检修参数", "6.设定参数", "7.库内试验", "8.信息查询", "9.呼叫地面",
        "0.返回"
    };
    public static final String[] SPECIAL = {
        "1.地面信号确认", "2.绿色许可证", "3.路         票", "4.转入20km/h限速模式", "5.货车特殊前行", "0.返回"
    };

    void cardRemoved() {
        if (duty == null || pendingCount >= 0) return;
        duty = null;
        page = Page.MAIN;
        draft = new LkjSettings();
        panels.open(LkjPanels.Page.MESSAGE);
        panels.notice("IC 卡已拔出，请重新设定");
    }

    public void key(String key, LkjState state) {
        if (page == Page.SETTINGS) invalid = false;
        if (panels.active()) {
            panels.key(key, speed);
            return;
        }
        if (page == Page.MAIN) {
            if (key.equals("settings")) {
                duty = null;
                draft = new LkjSettings(state.settings);
                page = Page.SETTINGS;
            } else if (key.equals("query")) page = Page.QUERY;
            else if (key.equals("up")) page = Page.SPECIAL;
            else if (key.equals("store")) {
                panels.open(LkjPanels.Page.FILES);
                if (speed != 0) panels.notice(speed < 0 ? "速度输入不可用" : "运行中不能转储");
            } else if (key.equals("4")) panels.open(LkjPanels.Page.ROUTE);
            focus = 0;
            selecting = false;
            invalid = false;
            return;
        }
        if (key.equals("cancel")) {
            page = Page.MAIN;
            return;
        }
        if (page != Page.SETTINGS) {
            int count = page == Page.QUERY ? QUERY.length : SPECIAL.length;
            if (key.equals("confirm") || key.matches("[0-9]")) {
                int chosen =
                        key.equals("confirm")
                                ? focus
                                : key.equals("0") ? count - 1 : Integer.parseInt(key) - 1;
                if (chosen >= 0 && chosen < count) {
                    boolean query = page == Page.QUERY;
                    page = Page.MAIN;
                    if (query && chosen < 7)
                        panels.open(
                                switch (chosen) {
                                    case 0 -> LkjPanels.Page.CURRENT_NOTICE;
                                    case 1 -> LkjPanels.Page.CONDITIONS;
                                    case 2 -> LkjPanels.Page.NOTICES;
                                    case 3 -> LkjPanels.Page.STATUS;
                                    case 4 -> LkjPanels.Page.MAINTENANCE_QUERY;
                                    case 5 -> LkjPanels.Page.SETTINGS_QUERY;
                                    default -> LkjPanels.Page.TESTS;
                                });
                    else if (chosen != count - 1) {
                        panels.open(LkjPanels.Page.MESSAGE);
                        panels.notice(query ? "原始资料未展示此子页；当前没有设备数据" : "未接入监控运行逻辑，未改变行车模式");
                    }
                }
            } else focus = moveGrid(focus, key, count);
            return;
        }
        var fields = LkjSettings.Field.values();
        if (fieldIndex(focus) < 0) {
            if (key.equals("confirm")) {
                if (focus == 20) panels.open(LkjPanels.Page.SYSTEM_PASSWORD);
                if (focus == 21) panels.open(LkjPanels.Page.CLOCK);
                if (focus == 22) panels.open(LkjPanels.Page.MAINTENANCE_PASSWORD);
                if (focus == 19 || focus == 25) {
                    panels.open(LkjPanels.Page.MESSAGE);
                    panels.notice(focus == 19
                            ? (speed < 0 ? "速度信号故障" : "主速度自动采集  " + speed + " km/h")
                            : "未接入双针表");
                }
                if (focus == 23) page = Page.MAIN;
                if (focus == 24) confirm(state);
            } else if (key.equals("0")) page = Page.MAIN;
            else if (key.equals("left")) focus = Math.max(19, focus - 1);
            else if (key.equals("right")) focus = Math.min(25, focus + 1);
            else if (key.equals("up")) focus = 7;
            return;
        }
        var field = fields[fieldIndex(focus)];
        if (selecting) {
            if (key.equals("confirm")) selecting = false;
            else if (key.equals("up") || key.equals("down")) {
                int value = Integer.parseInt(draft.get(field));
                draft.set(
                        field,
                        ""
                                + Math.floorMod(
                                        value + (key.equals("down") ? 1 : -1),
                                        draft.choices(field).size()));
            }
        } else if (key.equals("confirm") && !field.choices.isEmpty()) selecting = true;
        else if (key.matches("[0-9]") && field.choices.isEmpty())
            draft.set(field, draft.get(field) + key);
        else if (key.equals("left") && field.choices.isEmpty()) {
            var value = draft.get(field);
            if (!value.isEmpty()) draft.set(field, value.substring(0, value.length() - 1));
        } else if (key.equals("down") || key.equals("confirm"))
            focus =
                    focus == 11
                            ? DIRECTION_FOCUS
                            : focus == 7 || focus == DIRECTION_FOCUS || focus == 18
                                    ? 24
                                    : focus + 1;
        else if (key.equals("up"))
            focus =
                    focus == DIRECTION_FOCUS
                            ? 11
                            : Math.max(focus == 8 || focus == 12 ? focus : 0, focus - 1);
        else if (key.equals("right"))
            focus =
                    focus == DIRECTION_FOCUS
                            ? 16
                            : focus == 4
                                    ? DIRECTION_FOCUS
                                    : focus < 8
                                            ? Math.min(11, focus + 8)
                                            : focus < 12 ? focus + 4 : focus;
        else if (key.equals("left"))
            focus =
                    focus == DIRECTION_FOCUS
                            ? 4
                            : focus >= 12 ? focus - 4 : focus >= 8 ? focus - 8 : focus;
    }

    public void focus(int index) {
        if (page == Page.SETTINGS) invalid = false;
        if (page == Page.SETTINGS && index >= 0 && index <= DIRECTION_FOCUS) {
            focus = index;
            selecting = false;
        } else if (page == Page.QUERY && index >= 0 && index < QUERY.length
                || page == Page.SPECIAL && index >= 0 && index < SPECIAL.length) focus = index;
    }

    private void confirm(LkjState state) {
        var error = draft.invalidField();
        invalid = error.isPresent();
        if (invalid) focus = error.get().ordinal();
        else {
            state.settings = new LkjSettings(draft);
            page = Page.MAIN;
        }
    }

    private static int moveGrid(int index, String key, int count) {
        return Math.clamp(
                index
                        + switch (key) {
                            case "up" -> -2;
                            case "down" -> 2;
                            case "left" -> -1;
                            case "right" -> 1;
                            default -> 0;
                        },
                0,
                count - 1);
    }
}
