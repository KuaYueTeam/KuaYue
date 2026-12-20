package cn.kycraft.kuayue.driving;

import java.util.*;

/** CIR menu preview. Settings follow Century Oriental V2.1; no radio or network I/O. */
public final class CirSession {
    public enum Page {
        MAIN,
        SETTINGS,
        PASSWORD,
        MAINTENANCE,
        REGISTRATION,
        BUREAUS,
        LINES,
        DIRECTORY,
        SIGNAL,
        SYSTEM_INFO,
        VERSION,
        STATUS,
        QUERY,
        RECORDS,
        DOCUMENT,
        DEPOT,
        DEPOT_ADDRESS,
        DEPOT_RESULT,
        LOCOMOTIVE,
        FORWARD_NUMBER,
        NETWORK,
        VBS,
        VGCS,
        ADJUST,
        MAINTENANCE_2,
        MAINTENANCE_3,
        TAIL_ID,
        FUNCTIONS,
        END_NUMBER
    }

    public record View(Page page, int focus, List<String> values, String message, int flags) {
        public View {
            values = List.copyOf(values);
        }

        public static View empty() {
            return new CirSession().view();
        }
    }

    public static final List<String> SETTINGS =
            List.of(
                    "车次功能号注册",
                    "运行区段",
                    "查询通信录",
                    "扬声器音量调整",
                    "听筒音量调整",
                    "输入客车列尾装置ID",
                    "维护界面",
                    "状态查询",
                    "屏幕亮度调整",
                    "出入库检测");
    public static final List<String> MAINTENANCE =
            List.of(
                    "机车号",
                    "路局APN",
                    "主用GROS IP",
                    "备用GROS IP",
                    "归属GRIS IP",
                    "修改密码",
                    "库检一电话",
                    "库检二电话",
                    "库检三电话",
                    "库检一IP");
    public static final List<String> MAINTENANCE_2 =
            List.of(
                    "库检二IP",
                    "库检三IP",
                    "MMI上电后的状态",
                    "软件版本号查询",
                    "系统校时",
                    "呼叫转移",
                    "添加机车型号",
                    "450MHz单元参数设置",
                    "LBJ测试页面",
                    "450MHz列尾类型");
    public static final List<String> MAINTENANCE_3 = List.of("模块配置", "数机功能状态配置", "机车端号设置", "出厂配置");
    public static final List<String> FUNCTIONS =
            List.of("车次号选择方式", "450MHz列尾功能", "GPRS活动性检测", "调度命令优先显示", "列车接近预警功能", "列车防护报警功能");
    public static final List<String> END_NUMBERS = List.of("0（普通机车或动车组）", "1（双节机车A端）", "2（双节机车B端）");
    public static final List<String> QUERY =
            List.of("调度命令", "行车凭证", "调车作业单", "进路预告", "发送的报警信息", "接收的报警信息", "其他信息");
    public static final List<String> DEPOT =
            List.of("自检", "GPRS数据", "450MHz数据", "450MHz同频通信", "450MHz异频通信", "GSM-R通话", "退出库检状态");
    // Only two bureaus and this first Beijing page are visible in the cited original figure.
    public static final List<String> BUREAUS = List.of("自动", "太原铁路局", "北京铁路局");
    public static final List<String> LINES =
            List.of(
                    "GSM-R线路",
                    "大秦线AC制式",
                    "北同蒲同频C制式",
                    "北同蒲异频B2制式",
                    "京山线B1制式VI频组",
                    "京秦线B1制式II频组",
                    "B1制式IV频组 457.825MHz",
                    "B1制式V频组 457.925MHz",
                    "B2制式IV频组 457.825MHz");
    private Page page = Page.MAIN;
    private int focus, adjust = -1, speaker = 4, handset = 2, brightness = 3, recordType, bureau;
    private Page maintenanceParent = Page.MAINTENANCE;
    private String tailId = "";
    private int endNumber;
    private int depotType;
    private final String[] address = {"", "", "", ""};
    private String input = "", message = "", train = "", loco = "", section = "自动";

    public View view() {
        return new View(
                page,
                focus,
                List.of(
                        input,
                        train,
                        loco,
                        section,
                        "" + speaker,
                        "" + handset,
                        "" + brightness,
                        tailId,
                        "" + recordType,
                        "" + bureau,
                        address[0],
                        address[1],
                        address[2],
                        address[3],
                        "" + depotType,
                        "" + endNumber),
                message,
                ((adjust + 1) << 1));
    }

    public static List<String> entries(Page page) {
        return switch (page) {
            case SETTINGS -> SETTINGS;
            case MAINTENANCE -> MAINTENANCE;
            case MAINTENANCE_2 -> MAINTENANCE_2;
            case MAINTENANCE_3 -> MAINTENANCE_3;
            case FUNCTIONS -> FUNCTIONS;
            case END_NUMBER -> END_NUMBERS;
            case QUERY -> QUERY;
            case BUREAUS -> BUREAUS;
            case LINES -> LINES;
            case DEPOT -> DEPOT;
            default -> List.of();
        };
    }

    public static boolean isMaintenance(Page page) {
        return page == Page.MAINTENANCE || page == Page.MAINTENANCE_2 || page == Page.MAINTENANCE_3;
    }

    public static int maintenanceIndex(Page page) {
        return page == Page.MAINTENANCE_2 ? 1 : page == Page.MAINTENANCE_3 ? 2 : 0;
    }

    public void focus(int index) {
        if (index >= 0 && index < (page == Page.DEPOT_ADDRESS ? 4 : entries(page).size())) {
            focus = index;
            adjust = -1;
        }
    }

    private void open(Page next) {
        page = next;
        focus = 0;
        adjust = -1;
        input = "";
        message = "";
    }

    private void back() {
        Page parent =
                switch (page) {
                    case MAINTENANCE,
                                    MAINTENANCE_2,
                                    MAINTENANCE_3,
                                    PASSWORD,
                                    REGISTRATION,
                                    TAIL_ID,
                                    BUREAUS,
                                    DIRECTORY,
                                    SIGNAL,
                                    DEPOT ->
                            Page.SETTINGS;
                    case LINES -> Page.BUREAUS;
                    case LOCOMOTIVE,
                                    FORWARD_NUMBER,
                                    NETWORK,
                                    VBS,
                                    VGCS,
                                    SYSTEM_INFO,
                                    ADJUST,
                                    VERSION,
                                    FUNCTIONS,
                                    END_NUMBER ->
                            maintenanceParent;
                    case STATUS -> Page.SETTINGS;
                    case RECORDS -> Page.QUERY;
                    case DOCUMENT -> Page.RECORDS;
                    case DEPOT_ADDRESS, DEPOT_RESULT -> Page.DEPOT;
                    default -> Page.MAIN;
                };
        open(parent);
    }

    public void key(String key) {
        if (!message.isEmpty()) {
            if (key.equals("confirm") || key.equals("cancel")) message = "";
            return;
        }
        if (key.equals("cancel")) {
            if (adjust >= 0) adjust = -1;
            else back();
            return;
        }
        if (key.equals("settings")) {
            open(Page.SETTINGS);
            return;
        }
        if (key.equals("query")) {
            open(Page.QUERY);
            return;
        }
        if (key.equals("screen")) {
            open(Page.MAIN);
            return;
        }
        if (isMaintenance(page) && (key.equals("left") || key.equals("right"))) {
            int current = maintenanceIndex(page);
            open(
                    switch (Math.clamp(current + (key.equals("left") ? -1 : 1), 0, 2)) {
                        case 1 -> Page.MAINTENANCE_2;
                        case 2 -> Page.MAINTENANCE_3;
                        default -> Page.MAINTENANCE;
                    });
            return;
        }
        if (adjust >= 0) {
            int d = key.equals("left") ? -1 : key.equals("right") ? 1 : 0;
            if (adjust == 3) speaker = Math.clamp(speaker + d, 0, 7);
            if (adjust == 4) handset = Math.clamp(handset + d, 0, 3);
            if (adjust == 8) brightness = Math.clamp(brightness + d, 0, 3);
            if (key.equals("confirm")) adjust = -1;
            return;
        }
        if (page == Page.DEPOT_ADDRESS) {
            if (key.matches("[0-9]") && address[focus].length() < 3) address[focus] += key;
            else if (key.equals("right")) focus = Math.min(3, focus + 1);
            else if (key.equals("left")) focus = Math.max(0, focus - 1);
            else if (key.equals("backspace")) {
                if (!address[focus].isEmpty())
                    address[focus] = address[focus].substring(0, address[focus].length() - 1);
                else focus = Math.max(0, focus - 1);
            } else if (key.equals("confirm")) {
                if (Arrays.stream(address).anyMatch(s -> s.isEmpty() || Integer.parseInt(s) > 255))
                    message = "请输入有效的四段IP地址";
                else open(Page.DEPOT_RESULT);
            }
            return;
        }
        if (page == Page.PASSWORD
                || page == Page.REGISTRATION
                || page == Page.LOCOMOTIVE
                || page == Page.FORWARD_NUMBER
                || page == Page.TAIL_ID) {
            if (key.matches("[0-9]") && input.length() < (page == Page.LOCOMOTIVE ? 8 : 16))
                input += key;
            else if ((key.equals("backspace") || key.equals("left")) && !input.isEmpty())
                input = input.substring(0, input.length() - 1);
            else if (key.equals("confirm")) {
                if (page == Page.PASSWORD) {
                    open(Page.MAINTENANCE);
                    message = "界面预览：未执行设备鉴权";

                } else if (input.isEmpty()) message = "请输入号码";
                else {
                    if (page == Page.REGISTRATION) train = input;
                    if (page == Page.LOCOMOTIVE) loco = input;
                    if (page == Page.TAIL_ID) tailId = input;
                    message = "号码仅保存在本次界面，未进行网络注册";
                }
            }
            return;
        }
        if (page == Page.VERSION && (key.equals("left") || key.equals("right"))) {
            message = "暂无扩展单元版本信息";
            return;
        }
        if (page == Page.SYSTEM_INFO) {
            if (key.equals("1")) open(Page.VERSION);
            if (key.equals("2")) open(Page.STATUS);
            return;
        }
        var entries = entries(page);
        if (!entries.isEmpty()) {
            if (key.equals("up") || key.equals("down"))
                focus = Math.clamp(focus + (key.equals("up") ? -1 : 1), 0, entries.size() - 1);
            else if (key.matches("[0-9]")) {
                int i = (Integer.parseInt(key) + 9) % 10;
                if (i < entries.size()) {
                    focus = i;
                    activate();
                }
            } else if (key.equals("confirm")) activate();
            else if (page == Page.LINES && (key.equals("left") || key.equals("right")))
                message = "原始资料仅提供此页线路；未加载游戏线路库";
            return;
        }
        if (page == Page.RECORDS && key.equals("confirm")) {
            open(Page.DOCUMENT);
            return;
        }
        if (page == Page.MAIN || key.equals("print") || key.equals("call") || key.equals("tail"))
            message = "未接入通信或列尾设备，未发送指令";
    }

    private void activate() {
        switch (page) {
            case SETTINGS -> {
                switch (focus) {
                    case 0 -> open(Page.REGISTRATION);
                    case 1 -> open(Page.BUREAUS);
                    case 2 -> open(Page.DIRECTORY);
                    case 3, 4, 8 -> adjust = focus;
                    case 5 -> open(Page.TAIL_ID);
                    case 6 -> open(Page.PASSWORD);
                    case 7 -> open(Page.SIGNAL);
                    case 9 -> open(Page.DEPOT);
                }
            }
            case MAINTENANCE, MAINTENANCE_2, MAINTENANCE_3 -> {
                maintenanceParent = page;
                if (page == Page.MAINTENANCE && focus == 0) open(Page.LOCOMOTIVE);
                else if (page == Page.MAINTENANCE_2 && focus == 3) open(Page.VERSION);
                else if (page == Page.MAINTENANCE_2 && focus == 5) open(Page.FORWARD_NUMBER);
                else if (page == Page.MAINTENANCE_3 && focus == 1) open(Page.FUNCTIONS);
                else if (page == Page.MAINTENANCE_3 && focus == 2) open(Page.END_NUMBER);
                else message = entries(page).get(focus) + "：未接入设备";
            }
            case FUNCTIONS -> message = "未接入设备，未读取或下发配置";
            case END_NUMBER -> endNumber = focus;
            case QUERY -> {
                recordType = focus;
                open(Page.RECORDS);
            }
            case BUREAUS -> {
                bureau = focus;
                if (focus == 0) {
                    section = "自动";
                    open(Page.MAIN);
                } else if (focus == 2) open(Page.LINES);
                else message = "资料中未展示太原局线路页，未加载游戏线路库";
            }
            case LINES -> {
                section = LINES.get(focus);
                open(Page.MAIN);
            }
            case DEPOT -> {
                depotType = focus;
                if (focus == 6) open(Page.SETTINGS);
                else if (focus == 0) open(Page.DEPOT_ADDRESS);
                else open(Page.DEPOT_RESULT);
            }
            default -> {}
        }
    }
}
