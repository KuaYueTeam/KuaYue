package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.radio.FunctionalNumbers;
import cn.kycraft.kuayue.radio.GsmNetwork;
import cn.kycraft.kuayue.radio.RadioDispatch;

import java.util.*;

/** CIR control and display session. The live radio port is never serialized. */
public final class CirSession {
    public enum Page {
        MAIN,
        SETTINGS,
        PASSWORD,
        MAINTENANCE,
        REGISTRATION,
        TRACTION,
        DEREGISTRATION,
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

    public record Radio(
            boolean power,
            String number,
            boolean online,
            String registration,
            String status,
            String role,
            String tfn,
            String efn,
            List<String> channels,
            int start,
            int count,
            CirInbox.Display inbox) {}

    public record View(
            Page page, int focus, List<String> values, String message, int flags, Radio radio) {
        public View {
            values = List.copyOf(values);
        }

        public static View empty() {
            return new CirSession().view();
        }
    }

    public static final List<String> TRACTION = List.of("本务机", "补机1", "补机2", "补机3", "补机4");
    public static final List<String> BUREAUS = List.of("自动", "GSM-R");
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
    private int channel = GsmNetwork.DEFAULT, role = 1;
    private boolean latest;
    private boolean showNew;
    private transient List<GsmNetwork.Channel> discovered;
    private boolean power = true, registered;
    private CirInbox inbox = new CirInbox();
    private transient GsmNetwork.Port port;
    private transient boolean conflict, engineConflict;
    private Page page = Page.MAIN;
    private int focus, adjust = -1, speaker = 4, handset = 2, brightness = 3, recordType, bureau;
    private Page maintenanceParent = Page.MAINTENANCE;
    private String tailId = "";
    private int endNumber;
    private int depotType;
    private final String[] address = {"", "", "", ""};
    private String input = "", message = "", train = "", loco = "";

    public View view() {
        return new View(
                page,
                focus,
                List.of(
                        input,
                        registered ? train : "",
                        loco,
                        port == null ? "--" : port.channelName(),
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
                ((adjust + 1) << 1),
                radio());
    }

    boolean powered() {
        return power;
    }

    int channel() {
        return channel;
    }

    private boolean gsm() {
        return port != null && port.channelExists();
    }

    private void discover() {
        open(Page.LINES);
        discovered = port == null ? List.of() : port.discover();
        for (int i = 0; i < discovered.size(); i++)
            if (discovered.get(i).id() == channel) focus = i;
    }

    void tune(int index) {
        if (page != Page.LINES
                || discovered == null
                || index < 0
                || index >= discovered.size()
                || !message.isEmpty()) return;
        int selected = discovered.get(index).id();
        if (port == null || !port.tune(selected)) {
            discover();
            message = "频道不可用，请重新选线";
            return;
        }
        if (channel != selected) {
            channel = selected;
            train = "";
            registered = false;
            conflict = false;
        }
        open(Page.MAIN);
    }

    private void chooseLine(String key) {
        if (discovered == null || key.equals("switch")) {
            discover();
            return;
        }
        if (discovered.isEmpty()) return;
        int delta =
                switch (key) {
                    case "left" -> -9;
                    case "right" -> 9;
                    case "up" -> -1;
                    case "down" -> 1;
                    default -> 0;
                };
        focus = Math.clamp(focus + delta, 0, discovered.size() - 1);
        if (key.matches("[1-9]")) tune(focus / 9 * 9 + Integer.parseInt(key) - 1);
        if (key.equals("confirm")) tune(focus);
    }

    void network(GsmNetwork.Port link) {
        port = link;
        conflict = false;
        if (port == null) return;
        if (page == Page.LINES && discovered == null) discover();
        engineConflict = false;
        if (!power || !gsm() || !port.available()) return;
        if (!loco.equals(port.engine())) {
            port.registerTrain("", 1);
            port.registerEngine("");
            engineConflict = !port.registerEngine(loco);
        }
        if (engineConflict) return;
        if (registered && !train.isEmpty() && (!train.equals(port.train()) || port.role() != role)) {
            port.registerTrain("", 1);
            conflict = !port.registerTrain(train, role);
        }
    }

    private Radio radio() {
        boolean online = power && gsm() && port != null && port.available();
        String active = online ? port.train() : "";
        String status =
                !power
                        ? "已关机"
                        : port == null
                                ? "未入网"
                                : !gsm()
                                        ? "频道已删除，请选线"
                                        : !online
                                                ? "无覆盖"
                                                : engineConflict
                                                        ? "机车功能号冲突"
                                                        : conflict
                                                                ? "车次号冲突"
                                                                : active.isEmpty()
                                                                        ? "已入网 · 未注册"
                                                                        : "已注册 " + active;
        int driver = page == Page.TRACTION ? focus + 1 : role;
        int start = focus / 9 * 9;
        var rows =
                page == Page.LINES && discovered != null
                        ? discovered
                        : List.<GsmNetwork.Channel>of();
        var names =
                rows.stream()
                        .skip(start)
                        .limit(9)
                        .map(c -> (c.id() == channel ? "● " : "") + c.name())
                        .toList();
        return new Radio(
                power,
                port == null ? "" : port.number(),
                online,
                active,
                status,
                driver == 1 ? "本务" : "补机" + (driver - 1),
                active.isEmpty() ? "--" : FunctionalNumbers.train(active, role),
                !online || port.engine().isEmpty() ? "--" : FunctionalNumbers.engine(port.engine()),
                names,
                start,
                rows.size(),
                inbox.display(page, recordType, focus));
    }

    Page navigationTarget() {
        return entries(page).isEmpty() && page != Page.LINES && page != Page.RECORDS ? null : page;
    }

    String interactionContext() {
        return page + "/" + focus + "/" + inbox.context();
    }

    boolean received(RadioDispatch.Document doc) { return retains(doc.id()); }

    boolean retains(UUID id) { return inbox.contains(id); }

    boolean matchesRegistration(RadioDispatch.Document doc) {
        return power && gsm() && registered && !engineConflict && !conflict
                && port != null && port.available() && port.channel() == doc.channel()
                && train.equals(doc.train()) && train.equals(port.train())
                && role == port.role() && loco.equals(port.engine())
                && (doc.engine().isBlank() ? role == 1 : doc.engine().equalsIgnoreCase(loco));
    }

    boolean receive(RadioDispatch.Document doc) {
        if (!matchesRegistration(doc) || !inbox.store(doc)) return false;
        showNew = true;
        return true;
    }

    boolean present() {
        if (!power || !showNew) return false;
        // A new arrival supersedes the display only. The previous document can still be
        // resumed and signed from history. Never cycle back through unread items on a keypress.
        message = "";
        return latest(false);
    }

    private boolean latest(boolean unread) {
        int type = inbox.latestType(unread);
        if (type < 0) return false;
        int index = inbox.latestIndex(type, unread);
        if (!inbox.open(type, index)) return false;
        recordType = type;
        page = Page.DOCUMENT;
        focus = index;
        adjust = -1;
        input = "";
        latest = true;
        showNew = false;
        return true;
    }

    private void register() {
        if (input.isBlank()) {
            message = "请输入车次号";
            return;
        }
        if (FunctionalNumbers.train(input, 1).isEmpty()) {
            message = "请核对车次字头和 1 至 5 位数字";
            return;
        }
        if (!radio().online()) {
            message = "未入网，未进行网络注册";
            return;
        }
        if (engineConflict) {
            message = "请先核对机车功能号";
            return;
        }
        if (page == Page.REGISTRATION) {
            page = Page.TRACTION;
            focus = 0;
            return;
        }
        int editRole = focus + 1;
        if (!port.registerTrain(input, editRole)) {
            message = "该身份车次功能号已被占用";
            return;
        }
        role = editRole;
        train = input;
        registered = true;
        conflict = false;
        open(Page.MAIN);
    }

    private void logout() {
        if (port != null) port.registerTrain("", 1);
        train = "";
        registered = false;
        conflict = false;
        open(Page.MAIN);
    }

    private void document(String key, String signer) {
        if (key.equals("left") || key.equals("up")) inbox.turn(-1);
        else if (key.equals("right") || key.equals("down")) inbox.turn(1);
        else if (key.equals("confirm")) {
            if (inbox.isSigned()) {
                back();
                return;
            }
            var doc = inbox.signable();
            if (doc == null) {
                message = "请阅读完再签收";
                return;
            }
            if (signer.isBlank() || !matchesRegistration(doc) || !RadioDispatch.sign(port, doc, signer)) {
                message = "签收失败，请核对车次和通信链路";
                return;
            }
            inbox.signed();
            message = "签收回执已送达";
        }
    }

    private void records(String key) {
        if (key.equals("up") || key.equals("down"))
            focus = inbox.move(recordType, focus + (key.equals("up") ? -1 : 1));
        if (key.equals("left") || key.equals("right"))
            focus = inbox.move(recordType, focus + (key.equals("left") ? -9 : 9));
        if (key.equals("confirm")) {
            if (!inbox.open(recordType, focus)) {
                message = "暂无记录";
                return;
            }
            page = Page.DOCUMENT;
        }
    }

    void chooseMenu(int index) {
        if (!power || !message.isEmpty() || index < 0 || index >= entries(page).size()) return;
        focus(index);
        activate();
    }

    void chooseRecord(int index) {
        if (power
                && page == Page.RECORDS
                && message.isEmpty()
                && index >= 0
                && inbox.move(recordType, index) == index) {
            focus = index;
            records("confirm");
        }
    }

    public static List<String> entries(Page page) {
        return switch (page) {
            case SETTINGS -> SETTINGS;
            case TRACTION -> TRACTION;
            case BUREAUS -> BUREAUS;
            case MAINTENANCE -> MAINTENANCE;
            case MAINTENANCE_2 -> MAINTENANCE_2;
            case MAINTENANCE_3 -> MAINTENANCE_3;
            case FUNCTIONS -> FUNCTIONS;
            case END_NUMBER -> END_NUMBERS;
            case QUERY -> QUERY;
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

    boolean changesFocus(int index) {
        return (index != focus || adjust >= 0) && index >= 0
                && index < (page == Page.DEPOT_ADDRESS ? 4 : entries(page).size());
    }

    public void focus(int index) {
        if (changesFocus(index)) {
            focus = index;
            adjust = -1;
        }
    }

    /** Only physical power loss clears the operating session. Saving a loaded train does not. */
    void powerOff() {
        if (port != null) {
            port.registerTrain("", 1);
            port.registerEngine("");
        }
        power = registered = showNew = conflict = engineConflict = false;
        train = "";
        role = 1;
        recordType = depotType = 0;
        discovered = null;
        maintenanceParent = Page.MAINTENANCE;
        inbox.close();
        open(Page.MAIN);
    }

    private void open(Page next) {
        if (page == Page.DOCUMENT) inbox.close();
        latest = false;
        page = next;
        focus = 0;
        adjust = -1;
        input = "";
        message = "";
    }

    private void back() {
        if (page == Page.TRACTION) {
            page = Page.REGISTRATION;
            focus = 0;
            return;
        }
        Page parent =
                switch (page) {
                    case MAINTENANCE,
                            MAINTENANCE_2,
                            MAINTENANCE_3,
                            PASSWORD,
                            REGISTRATION,
                            DEREGISTRATION,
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
                    case DOCUMENT -> latest ? Page.MAIN : Page.RECORDS;
                    case DEPOT_ADDRESS, DEPOT_RESULT -> Page.DEPOT;
                    default -> Page.MAIN;
                };
        int last = focus;
        open(parent);
        if (parent == Page.RECORDS) focus = inbox.move(recordType, last);
        if (parent == Page.QUERY) focus = recordType;
    }

    public void key(String key) {
        key(key, "");
    }

    void key(String key, String signer) {
        if (key.equals("master")) {
            if (power) powerOff();
            else {
                power = true;
                open(Page.MAIN);
            }
            return;
        }
        if (!power) return;
        if (!message.isEmpty()) {
            if (key.equals("confirm") || key.equals("cancel")) message = "";
            return;
        }
        if (page == Page.MAIN && key.equals("switch")) {
            bureau = 1;
            discover();
            return;
        }
        if (page == Page.MAIN && key.equals("screen")) {
            latest(false);
            return;
        }
        if (page == Page.DEREGISTRATION && key.equals("confirm")) {
            logout();
            return;
        }
        if ((page == Page.SIGNAL || page == Page.STATUS)
                && (key.equals("left") || key.equals("right"))) {
            open(page == Page.SIGNAL ? Page.STATUS : Page.SIGNAL);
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
        if (page == Page.DOCUMENT) {
            document(key, signer);
            return;
        }
        if (page == Page.RECORDS) {
            records(key);
            return;
        }
        if (page == Page.LINES) {
            chooseLine(key);
            return;
        }
        if (page == Page.REGISTRATION) {
            if (key.equals("right") && input.length() == 1 && Character.isLetter(input.charAt(0))) {
                input += "G";
                return;
            }
            if (key.equals("confirm")) {
                register();
                return;
            }
            if (key.equals("star")) {
                String letters = "GDCZTKYXSLQHPABEFIJMNORUVW";
                if (input.isEmpty()) input = "G";
                else if (input.equals("0")) input = "0G";
                else if (input.length() <= 2
                        && Character.isLetter(input.charAt(input.length() - 1)))
                    input =
                            input.substring(0, input.length() - 1)
                                    + letters.charAt(
                                            (letters.indexOf(input.charAt(input.length() - 1)) + 1)
                                                    % letters.length());
                return;
            }
            if (key.matches("[A-Z]") && input.length() < 16) {
                input += key;
                return;
            }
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
                    if (!input.equals("123456")) {
                        message = "密码输入错误";
                        input = "";
                        return;
                    }
                    open(Page.MAINTENANCE);

                } else if (input.isEmpty()) message = "请输入号码";
                else {
                    if (page == Page.LOCOMOTIVE) {
                        if (input.length() < 4) {
                            message = "请输入三位车型编码和机车编号";
                            return;
                        }
                        String engine =
                                FunctionalNumbers.engineId(
                                        input.substring(0, 3), input.substring(3));
                        if (port != null && port.available() && !port.registerEngine(engine)) {
                            message = "机车功能号注册失败，原号码保留";
                            return;
                        }
                        if (!engine.equals(loco) && port != null && !port.available()) {
                            // Keep the requested trip locally. Withdraw both live aliases until the
                            // new locomotive has actually registered on this channel.
                            port.registerTrain("", 1);
                            port.registerEngine("");
                        }
                        loco = engine;
                        open(maintenanceParent);
                        message = port != null && port.available() ? "机车功能号已注册" : "已保存，入网后注册";
                        return;
                    }
                    if (page == Page.TAIL_ID) tailId = input;
                    message = page == Page.FORWARD_NUMBER ? "未接入呼叫转移" : "列尾 ID 已保存，未进行网络注册";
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

            return;
        }
        if (page == Page.MAIN || key.equals("print") || key.equals("call") || key.equals("tail"))
            message = "该功能未接入，未发送指令";
    }

    private void activate() {
        switch (page) {
            case SETTINGS -> {
                switch (focus) {
                    case 0 -> open(registered ? Page.DEREGISTRATION : Page.REGISTRATION);
                    case 1 -> open(Page.BUREAUS);
                    case 2 -> open(Page.DIRECTORY);
                    case 3, 4, 8 -> adjust = focus;
                    case 5 -> open(Page.TAIL_ID);
                    case 6 -> open(Page.PASSWORD);
                    case 7 -> open(Page.SIGNAL);
                    case 9 -> open(Page.DEPOT);
                }
            }
            case TRACTION -> register();
            case BUREAUS -> {
                bureau = focus;
                discover();
                if (bureau == 0) {
                    for (int i = 0; i < discovered.size(); i++)
                        if (discovered.get(i).id() == GsmNetwork.DEFAULT) {
                            tune(i);
                            return;
                        }
                    message = "未发现全路频道";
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
