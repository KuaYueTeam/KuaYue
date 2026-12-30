package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.client.ui.ComputerWorkspace;
import cn.kycraft.kuayue.dispatch.client.DmisStationPanel;
import cn.kycraft.kuayue.storage.VolumeFile;
import static cn.kycraft.kuayue.client.ui.DeskPaint.*;
import static cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.*;
import static cn.kycraft.kuayue.interlocking.design.StandardPorts.*;
import static cn.kycraft.kuayue.interlocking.design.StationTelemetry.*;

import static org.lwjgl.glfw.GLFW.*;

import cn.kycraft.kuayue.interlocking.signal.SignalFlash;
import cn.kycraft.kuayue.client.ui.DeskPaint;
import cn.kycraft.kuayue.client.ui.SupersampledPanel;
import cn.kycraft.kuayue.interlocking.design.CbiOperatorPackets.Op;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.dispatch.client.StationMonitorClient;

import com.lowdragmc.lowdraglib2.gui.ui.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Player;

import java.util.*;
import java.util.function.IntConsumer;

/** DS6-K5B style local operator and the read-only dispatch view of the same station. */
final class CbiOperatorScreen {
    static final int PREFIX_ARM_TICKS = 200;
    private static final int PINK = 0xffff80ce, DIM = 0xff767b84, CYAN = 0xff00ffff;
    private static final int CLEAR = 0xff165aff, STOP = 0xffff3333, NORMAL = 0xff00ff00;
    private static final List<String> LABELS = List.of("信号机", "道岔", "区段");
    private final Player player;
    private final boolean monitor;
    private final Runnable back;
    private String backCaption;
    private final DeskPaint p;
    private final DmisStationPanel dmis;

    private void updateReports(CompoundTag view) {
        var current = page();
        dmis.update(current == null ? null : current.diagram(), current == null ? "" : current.title(), view);
    }

    private final UIElement root;
    private final List<Host> hosts = new ArrayList<>();
    private boolean listingScreens;
    private String screenFolder = "";
    private int awaitingScroll;
    private final Map<StandardPortId, Integer> indexes = new LinkedHashMap<>();
    private final Set<StandardPortId> available = new HashSet<>();
    private final Map<StandardPortId, String> deviceNames = new HashMap<>();
    private UUID namesHost;
    private final Set<Integer> latched = new HashSet<>();
    private final Set<String> occupiedWhileLocked = new HashSet<>();
    private final Set<String> labels = new HashSet<>(LABELS);
    private final List<String> issues = new ArrayList<>();
    private CbiScreenLayout layout;
    private StationTelemetrySnapshot data = CbiOperatorPackets.readTelemetry(null);
    private CompoundTag last;
    private long tick, received = -100, revision, expiry, flashUntil, statusIndex;
    private int missing;
    private String hostName = "", file = "", status = "", alarm = "", hover = "";
    private boolean linked, dragging;
    private double zoom = 1, panX, panY, factor, x0, y0;
    private int dragX, dragY, w, h, top, bottom, pageIndex, blockOffset, zoneOffset;
    private DeskPaint.Frame frame;
    private SignalWidget hoveredSignal;
    private StandardPortId flashed;
    private Armed armed;
    private Popup popup;
    private int scroll;
    private String question;
    private Long confirm;
    private String digits = "";
    private List<String> sealRows = List.of();
    private boolean submitting;

    private record Host(UUID id, String name) {}

    private record Armed(StandardPortId port, String caption, Boolean lock) {}

    private record Popup(String kind, String title, List<String> rows, IntConsumer select) {}

    private boolean embedded, showNumbers = true, showCodes, remoteDesk;
    private String codeTip = "";

    private CbiOperatorScreen(Player player, boolean monitor, Runnable back) {
        this(player, monitor, back, null);
    }

    static StationMonitorClient.Surface embedded(Player player, DeskPaint paint) {
        var screen = new CbiOperatorScreen(player, true, () -> {}, paint);
        return new StationMonitorClient.Surface() {
            public boolean ready() { return screen.layout != null; }

            public void presentation(CompoundTag view, boolean restore) {
                screen.presentation(view, restore);
            }

            public void tick() {
                screen.update();
            }

            public boolean draw(int width, int height, int first, int end) {
                screen.w = width;
                screen.h = height;
                screen.top = first;
                screen.bottom = end;
                if (width > 8 && end > first) paint.fill(4, first, width - 8, end - first, BLACK);
                screen.codeTip = "";
                if (screen.page() != null) screen.station(screen.page());
                if (!screen.codeTip.isEmpty() && !screen.dmis.modal() && width >= 8 && end - first >= 22) {
                    int n = paint.width(screen.codeTip) + 12;
                    int left = Math.clamp(paint.mx + 13, 3, Math.max(3, width - n - 3));
                    int y = Math.clamp(paint.my + 17, first, Math.max(first, end - 22));
                    paint.fill(left, y, n, 21, 0xffffffd8);
                    paint.box(left, y, n, 21, BLACK);
                    paint.text(screen.codeTip, left + 6, y + 4);
                }
                if (screen.online()) screen.dmis.draw(width, height);
                return screen.online();
            }

            public boolean key(int code) {
                if (!screen.dmis.modal()) return false;
                screen.dmis.key(code);
                return true;
            }

            public boolean character(int code) {
                if (!screen.dmis.modal()) return false;
                screen.dmis.type(code);
                return true;
            }

            public void wheel(int n) {
                if (screen.dmis.modal()) screen.dmis.scroll(n);
                else screen.zoom(n < 0 ? 1.2 : 1 / 1.2, paint.mx, paint.my);
            }

            public void labels() {
                if (screen.labels.isEmpty()) screen.labels.addAll(LABELS);
                else screen.labels.clear();
            }

            public void numbers() {
                screen.showNumbers = !screen.showNumbers;
            }

            public void codes() {
                screen.showCodes = !screen.showCodes;
            }

            public void pan(int dx, int dy) {
                screen.panX += dx;
                screen.panY += dy;
            }

            public void resetView() {
                screen.reset();
            }

            public String status() {
                return screen.alarm != null && !screen.alarm.isBlank()
                        ? screen.alarm
                        : screen.status;
            }

            public boolean alarm() {
                return screen.alarm != null && !screen.alarm.isBlank();
            }
        };
    }

    private CbiOperatorScreen(Player player, boolean monitor, Runnable back, DeskPaint shared) {
        this.player = player;
        this.monitor = monitor;
        if (monitor) labels.remove("道岔");
        this.back = back;
        embedded = shared != null;
        p = embedded ? shared : new DeskPaint(monitor ? "dmis" : "cbi");
        dmis =
                monitor
                        ? new DmisStationPanel(p, arg -> send(Op.REPORT_TRAIN, arg, "", false))
                        : null;
        root = new SupersampledPanel(monitor ? "dmis_station" : "cbi").setFocusable(true);
        root.setId(monitor ? "dmis_station" : "cbi_operator");
        root.layout(l -> l.widthPercent(100).heightPercent(100));
        root.style(
                s ->
                        s.backgroundTexture(
                                (g, mx, my, x, y, width, height, partial) ->
                                        draw(g, (int) width, (int) height)));
        root.addEventListener(UIEvents.TICK, e -> update());
        root.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    pointer(e);
                    p.down = true;
                    if (e.button == 1) {
                        if (popup != null || dmis == null || !dmis.rightClick()) cancel(false);
                    } else if (e.button == 0 && !p.click(p.mx, p.my)) {
                        if (popup != null) popup = null;
                        else if (confirm == null
                                && (dmis == null || !dmis.modal())
                                && p.my > top
                                && p.my < bottom) {
                            dragging = true;
                            dragX = p.mx;
                            dragY = p.my;
                        }
                    }
                    e.stopPropagation();
                });
        root.addEventListener(UIEvents.MOUSE_UP, e -> dragging = p.down = false);
        root.addEventListener(
                UIEvents.MOUSE_MOVE,
                e -> {
                    pointer(e);
                    if (dragging) {
                        panX += p.mx - dragX;
                        panY += p.my - dragY;
                        dragX = p.mx;
                        dragY = p.my;
                    }
                });
        root.addEventListener(
                UIEvents.MOUSE_WHEEL,
                e -> {
                    pointer(e);
                    int dir = e.deltaY > 0 ? -1 : 1;
                    if (dmis != null && dmis.modal()) dmis.scroll(dir);
                    else if (popup != null) scroll += dir * 3;
                    else if (confirm == null) zoom(dir < 0 ? 1.2 : 1 / 1.2, p.mx, p.my);
                    e.stopPropagation();
                });
        if (dmis != null)
            root.addEventListener(
                    UIEvents.CHAR_TYPED,
                    e -> {
                        if (dmis.modal()) {
                            dmis.type(e.codePoint);
                            e.stopImmediatePropagation();
                        }
                    },
                    true);
        root.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (dmis != null && dmis.modal()) dmis.key(e.keyCode);
                    else if (e.keyCode == GLFW_KEY_ESCAPE) cancel(true);
                    else if (confirm != null) {
                        if (e.keyCode >= GLFW_KEY_0 && e.keyCode <= GLFW_KEY_9) digit(e.keyCode - GLFW_KEY_0);
                        if (e.keyCode >= GLFW_KEY_KP_0 && e.keyCode <= GLFW_KEY_KP_9) digit(e.keyCode - GLFW_KEY_KP_0);
                        if (e.keyCode == GLFW_KEY_BACKSPACE) eraseDigit();
                        if (e.keyCode == GLFW_KEY_ENTER || e.keyCode == GLFW_KEY_KP_ENTER) submitSeal();
                    } else if (popup == null) {
                        if (e.keyCode == GLFW_KEY_F6) labelMenu();
                        if (e.keyCode == GLFW_KEY_HOME) reset();
                        if (e.keyCode == GLFW_KEY_PAGE_UP) changePage(pageIndex - 1);
                        if (e.keyCode == GLFW_KEY_PAGE_DOWN) changePage(pageIndex + 1);
                    }
                    e.stopImmediatePropagation();
                },
                true);
        // LDLib prepends listeners, including the keyboard shortcuts consumed above.
        if (!embedded) cn.kycraft.kuayue.spi.ui.SharedPanel.bind(player, root,
                () -> last != null, () -> {
                    var view = new CompoundTag();
                    presentation(view, false);
                    return view;
                }, view -> presentation(view, true));
    }

    static ModularUI build(Player player) {
        var panel = new CbiOperatorScreen(player, false, player::closeContainer);
        var ui =
                new ComputerWorkspace(UI.of(panel.root, List.of(), size -> size), player)
                        .shouldCloseOnEsc(false)
                        .shouldCloseOnKeyInventory(false);
        ui.setAllowDebugMode(false);
        return ui;
    }

    static UIElement monitor(Player player, StationMonitorClient.Back back) {
        var screen = new CbiOperatorScreen(player, true, back.action());
        screen.backCaption = back.caption();
        return screen.root;
    }

    private void presentation(CompoundTag v, boolean restore) {
        if (!embedded && !restore) {
            String kind = popup != null ? popup.kind() : listingScreens ? "files" : "";
            v.putString("station.popup", kind);
            v.putString("station.folder", kind.equals("files") ? screenFolder : "");
            v.putInt("station.scroll", listingScreens ? awaitingScroll : scroll);
        }
        // Label controls remain available while waiting for a station drawing.
        for (var label : LABELS) {
            String key = "station.label." + label;
            if (!restore) v.putBoolean(key, labels.contains(label));
            else if (v.contains(key)) {
                if (v.getBoolean(key)) labels.add(label);
                else labels.remove(label);
            }
        }
        if (layout == null) {
            if (!embedded && restore) restorePopup(v);
            return;
        }
        if (!restore) {
            v.putDouble("station.zoom", zoom);
            v.putDouble("station.panX", panX);
            v.putDouble("station.panY", panY);
            v.putInt("station.zoneOffset", zoneOffset);
            v.putInt("station.blockOffset", blockOffset);
            v.putBoolean("station.showNumbers", showNumbers);
            v.putBoolean("station.showCodes", showCodes);
            v.putInt("station.page", pageIndex);
        } else {
            int index = v.getInt("station.page");
            if (index != pageIndex && index >= 0 && index < layout.pages().size()) changePage(index);
            zoom = Math.clamp(v.getDouble("station.zoom"), .6, 5.);
            panX = Math.clamp(v.getDouble("station.panX"), -100000, 100000);
            panY = Math.clamp(v.getDouble("station.panY"), -100000, 100000);
            zoneOffset = Math.clamp(v.getInt("station.zoneOffset"), 0, 65535);
            blockOffset = Math.clamp(v.getInt("station.blockOffset"), 0, 65535);
            showNumbers = v.getBoolean("station.showNumbers");
            showCodes = v.getBoolean("station.showCodes");
        }
        if (!embedded && restore) restorePopup(v);
        if (dmis != null) dmis.presentation(v, restore);
    }

    private void pointer(UIEvent event) {
        if (frame == null) return;
        var mon = frame.monitor();
        p.mx = (int) ((event.x - mon.x()) / mon.scale());
        p.my = (int) ((event.y - mon.y()) / mon.scale());
    }

    private void send(Op op, String key, String other, boolean flag) {
        if (monitor && op.query() == null) return;
        CbiOperatorPackets.send(player.containerMenu.containerId, op, revision, key, other, flag);
    }

    private void update() {
        if (!embedded && !root.isFocused()) root.focus();
        tick++;
        if (tick == 1) CbiOperatorMenu.VIEW.clear();
        var tag = CbiOperatorMenu.VIEW.get(CbiOperatorMenu.VIEW_ID);
        if (tag != null && tag != last) {
            last = tag;
            received = tick;
            apply(tag);
        }
        if (tick == 1 || tick % 5 == 0) send(Op.REFRESH, listingScreens ? "screens" : "", "", false);
        if (!online()) {
            if (dmis != null) dmis.close();
            occupiedWhileLocked.clear();
            armed = null;
            confirm = null;
        } else if (armed != null && tick >= expiry) {
            armed = null;
            status = "预选已超时";
        }
    }

    private boolean online() {
        return linked && data.online() && tick - received < 30;
    }

    private boolean readOnly() {
        return monitor || layout == null || layout.readOnly();
    }

    private String buttonLabel(ButtonWidget button) {
        var port = button.port();
        String name = deviceNames.get(port);
        if (name == null) return button.label();
        return name + (port.role() == Role.SINGLE_LOCK ? " 单锁" : " " + port.role().name());
    }

    private void apply(CompoundTag tag) {
        data = CbiOperatorPackets.readTelemetry(tag.getCompound("Telemetry"));
        long next = tag.getLong("Revision");
        if (next != revision) {
            occupiedWhileLocked.clear();
            // Station drawings can rename surveyed turnouts and track circuits. Resolve labels by
            // local identity and keep them, without live indications, during a cable outage.
            UUID host = tag.hasUUID("SelectedHost") ? tag.getUUID("SelectedHost") : null;
            if (!Objects.equals(host, namesHost) || tag.getBoolean("HostOnline"))
                deviceNames.clear();
            namesHost = host;
            for (var pt : data.points()) {
                if (pt.name().isBlank()) continue;
                String number = CbiTrackDiagram.number(pt.name());
                deviceNames.put(new PointPort(pt.area(), pt.forkId(), Role.CA), number);
                deviceNames.put(new PointPort(pt.area(), pt.forkId(), Role.SINGLE_LOCK), number);
            }
            for (var sec : data.sections()) {
                if (!sec.name().isBlank())
                    deviceNames.put(
                            new SectionPort(sec.area(), sec.sectionId(), Role.SGA), sec.name());
            }
            armed = null;
            flashed = null;
            confirm = null;
            popup = null;
            indexes.clear();
            available.clear();
            issues.clear();
            missing = 0;
            status = "";
            var prior = file;
            file = tag.getString("SelectedScreen");
            layout =
                    tag.contains("ScreenLayout")
                            ? CbiScreenCodec.decodeNbt(tag.getCompound("ScreenLayout"))
                            : null;
            if (layout != null) {
                var bindings =
                        CbiOperatorPackets.readPortBindings(
                                tag.getList("AvailablePorts", Tag.TAG_COMPOUND));
                for (var port : layout.controlPorts()) {
                    indexes.put(port, indexes.size());
                    if (!monitor && PortBindingDescriptor.resolve(bindings, port).matched())
                        available.add(port);
                }
                if (!monitor)
                    for (var page : layout.pages()) {
                        for (var button : page.buttons()) {
                            if (!button.visible() || available.contains(button.port())) continue;
                            // The survey alone cannot imply auxiliary buttons or an installed shunt
                            // route.
                            boolean optional =
                                    switch (button.port().role()) {
                                        case JCA, DSA, TCA, TGA, GDA, ZFDA, DA, YA -> true;
                                        default -> false;
                                    };
                            if (!optional) missing++;
                            issues.add(
                                    page.title()
                                            + "    "
                                            + buttonLabel(button)
                                            + (optional ? "    未配置或未接通" : "    未接通或端口不匹配"));
                        }
                    }
            }
            if (!file.equals(prior) || page() == null || file.equals("测绘临时图")) changePage(0);
            revision = next;
            p.clearHits();
        }
        latched.clear();
        for (int idx : tag.getIntArray("Latched")) latched.add(idx);
        remoteDesk = tag.getBoolean("ReadOnlyRemote");
        hosts.clear();
        hostName = "";
        for (var el : tag.getList("Hosts", Tag.TAG_COMPOUND)) {
            var h = (CompoundTag) el;
            UUID id = h.getUUID("Id");
            String name = h.getString("Name");
            String label = name + "  [" + id.toString().substring(28) + "]";
            hosts.add(new Host(id, (h.getBoolean("Online") ? "在线   " : "离线   ") + label));
            if (tag.hasUUID("SelectedHost") && id.equals(tag.getUUID("SelectedHost")))
                hostName = name;
        }
        if (listingScreens && tag.contains("ScreenFiles")) {
            listingScreens = false;
            chooseScreen(tag.getList("ScreenFiles", Tag.TAG_STRING).stream().map(Tag::getAsString).toList(),
                    tag.getString("DirectoryError"));
        }
        linked = tag.getBoolean("HostOnline");
        if (!monitor) {
            var locked = new HashSet<String>();
            for (var row : data.sections()) {
                if (!row.online()
                        || row.valid() != Value.ON
                        || row.locked() != Value.ON
                        || row.occupied() == Value.UNKNOWN) continue;
                locked.add(row.sectionId());
                if (row.occupied() == Value.ON) occupiedWhileLocked.add(row.sectionId());
            }
            occupiedWhileLocked.retainAll(locked);
        }
        String msg = tag.getString("Status");
        if (statusIndex != tag.getLong("StatusIndex")) {
            statusIndex = tag.getLong("StatusIndex");
            status = msg;
        }
        var request = tag.getLong("SealRequest");
        if (request == 0) confirm = null;
        else if (!Objects.equals(confirm, request)) {
            confirm = request;
            question = tag.getString("SealLabel");
            digits = "";
            submitting = false;
            popup = null;
        }
        sealRows = tag.getList("SealCounts", Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
        alarm = tag.getBoolean("StatusError") ? msg : "";
        if (confirm != null && !alarm.isEmpty() && submitting) {
            digits = "";
            submitting = false;
        }
        if (dmis != null) updateReports(tag);
    }

    private ScreenPage page() {
        return layout == null || pageIndex >= layout.pages().size()
                ? null
                : layout.pages().get(pageIndex);
    }

    private void changePage(int i) {
        pageIndex =
                layout == null || layout.pages().isEmpty()
                        ? 0
                        : Math.floorMod(i, layout.pages().size());
        blockOffset = zoneOffset = 0;
        if (dmis != null && last != null) {
            dmis.close();
            updateReports(last);
        }
        armed = null;
        flashed = null;
        reset();
    }

    private void reset() {
        zoom = 1;
        panX = panY = 0;
    }

    private void zoom(double by, int x, int y) {
        double next = Math.clamp(zoom * by, .6, 5.);
        panX = (x - w / 2. - panX) * (1 - next / zoom) + panX;
        panY = (y - (top + bottom) / 2. - panY) * (1 - next / zoom) + panY;
        zoom = next;
    }

    private void cancel(boolean close) {
        listingScreens = false;
        if (confirm != null) {
            send(Op.SEAL_CANCEL, confirm.toString(), "", false);
            confirm = null;
        }
        else if (popup != null) popup = null;
        else if (armed != null) armed = null;
        else if (close) back.run();
    }

    // Rebuild choices from the receiving desk's own data. Only a click executes a row.
    private void restorePopup(CompoundTag view) {
        if (confirm != null || submitting) return;
        String kind = view.getString("station.popup");
        String folder = view.getString("station.folder");
        int offset = Math.clamp(view.getInt("station.scroll"), 0, 100000);
        if (popup != null && popup.kind().equals(kind) && (!kind.equals("files") || folder.equals(screenFolder))) {
            scroll = offset;
            return;
        }
        if (kind.equals("files") && !monitor) {
            if (!listingScreens || !screenFolder.equals(folder)) {
                screenFolder = folder;
                listingScreens = true;
                popup = null;
                send(Op.REFRESH, "screens", "", false);
            }
            awaitingScroll = offset;
            return;
        }
        listingScreens = false;
        popup = null;
        switch (kind) {
            case "labels" -> labelMenu();
            case "hosts" -> selectHost();
            case "pages" -> { if (page() != null) selectPage(); }
            case "operations" -> { if (!monitor && page() != null) operationList(); }
            case "issues" -> { if (!monitor) showIssues(); }
            case "seals" -> { if (!monitor) showSeals(); }
        }
        scroll = offset;
    }

    private void choose(String kind, String title, List<String> values, IntConsumer action) {
        armed = null;
        scroll = 0;
        popup = new Popup(kind, title, List.copyOf(values), action);
    }

    private void showIssues() { choose("issues", "未接通的端口", issues, i -> {}); }
    private void showSeals() { choose("seals", "铅封按钮计数登记表", sealRows, i -> {}); }
    private void selectPage() {
        choose("pages", "选择站场图幅", layout.pages().stream().map(ScreenPage::title).toList(), this::changePage);
    }

    private void labelMenu() {
        choose(
                "labels", "文字显示控制",
                LABELS.stream().map(s -> (labels.contains(s) ? "√    " : "      ") + s).toList(),
                i -> {
                    if (!labels.remove(LABELS.get(i))) labels.add(LABELS.get(i));
                });
    }

    private void stepStation(int direction) {
        if (!remoteDesk) {
            changePage(pageIndex + direction);
            return;
        }
        if (hosts.isEmpty()) return;
        int i = 0;
        for (int j = 0; j < hosts.size(); j++) if (hosts.get(j).id().equals(namesHost)) i = j;
        send(
                Op.SELECT_HOST,
                hosts.get(Math.floorMod(i + direction, hosts.size())).id().toString(),
                "",
                false);
    }

    private void selectHost() {
        var list = List.copyOf(hosts);
        choose(
                "hosts", "选择线缆连接的设备",
                list.stream().map(Host::name).toList(),
                i -> send(Op.SELECT_HOST, list.get(i).id().toString(), "", false));
    }

    private void selectFile() {
        screenFolder = "";
        awaitingScroll = 0;
        listingScreens = true;
        send(Op.REFRESH, "screens", "", false);
    }

    private void chooseScreen(List<String> index, String error) {
        var folders = DiskPicker.directories(index, false);
        var current = folders.stream().filter(folder -> folder.token().equals(screenFolder)).findFirst();
        if (current.isPresent()) screenFiles(index, current.get());
        else {
            screenFolder = "";
            choose("files", error.isEmpty() ? "打开操表画面 · 选择文件夹" : error + " · 选择其他文件夹",
                    folders.stream().map(VolumeFile::label).toList(), i -> screenFiles(index, folders.get(i)));
        }
        scroll = awaitingScroll;
    }

    private void screenFiles(List<String> index, VolumeFile folder) {
        screenFolder = folder.token();
        var items = DiskPicker.files(index, folder);
        choose("files", folder.label(), items.stream().map(f -> VolumeFile.leaf(f.path())).toList(),
                j -> send(Op.LOAD_SCREEN, items.get(j).token(), "", false));
    }

    private void draw(GuiGraphics g, int width, int height) {
        frame = DeskPaint.frame(width, height);
        var mon = frame.monitor();
        mon.draw(g);
        w = frame.width();
        h = frame.height();
        g.pose().pushPose();
        g.pose().translate(mon.x(), mon.y(), 0);
        g.pose().scale(mon.scale(), mon.scale(), 1);
        p.begin(g);
        p.clip(0, 0, w, h);
        try {
            hover = "";
            hoveredSignal = null;
            p.fill(0, 0, w, h, BLACK);
            toolbar();
            top = monitor || readOnly() ? 90 : 159;
            bottom = h - 116;
            if (page() == null) empty();
            else {
                if (!readOnly()) functions(page());
                station(page());
                blocks(page());
            }
            footer();
            if (dmis != null && online()) dmis.draw(w, h);
            if (hoveredSignal != null && popup == null && confirm == null)
                lensDetail(hoveredSignal);
            if (popup != null || confirm != null) dialog();
        } finally {
            p.unclip();
            g.pose().popPose();
        }
    }

    private void toolbar() {
        p.bevel(0, 0, w, 57, false);
        p.fill(3, 3, w - 6, 21, NAVY);
        p.icon(6, 5, 16);
        p.text(monitor ? "DMIS  调监表示    |    实站监视" : "计算机联锁   ·   控显机", 28, 7, WHITE);
        p.center(hostName.isEmpty() ? "未选择设备" : hostName, 284, 3, w - 500, 21, WHITE);
        p.text(monitor ? "只读调监" : readOnly() ? "只读复示" : "本站操作", w - 103, 7, WHITE);
        p.captionButton(w - 22, 6, 2, back);
        lamp(15, 40, linked && tick - received < 30 ? GREEN : STOP);
        p.text("通信", 25, 34);
        lamp(79, 40, online() ? GREEN : STOP);
        p.text("联锁", 89, 34);
        lamp(143, 40, page() == null ? STOP : GREEN);
        p.text("画面", 153, 34);
        p.button("设备", 202, 28, 56, 24, this::selectHost);
        p.button(
                file.isBlank() ? "打开画面" : file,
                261,
                28,
                155,
                24,
                remoteDesk ? null : this::selectFile);
        p.button(
                "测绘临时图",
                419,
                28,
                90,
                24,
                remoteDesk ? null : () -> send(Op.GENERATE_TEMP_SCREEN, "", "", false));
        p.button("上一站", 522, 28, 62, 24, () -> stepStation(-1));
        p.button("下一站", 586, 28, 62, 24, () -> stepStation(1));
        p.button("文字 F6", 650, 28, 68, 24, this::labelMenu);
        p.button("放大", 720, 28, 49, 24, () -> zoom(1.25, w / 2, (top + bottom) / 2));
        p.button("缩小", 771, 28, 49, 24, () -> zoom(.8, w / 2, (top + bottom) / 2));
        p.button("还原", 822, 28, 49, 24, this::reset);
        if (monitor) {
            p.button(backCaption, w - 169, 28, 160, 24, back);
            if (online()) dmis.toolbar(w);
        } else {
            p.button(
                    "端口 " + (online() ? issues.size() : "—"),
                    w - 180,
                    28,
                    88,
                    24,
                    this::showIssues);
            p.button("破封记录", w - 164, 59, 85, 24,
                    this::showSeals);
            p.button("操作表", w - 89, 28, 80, 24, page() == null ? null : this::operationList);
        }
        if (page() != null) {
            p.center(page().title(), 0, 62, w, 23, WHITE);
            p.hit(
                    w / 2 - 115,
                    60,
                    230,
                    24,
                    this::selectPage);
            p.text("图幅  " + (pageIndex + 1) + " / " + layout.pages().size(), 11, 65, CYAN);
            p.text(Math.round(zoom * 100) + "%", w - 64, 65, CYAN);
        }
    }

    private void empty() {
        int y = h / 2 - 82;
        p.center(monitor ? "DMIS  实站调监" : "计算机联锁控显", 0, y, w, 28, WHITE);
        p.center(
                hosts.isEmpty() ? "用信号线连接电脑与 6502 接口柜或 CBI 联锁机" : "选择联锁设备，打开本站测绘图生成的操表画面",
                0,
                y + 38,
                w,
                24,
                CYAN);
        int x = w / 2 - 206;
        p.button("选择设备", x, y + 88, 130, 28, this::selectHost);
        p.button("打开画面", x + 141, y + 88, 130, 28, remoteDesk ? null : this::selectFile);
        p.button(
                "从测绘图生成",
                x + 282,
                y + 88,
                130,
                28,
                remoteDesk ? null : () -> send(Op.GENERATE_TEMP_SCREEN, "", "", false));
    }

    private void functions(ScreenPage page) {
        var groups = new LinkedHashMap<ZonePort, List<ButtonWidget>>();
        for (var button : page.buttons()) {
            if (button.visible() && button.port() instanceof ZonePort z)
                groups.computeIfAbsent(z.withRole(Role.ZRA), key -> new ArrayList<>()).add(button);
        }
        var zones = new ArrayList<>(groups.values());
        zones.sort(
                Comparator.comparingDouble(
                        group -> {
                            var z = (ZonePort) group.getFirst().port();
                            return page.points().stream()
                                    .filter(pt -> z.forkIds().contains(pt.forkId()))
                                    .mapToDouble(PointWidget::x)
                                    .average()
                                    .orElse(group.getFirst().x());
                        }));
        if (zones.size() > 2) {
            p.button(
                    "换岔区",
                    w / 2 - 38,
                    118,
                    76,
                    24,
                    () -> zoneOffset = (zoneOffset + 2) % zones.size());
        }
        for (int i = 0; i < Math.min(2, zones.size()); i++) {
            var group = zones.get((zoneOffset + i) % zones.size());
            int left = i == 0 ? 14 : w / 2 + 53;
            int width = w / 2 - 67;
            var first = group.getFirst();
            String name = first.label().replace(" " + first.port().role().name(), "");
            if (online()) {
                var indication = data.zone((ZonePort) first.port()).orElse(null);
                if (indication != null && indication.online()) {
                    if (indication.timer3m() == Value.ON) name += "  3 分";
                    if (indication.timer30s() == Value.ON) name += "  30 秒";
                    if (indication.alarm() == Value.ON) name += "  报警";
                }
            }
            p.text(name, left, 80, CYAN, width);
            int col = 0, cell = width / 7;
            for (var button : group) {
                int x = left + (col % 7) * cell, y = 98 + col / 7 * 27;
                var port = button.port();
                String title = title(port.role());
                String caption = name + " " + title;
                boolean pending =
                        armed != null && armed.lock() == null && port.equals(armed.port());
                boolean held = pending || isLatched(port);
                function(
                        x,
                        y,
                        cell - 3,
                        countdown(title, pending),
                        held,
                        enabled(port),
                        PortBindingDescriptor.isSealConfirmPort(port) || port.role() == Role.QJA,
                        () -> operate(port, caption));
                col++;
            }
            var z = (ZonePort) first.port();
            if (!z.forkIds().isEmpty())
                for (boolean lock : new boolean[] {true, false}) {
                    String label = lock ? "单锁" : "单解";
                    String caption = name + " " + label;
                    boolean held =
                            armed != null
                                    && Objects.equals(lock, armed.lock())
                                    && z.equals(armed.port());
                    boolean fitted =
                            page.points().stream()
                                    .anyMatch(
                                            pt ->
                                                    z.forkIds().contains(pt.forkId())
                                                            && enabled(pt.lockPort()));
                    function(
                            left + (col % 7) * cell,
                            98 + col / 7 * 27,
                            cell - 3,
                            countdown(label, held),
                            held,
                            fitted,
                            false,
                            () -> arm(new Armed(z, caption, lock)));
                    col++;
                }
        }
    }

    private void function(
            int x,
            int y,
            int width,
            String name,
            boolean held,
            boolean enabled,
            boolean sealed,
            Runnable action) {
        p.bevel(x, y, width, 24, held);
        if (held) p.fill(x + 2, y + 2, width - 4, 20, YELLOW);
        p.center(name, x, y, width, 24, !enabled ? GRAY : sealed ? 0xffb00000 : BLACK);
        if (enabled) p.hit(x, y, width, 24, action);
    }

    private String countdown(String title, boolean selected) {
        return !selected ? title : title + " " + ((expiry - tick + 19) / 20);
    }

    private static String title(Role role) {
        return switch (role) {
            case ZQA -> "取消";
            case ZRA -> "人解";
            case QJA -> "区解";
            case ZDA -> "总定";
            case ZFA -> "总反";
            case YZSA -> "引导总锁";
            case JCA -> "挤岔切铃";
            case DSA -> "断丝切铃";
            case TCA -> "道岔表示";
            case TGA -> "接通光带";
            case GDA -> "轨道停电";
            case ZFDA -> "电源切换";
            case BSA -> "闭塞";
            case FUA -> "复原";
            case SGA -> "事故";
            case FLA -> "复零";
            case YGA -> "预告";
            case YGFA -> "允许改方";
            case ZFZA -> "总辅助";
            case JFA -> "接车辅助";
            case FFA -> "发车辅助";
            default -> role.name();
        };
    }

    private boolean isLatched(StandardPortId port) {
        return online() && latched.contains(indexes.get(port));
    }

    private boolean enabled(StandardPortId port) {
        return online() && !readOnly() && available.contains(port);
    }

    private void arm(Armed selection) {
        armed = selection.equals(armed) ? null : selection;
        expiry = tick + PREFIX_ARM_TICKS;
    }

    private void operate(StandardPortId port, String label) {
        if (!enabled(port)) {
            status = "按钮不可用  " + label;
            return;
        }
        if (isPrefixRole(port.role())) {
            arm(new Armed(port, label, null));
            return;
        }
        var prefix = armed;
        armed = null;
        if (prefix != null && prefix.lock() != null) {
            if (!(port instanceof PointPort pt)
                    || !(prefix.port() instanceof ZonePort zone)
                    || !zone.forkIds().contains(pt.forkId())) {
                status = "请在相应岔区点选道岔";
                return;
            }
            var lock = new PointPort(pt.area(), pt.forkId(), Role.SINGLE_LOCK);
            if (enabled(lock) && zone.area().equals(pt.area()))
                send(Op.LATCH, key(lock), "", prefix.lock());
            else status = "该道岔无单锁接点";
            return;
        }
        if (prefix != null && !validPair(prefix.port(), port)) {
            status = "预选功能与目标不符，操作已取消";
            return;
        }
        if (port.role().maintained()) {
            send(Op.LATCH, key(port), "", !isLatched(port));
            return;
        }
        if (port instanceof PointPort && prefix == null) {
            status = "请先按总定或总反，10 秒内点道岔号或岔心";
            return;
        }
        if (port instanceof SectionPort && port.role() == Role.SGA && prefix == null) {
            status = "区段故障解锁请先选区解，再点区段名";
            return;
        }
        flashed = port;
        flashUntil = tick + 16;
        if (prefix == null) send(Op.PRESS, key(port), "", false);
        else send(Op.COMBO, key(prefix.port()), key(port), false);
    }

    private String key(StandardPortId port) {
        return Integer.toString(indexes.get(port));
    }

    private void operationList() {
        var buttons = page().buttons().stream().filter(ButtonWidget::visible).toList();
        choose(
                "operations", "操作表    " + page().title(),
                buttons.stream()
                        .map(
                                b ->
                                        (enabled(b.port())
                                                        ? (isLatched(b.port()) ? "保持  " : "可用  ")
                                                        : "停用  ")
                                                + buttonLabel(b))
                        .toList(),
                i -> operate(buttons.get(i).port(), buttonLabel(buttons.get(i))));
    }

    private int x(double x) {
        return (int) Math.round(x0 + factor * x);
    }

    private int y(double y) {
        return (int) Math.round(y0 + factor * y);
    }

    private boolean inside(int x, int y) {
        return x >= 0 && x < w && y > top + 6 && y < bottom - 6;
    }

    private void station(ScreenPage page) {
        boolean survey = "survey".equals(layout.metadata().get("source"));
        double height = survey ? page.canvasHeight() * .78 : page.canvasHeight();
        factor = zoom * Math.min((w - 10.) / page.canvasWidth(), (bottom - top - 16.) / height);
        x0 = w / 2. + panX - factor * page.canvasWidth() / 2;
        y0 = (top + bottom) / 2. + panY - factor * height / 2;
        p.clip(0, top, w, bottom - top);
        try {
            var points = new HashMap<String, PointSnapshot>();
            if (online()) for (var pt : data.points()) points.put(pt.forkId(), pt);
            var labelSpans = new LinkedHashMap<String, SectionWidget>();
            var below = new HashSet<String>();
            var legacyPoints = new HashSet<Point2D>();
            for (var pt : page.points()) legacyPoints.add(new Point2D(pt.x(), pt.y()));
            for (var sec : page.sections()) {
                if (!sec.visible() || sec.polyline().size() < 2) continue;
                var row =
                        data.section(sec.sectionId())
                                .filter(s -> s.area().equals(sec.area()))
                                .orElse(null);
                var line = sec.polyline();
                var a = line.getFirst();
                var b = line.getLast();
                boolean start =
                        sec.start() == null
                                ? !legacyPoints.contains(a)
                                : CbiTrackDiagram.connected(sec.start(), sec.area(), points);
                boolean end =
                        sec.end() == null
                                ? !legacyPoints.contains(b)
                                : CbiTrackDiagram.connected(sec.end(), sec.area(), points);
                int color = sectionColor(row);
                if (!(start && end) && (color == WHITE || color == NORMAL))
                    color = monitor ? TEAL : CLEAR;
                double firstGap = gap(sec.start(), start), lastGap = gap(sec.end(), end);
                if (sec.start() != null && line.get(1).y() < a.y())
                    below.addAll(sec.start().reverse().keySet());
                if (sec.end() != null && line.get(line.size() - 2).y() < b.y())
                    below.addAll(sec.end().reverse().keySet());
                band(line, firstGap, lastGap, color);
                if (showCodes
                        && online()
                        && row != null
                        && row.online()
                        && p.my >= top
                        && p.my < bottom) {
                    for (int k = 1; k < line.size(); k++) {
                        var u = line.get(k - 1);
                        var v = line.get(k);
                        double ax = x(u.x()), ay = y(u.y()), dx = x(v.x()) - ax, dy = y(v.y()) - ay;
                        double f =
                                Math.clamp(
                                        ((p.mx - ax) * dx + (p.my - ay) * dy)
                                                / Math.max(1, dx * dx + dy * dy),
                                        0,
                                        1);
                        if (Math.hypot(p.mx - ax - f * dx, p.my - ay - f * dy) <= 5)
                            codeTip =
                                    sec.label()
                                            + "  占用 "
                                            + bit(row.occupied())
                                            + "  锁闭 "
                                            + bit(row.locked())
                                            + "  有效 "
                                            + bit(row.valid());
                    }
                }
                if (sec.start() != null && sec.start().joint()) joint(a, line.get(1));
                if (sec.end() != null && sec.end().joint()) joint(b, line.get(line.size() - 2));
                labelSpans.merge(sec.sectionId(), sec, (l, r) -> length(l) > length(r) ? l : r);
            }
            for (var sec : labelSpans.values()) {
                if (monitor
                        && page.diagram() != null
                        && page.diagram().windows().stream()
                                .anyMatch(win -> win.tracks().contains(sec.sectionId()))) continue;
                var via = new SectionPort(sec.area(), sec.sectionId(), Role.BA);
                boolean showLabel = labels.contains("区段") || armed != null && armed.port().role() == Role.QJA;
                if (!showLabel && !enabled(via)) continue;
                var line = sec.polyline();
                int longest = 1;
                for (int k = 2; k < line.size(); k++) {
                    if (distance(line, k) > distance(line, longest)) longest = k;
                }
                var a = line.get(longest - 1);
                var b = line.get(longest);
                String name = deviceNames.getOrDefault(sec.sgaPort(), sec.label());
                int width = Math.min(88, p.width(name) + 4);
                boolean sloping = Math.abs(b.y() - a.y()) > 2;
                int tx = x((a.x() + b.x()) / 2), ty = y((a.y() + b.y()) / 2);
                if (sloping) tx += (b.x() > a.x() ? -1 : 1) * (width / 2 + 11);
                ty += sloping ? -7 : monitor ? -21 : 7;
                if (enabled(via)) {
                    int bx = x((a.x() + b.x()) / 2), by = y((a.y() + b.y()) / 2) - 21;
                    p.box(bx - 8, by, 16, 14, WHITE);
                    p.center("变", bx - 8, by, 16, 14, 0xff111111);
                    target(via, name + " 变通", bx - 8, by, 16, 14);
                }
                if (!showLabel) continue;
                p.center(name, tx - width / 2, ty, width, 15, WHITE);
                target(sec.sgaPort(), name + " 区段故障解锁", tx - width / 2, ty, width, 16);
            }
            for (var pt : page.points()) if (pt.visible()) point(pt, below.contains(pt.forkId()));
            for (var sig : page.signals()) if (sig.visible()) signal(sig);
            if (dmis != null && online() && showNumbers)
                dmis.windows(this::x, this::y, w, top, bottom);
        } finally {
            p.unclip();
        }
        if (!online()) p.center("通信中断    站场表示失效", 0, top + 8, w, 24, STOP);
    }

    private static double gap(TrackEnd end, boolean connected) {
        if (!connected) return 17;
        return end != null && end.joint() ? 4 : 0;
    }

    // Trim by distance along the polyline, even when a curve starts with several short chords.
    private void band(List<Point2D> line, double first, double last, int color) {
        double total = 0;
        for (int j = 1; j < line.size(); j++) {
            var a = line.get(j - 1);
            var b = line.get(j);
            total += Math.hypot(b.x() - a.x(), b.y() - a.y()) * factor;
        }
        int width = monitor ? 2 : 4;
        double at = 0;
        for (int j = 1; j < line.size(); j++) {
            var a = line.get(j - 1);
            var b = line.get(j);
            double dx = b.x() - a.x(), dy = b.y() - a.y(), len = Math.hypot(dx, dy) * factor;
            double lo = Math.max(0, first - at), hi = Math.min(len, total - last - at);
            at += len;
            if (hi <= lo) continue;
            int ax = x(a.x() + dx * lo / len), ay = y(a.y() + dy * lo / len);
            int bx = x(a.x() + dx * hi / len), by = y(a.y() + dy * hi / len);
            if (ay == by) {
                ay -= width / 2;
                by -= width / 2;
            } else if (ax == bx) {
                ax -= width / 2;
                bx -= width / 2;
            }
            p.line(ax, ay, bx, by, color, width);
        }
    }

    private void joint(Point2D a, Point2D b) {
        double dx = b.x() - a.x(), dy = b.y() - a.y();
        double len = Math.hypot(dx, dy);
        if (len == 0) return;
        int px = x(a.x()), py = y(a.y());
        int u = (int) Math.round(5 * dy / len), v = (int) Math.round(5 * dx / len);
        p.line(px - u, py + v, px + u, py - v, 0xffacacac);
    }

    private static double distance(List<Point2D> line, int idx) {
        var a = line.get(idx - 1);
        var b = line.get(idx);
        return Math.hypot(a.x() - b.x(), a.y() - b.y());
    }

    private static double length(SectionWidget sec) {
        var line = sec.polyline();
        double result = 0;
        for (int i = 1; i < line.size(); i++) result = Math.max(result, distance(line, i));
        return result;
    }

    private static String bit(Value value) {
        return value == Value.ON ? "1" : value == Value.OFF ? "0" : "?";
    }

    private int sectionColor(SectionSnapshot snap) {
        if (!online() || snap == null || !snap.online()) return DIM;
        if (snap.valid() != Value.ON || snap.occupied() != Value.OFF) return STOP;
        if (snap.locked() == Value.ON)
            return occupiedWhileLocked.contains(snap.sectionId()) ? NORMAL : WHITE;
        if (snap.locked() == Value.UNKNOWN) return DIM;
        return monitor ? TEAL : CLEAR;
    }

    private void target(StandardPortId port, String label, int x, int y, int width, int height) {
        if (!inside(x + width / 2, y) || y + height > bottom || !indexes.containsKey(port)) return;
        if (p.hover(x, y, width, height)) {
            hover = label + (readOnly() ? "" : enabled(port) ? "" : "    未接通");
            if (enabled(port)) p.box(x, y, width, height, WHITE);
        }
        if (enabled(port)) p.hit(x, y, width, height, () -> operate(port, label));
    }

    private void point(PointWidget pt, boolean below) {
        var snap = data.point(pt.forkId()).filter(a -> a.area().equals(pt.area())).orElse(null);
        int px = x(pt.x()), py = y(pt.y());
        boolean valid = online() && snap != null && snap.online();
        int color =
                !valid
                        ? DIM
                        : switch (snap.position()) {
                            case UNKNOWN -> DIM;
                            case LOST -> STOP;
                            case NORMAL -> snap.valid() == Value.ON ? NORMAL : DIM;
                            case REVERSE -> snap.valid() == Value.ON ? YELLOW : DIM;
                        };
        if (valid && snap.singleLocked() == Value.ON) {
            for (int i = 0; i < 32; i++) {
                double angle = i * Math.PI / 16;
                p.fill(
                        px + (int) Math.round(9 * Math.cos(angle)) - 1,
                        py + (int) Math.round(9 * Math.sin(angle)) - 1,
                        2,
                        2,
                        color);
            }
        }
        String name = deviceNames.getOrDefault(pt.caPort(), CbiTrackDiagram.number(pt.label()));
        if (showCodes && valid && p.hover(px - 9, py - 9, 18, 18)) {
            String position =
                    switch (snap.position()) {
                        case NORMAL -> "定位 1  反位 0";
                        case REVERSE -> "定位 0  反位 1";
                        case LOST -> "定位 0  反位 0";
                        case UNKNOWN -> "定位 ?  反位 ?";
                    };
            codeTip = name + "  " + position + "  单锁 " + bit(snap.singleLocked());
        }
        String tip =
                name
                        + (pt.groupForks().size() > 1 ? "  双动" : "")
                        + (valid && snap.singleLocked() == Value.ON ? "  单锁" : "");
        target(pt.caPort(), tip, px - 9, py - 9, 18, 18);
        if (labels.contains("道岔") || armed != null || color == STOP) {
            int width = Math.max(18, Math.min(76, p.width(name) + 6));
            int y = py + (below ? 10 : -26);
            p.center(name, px - width / 2, y, width, 16, color);
            target(pt.caPort(), tip, px - width / 2, y, width, 16);
        }
    }

    private void signal(SignalWidget sig) {
        var snap =
                data.signal(sig.signalId()).filter(a -> a.area().equals(sig.area())).orElse(null);
        int dir = sig.dx() < 0 ? -1 : 1;
        int px = x(sig.x()), py = y(sig.y()) - 12 * dir;
        boolean valid = online() && snap != null && snap.online() && snap.valid() == Value.ON;
        String aspect = valid ? aspect(snap) : "";
        int shift = !monitor || aspect.length() >= 2 ? 13 : 0;
        p.fill(px - dir * 8, py - 7, 2, 15, online() ? WHITE : DIM);
        int head = lampColor(aspect.isEmpty() ? '-' : aspect.charAt(0));
        int second = lampColor(aspect.length() < 2 ? '-' : aspect.charAt(1));
        if (aspect.equals("UUS") && !SignalFlash.lit(tick)) head = BLACK;
        lamp(px, py, head);
        if (shift > 0) lamp(px + dir * shift, py, second);
        if (aspect.isEmpty()) {
            int cross = valid ? WHITE : DIM;
            p.line(px - 3, py - 3, px + 3, py + 3, cross);
            p.line(px + 3, py - 3, px - 3, py + 3, cross);
        }
        if (showCodes
                && online()
                && snap != null
                && snap.online()
                && p.hover(px - 7 + Math.min(0, dir * shift), py - 7, shift + 14, 14))
            codeTip = sig.label() + ("HB".equals(aspect) ? "  引导开放" : "  开放 " + bit(snap.open()))
                    + "  有效 " + bit(snap.valid());
        if (!monitor
                && inside(px, py)
                && p.hover(px - 7 + Math.min(0, dir * shift), py - 7, shift + 14, 14))
            hoveredSignal = sig;
        if (sig.roles().contains(Role.LA)) {
            target(
                    sig.port(Role.LA),
                    sig.label() + "  列车",
                    px - 7 + Math.min(0, dir * shift),
                    py - 7,
                    shift + 14,
                    14);
        }
        int ty = py - (dir > 0 ? 20 : -6);
        boolean recent =
                flashed instanceof SignalPort sp
                        && sp.signalId().equals(sig.signalId())
                        && tick < flashUntil;
        boolean showing = recent && tick / 4 % 2 == 0;
        String label = sig.label() + (showing ? flashed.role().name() : "");
        int tw = Math.max(22, Math.min(86, p.width(label) + 4));
        if (labels.contains("信号机") || sig.roles().contains(Role.DA) && !readOnly() || recent) {
            p.center(
                    label,
                    px - tw / 2,
                    ty,
                    tw,
                    15,
                    showing && flashed.role() == Role.LA ? NORMAL : online() ? WHITE : DIM);
            if (sig.roles().contains(Role.DA))
                target(sig.port(Role.DA), sig.label() + "  调车", px - tw / 2, ty, tw, 15);
        }
        if (sig.roles().contains(Role.YA) && enabled(sig.port(Role.YA))) {
            int tx = px - dir * 27;
            p.box(tx - 9, py - 8, 18, 16, enabled(sig.port(Role.YA)) ? WHITE : DIM);
            p.center("引", tx - 9, py - 8, 18, 16, WHITE);
            target(sig.port(Role.YA), sig.label() + "  引导", tx - 9, py - 8, 18, 16);
        }
    }

    private void lensDetail(SignalWidget sig) {
        var snap =
                data.signal(sig.signalId()).filter(s -> s.area().equals(sig.area())).orElse(null);
        boolean valid = online() && snap != null && snap.online() && snap.valid() == Value.ON;
        String code = valid ? aspect(snap) : "";
        String status =
                !online() || snap == null || !snap.online()
                        ? "通信中断"
                        : !valid ? "表示无效" : code.isEmpty() ? "无有效显示" : code;
        var cfg = sig.installation();
        int rows =
                cfg == null
                        ? 1
                        : cfg.columns().stream().mapToInt(c -> c.lamps().size()).max().orElse(1);
        int width = 180, height = 44 + 21 * rows;
        int left = Math.clamp(p.mx + 19, 3, Math.max(3, w - width - 3)),
                topY = Math.clamp(p.my + 14, top, Math.max(top, bottom - height - 2));
        p.fill(left, topY, width, height, 0xff101416);
        p.box(left, topY, width, height, GRAY);
        p.center(sig.label() + "   " + status, left, topY + 2, width, 22, WHITE);
        if (cfg == null) {
            p.center("未测绘灯位排列", left, topY + 26, width, 20, YELLOW);
            return;
        }
        for (int ci = 0; ci < cfg.columns().size(); ci++) {
            var col = cfg.columns().get(ci);
            int colX = left + (cfg.columns().size() == 1 ? 53 : 14 + ci * 82);
            int rowY = topY + 37 + (cfg.alignTop() ? 0 : 21 * (rows - col.lamps().size()));
            for (int j = 0; j < col.lamps().size(); j++) {
                var lens = col.lamps().get(j);
                if (col.breaks().contains(j))
                    p.line(colX - 9, rowY - 11, colX + 52, rowY - 11, DARK);
                boolean lit = valid && snap.litLamps().contains(lens.id());
                if (lit
                        && (lens.flashing() || SignalFlash.pulses(code, lens.id()))
                        && !SignalFlash.lit(tick)) lit = false;
                lamp(colX, rowY, lit ? lampColor(lens.id().charAt(0)) : BLACK);
                p.text(
                        lens.code() + " " + lens.color().title,
                        colX + 12,
                        rowY - 6,
                        lit ? WHITE : DIM,
                        60);
                rowY += 21;
            }
        }
    }

    private static String aspect(SignalSnapshot snap) {
        if (snap.aspects().contains("L")
                && snap.litLamps().size() == 2
                && snap.litLamps().stream().allMatch(id -> id.startsWith("L"))) return "LL";
        for (String code : List.of("HB", "H", "A", "UUS", "UU", "LU", "LL", "U", "L", "B"))
            if (snap.aspects().contains(code)) return code;
        if (snap.litLamps().size() == 1) {
            String id = snap.litLamps().iterator().next();
            if (id.startsWith("A")) return "A";
            if (id.startsWith("B") && snap.open() == Value.ON) return "B";
        }
        return "";
    }

    private static int lampColor(char c) {
        return switch (c) {
            case 'L' -> NORMAL;
            case 'U' -> YELLOW;
            case 'H' -> STOP;
            case 'A' -> CLEAR;
            case 'B' -> WHITE;
            case 'Z' -> 0xffc475ff;
            case '-' -> BLACK;
            default -> DIM;
        };
    }

    private void lamp(int x, int y, int c) {
        p.circle(x, y, 6, DARK);
        p.circle(x, y, 5, c);
    }

    private void blocks(ScreenPage page) {
        var list = page.blocks().stream().filter(BlockWidget::visible).toList();
        if (list.isEmpty()) return;
        int count = Math.max(1, Math.min(list.size(), (w - 90) / 233));
        int width = Math.min(304, (w - 90) / count);
        if (list.size() > count)
            p.button(
                    "下一组",
                    w - 78,
                    bottom + 16,
                    69,
                    24,
                    () -> blockOffset = (blockOffset + count) % list.size());
        for (int i = 0; i < count; i++) {
            var block = list.get((blockOffset + i) % list.size());
            var state =
                    data.block(block.gateId())
                            .filter(b -> b.area().equals(block.area()))
                            .orElse(null);
            boolean up = online() && state != null && state.online();
            int bx = 12 + i * width, by = bottom + 3;
            p.text(block.label(), bx, by, up ? WHITE : DIM, width - 154);
            p.small("接", bx + width - 149, by + 1, WHITE);
            lamp(bx + width - 128, by + 6, up ? blockColor(state, "JBD") : DIM);
            p.small("发", bx + width - 111, by + 1, WHITE);
            lamp(bx + width - 90, by + 6, up ? blockColor(state, "FBD") : DIM);
            if (up && state.lamps().containsKey("JQD_R")) {
                p.small("监", bx + width - 74, by + 1, WHITE);
                lamp(bx + width - 53, by + 6, state.lamps().get("JQD_R") == Value.ON ? STOP : DIM);
                p.small("辅", bx + width - 37, by + 1, WHITE);
                lamp(bx + width - 16, by + 6, state.lamps().get("FZD") == Value.ON ? WHITE : DIM);
            } else if (up && state.axleHealthy() != Value.UNKNOWN) {
                p.small("计轴", bx + width - 69, by + 1, WHITE);
                lamp(
                        bx + width - 35,
                        by + 6,
                        state.axleHealthy() != Value.ON
                                ? DIM
                                : state.axleOccupied() == Value.ON
                                        ? STOP
                                        : state.axleClear() == Value.ON ? GREEN : DIM);
            }
            if (readOnly()) continue;
            int j = 0;
            int spacing = available.contains(block.port(Role.ZFZA)) ? Math.min(66, width / 4) : 42;
            for (var role : block.roles()) {
                var port = block.port(role);
                if (!available.contains(port)) continue;
                int pos = bx + j++ * spacing;
                function(
                        pos,
                        by + 20,
                        spacing - 2,
                        title(role),
                        isLatched(port),
                        enabled(port),
                        PortBindingDescriptor.isSealConfirmPort(port),
                        () -> operate(port, block.label() + " " + title(role)));
            }
        }
    }

    private static int blockColor(BlockSnapshot block, String type) {
        var lamps = block.lamps();
        if (lamps.get("JQD") == Value.ON && type.equals("JBD")) return YELLOW;
        if (lamps.get("FQD") == Value.ON && type.equals("FBD")) return NORMAL;
        if (lamps.get(type + "_R") == Value.ON) return STOP;
        if (lamps.get(type + "_Y") == Value.ON) return YELLOW;
        if (lamps.get(type + "_G") == Value.ON) return NORMAL;
        return DIM;
    }

    private void footer() {
        int y = h - 59;
        p.box(3, y, w - 6, 56, GRAY);
        p.line(4, y + 28, w - 4, y + 28, GRAY);
        String text = !hover.isBlank() ? hover : status;
        if (armed != null)
            text = armed.caption() + "    请选择目标    " + (expiry - tick + 19) / 20 + " 秒    右键取消";
        if (text.isEmpty()) text = monitor ? dmis.hint() : "滚轮缩放    拖动站场平移    F6 文字显示";
        String warning = alarm;
        if (!online())
            warning =
                    hosts.isEmpty()
                            ? "通信中断，请检查信号线"
                            : hostName.isEmpty() ? "请选择已接入的设备" : "联锁设备离线或未收到有效表示";
        else if (!data.disconnectedAreas().isEmpty()) warning = "部分图幅通信中断";
        else if (page() != null && page().diagram() == null && !page().points().isEmpty())
            warning = "旧画面缺少岔口连接，请从测绘图重新导出或打开临时图";
        else if (data.zones().stream().anyMatch(z -> z.online() && z.alarm() == Value.ON))
            warning = "岔区报警，请核对现场表示";
        else if (warning.isEmpty() && !readOnly() && missing > 0)
            warning = "有 " + missing + " 个操作端口未接通，点击上方端口查看";
        p.text("提示信息", 15, y + 8, WHITE);
        p.text(text, 96, y + 8, PINK, w - 345);
        p.text("报警信息", 15, y + 35, WHITE);
        p.text(warning, 96, y + 35, STOP, w - 345);
        int x = w - 220;
        p.line(x, y + 1, x, h - 4, GRAY);
        p.text("延时表示", x + 12, y + 8, WHITE);
        boolean longDelay =
                online()
                        && data.zones().stream()
                                .anyMatch(z -> z.online() && z.timer3m() == Value.ON);
        boolean shortDelay =
                online()
                        && data.zones().stream()
                                .anyMatch(z -> z.online() && z.timer30s() == Value.ON);
        lamp(x + 101, y + 14, longDelay ? YELLOW : DIM);
        p.small("3 分", x + 112, y + 9, WHITE);
        lamp(x + 159, y + 14, shortDelay ? YELLOW : DIM);
        p.small("30 秒", x + 169, y + 9, WHITE);
        p.center(
                online() ? monitor ? "调监联机" : readOnly() ? "复示联机" : "本站控制" : "通信中断",
                x,
                y + 28,
                215,
                27,
                online() ? NORMAL : STOP);
    }

    private void digit(int n) {
        if (submitting || digits.length() >= 8) return;
        digits += n;
        alarm = "";
    }

    private void eraseDigit() {
        if (!submitting && !digits.isEmpty()) digits = digits.substring(0, digits.length() - 1);
    }

    private void submitSeal() {
        if (confirm == null || submitting) return;
        submitting = true;
        send(Op.SEAL_CONFIRM, confirm.toString(), digits, false);
    }

    private void dialog() {
        p.clearHits();
        int width = confirm != null ? 376 : 536;
        int rows = popup == null ? 0 : Math.min(16, Math.max(1, popup.rows().size()));
        int height = confirm != null ? 232 : 94 + 26 * rows;
        int x = (w - width) / 2, y = (h - height) / 2;
        p.bevel(x, y, width, height, false);
        p.title(x + 3, y + 3, width - 6, confirm != null ? "密码输入" : popup.title());
        p.captionButton(x + width - 22, y + 5, 2, () -> cancel(false));
        if (confirm != null) {
            p.center(question + "  -  888", x + 6, y + 29, width - 12, 24, 0xff990000);
            p.well(x + 18, y + 58, width - 36, 30, WHITE);
            p.center(alarm.isEmpty() ? "*".repeat(digits.length()) : alarm,
                    x + 20, y + 59, width - 40, 28, alarm.isEmpty() ? BLACK : 0xff990000);
            for (int i = 0; i < 10; i++) {
                int n = (i + 1) % 10;
                p.button(Integer.toString(n), x + 18 + (i % 5) * 69, y + 98 + (i / 5) * 39,
                        64, 34, () -> digit(n));
            }
            p.button("删除", x + 18, y + 183, 104, 31, this::eraseDigit);
            p.button("确认", x + 136, y + 183, 104, 31, this::submitSeal);
            p.button("取消", x + 254, y + 183, 104, 31, () -> cancel(false));
            return;
        }
        var choices = popup;
        scroll = Math.clamp(scroll, 0, Math.max(0, choices.rows().size() - rows));
        p.well(x + 12, y + 32, width - 24, 26 * rows + 4, WHITE);
        if (choices.rows().isEmpty()) p.text("没有可显示的项目", x + 22, y + 41, DARK);
        for (int j = 0; j < rows && scroll + j < choices.rows().size(); j++) {
            int index = scroll + j, rowY = y + 34 + j * 26;
            boolean hot = p.hover(x + 14, rowY, width - 28, 26);
            if (hot) p.fill(x + 14, rowY, width - 28, 26, NAVY);
            p.text(choices.rows().get(index), x + 23, rowY + 7, hot ? WHITE : BLACK, width - 45);
            p.hit(
                    x + 14,
                    rowY,
                    width - 28,
                    26,
                    () -> {
                        popup = null;
                        choices.select().accept(index);
                    });
        }
        int yb = y + height - 41;
        p.button("上一页", x + 15, yb, 76, 26, scroll == 0 ? null : () -> scroll -= rows);
        p.button(
                "下一页",
                x + 95,
                yb,
                76,
                26,
                scroll + rows >= choices.rows().size() ? null : () -> scroll += rows);
        p.button("关闭", x + width - 100, yb, 83, 26, () -> popup = null);
    }
}
