package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.content.booking.KuaYueFiles;
import cn.kycraft.kuayue.content.booking.ComputerNetwork;

import cn.kycraft.kuayue.storage.SoftwareReg;

import net.minecraft.nbt.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

/** Renders the current computer session. Local preview windows have no physical monitor. */
final class KuaYueOsSession {
    interface Window {
        KuaYueDesktop.WindowBounds windowBounds();
        default void geometryChanged() {}
        default void presentation(CompoundTag view, boolean restore) {}
        default void board(CompoundTag view) {}
        void paintWindow(GuiGraphics graphics, boolean active);
        boolean containsWindowPoint(double x, double y);
    }

    enum Presentation { WORLD, FULLSCREEN }

    record Program(ResourceLocation id, String title, ResourceLocation icon, int order, String folder,
                   Function<KuaYueOsSession, Screen> open) {
        Program(ResourceLocation id, String title, ResourceLocation icon, int order, Function<KuaYueOsSession, Screen> open) {
            this(id, title, icon, order, "TRS5.0", open);
        }
        ResourceLocation software() {
            if (TICKET_PROGRAMS.contains(this)) return TRS;
            var app = SoftwareReg.find(id);
            return app != null && app.standalone() ? id : null;
        }

        Presentation presentation() {
            return equals(SCANNER) || software() != null && !TRS.equals(software())
                    ? Presentation.FULLSCREEN : Presentation.WORLD;
        }
        @Override public boolean equals(Object other) {
            return other instanceof Program program && id.equals(program.id);
        }
        @Override public int hashCode() { return id.hashCode(); }
    }

    static final Program SALE = new Program(ResourceLocation.fromNamespaceAndPath("kuayue", "sale"), "售票窗口", ResourceLocation.fromNamespaceAndPath("kuayue", "ticket_sale"), 10, os -> new TicketOfficeScreen(os));
    static final Program REFUND = new Program(ResourceLocation.fromNamespaceAndPath("kuayue", "refund"), "退票窗口", ResourceLocation.fromNamespaceAndPath("kuayue", "ticket_refund"), 20, TicketOfficeScreen::refundLogin);
    static final Program RESERVATION = new Program(ResourceLocation.fromNamespaceAndPath("kuayue", "reservation"),
            "预约预定", ResourceLocation.fromNamespaceAndPath("kuayue", "reservation"), 30,
            TicketOfficeScreen::reservationLogin);
    static final Program RESERVATION_ADMIN = workstation("reservation_admin", "订票管理", 40);
    static final Program DATA_MAINTENANCE = workstation("data_maintenance", "数据维护", 50);
    static final Program GENERAL_QUERY = workstation("general_query", "综合查询", 60);
    static final Program ROUTES = workstation("routes", "经由维护", 70);
    static final Program MONITOR = workstation("monitor", "管理监控", 80);
    static final Program FLASH_REPORT = workstation("flash_report", "客票速报", 90);
    static final Program E_REPORTS = workstation("electronic_reports", "电子报表", 100);
    static final Program PLANS = workstation("plans", "计划管理", 110);
    static final Program TICKET_STOCK = workstation("ticket_stock", "票卷管理", 120);
    static final Program FRONT_AUDIT = workstation("front_audit", "前台查账", 130);
    static final Program REVENUE = workstation("revenue", "收入管理", 140);
    static final Program EMERGENCY = new Program(ResourceLocation.fromNamespaceAndPath("kuayue", "emergency"),
            "应急售票", ResourceLocation.fromNamespaceAndPath("kuayue", "emergency"), 150,
            TicketOfficeScreen::emergencyLogin);
    static final Program COMPUTER = utility("computer", "我的电脑", "computer", -30);
    static final Program RECYCLE = utility("recycle", "回收站", "recycle", -20);
    static final Program FILE_MANAGER = utility("file_manager", "文件管理器", "folder", -10);
    static final Program NOTEPAD = utility("notepad", "记事本", "text", -9);
    static final Program PAINT = utility("paint", "画图", "paint", -8);
    static final Program WEB = utility("browser", "浏览器", "web", -7);
    static final Program CONTROL_PANEL = utility("control_panel", "控制面板", "control", -6);

    static final Program MAIL = new Program(ResourceLocation.fromNamespaceAndPath("kuayue", "mail"),
            KynMailScreen.TITLE, ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/mail.png"),
            -3, "附件", KynMailScreen::new);
    static final Program CMD = networkProgram("cmd", "命令提示符");
    static final Program MESSENGER = networkProgram("messenger", "KYN Messenger");

    private static Program networkProgram(String id, String title) {
        var key = ResourceLocation.fromNamespaceAndPath("kuayue", id);
        return new Program(key, title, ResourceLocation.fromNamespaceAndPath("kuayue", "textures/gui/booking/" + id + ".png"),
                -5, "附件", os -> new KuaYueNetworkScreen(os, os.program(key)));
    }

    static final Program MINEFIELD = game("minefield", "扫雷", 160, KuaYueMinefieldScreen::new);
    static final Program SNAKE = game("snake", "贪吃蛇", 170, DesktopGameScreen::new);

    private static Program game(String id, String title, int order, BiFunction<KuaYueOsSession, Program, Screen> open) {
        var key = ResourceLocation.fromNamespaceAndPath("kuayue", id);
        return new Program(key, title, key, order,
                "游戏", os -> open.apply(os, os.program(key)));
    }

    private static Program utility(String id, String title, String icon, int order) {
        var key = ResourceLocation.fromNamespaceAndPath("kuayue", id);
        return new Program(key, title, ResourceLocation.fromNamespaceAndPath("kuayue", icon), order,
                order < -10 ? "" : "附件", os -> new DesktopUtilityScreen(os, os.program(key)));
    }

    private static final ResourceLocation TRS = SoftwareReg.builtin("trs");
    static final Program SCANNER = professional(SoftwareReg.builtin("scanner"), "扫描与打印",
            SoftwareReg.builtin("textures/gui/booking/scanner.png"), 4, "铁路工具");

    static Program professional(ResourceLocation id, String title, ResourceLocation icon, int order, String folder) {
        return new Program(id, title, icon, order, folder,
                os -> { throw new IllegalStateException("Requires physical computer"); });
    }

    private static final Set<Program> TICKET_PROGRAMS = Set.of(SALE, REFUND, RESERVATION, RESERVATION_ADMIN,
            DATA_MAINTENANCE, GENERAL_QUERY, ROUTES, MONITOR, FLASH_REPORT, E_REPORTS, PLANS, TICKET_STOCK,
            FRONT_AUDIT, REVENUE, EMERGENCY);

    static final List<Program> BUILT_INS = List.of(SCANNER, SALE, REFUND, RESERVATION, RESERVATION_ADMIN,
            DATA_MAINTENANCE, GENERAL_QUERY, ROUTES, MONITOR, FLASH_REPORT, E_REPORTS,
            PLANS, TICKET_STOCK, FRONT_AUDIT, REVENUE, EMERGENCY, COMPUTER, RECYCLE, FILE_MANAGER, NOTEPAD, PAINT, WEB, CONTROL_PANEL, CMD, MESSENGER, MAIL, MINEFIELD, SNAKE);

    private static Program workstation(String id, String title, int order) {
        var key = ResourceLocation.fromNamespaceAndPath("kuayue", id);
        return new Program(key, title, key, order,
                os -> TicketOfficeScreen.workstationLogin(os, os.program(key)));
    }

    final List<Program> programs;
    final KuaYueOsSettings settings = KuaYueOsSettings.current();
    final WorkstationData data = new WorkstationData();
    final BookingLedger ledger = new BookingLedger();
    final StationAdministration administration = new StationAdministration(ledger);
    final StationOperations operations = new StationOperations(ledger);
    final Screen outside;
    private final TicketOfficeComputerPanel monitor;
    private KuaYueOsAccounts accounts;
    String accountError = "";
    String user = "";
    KuaYueFiles files;
    private boolean booted;
    private boolean recoveryBoot;
    boolean recoveryPending;
    private Program lastClickedShortcut;
    private String lastClickedFile;
    private final Set<String> selectedDesktopFiles = new LinkedHashSet<>();
    private final Set<Program> selectedDesktopShortcuts = new LinkedHashSet<>();
    private KuaYueMarquee desktopMarquee;
    private final Map<Integer, String> desktopFileSlots = new HashMap<>();
    private long lastShortcutClickNanos;
    private final Program[] shortcuts = new Program[KuaYueDesktop.SHORTCUT_SLOTS];
    private record ShortcutPress(int slot, Program program, String file, double x, double y) { }
    record ShortcutDrag(int source, int target, int x, int y, boolean recycle) { }

    private ShortcutPress shortcutPress;
    private ShortcutDrag shortcutDrag;
    private String shortcutDragError = "";
    private static final String WINDOW_SUFFIX = "/window/";
    private int windowSequence;
    private final Map<Screen, java.util.UUID> mounts = new java.util.WeakHashMap<>();
    private final LinkedHashMap<Program, Screen> windows = new LinkedHashMap<>();
    private final Set<Program> minimized = new HashSet<>();
    private final Set<Program> hiddenByShowDesktop = new HashSet<>();
    private String soundError = "";

    KuaYueOsSession(Screen outside) {
        this(outside, null);
    }

    KuaYueOsSession(Screen outside, TicketOfficeComputerPanel monitor) {
        this(outside, monitor, false);
    }

    KuaYueOsSession(Screen outside, TicketOfficeComputerPanel monitor, boolean displayOnly) {
        this.monitor = monitor;
        this.outside = outside;
        programs = KuaYueOsPrograms.load(Minecraft.getInstance().getResourceManager());
        if (displayOnly) return;
        try {
            accounts = new KuaYueOsAccounts(Minecraft.getInstance().gameDirectory.toPath()
                    .resolve("config").resolve("kuayueos2000").resolve("accounts.properties"));
        } catch (IOException | IllegalArgumentException e) {
            accountError = "无法读取本机账户文件。";
            System.getLogger(KuaYueOsSession.class.getName()).log(System.Logger.Level.WARNING, accountError, e);
        }
    }

    // Exchange the visible session only. Authentication, input events and actions stay with the operator.
    CompoundTag capture() {
        var tag = new CompoundTag();
        tag.putBoolean("Booted", booted);
        tag.putString("User", user);
        var active = currentScreen();
        if (active instanceof KuaYueOsScreen desktop) desktop.capture(tag);
        if (user.isEmpty()) return tag;
        var list = new ListTag();
        for (var entry : windows.entrySet()) {
            var window = new CompoundTag();
            var program = entry.getKey();
            window.putString("Id", program.id().toString());
            window.putUUID("Mount", mounts.computeIfAbsent(entry.getValue(), k -> java.util.UUID.randomUUID()));
            if (entry.getValue() instanceof Window w) {
                w.windowBounds().capture(window);
                var navigation = new CompoundTag();
                w.presentation(navigation, false);
                // The terminal's text buffer is a document. Keep it under the same stale-edit
                // check as Notepad, independently of the bounded controls and scrollback.
                if (navigation.contains("editor")) {
                    window.put("Buffer", navigation.get("editor"));
                    navigation.remove("editor");
                }
                if (!navigation.isEmpty()) window.put("Navigation", navigation);
            }
            window.putBoolean("Min", minimized.contains(program));
            window.putBoolean("Active", active == entry.getValue());
            if (entry.getValue() instanceof DesktopUtilityScreen utility) utility.capture(window);
            list.add(window);
        }
        tag.put("Windows", list);
        var selected = new ListTag();
        selectedDesktopFiles.forEach(id -> selected.add(StringTag.valueOf(id)));
        tag.put("Files", selected);
        var apps = new ListTag();
        selectedDesktopShortcuts.forEach(p -> apps.add(StringTag.valueOf(p.id().toString())));
        tag.put("Shortcuts", apps);
        return tag;
    }

    void follow(CompoundTag tag) throws IOException {
        var next = tag.getString("User");
        boolean changed = !user.equals(next) || booted != tag.getBoolean("Booted");
        booted = tag.getBoolean("Booted");
        if (changed) {
            windows.clear();
            hiddenByShowDesktop.clear();
            minimized.clear();
            files = next.isEmpty() ? null : new KuaYueFiles(monitor);
            user = next;
            Arrays.fill(shortcuts, null);
            desktopFileSlots.clear();
            updateDesktopFiles();
            open(null);
        }
        Screen active = null;
        var ordered = new LinkedHashMap<Program, Screen>();
        minimized.clear();
        if (!user.isEmpty()) for (var item : tag.getList("Windows", Tag.TAG_COMPOUND)) {
            var window = (CompoundTag) item;
            var id = ResourceLocation.tryParse(window.getString("Id"));
            if (id == null) continue;
            var app = programs.stream().filter(p -> p.id().equals(id) || supportsMultipleWindows(p)
                    && id.getNamespace().equals(p.id().getNamespace()) && id.getPath().startsWith(windowPathPrefix(p)))
                    .findFirst().orElse(null);
            if (app == null || !available(app) || app.presentation() != Presentation.WORLD || !BUILT_INS.contains(app)) continue;
            Program key = app;
            if (!app.id().equals(id)) {
                try {
                    int n = Integer.parseInt(id.getPath().substring(windowPathPrefix(app).length()));
                    if (n < 0) continue;
                } catch (NumberFormatException invalid) { continue; }
                key = new Program(id, app.title(), app.icon(), app.order(), app.folder(), app.open());
            }
            var screen = windows.get(key);
            var mount = window.getUUID("Mount");
            if (screen == null || !mount.equals(mounts.get(screen))) {
                screen = app.equals(key) ? app.open().apply(this)
                        : CMD.equals(app) ? new KuaYueNetworkScreen(this, key)
                        : new DesktopUtilityScreen(this, key, app, null, ordered.size() % 4);
                mounts.put(screen, mount);
                if (monitor != null) monitor.initializeWindow(screen);
            }
            if (screen instanceof Window w) {
                w.windowBounds().follow(window);
                w.geometryChanged();
            }
            if (screen instanceof DesktopUtilityScreen utility) utility.follow(window);
            if (screen instanceof Window w && window.contains("Navigation")) {
                var navigation = window.getCompound("Navigation");
                if (window.contains("Buffer")) {
                    navigation = navigation.copy();
                    navigation.put("editor", window.getList("Buffer", Tag.TAG_STRING));
                }
                w.presentation(navigation, true);
            }
            ordered.put(key, screen);
            if (window.getBoolean("Min")) minimized.add(key);
            else if (window.getBoolean("Active")) active = screen;
        }
        windows.clear();
        windows.putAll(ordered);
        if (active != null) {
            if (currentScreen() != active) showScreen(active);
        } else if (!(currentScreen() instanceof KuaYueOsScreen)) open(null);
        if (currentScreen() instanceof KuaYueOsScreen desktop) desktop.follow(tag);
        selectedDesktopFiles.clear();
        for (var id : tag.getList("Files", Tag.TAG_STRING)) selectedDesktopFiles.add(id.getAsString());
        selectedDesktopShortcuts.clear();
        for (var id : tag.getList("Shortcuts", Tag.TAG_STRING))
            programs.stream().filter(p -> p.id().toString().equals(id.getAsString())).findFirst().ifPresent(selectedDesktopShortcuts::add);
    }

    void resizeWindows(Screen current) {
        if (monitor == null) return;
        for (var screen : List.copyOf(windows.values()))
            if (screen != current) monitor.initializeWindow(screen);
    }

    boolean physical() { return monitor != null; }

    void gameInput(Screen window, String key, int... values) {
        if (monitor != null) monitor.gameInput(window, key, values);
    }

    void boards(CompoundTag data) {
        for (var window : windows.values()) {
            var id = mountOf(window);
            if (!id.isEmpty() && window instanceof Window w && data.contains(id, Tag.TAG_COMPOUND))
                w.board(data.getCompound(id));
        }
    }

    String mountOf(Screen screen) {
        var id = mounts.get(screen);
        return id == null ? "" : id.toString();
    }

    Screen windowAt(String mount) {
        if (mount.isEmpty()) return null;
        return windows.values().stream().filter(s -> mount.equals(mountOf(s))).findFirst().orElse(null);
    }

    Screen currentScreen() {
        return monitor == null ? Minecraft.getInstance().screen : monitor.currentScreen();
    }

    void showScreen(Screen screen) {
        if (monitor == null) Minecraft.getInstance().setScreen(screen);
        else monitor.showScreen(screen);
    }

    boolean usesMonitor() { return monitor != null; }
    void timetable(String op, String path) {
        if (monitor != null) monitor.fileAction(op, path);
    }

    Runnable copyOrConfirm(String path, boolean intoComputer) {
        return monitor == null ? null : monitor.copyOrConfirm(path, intoComputer);
    }
    void usbDelete(String path) { if (monitor != null) monitor.request("usb_delete", path); }
    void usbEject() { if (monitor != null) monitor.request("usb_eject", ""); }

    static String unquote(String value) {
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
                ? value.substring(1, value.length() - 1) : value;
    }

    boolean runTarget(String target) {
        String name = unquote(target.strip());
        var app = findProgram(name);
        if (app != null && available(app)) {
            open(app);
            return true;
        }
        if (name.isEmpty() || files == null) return false;
        var entry = files.resolveAddress(name, KuaYueFiles.SYSTEM_DISK);
        if (entry == null || entry.kind() == KuaYueFiles.Kind.SHORTCUT) return false;
        openFile(entry);
        return true;
    }

    Program program(ResourceLocation id) {
        return programs.stream().filter(program -> program.id().equals(id)).findFirst().orElseThrow();
    }

    boolean installed(Program program) {
        if (program.equals(SCANNER)) return monitor != null;
        if (program.software() != null) return monitor != null ? monitor.installed(program.software())
                : TRS.equals(program.software());
        return !canUninstall(program) || settings.installed(program.id().toString());
    }

    boolean available(Program program) {
        return installed(program) && (!isGame(program) || settings.enabled(KuaYueOsSettings.Feature.GAMES));
    }

    static boolean isGame(Program program) {
        return MINEFIELD.equals(program) || SNAKE.equals(program);
    }

    static boolean canUninstall(Program program) {
        return !SCANNER.equals(program) && program.software() == null && !COMPUTER.equals(program) && !RECYCLE.equals(program)
                && !FILE_MANAGER.equals(program) && !CONTROL_PANEL.equals(program);
    }

    void setInstalled(Program program, boolean installed) throws IOException {
        if (!canUninstall(program)) return;
        if (!installed && isOpen(program)) throw new IllegalArgumentException("请先关闭该软件。");
        settings.setInstalled(program.id().toString(), installed);
        updateDesktopFiles();
    }

    void setFeature(KuaYueOsSettings.Feature feature, boolean enabled) throws IOException {
        if (feature == KuaYueOsSettings.Feature.GAMES && !enabled && (isOpen(MINEFIELD) || isOpen(SNAKE))) {
            throw new IllegalArgumentException("请先关闭正在运行的游戏。");
        }
        settings.setEnabled(feature, enabled);
        updateDesktopFiles();
    }

    void open(Program program) {
        if (program != null && !available(program)) {
            if (!user.isEmpty()) {
                KuaYueOsSound.CHORD.play();
                return;
            }
            program = null;
        }
        if (!user.isEmpty() && program != null) {
            program = program(program.id());
            if (program.presentation() == Presentation.FULLSCREEN) {
                monitor.launch(program);
                return;
            }
            if (supportsMultipleWindows(program)) openNewWindow(program, null, null);
            else {
                var screen = windows.get(program);
                activateWindow(program, screen == null ? program.open().apply(this) : screen);
            }
        } else {
            var view = booted ? (user.isEmpty() ? KuaYueOsScreen.Page.LOGIN : KuaYueOsScreen.Page.DESKTOP)
                    : KuaYueOsScreen.Page.BOOT;
            showScreen(new KuaYueOsScreen(this, view, program));
        }
    }

    private void activateWindow(Program program, Screen screen) {
        hiddenByShowDesktop.clear();
        minimized.remove(program);
        windows.putLast(program, screen);
        if (currentScreen() != screen) showScreen(screen);
    }

    void focusWindow(Program program) {
        var screen = windows.get(program);
        if (screen != null) activateWindow(program, screen);
    }

    private static boolean supportsMultipleWindows(Program program) {
        return WEB.equals(program) || COMPUTER.equals(program) || FILE_MANAGER.equals(program) || CMD.equals(program);
    }

    private String windowPathPrefix(Program program) {
        return program.id().getPath() + WINDOW_SUFFIX;
    }

    private boolean isWindowOf(Program window, Program program) {
        return window.id().getNamespace().equals(program.id().getNamespace())
                && window.id().getPath().startsWith(windowPathPrefix(program));
    }

    void openBrowserWindow(String address) {
        var browser = program(WEB.id());
        if (available(browser)) openNewWindow(browser, address, null);
    }

    private void openNewWindow(Program app, String address, String entry) {
        int suffix = monitor == null ? ++windowSequence : java.util.concurrent.ThreadLocalRandom.current().nextInt(Integer.MAX_VALUE);
        var id = app.id().withPath(windowPathPrefix(app) + suffix);
        String title = address == null ? app.title() : KuaYueLocalPages.lookup(address).title();
        var window = new Program(id, title, app.icon(), app.order(), app.folder(), app.open());
        if (CMD.equals(app)) {
            activateWindow(window, new KuaYueNetworkScreen(this, window));
        } else {
            int cascade = (int) windows.keySet().stream().filter(existing -> isWindowOf(existing, app)).count() % 4;
            var screen = new DesktopUtilityScreen(this, window, app, address, cascade);
            if (entry != null) screen.showEntry(entry);
            activateWindow(window, screen);
        }
    }

    List<Program> taskbarPrograms() {
        return windows.keySet().stream().sorted(java.util.Comparator.comparingInt(Program::order)
                .thenComparing(Program::id)).toList();
    }

    TicketOfficeScreen saleWindow() {
        return windows.get(SALE) instanceof TicketOfficeScreen sale ? sale : null;
    }

    boolean isOpen(Program program) {
        return windows.containsKey(program) || supportsMultipleWindows(program)
                && windows.keySet().stream().anyMatch(window -> isWindowOf(window, program));
    }

    boolean ownsScreen(Screen screen) {
        return screen instanceof KuaYueOsScreen desktop ? desktop.belongsTo(this) : windows.containsValue(screen);
    }

    boolean recycleHasItems() {
        return files != null && files.recycleHasItems();
    }

    boolean consumeRecoveryBoot() {
        boolean recovering = recoveryBoot;
        recoveryBoot = false;
        return recovering;
    }

    void openFile(KuaYueFiles.Entry entry) {
        if (KuaYueFiles.isUsbEntry(entry.id())) {
            if (entry.kind() == KuaYueFiles.Kind.DIRECTORY) openUtility(FILE_MANAGER, entry.id());
            return;
        }
        if (entry.kind() == KuaYueFiles.Kind.RAIL && monitor != null) {
            var path = entry.content();
            if (path.startsWith(ComputerNetwork.SCANS)) monitor.choose(path);
            else if (path.startsWith("运行图/")) open(program(SoftwareReg.builtin("timetable")));
            else if (path.startsWith("联锁设计/") || path.startsWith("组合模板/") || path.startsWith("组合交换/")) open(program(SoftwareReg.builtin("design")));
            else if (path.contains("2KDATA.")) open(program(SoftwareReg.builtin("thinker")));
            else open(program(SoftwareReg.builtin("dmkf")));
            return;
        }
        var app = switch (entry.kind()) {
            case DIRECTORY -> FILE_MANAGER;
            case TEXT -> NOTEPAD;
            case IMAGE -> PAINT;
            case SHORTCUT, RAIL -> null;
        };
        if (app != null) openUtility(app, entry.id());
    }

    void openUtility(Program app, String entry) {
        Program program = program(app.id());
        if (!available(program)) {
            KuaYueOsSound.CHORD.play();
            return;
        }
        if (supportsMultipleWindows(program)) {
            openNewWindow(program, null, entry);
            return;
        }
        var screen = windows.get(program) instanceof DesktopUtilityScreen current
                ? current : new DesktopUtilityScreen(this, program);
        if (!screen.showEntry(entry)) {
            open(program);
            return;
        }
        windows.put(program, screen);
        open(program);
    }

    void emptyRecycle() throws IOException {
        files.emptyRecycle();
        KuaYueOsSound.RECYCLE.play();
    }

    boolean isDesktopBlank(KuaYueDesktop.Viewport viewport, double x, double y) {
        if (!viewport.insideWorkArea(x, y) || windowAt(x, y) != null) return false;
        int slot = KuaYueDesktop.shortcutHit(viewport, x, y);
        return slot < 0 || shortcutAt(slot) == null && desktopFile(slot) == null;
    }

    void openDesktopMenu(KuaYueDesktop.Viewport viewport, double mouseX, double mouseY) {
        cancelShortcutDrag();
        var desktop = new KuaYueOsScreen(this, KuaYueOsScreen.Page.DESKTOP, null);
        desktop.showDesktopMenu(viewport, mouseX, mouseY);
        showScreen(desktop);
    }

    boolean desktopRightClick(KuaYueDesktop.Viewport viewport, double x, double y) {
        if (files == null || !viewport.insideWorkArea(x, y)
                || windows.entrySet().stream().anyMatch(entry -> !minimized.contains(entry.getKey())
                && entry.getValue() instanceof Window window && window.containsWindowPoint(x, y))) return false;
        openDesktopMenu(viewport, x, y);
        return true;
    }

    void updateDesktopFiles() {
        if (files == null) {
            desktopFileSlots.clear();
            selectedDesktopFiles.clear();
            selectedDesktopShortcuts.clear();
            return;
        }
        updateProgramShortcuts();
        var children = files.children(KuaYueFiles.DESKTOP);
        var ids = children.stream().map(KuaYueFiles.Entry::id).collect(java.util.stream.Collectors.toSet());
        selectedDesktopFiles.retainAll(ids);
        desktopFileSlots.entrySet().removeIf(entry -> shortcuts[entry.getKey()] != null || !ids.contains(entry.getValue()));
        var pending = children.stream().filter(entry -> !desktopFileSlots.containsValue(entry.id())).iterator();
        for (int slot = 0; slot < shortcuts.length && pending.hasNext(); slot++) {
            if (shortcuts[slot] == null && !desktopFileSlots.containsKey(slot)) desktopFileSlots.put(slot, pending.next().id());
        }
    }

    void updateProgramShortcuts() {
        var previous = shortcuts.clone();
        Arrays.fill(shortcuts, null);
        var pending = new LinkedHashSet<Program>();
        for (var program : programs) {
            String id = program.id().toString();
            if (!available(program) || files != null && files.shortcutRemoved(id)) continue;
            if ((isGame(program) || CONTROL_PANEL.equals(program) || CMD.equals(program) || MESSENGER.equals(program) || MAIL.equals(program)) && (files == null || !files.shortcutPlaced(id))) continue;
            int slot = files == null ? -1 : KuaYueDesktop.shortcutSlot(files.preferredShortcutPosition(id));
            if (slot >= 0 && shortcuts[slot] == null) shortcuts[slot] = program;
            else pending.add(program);
        }
        for (int slot = 0; slot < previous.length; slot++) {
            if (shortcuts[slot] == null && pending.remove(previous[slot])) shortcuts[slot] = previous[slot];
        }
        var slots = Arrays.asList(shortcuts);
        for (var program : pending) {
            int slot = slots.indexOf(null);
            if (slot < 0) break;
            for (int candidate = slot; candidate < shortcuts.length; candidate++) {
                if (shortcuts[candidate] == null && !desktopFileSlots.containsKey(candidate)) {
                    slot = candidate;
                    break;
                }
            }
            shortcuts[slot] = program;
        }
        selectedDesktopShortcuts.retainAll(slots);
    }

    static boolean removableShortcut(Program program) {
        return program != null && !COMPUTER.equals(program) && !RECYCLE.equals(program);
    }

    KuaYueFiles.Entry desktopFile(int slot) {
        return files == null ? null : files.entry(desktopFileSlots.get(slot));
    }

    void showStartMenu() {
        cancelShortcutDrag();
        var desktop = new KuaYueOsScreen(this, KuaYueOsScreen.Page.DESKTOP, null);
        desktop.toggleStartMenu();
        showScreen(desktop);
    }

    boolean showingDesktop() {
        return !hiddenByShowDesktop.isEmpty();
    }

    void toggleShowDesktop() {
        cancelShortcutDrag();
        clearShortcutClick();
        if (showingDesktop()) {
            minimized.removeAll(hiddenByShowDesktop);
            hiddenByShowDesktop.clear();
            activateTopWindow();
            return;
        }
        hiddenByShowDesktop.addAll(windows.keySet());
        hiddenByShowDesktop.removeAll(minimized);
        if (!hiddenByShowDesktop.isEmpty()) {
            minimized.addAll(hiddenByShowDesktop);
            open(null);
        }
    }

    void toggleSounds() {
        boolean enable = !settings.enabled(KuaYueOsSettings.Feature.SOUNDS);
        try {
            settings.setEnabled(KuaYueOsSettings.Feature.SOUNDS, enable);
            soundError = "";
            if (enable) KuaYueOsSound.DING.play();
        } catch (IOException e) {
            soundError = "无法保存音效设置";
            System.getLogger(KuaYueOsSession.class.getName()).log(System.Logger.Level.WARNING, soundError, e);
        }
    }

    String soundHint(boolean enabled) {
        if (!soundError.isEmpty()) return soundError;
        return enabled ? "关闭系统音效" : "开启系统音效";
    }

    void showCalendar() {
        var minecraft = Minecraft.getInstance();
        if (currentScreen() instanceof KuaYueOsScreen desktop) desktop.showCalendar(null);
        else {
            var desktop = new KuaYueOsScreen(this, KuaYueOsScreen.Page.DESKTOP, null);
            desktop.showCalendar(currentScreen());
            showScreen(desktop);
        }
    }

    void showRun() {
        var minecraft = Minecraft.getInstance();
        if (currentScreen() instanceof KuaYueOsScreen desktop) desktop.showRun(null);
        else {
            var desktop = new KuaYueOsScreen(this, KuaYueOsScreen.Page.DESKTOP, null);
            desktop.showRun(currentScreen());
            showScreen(desktop);
        }
    }

    boolean runShortcut(int key, int modifiers) {
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && (shortcutDrag != null || desktopMarquee != null)) {
            cancelShortcutDrag();
            return true;
        }
        if (user.isEmpty() || key != org.lwjgl.glfw.GLFW.GLFW_KEY_R
                || (modifiers & org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL) == 0
                || (modifiers & org.lwjgl.glfw.GLFW.GLFW_MOD_ALT) != 0) return false;
        cancelShortcutDrag();
        showRun();
        return true;
    }

    Program findProgram(String name) {
        if (name.equalsIgnoreCase("explorer")) return program(FILE_MANAGER.id());
        return programs.stream().filter(this::available).filter(program -> program.title().equalsIgnoreCase(name)
                || program.id().toString().equalsIgnoreCase(name) || program.id().getPath().equalsIgnoreCase(name))
                .findFirst().orElse(null);
    }

    void selectDesktopFile(KuaYueFiles.Entry entry) {
        selectDesktopItem(null, entry);
    }

    void selectDesktopItem(Program program, KuaYueFiles.Entry file) {
        selectedDesktopShortcuts.clear();
        selectedDesktopFiles.clear();
        if (program != null) selectedDesktopShortcuts.add(program);
        if (file != null) selectedDesktopFiles.add(file.id());
    }

    boolean isSelectedDesktopShortcut(Program program) { return selectedDesktopShortcuts.contains(program); }
    boolean isSelectedDesktopFile(KuaYueFiles.Entry entry) { return selectedDesktopFiles.contains(entry.id()); }

    boolean isSelectedDesktopItem(Program program, KuaYueFiles.Entry entry) {
        return entry != null ? isSelectedDesktopFile(entry) : isSelectedDesktopShortcut(program);
    }

    int desktopSelectionSize() { return selectedDesktopFiles.size() + selectedDesktopShortcuts.size(); }

    KuaYueFiles.Entry selectedDesktopFile() {
        return desktopSelectionSize() == 1 && !selectedDesktopFiles.isEmpty()
                ? files.entry(selectedDesktopFiles.iterator().next()) : null;
    }

    int desktopSlot(String file) {
        for (var slot : desktopFileSlots.entrySet()) {
            if (file.equals(slot.getValue())) return slot.getKey();
        }
        return -1;
    }

    KuaYueMarquee desktopMarquee() { return desktopMarquee; }

    boolean hasSelectedDesktopFiles() { return !selectedDesktopFiles.isEmpty(); }

    void copyDesktopSelection(boolean cut) {
        if (!selectedDesktopFiles.isEmpty()) files.copy(List.copyOf(selectedDesktopFiles), cut);
    }

    boolean canRecycleDesktopSelection() {
        return !selectedDesktopFiles.isEmpty() || selectedDesktopShortcuts.stream().anyMatch(KuaYueOsSession::removableShortcut);
    }

    void recycleDesktopSelection() throws IOException {
        if (!canRecycleDesktopSelection()) return;
        var removedShortcuts = new LinkedHashMap<String, String>();
        for (var program : selectedDesktopShortcuts) {
            if (removableShortcut(program)) removedShortcuts.put(program.id().toString(), program.title());
        }
        files.recycle(List.copyOf(selectedDesktopFiles), removedShortcuts);
        selectDesktopItem(null, null);
        clearShortcutClick();
        updateDesktopFiles();
        KuaYueOsSound.RECYCLE.play();
    }

    void pasteDesktopFiles() throws IOException {
        var pasted = files.paste(KuaYueFiles.DESKTOP);
        selectDesktopItem(null, null);
        pasted.forEach(entry -> selectedDesktopFiles.add(entry.id()));
        updateDesktopFiles();
    }

    boolean desktopClipboard(int key) throws IOException {
        if (files == null) return false;
        if (Screen.isSelectAll(key)) {
            selectDesktopItem(null, null);
            selectedDesktopFiles.addAll(desktopFileSlots.values());
            for (var program : shortcuts) {
                if (removableShortcut(program)) selectedDesktopShortcuts.add(program);
            }
            return true;
        }
        if (Screen.isPaste(key)) {
            if (files.canPaste(KuaYueFiles.DESKTOP)) pasteDesktopFiles();
            return true;
        }
        if (Screen.isCopy(key) || Screen.isCut(key)) {
            copyDesktopSelection(Screen.isCut(key));
            return true;
        }
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_DELETE && canRecycleDesktopSelection()) {
            recycleDesktopSelection();
            return true;
        }
        return false;
    }

    void paintWindows(GuiGraphics graphics, Program active) {
        for (var entry : windows.entrySet()) {
            if (!entry.getKey().equals(active) && !minimized.contains(entry.getKey())
                    && entry.getValue() instanceof Window window) {
                window.paintWindow(graphics, false);
            }
        }
    }

    void clearShortcutClick() {
        lastClickedShortcut = null;
        lastClickedFile = null;
    }

    int startShortcutDropSlot(KuaYueDesktop.Viewport viewport, double x, double y, Program program) {
        if (files == null || !removableShortcut(program) || !available(program)
                || !viewport.insideWorkArea(x, y) || windowAt(x, y) != null) return -1;
        int slot = KuaYueDesktop.shortcutDropSlot(viewport, x, y);
        return (shortcuts[slot] == null || program.equals(shortcuts[slot])) && desktopFile(slot) == null ? slot : -1;
    }

    void placeDesktopShortcut(Program program, int slot) throws IOException {
        if (files == null || !removableShortcut(program) || !available(program) || slot < 0 || slot >= shortcuts.length
                || shortcuts[slot] != null && !program.equals(shortcuts[slot]) || desktopFile(slot) != null) return;
        var position = KuaYueDesktop.shortcutPosition(slot);
        String id = program.id().toString();
        if (program.equals(shortcuts[slot]) && position.equals(files.preferredShortcutPosition(id))) return;
        files.placeShortcut(id, program.title(), position);
        int oldSlot = Arrays.asList(shortcuts).indexOf(program);
        if (oldSlot >= 0) shortcuts[oldSlot] = null;
        shortcuts[slot] = program;
    }

    Program shortcutAt(int slot) { return shortcuts[slot]; }
    ShortcutDrag shortcutDrag() { return shortcutDrag; }
    String shortcutDragError() { return shortcutDragError; }

    private void cancelShortcutDrag() {
        shortcutPress = null;
        shortcutDrag = null;
        desktopMarquee = null;
    }

    void clickDesktop(KuaYueDesktop.Viewport viewport, double mouseX, double mouseY) {
        cancelShortcutDrag();
        shortcutDragError = "";
        if (!viewport.insideWorkArea(mouseX, mouseY)) {
            clearShortcutClick();
            return;
        }
        var window = windowAt(mouseX, mouseY);
        if (window != null) {
            clearShortcutClick();
            focusWindow(window);
            return;
        }
        if (!(currentScreen() instanceof KuaYueOsScreen)) open(null);
        int slot = KuaYueDesktop.shortcutHit(viewport, mouseX, mouseY);
        var program = slot < 0 ? null : shortcutAt(slot);
        var file = slot < 0 ? null : desktopFile(slot);
        if (Screen.hasControlDown() && (file != null || removableShortcut(program))) {
            selectedDesktopShortcuts.removeIf(item -> !removableShortcut(item));
            if (file != null) {
                if (!selectedDesktopFiles.remove(file.id())) selectedDesktopFiles.add(file.id());
            } else if (!selectedDesktopShortcuts.remove(program)) selectedDesktopShortcuts.add(program);
            clearShortcutClick();
            return;
        }
        if (!isSelectedDesktopItem(program, file)) selectDesktopItem(program, file);
        if (program == null && file == null) {
            clearShortcutClick();
            desktopMarquee = new KuaYueMarquee((float) ((mouseX - viewport.x()) / viewport.scale()),
                    (float) ((mouseY - viewport.y()) / viewport.scale()));
            return;
        }
        shortcutPress = new ShortcutPress(slot, program, file == null ? null : file.id(), mouseX, mouseY);
    }

    private ShortcutDrag dragPosition(KuaYueDesktop.Viewport viewport, double mouseX, double mouseY) {
        int source = shortcutPress.slot();
        int x = KuaYueDesktop.shortcutX(source) + (int) Math.round((mouseX - shortcutPress.x()) / viewport.scale());
        int y = KuaYueDesktop.shortcutY(source) + (int) Math.round((mouseY - shortcutPress.y()) / viewport.scale());
        int target = -1;
        if (viewport.insideWorkArea(mouseX, mouseY) && windowAt(mouseX, mouseY) == null) {
            int hovered = KuaYueDesktop.shortcutSlot(viewport, mouseX, mouseY);
            if (hovered >= 0 && RECYCLE.equals(shortcutAt(hovered))) {
                var file = desktopFile(source);
                boolean recyclable = removableShortcut(shortcutPress.program())
                        || file != null && file.id().equals(shortcutPress.file())
                        && !KuaYueFiles.system(file.id()) && !files.inRecycle(file.id());
                return new ShortcutDrag(source, recyclable ? hovered : -1, x, y, recyclable);
            }
            int snapped = KuaYueDesktop.nearestShortcutSlot(x, y);
            if (snapped == source || shortcutAt(snapped) == null && desktopFile(snapped) == null) target = snapped;
        }
        return new ShortcutDrag(source, target, x, y, false);
    }

    private boolean movedPastThreshold(KuaYueDesktop.Viewport viewport, double x, double y) {
        return Math.hypot(x - shortcutPress.x(), y - shortcutPress.y()) >= 4 * viewport.scale();
    }

    private void updateDesktopMarquee(KuaYueDesktop.Viewport viewport, double mouseX, double mouseY) {
        float x = (float) ((mouseX - viewport.x()) / viewport.scale());
        float y = (float) ((mouseY - viewport.y()) / viewport.scale());
        desktopMarquee.move(Math.clamp(x, 0, KuaYueDesktop.WIDTH - 1),
                Math.clamp(y, 0, KuaYueDesktop.HEIGHT - KuaYueDesktop.TASKBAR_HEIGHT - 1));
        selectedDesktopFiles.clear();
        selectedDesktopShortcuts.clear();
        for (int slot = 0; slot < shortcuts.length; slot++) {
            if (!KuaYueDesktop.intersectsShortcut(desktopMarquee, slot)) continue;
            var program = shortcuts[slot];
            if (removableShortcut(program)) selectedDesktopShortcuts.add(program);
            String file = desktopFileSlots.get(slot);
            if (file != null) selectedDesktopFiles.add(file);
        }
    }

    boolean dragShortcut(KuaYueDesktop.Viewport viewport, double mouseX, double mouseY, int button) {
        if (button == 0 && desktopMarquee != null) {
            updateDesktopMarquee(viewport, mouseX, mouseY);
            return true;
        }
        if (button != 0 || shortcutPress == null) return false;
        if (shortcutDrag != null || movedPastThreshold(viewport, mouseX, mouseY)) {
            clearShortcutClick();
            shortcutDrag = dragPosition(viewport, mouseX, mouseY);
        }
        return true;
    }

    boolean releaseShortcut(KuaYueDesktop.Viewport viewport, double mouseX, double mouseY, int button) {
        if (button == 0 && desktopMarquee != null) {
            updateDesktopMarquee(viewport, mouseX, mouseY);
            desktopMarquee = null;
            return true;
        }
        if (button != 0 || shortcutPress == null) return false;
        var press = shortcutPress;
        if (shortcutDrag != null || movedPastThreshold(viewport, mouseX, mouseY)) {
            var drop = dragPosition(viewport, mouseX, mouseY);
            cancelShortcutDrag();
            clearShortcutClick();
            if (drop.recycle()) recycleDroppedFiles();
            else if (drop.target() >= 0 && drop.target() != press.slot()) moveShortcut(press, drop.target());
        } else {
            cancelShortcutDrag();
            if (KuaYueDesktop.shortcutHit(viewport, mouseX, mouseY) == press.slot()) {
                if (desktopSelectionSize() > 1) selectDesktopItem(press.program(), desktopFile(press.slot()));
                clickShortcut(press);
            } else clearShortcutClick();
        }
        return true;
    }

    private void recycleDroppedFiles() {
        try {
            recycleDesktopSelection();
        } catch (IOException | IllegalArgumentException e) {
            shortcutDragError = "无法将文件移入回收站。";
            KuaYueOsSound.CHORD.play();
        }
    }

    private void moveShortcut(ShortcutPress press, int target) {
        if (press.program() != null && press.program().equals(shortcuts[press.slot()])) {
            if (removableShortcut(press.program())) {
                try {
                    placeDesktopShortcut(press.program(), target);
                } catch (IOException e) {
                    shortcutDragError = "无法保存桌面快捷方式。";
                    KuaYueOsSound.CHORD.play();
                }
            } else {
                shortcuts[target] = press.program();
                shortcuts[press.slot()] = null;
            }
        } else if (press.file() != null && desktopFileSlots.remove(press.slot(), press.file())) {
            desktopFileSlots.put(target, press.file());
        }
    }

    private void clickShortcut(ShortcutPress press) {
        long now = System.nanoTime();
        boolean repeated = now - lastShortcutClickNanos <= 500_000_000L;
        if (press.program() != null && press.program().equals(shortcuts[press.slot()])) {
            boolean open = repeated && press.program().equals(lastClickedShortcut);
            clearShortcutClick();
            if (open) {
                KuaYueOsSound.DOUBLE_CLICK.play();
                open(press.program());
                return;
            }
            lastClickedShortcut = press.program();
        } else {
            var file = desktopFile(press.slot());
            boolean open = repeated && press.file() != null && press.file().equals(lastClickedFile);
            clearShortcutClick();
            if (file == null || !file.id().equals(press.file())) return;
            if (open) {
                KuaYueOsSound.DOUBLE_CLICK.play();
                openFile(file);
                return;
            }
            lastClickedFile = press.file();
        }
        lastShortcutClickNanos = now;
    }

    private Program windowAt(double x, double y) {
        for (var entry : windows.sequencedEntrySet().reversed()) {
            if (!minimized.contains(entry.getKey()) && entry.getValue() instanceof Window window
                    && window.containsWindowPoint(x, y)) return entry.getKey();
        }
        return null;
    }

    void minimize(Program program) {
        minimized.add(program);
        activateTopWindow();
    }

    void close(Program program) {
        hiddenByShowDesktop.remove(program);
        minimized.remove(program);
        windows.remove(program);
        activateTopWindow();
    }

    private void activateTopWindow() {
        for (var program : windows.sequencedKeySet().reversed()) {
            if (!minimized.contains(program)) {
                focusWindow(program);
                return;
            }
        }
        open(null);
    }

    void finishReservationLogin(String operator) {
        var screen = new ReservationScreen(this, operator);
        windows.put(program(RESERVATION.id()), screen);
        showScreen(screen);
    }

    void finishWorkstationLogin(Program program, String operator) {
        var screen = new WorkstationScreen(this, program, operator);
        windows.put(program, screen);
        showScreen(screen);
    }

    boolean pendingSaleSeat(TicketOfficeModel.Train train, String date, TicketOfficeModel.Seat seat) {
        return pendingSaleSeat(train, date, seat, null);
    }

    boolean pendingSaleSeat(TicketOfficeModel.Train train, String date, TicketOfficeModel.Seat seat,
                            TicketOfficeScreen except) {
        return java.util.stream.Stream.of(windows.get(SALE), windows.get(EMERGENCY))
                .anyMatch(screen -> screen instanceof TicketOfficeScreen sale && sale != except && sale.pendingSeat(train, date, seat));
    }

    void showEmergencyRefund(TicketOfficeScreen sale, String operator) {
        var screen = new TicketRefundScreen(this, operator, () -> resumeEmergencySale(sale));
        windows.put(EMERGENCY, screen);
        showScreen(screen);
    }

    void showEmergencyVouchers(TicketOfficeScreen sale, String operator) {
        var screen = new WorkstationScreen(this, EMERGENCY, operator, () -> resumeEmergencySale(sale));
        windows.put(EMERGENCY, screen);
        showScreen(screen);
    }

    private void resumeEmergencySale(TicketOfficeScreen sale) {
        windows.put(EMERGENCY, sale);
        open(EMERGENCY);
    }

    void finishRefundLogin(String operator) {
        var screen = new TicketRefundScreen(this, operator);
        windows.put(REFUND, screen);
        showScreen(screen);
    }

    void finishBoot(Program program) {
        booted = true;
        open(program);
    }

    List<String> users() {
        return accounts == null ? List.of() : accounts.names();
    }

    String signIn(String name, char[] password, boolean create) {
        try {
            if (accounts == null) return accountError;
            if (create) {
                if (accounts.contains(name)) return "用户名已存在。";
                accounts.create(name, password);
            } else if (!accounts.verify(name, password)) {
                return "用户名或密码不正确。";
            }
            var directory = Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("kuayueos2000").resolve("files");
            try {
                files = monitor == null ? new KuaYueFiles(directory, name) : new KuaYueFiles(monitor);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException("Cannot load the KuaYueOS user filesystem", e);
            }
            Arrays.fill(shortcuts, null);
            desktopFileSlots.clear();
            user = name;
            selectDesktopItem(null, null);
            cancelShortcutDrag();
            clearShortcutClick();
            updateDesktopFiles();
            return "";
        } catch (IOException e) {
            return "无法保存本机账户。";
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private boolean saveEditors() {
        for (var entry : List.copyOf(windows.entrySet())) {
            boolean saved = switch (entry.getValue()) {
                case DesktopUtilityScreen utility -> utility.saveIfDirty();
                case KuaYueNetworkScreen console -> console.saveEditorIfDirty();
                default -> true;
            };
            if (!saved) {
                focusWindow(entry.getKey());
                return false;
            }
        }
        return true;
    }

    private boolean destroyWindows(boolean force) {
        if (!force) {
            if (!saveEditors()) return false;
            for (var entry : List.copyOf(windows.entrySet())) {
                if (entry.getValue() instanceof TicketOfficeScreen ticket && !ticket.canCloseForSession()) {
                    focusWindow(entry.getKey());
                    return false;
                }
            }
        }
        var closing = List.copyOf(windows.values());
        windows.clear();
        minimized.clear();
        hiddenByShowDesktop.clear();
        for (var screen : closing) {
            try {
                screen.removed();
            } catch (RuntimeException ignored) {
                // Keep shutdown/recovery resilient if an individual window fails teardown.
            }
        }
        return true;
    }

    void logOff() {
        if (!destroyWindows(false)) return;
        if (!user.isEmpty()) KuaYueOsSound.LOGOUT.play();
        user = "";
        files = null;
        updateDesktopFiles();
        open(null);
    }

    void shutDown() {
        if (!destroyWindows(false)) return;
        booted = false;
        user = "";
        showScreen(outside);
    }

    void restart() {
        if (!destroyWindows(false)) return;
        booted = false;
        user = "";
        open(null);
    }

    void restartAfterStop() {
        resetAfterStop();
        recoveryBoot = true;
        try {
            open(null);
        } catch (RuntimeException error) {
            KuaYueOsRecovery.failedLaunch(this, outside, this::restartAfterStop, error);
        }
    }

    void exitAfterStop() {
        resetAfterStop();
        showScreen(outside);
    }

    private void resetAfterStop() {
        destroyWindows(true);
        booted = false;
        user = "";
        files = null;
        updateDesktopFiles();
        cancelShortcutDrag();
        clearShortcutClick();
    }
}
