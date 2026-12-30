package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.KuaYueFiles;
import cn.kycraft.kuayue.content.booking.KynFeed;
import cn.kycraft.kuayue.content.booking.KynNetwork;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** The KuaYueOS command shell and KYN's in-game instant messaging client. */
final class KuaYueNetworkScreen extends Screen implements KuaYueOsSession.Window {
    private static final int CONSOLE_HEIGHT = 250;
    private static final int MESSENGER_HEIGHT = 278;
    private static final int ROW = 13, CONTACT_ROWS = 10, ROSTER_Y = 71;
    private static final int ACTIONS_Y = ROSTER_Y + CONTACT_ROWS * ROW + 4;
    private static final int ADD_Y = ACTIONS_Y + 14, CHAT_Y = ADD_Y + 15, STATUS_Y = CHAT_Y + 18;
    private static final int INPUT_Y = MESSENGER_HEIGHT - 28;
    private static final int TRANSCRIPT_ROWS = 14;
    private static final int MENU_WIDTH = 119;
    private static final int CONSOLE_ROWS = 19;
    private static final long DOUBLE_CLICK_MS = 400;
    private enum Menu { NONE, FILE, ACTIONS, HELP, PRESENCE }
    private record RosterRow(String label, String name, boolean online) {}
    private static final int TERMINAL_BG = 0xFF000000, TERMINAL_INK = 0xFFC0C0C0;
    private final KuaYueOsSession os;
    private final KuaYueOsSession.Program program;
    private final boolean messenger;
    private final int windowWidth, windowHeight;
    private final KuaYueDesktop.WindowBounds bounds = new KuaYueDesktop.WindowBounds();
    @Override public KuaYueDesktop.WindowBounds windowBounds() { return bounds; }
    private final KuaYueTextField input = new KuaYueTextField(219);
    private record OutputLine(String text, boolean ascii) {}
    private record OutputRow(net.minecraft.util.FormattedCharSequence text, String ascii) {}

    private static final int ASCII_CELL = 7;
    private final ArrayDeque<OutputLine> lines = new ArrayDeque<>();
    private final List<String> history = new ArrayList<>();
    private final LinkedHashSet<String> contacts = new LinkedHashSet<>();
    private final LinkedHashMap<String, ArrayDeque<String>> conversations = new LinkedHashMap<>();
    private final LinkedHashSet<String> unread = new LinkedHashSet<>();
    private KuaYueDesktop.Viewport viewport;
    private List<String> online = List.of();
    private CompoundTag presence = new CompoundTag();
    private int myPresence;
    private List<KynFeed.Entry> articles = List.of();
    private String contact;
    private String status = "";
    private String folder = KuaYueFiles.SYSTEM_DISK;
    private String pendingBoard;
    private long boardDeadline;
    private CompoundTag lastSnapshot;
    private Connection connection;
    private int historyIndex, scroll, contactOffset, refreshTicks;
    private OutlinkBodyEditor textEditor;
    private KuaYueFiles.Entry editedFile;
    private Destination editDestination;
    private String savedText, editNotice;
    private boolean discardArmed;
    private KynRailwayMud mud;
    private boolean playingMud;
    private boolean bbs, addingContact, chatting, dragging, showHelp;
    private boolean showOnline = true, showOffline = true;
    private Menu menu = Menu.NONE;
    private String lastClickedContact;
    private long lastClick;
    private String historyDraft = "";
    private double dragX, dragY;

    KuaYueNetworkScreen(KuaYueOsSession os, KuaYueOsSession.Program program) {
        super(Component.literal(program.title()));
        this.os = os;
        this.program = program;
        messenger = program.equals(KuaYueOsSession.MESSENGER);
        windowWidth = messenger ? 210 : 446;
        windowHeight = messenger ? MESSENGER_HEIGHT : CONSOLE_HEIGHT;
        print("KuaYueOS2000 命令提示符 [版本 5.00]");
        print("版权所有(C) 2026 KuaYue Team");
        print("");
    }

    @Override public void presentation(CompoundTag view, boolean restore) {
        if (messenger) return;
        input.presentation(view, "input", restore);
        if (!restore) {
            view.putString("cwd", folder);
            view.putInt("scroll", scroll);
            view.putString("draft", historyDraft);
            view.putInt("index", historyIndex);
            var commands = new ListTag();
            for (var line : history) commands.add(StringTag.valueOf(line));
            view.put("history", commands);
            view.putBoolean("bbs", bbs);
            if (mud != null) view.putIntArray("mud", mud.snapshot());
            view.putBoolean("playing", playingMud);
            if (textEditor != null) captureEditor(view);
            // Keep the newest scrollback that fits after the interactive state.
            int budget = 131072 - view.sizeInBytes() - 512;
            if (view.contains("editor")) budget += view.get("editor").sizeInBytes();
            var output = new ListTag();
            for (var it = lines.descendingIterator(); it.hasNext();) {
                var line = it.next();
                String value = line.text();
                if (value.length() > 2047) value = value.substring(0, 2046) + "…";
                var encoded = StringTag.valueOf((line.ascii() ? "1" : "0") + value);
                budget -= encoded.sizeInBytes() + 8;
                if (budget < 0) break;
                output.add(0, encoded);
            }
            view.put("output", output);
            return;
        }
        // Restore the terminal without submitting a command, fetching a page or saving a file.
        var directory = os.files.entry(view.getString("cwd"));
        folder = directory != null && directory.kind() == KuaYueFiles.Kind.DIRECTORY
                && !os.files.inRecycle(directory.id()) ? directory.id() : KuaYueFiles.SYSTEM_DISK;
        history.clear();
        var commands = view.getList("history", Tag.TAG_STRING);
        for (int i = 0; i < Math.min(50, commands.size()); i++) {
            String line = commands.getString(i);
            if (line.length() <= 219) history.add(line);
        }
        historyIndex = Math.clamp(view.getInt("index"), 0, history.size());
        historyDraft = view.getString("draft");
        lines.clear();
        var output = view.getList("output", Tag.TAG_STRING);
        for (int i = 0; i < Math.min(160, output.size()); i++) {
            var line = output.getString(i);
            if (!line.isEmpty()) lines.addLast(new OutputLine(line.substring(1), line.startsWith("1")));
        }
        scroll = Math.clamp(view.getInt("scroll"), 0, 131072);
        bbs = view.getBoolean("bbs");
        if (!bbs) pendingBoard = null;
        mud = KynRailwayMud.restore(view.getIntArray("mud"));
        playingMud = bbs && mud != null && view.getBoolean("playing");
        followEditor(view);
    }

    private void captureEditor(CompoundTag view) {
        if (editedFile != null) view.putString("file", editedFile.id());
        else {
            view.putString("directory", editDestination.folder());
            view.putString("filename", editDestination.name());
        }
        view.putString("notice", editNotice);
        textEditor.selection(view, false);
        String draft = textEditor.getValue();
        var chunks = new ListTag();
        for (int start = 0; start < draft.length(); start += 2048)
            chunks.add(StringTag.valueOf(draft.substring(start, Math.min(start + 2048, draft.length()))));
        view.put("editor", chunks);
    }

    private void followEditor(CompoundTag view) {
        if (!view.contains("editor", Tag.TAG_LIST)) {
            textEditor = null;
            editedFile = null;
            editDestination = null;
            return;
        }
        var target = os.files.entry(view.getString("file"));
        var destination = new Destination(view.getString("directory"), view.getString("filename"));
        if (view.contains("file")) {
            if (target == null || target.kind() != KuaYueFiles.Kind.TEXT || os.files.inRecycle(target.id())) return;
        } else {
            var directory = os.files.entry(destination.folder());
            if (destination.name().isBlank() || directory == null || directory.kind() != KuaYueFiles.Kind.DIRECTORY
                    || os.files.inRecycle(directory.id())) return;
        }
        var chunks = view.getList("editor", Tag.TAG_STRING);
        var draft = new StringBuilder();
        for (int i = 0; i < chunks.size(); i++) draft.append(chunks.getString(i));
        if (textEditor == null || (target != null ? editedFile == null || !target.id().equals(editedFile.id())
                : !destination.equals(editDestination))) {
            beginEditing(target, target == null ? destination : null);
        }
        String text = draft.toString();
        if (target != null && target.content().equals(text)) {
            editedFile = target;
            savedText = text;
        }
        if (!textEditor.getValue().equals(text)) textEditor.setValue(text);
        textEditor.selection(view, true);
        editNotice = view.getString("notice");
    }

    @Override protected void init() {
        var current = KuaYueDesktop.viewport(width, height);
        if (!current.equals(viewport)) {
            viewport = current;
            bounds.layout(viewport, 0, 0, windowWidth, windowHeight);
        }
        dragging = false;
        updateConnection();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        if (textEditor == null || closeEditor()) os.close(program);
    }

    private double localX(double x) { return (x - bounds.x()) / bounds.scaleX(); }
    private double localY(double y) { return (y - bounds.y()) / bounds.scaleY(); }
    private static boolean hit(double x, double y, int left, int top, int w, int h) {
        return x >= left && y >= top && x < left + w && y < top + h;
    }

    @Override public boolean containsWindowPoint(double x, double y) {
        return bounds.ready() && hit(localX(x), localY(y), 0, 0, windowWidth, windowHeight);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        KuaYueDesktop.paintBehindWindow(g, font, width, height, os, program);
        paintWindow(g, true);
    }

    @Override public void paintWindow(GuiGraphics g, boolean active) {
        if (!bounds.ready()) return;
        viewport.clipWorkArea(g);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(bounds.x(), bounds.y(), 0);
        pose.scale(bounds.scaleX(), bounds.scaleY(), 1);
        TrsSkin.rect(g, 0, 0, windowWidth, windowHeight, TrsSkin.SILVER);
        TrsSkin.raised(g, 0, 0, windowWidth, windowHeight);
        TrsSkin.titleBar(g, 3, 3, windowWidth - 6, 16, active);
        KuaYueDesktop.programIcon(g, 6, 5, program.icon(), 12);
        TrsSkin.textIn(g, font, program.title(), 22, 3, 16, TrsSkin.WHITE);
        TrsSkin.button(g, font, "–", windowWidth - 34, 5, 13, 12, true, false);
        TrsSkin.closeButton(g, windowWidth - 19, 5, 13, 12, false);
        if (messenger) paintMessenger(g, active);
        else if (textEditor != null) paintEditor(g);
        else paintTerminal(g, active);
        pose.popPose();
        g.disableScissor();
    }

    private String prompt() {
        if (playingMud) return "KYN MUD>";
        return bbs ? "KYN BBS>" : os.files.location(folder) + ">";
    }

    private String visiblePrompt() {
        return font.plainSubstrByWidth(prompt(), windowWidth / 2);
    }

    private List<net.minecraft.util.FormattedCharSequence> wrap(Iterable<String> source, int textWidth) {
        var wrapped = new ArrayList<net.minecraft.util.FormattedCharSequence>();
        for (String line : source) wrapped.addAll(font.split(Component.literal(line), textWidth));
        return wrapped;
    }

    private List<OutputRow> consoleRows() {
        var rows = new ArrayList<OutputRow>();
        for (var line : lines) {
            if (line.ascii()) rows.add(new OutputRow(null, line.text()));
            else for (var row : font.split(Component.literal(line.text()), windowWidth - 18)) {
                rows.add(new OutputRow(row, null));
            }
        }
        return rows;
    }

    private void paintTerminal(GuiGraphics g, boolean active) {
        TrsSkin.rect(g, 4, 20, windowWidth - 8, windowHeight - 24, TERMINAL_BG);
        var wrapped = consoleRows();
        int end = Math.max(0, wrapped.size() - scroll);
        int start = Math.max(0, end - (CONSOLE_ROWS - 1));
        int y = 24;
        for (int i = start; i < end; i++, y += 11) {
            var row = wrapped.get(i);
            if (row.ascii() == null) g.drawString(font, row.text(), 8, y + 1, TERMINAL_INK, false);
            else {
                for (int column = 0; column < row.ascii().length(); column++) {
                    char glyph = row.ascii().charAt(column);
                    if (glyph != ' ') {
                        g.drawString(font, String.valueOf(glyph), 8 + ASCII_CELL * column, y + 1, TERMINAL_INK, false);
                    }
                }
            }
        }
        if (scroll == 0) {
            String prefix = visiblePrompt();
            int left = 8 + font.width(prefix);
            TrsSkin.textIn(g, font, prefix, 8, y, 11, TERMINAL_INK);
            input.paintConsole(g, font, left, y, windowWidth - left - 12, 11, active, TERMINAL_INK);
        }
    }

    private List<RosterRow> roster() {
        var rows = new ArrayList<RosterRow>();
        for (boolean connected : List.of(true, false)) {
            var names = contacts.stream().filter(name -> online.contains(name) == connected).toList();
            boolean expanded = connected ? showOnline : showOffline;
            rows.add(new RosterRow((expanded ? "− " : "+ ") + (connected ? "在线" : "离线")
                    + " (" + names.size() + ")", null, connected));
            if (expanded) {
                for (String name : names) rows.add(new RosterRow(name, name, connected));
            }
        }
        return rows;
    }

    private void paintMessenger(GuiGraphics g, boolean active) {
        TrsSkin.textIn(g, font, "文件(F)", 9, 20, 16, TrsSkin.BLACK);
        TrsSkin.textIn(g, font, "操作(A)", 59, 20, 16, TrsSkin.BLACK);
        TrsSkin.textIn(g, font, "帮助(H)", 109, 20, 16, TrsSkin.BLACK);
        TrsSkin.sunken(g, 6, 37, windowWidth - 12, windowHeight - 43);
        TrsSkin.rect(g, 8, 39, windowWidth - 16, windowHeight - 47, TrsSkin.WHITE);
        if (showHelp) {
            TrsSkin.text(g, font, "KYN Messenger 帮助", 15, 49, TrsSkin.NAVY);
            TrsSkin.text(g, font, "双击联系人可打开会话。", 15, 73, TrsSkin.BLACK);
            TrsSkin.text(g, font, "在操作菜单中可添加玩家。", 15, 89, TrsSkin.BLACK);
            TrsSkin.text(g, font, "在会话中按 Enter 发送消息。", 15, 105, TrsSkin.BLACK);
            paintBack(g);
        } else if (addingContact || chatting) {
            paintConversation(g, active);
        } else {
            paintRoster(g);
        }
        if (menu != Menu.NONE) {
            String[] items = menuItems();
            int left = menuLeft(), top = menuTop();
            int menuHeight = items.length * 15 + 4;
            TrsSkin.rect(g, left, top, MENU_WIDTH, menuHeight, TrsSkin.SILVER);
            TrsSkin.raised(g, left, top, MENU_WIDTH, menuHeight);
            for (int i = 0; i < items.length; i++) {
                TrsSkin.textIn(g, font, items[i], left + 6, top + 2 + i * 15, 15, TrsSkin.BLACK);
            }
        }
    }

    private void paintRoster(GuiGraphics g) {
        KuaYueDesktop.programIcon(g, 13, 44, program.icon(), 16);
        TrsSkin.text(g, font, "我的状态", 36, 43, 0xFF405669);
        String name = minecraft.player == null ? os.user : minecraft.player.getGameProfile().getName();
        String label = name + " (" + (messengerAvailable() ? presenceLabel(myPresence) : "离线") + ")  ▾";
        TrsSkin.text(g, font, font.plainSubstrByWidth(label, windowWidth - 48), 36, 55, TrsSkin.BLACK);
        TrsSkin.rect(g, 8, 67, windowWidth - 16, 2, 0xFF7197B4);
        var rows = roster();
        int offset = Math.min(contactOffset, Math.max(0, rows.size() - CONTACT_ROWS));
        for (int i = 0; i < CONTACT_ROWS && i + offset < rows.size(); i++) {
            RosterRow row = rows.get(i + offset);
            int y = ROSTER_Y + i * ROW;
            boolean selected = row.name() != null && row.name().equals(contact);
            if (selected) TrsSkin.rect(g, 22, y, windowWidth - 33, ROW, TrsSkin.NAVY);
            int x = row.name() == null ? 14 : 37;
            if (row.name() != null) {
                TrsSkin.rect(g, 26, y + 4, 5, 5, unread.contains(row.name()) ? 0xFFF2A044
                        : row.online() ? 0xFF377954 : 0xFF888888);
            }
            TrsSkin.textIn(g, font, font.plainSubstrByWidth(row.label(), windowWidth - x - 12),
                    x, y, ROW, selected ? TrsSkin.WHITE : TrsSkin.NAVY);
        }
        TrsSkin.rect(g, 8, ACTIONS_Y, windowWidth - 16, 14, 0xFFD1E2F2);
        TrsSkin.textIn(g, font, "快捷操作", 14, ACTIONS_Y, 14, TrsSkin.NAVY);
        TrsSkin.textIn(g, font, "+ 添加联系人", 14, ADD_Y, 15, TrsSkin.BLACK);
        TrsSkin.textIn(g, font, "› 发送即时消息", 14, CHAT_Y, 15, TrsSkin.BLACK);
        TrsSkin.rect(g, 8, STATUS_Y, windowWidth - 16, 18, 0xFFE5ECF1);
        TrsSkin.textIn(g, font, status.isEmpty() ? "KYN Messenger" :
                font.plainSubstrByWidth(status, windowWidth - 28), 14, STATUS_Y, 18, TrsSkin.NAVY);
    }

    private void paintConversation(GuiGraphics g, boolean active) {
        paintBack(g);
        TrsSkin.textIn(g, font, addingContact ? "添加联系人" : contact, 69, 42, 17, TrsSkin.NAVY);
        if (addingContact) {
            TrsSkin.text(g, font, "输入 Minecraft 玩家名。", 15, 77, TrsSkin.BLACK);
        } else {
            var messages = wrap(conversations.getOrDefault(contact, new ArrayDeque<>()), windowWidth - 30);
            int end = Math.max(0, messages.size() - scroll);
            for (int i = Math.max(0, end - TRANSCRIPT_ROWS), y = 65; i < end; i++, y += 11) {
                g.drawString(font, messages.get(i), 15, y, TrsSkin.BLACK, false);
            }
        }
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(status, windowWidth - 27), 13, INPUT_Y - 19, 18, TrsSkin.NAVY);
        input.paint(g, font, 10, INPUT_Y, windowWidth - 68, 18, active);
        TrsSkin.button(g, font, addingContact ? "添加" : "发送", windowWidth - 55, INPUT_Y, 45, 18, true, false);
    }

    private void paintBack(GuiGraphics g) {
        TrsSkin.button(g, font, "‹ 联系人", 11, 42, 54, 17, true, false);
    }

    private String[] menuItems() {
        return switch (menu) {
            case FILE -> new String[]{"关闭窗口"};
            case ACTIONS -> new String[]{"添加联系人", "发送即时消息"};
            case HELP -> new String[]{"使用帮助"};
            case PRESENCE -> new String[]{"在线", "离开", "忙碌"};
            case NONE -> new String[0];
        };
    }

    private int menuLeft() {
        return switch (menu) {
            case ACTIONS -> 56;
            case HELP -> Math.min(106, windowWidth - MENU_WIDTH - 6);
            default -> 8;
        };
    }

    private int menuTop() { return menu == Menu.PRESENCE ? 67 : 36; }

    private void beginAdd() {
        addingContact = true;
        showHelp = false;
        chatting = false;
        input.set("");
        status = "";
    }

    private void beginChat() {
        if (contact == null) {
            KuaYueOsSound.DING.play();
            status = "请先选择联系人。";
            return;
        }
        chatting = true;
        unread.remove(contact);
        status = "";
        scroll = 0;
    }

    private void returnToRoster() {
        chatting = addingContact = showHelp = false;
        input.set("");
        status = "";
        scroll = 0;
    }

    private static String presenceLabel(int value) {
        return switch (value) {
            case 1 -> "离开";
            case 2 -> "忙碌";
            default -> "在线";
        };
    }

    @Override public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return false;
        double x = localX(mx), y = localY(my);
        if (hit(x, y, windowWidth - 19, 5, 13, 12)) onClose();
        else if (hit(x, y, windowWidth - 34, 5, 13, 12)) os.minimize(program);
        else if (hit(x, y, 0, 0, windowWidth, 20)) {
            dragging = true;
            dragX = mx - bounds.x();
            dragY = my - bounds.y();
        } else if (messenger && containsWindowPoint(mx, my)) {
            clickMessenger(x, y);
        } else if (!messenger && containsWindowPoint(mx, my)) {
            if (textEditor != null) return textEditor.mouseClicked(x, y, button);
            int left = 8 + font.width(visiblePrompt());
            input.click(font, (float) (x - left), windowWidth - left - 12);
            scroll = 0;
        } else if (!containsWindowPoint(mx, my)) {
            if (!viewport.handleTaskbar(os, mx, my)) os.clickDesktop(viewport, mx, my);
        }
        return true;
    }

    private void clickMessenger(double x, double y) {
        if (menu != Menu.NONE) {
            Menu selected = menu;
            int index = (int) ((y - menuTop() - 2) / 15);
            boolean inside = hit(x, y, menuLeft(), menuTop() + 2, MENU_WIDTH, menuItems().length * 15);
            menu = Menu.NONE;
            if (inside) {
                switch (selected) {
                    case FILE -> onClose();
                    case ACTIONS -> {
                        if (index == 0) beginAdd();
                        else if (!chatting) {
                            addingContact = showHelp = false;
                            input.set("");
                            beginChat();
                        }
                    }
                    case HELP -> {
                        returnToRoster();
                        showHelp = true;
                    }
                    case PRESENCE -> {
                        if (messengerAvailable()) {
                            myPresence = index;
                            PacketDistributor.sendToServer(new KynNetwork.MessengerRequest("@status",
                                    List.of("online", "away", "busy").get(myPresence)));
                        }
                    }
                    default -> {}
                }
                return;
            }
        }
        if (hit(x, y, 7, 20, 149, 16)) {
            menu = x < 56 ? Menu.FILE : x < 106 ? Menu.ACTIONS : Menu.HELP;
        } else if (addingContact || chatting || showHelp) {
            if (hit(x, y, 11, 42, 54, 17)) returnToRoster();
            else if (!showHelp && hit(x, y, windowWidth - 55, INPUT_Y, 45, 18)) submit();
            else if (!showHelp && hit(x, y, 10, INPUT_Y, windowWidth - 68, 18)) {
                input.click(font, (float) (x - 14), windowWidth - 76);
            }
        } else if (messengerAvailable() && hit(x, y, 12, 41, windowWidth - 24, 24)) {
            menu = Menu.PRESENCE;
        } else if (hit(x, y, 9, ROSTER_Y, windowWidth - 18, CONTACT_ROWS * ROW)) {
            var rows = roster();
            int offset = Math.min(contactOffset, Math.max(0, rows.size() - CONTACT_ROWS));
            int index = offset + (int) (y - ROSTER_Y) / ROW;
            if (index >= rows.size()) return;
            RosterRow row = rows.get(index);
            if (row.name() == null) {
                if (row.online()) showOnline = !showOnline;
                else showOffline = !showOffline;
                lastClickedContact = null;
                contactOffset = Math.min(contactOffset, Math.max(0, roster().size() - CONTACT_ROWS));
            } else {
                contact = row.name();
                long now = System.currentTimeMillis();
                if (contact.equals(lastClickedContact) && now - lastClick <= DOUBLE_CLICK_MS) beginChat();
                lastClickedContact = contact;
                lastClick = now;
            }
        } else if (hit(x, y, 9, ADD_Y, windowWidth - 18, 15)) beginAdd();
        else if (hit(x, y, 9, CHAT_Y, windowWidth - 18, 15)) beginChat();
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (dragging && button == 0) bounds.move(x - dragX, y - dragY);
        else if (textEditor != null && textEditor.mouseDragged(localX(x), localY(y), button,
                dx / bounds.scaleX(), dy / bounds.scaleY())) return true;
        else return os.dragShortcut(viewport, x, y, button);
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (dragging) {
            dragging = false;
            return true;
        }
        if (textEditor != null) textEditor.mouseReleased(localX(x), localY(y), button);
        return os.releaseShortcut(viewport, x, y, button);
    }

    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (!containsWindowPoint(x, y) || vertical == 0) return false;
        if (textEditor != null) return textEditor.mouseScrolled(localX(x), localY(y), horizontal, vertical);
        int delta = vertical > 0 ? 3 : -3;
        if (messenger && !chatting && !addingContact && !showHelp) {
            contactOffset = Math.clamp(contactOffset - delta, 0, Math.max(0, roster().size() - CONTACT_ROWS));
        } else if (!messenger || chatting) {
            scrollOutput(delta);
        }
        return true;
    }

    private void scrollOutput(int delta) {
        int count = messenger ? wrap(conversations.getOrDefault(contact, new ArrayDeque<>()), windowWidth - 30).size()
                : consoleRows().size();
        int visibleRows = messenger ? TRANSCRIPT_ROWS : CONSOLE_ROWS - 1;
        scroll = Math.clamp(scroll + delta, 0, Math.max(0, count - visibleRows));
    }

    @Override public boolean charTyped(char c, int modifiers) {
        if (textEditor != null) {
            discardArmed = false;
            return textEditor.charTyped(c, modifiers);
        }
        if (!Character.isISOControl(c) && (!messenger || addingContact || chatting)) {
            input.insert(String.valueOf(c));
            if (!messenger) scroll = 0;
        }
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (os.runShortcut(key, modifiers)) return true;
        if (textEditor != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_F10) closeEditor();
            else if (key == GLFW.GLFW_KEY_S && hasControlDown()) saveTextEditor();
            else {
                discardArmed = false;
                textEditor.keyPressed(key, scan, modifiers);
            }
            return true;
        }
        if (messenger) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                if (menu != Menu.NONE) menu = Menu.NONE;
                else if (addingContact || chatting || showHelp) returnToRoster();
                else onClose();
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                if (addingContact || chatting) submit();
                else if (!showHelp) beginChat();
            } else if (key == GLFW.GLFW_KEY_F1) {
                returnToRoster();
                showHelp = true;
            } else if (addingContact || chatting) input.keyPressed(minecraft, key, modifiers);
            return true;
        }

        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) submit();
        else if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
            if (bbs) {
                scrollOutput(key == GLFW.GLFW_KEY_UP ? 1 : -1);
                return true;
            }
            if (historyIndex == history.size()) historyDraft = input.value();
            historyIndex = Math.clamp(historyIndex + (key == GLFW.GLFW_KEY_UP ? -1 : 1), 0, history.size());
            input.set(historyIndex == history.size() ? historyDraft : history.get(historyIndex));
        } else if (key == GLFW.GLFW_KEY_ESCAPE) input.set("");
        else if (Screen.isCopy(key) && !input.hasSelection()) {
            print(prompt() + input.value() + "^C");
            input.set("");
            if (bbs) leaveBbs();
        } else if (!input.keyPressed(minecraft, key, modifiers)) return super.keyPressed(key, scan, modifiers);
        scroll = 0;
        return true;
    }

    void runInitialCommand(String line, boolean closeAfter) {
        input.set(line);
        submit();
        if (closeAfter && !bbs && textEditor == null && os.currentScreen() == this) onClose();
    }

    private void submit() {
        String line = input.value().strip();
        if (line.isEmpty()) {
            if (!messenger) {
                print(prompt());
                input.set("");
                historyIndex = history.size();
            }
            return;
        }
        input.set("");
        scroll = 0;
        if (messenger) {
            if (addingContact) {
                if (!line.matches("[A-Za-z0-9_]{1,16}")) {
                    input.set(line);
                    status = "请输入有效的玩家名。";
                    KuaYueOsSound.DING.play();
                } else {
                    contact = online.stream().filter(line::equalsIgnoreCase).findFirst().orElse(line);
                    if (contacts.add(contact)) KuaYueOsSound.NOTIFY.play();
                    returnToRoster();
                }
            } else if (contact == null) {
                KuaYueOsSound.DING.play();
                status = "请先选择联系人。";
            } else if (!messengerAvailable()) {
                KuaYueOsSound.CHORD.play();
                input.set(line);
                status = "当前服务器未启用 KYN Messenger。";
            } else {
                PacketDistributor.sendToServer(new KynNetwork.MessengerRequest(contact, line));
                status = "正在发送…";
            }
            return;
        }
        if (history.size() == 50) history.removeFirst();
        history.add(line);
        historyIndex = history.size();
        print(prompt() + line);
        String[] words = line.split("\\s+", 2);
        String command = words[0].toLowerCase(Locale.ROOT);
        String argument = words.length > 1 ? words[1].strip() : "";
        if (bbs) bbsCommand(command, argument);
        else command(command, argument);
    }

    private void command(String command, String argument) {
        switch (command) {
            case "help", "?" -> {
                print("导航：dir [路径]  cd [路径]  tree [路径]  type <文件>");
                print("管理：mkdir <目录>  rmdir <空目录>  del <文件>");
                print("      ren <路径> <新名称>  copy <源> <目标>  move <源> <目标>");
                print("编辑：edit <文件>  （Ctrl+S 保存，F10 返回）");
                print("其他：echo  cls  ver  date  time  whoami  start  telnet  exit");
                print("带空格的路径请加双引号。del 和 rmdir 将项目移入回收站。");
            }
            case "cls" -> lines.clear();
            case "ver" -> print("KuaYueOS2000 [版本 5.00]");
            case "echo" -> print(argument.isEmpty() ? "ECHO 处于打开状态。" : argument);
            case "date" -> print(RailwayClock.date().toString());
            case "time" -> print(RailwayClock.displaySecond(RailwayClock.millis()));
            case "whoami" -> print(os.user);
            case "exit" -> onClose();
            case "dir", "cd", "type", "tree", "mkdir", "md", "rmdir", "rd", "del", "erase",
                    "ren", "rename", "copy", "move", "edit" -> fileCommand(command, argument);
            case "start" -> {
                if (!os.runTarget(argument)) print("找不到指定的程序或文件。");
            }
            case "telnet" -> {
                if (argument.equalsIgnoreCase("kyn") || argument.equalsIgnoreCase("bbs.kyn") || argument.equalsIgnoreCase("bbs.kyn 23")) {
                    bbs = true;
                    print("");
                    printAscii("         __[]__       +----------------+");
                    printAscii("    ____|_||_|_|__    |  K Y N  B B S  |");
                    printAscii("   /___o_____o___/----+----------------+");
                    printAscii("============================================");
                    print("↑ / ↓ 翻阅，help 查看栏目，mud 进入铁路文字冒险。");
                    requestBoard("news");
                } else print("用法：telnet bbs.kyn [23]");
            }
            default -> print("'" + command + "' 不是内部或外部命令，也不是可运行的程序或批处理文件。");
        }
    }

    private record Destination(String folder, String name) {}

    private void fileCommand(String command, String argument) {
        try {
            var files = os.files;
            if (files.entry(folder) == null || files.inRecycle(folder)) folder = KuaYueFiles.SYSTEM_DISK;
            var args = java.util.regex.Pattern.compile("\"([^\"]*)\"|([^\"\\s]+)|\"").matcher(argument);
            var paths = new ArrayList<String>();
            while (args.find()) {
                if (args.group(1) == null && args.group(2) == null) throw new IllegalArgumentException("路径的双引号未闭合。");
                paths.add(args.group(1) == null ? args.group(2) : args.group(1));
            }
            int count = paths.size();
            boolean optional = command.equals("dir") || command.equals("cd") || command.equals("tree");
            boolean pair = command.equals("ren") || command.equals("rename") || command.equals("copy") || command.equals("move");
            if (pair ? count != 2 : optional ? count > 1 : count != 1) {
                throw new IllegalArgumentException("参数数量有误，输入 help 查看用法。");
            }
            String path = paths.isEmpty() ? "." : paths.getFirst();
            var target = files.resolveAddress(path, folder);
            if (target != null && files.inRecycle(target.id())) throw new IllegalArgumentException("请先从回收站还原。");
            switch (command) {
                case "mkdir", "md" -> {
                    var dest = destination(path);
                    files.createExact(dest.folder(), KuaYueFiles.Kind.DIRECTORY, dest.name(), "");
                    print("目录已创建。");
                }
                case "edit" -> openEditor(target, path);
                default -> {
                    if (target == null) throw new IllegalArgumentException("找不到指定的路径。");
                    applyFileCommand(command, paths, target);
                }
            }
            if (!optional && !command.equals("type") && !command.equals("edit")) os.updateDesktopFiles();
        } catch (IllegalArgumentException | IOException error) {
            KuaYueOsSound.CHORD.play();
            print(error.getMessage() == null ? "文件操作失败。" : error.getMessage());
        }
    }

    private void applyFileCommand(String command, List<String> paths, KuaYueFiles.Entry target) throws IOException {
        var files = os.files;
        switch (command) {
            case "cd", "dir", "tree" -> {
                if (target.kind() != KuaYueFiles.Kind.DIRECTORY) throw new IllegalArgumentException("指定路径不是目录。");
                if (KuaYueFiles.FLOPPY_DRIVE.equals(target.id())) throw new IllegalArgumentException("A: 未插入软盘。");
                if (command.equals("cd") && !paths.isEmpty()) folder = target.id();
                else {
                    print(files.location(target.id()));
                    if (!command.equals("cd")) listDirectory(target.id(), command.equals("tree"));
                }
            }
            case "type" -> {
                if (target.kind() != KuaYueFiles.Kind.TEXT) throw new IllegalArgumentException("此文件不是文本文件。");
                for (String line : target.content().split("\\R", -1)) print(line);
            }
            case "rmdir", "rd", "del", "erase" -> {
                boolean directory = command.equals("rmdir") || command.equals("rd");
                if (directory != (target.kind() == KuaYueFiles.Kind.DIRECTORY)) {
                    throw new IllegalArgumentException(directory ? "指定路径不是目录。" : "请用 rmdir 删除空目录。");
                }
                if (directory && !files.children(target.id()).isEmpty()) throw new IllegalArgumentException("目录非空。");
                files.recycle(List.of(target.id()));
                KuaYueOsSound.RECYCLE.play();
                print("已移入回收站。");
            }
            case "ren", "rename" -> {
                files.rename(target.id(), paths.get(1));
                print("名称已更新。");
            }
            case "copy", "move" -> {
                String path = paths.get(1);
                var existing = files.resolveAddress(path, folder);
                if (existing != null && existing.kind() != KuaYueFiles.Kind.DIRECTORY
                        && !(command.equals("move") && existing.id().equals(target.id()))) {
                    throw new IllegalArgumentException("目标已存在。");
                }
                Destination dest = existing != null && existing.kind() == KuaYueFiles.Kind.DIRECTORY
                        ? new Destination(existing.id(), target.name()) : destination(path);
                var result = files.transfer(target.id(), dest.folder(), dest.name(), command.equals("move"));
                print(files.location(result.id()));
            }
            default -> throw new IllegalArgumentException("未知文件命令。");
        }
    }

    private Destination destination(String path) {
        String clean = path.replace('\\', '/');
        int separator = clean.lastIndexOf('/');
        String name = clean.substring(separator + 1);
        var parent = separator < 0 ? os.files.entry(folder)
                : os.files.resolveAddress(clean.substring(0, Math.max(1, separator)), folder);
        if (parent == null || !os.files.writableFolder(parent.id())) throw new IllegalArgumentException("目标目录不可写。");
        return new Destination(parent.id(), name);
    }

    private void listDirectory(String id, boolean recursive) {
        record Row(KuaYueFiles.Entry entry, int depth) {}
        var pending = new ArrayDeque<Row>();
        for (var entry : os.files.children(id)) pending.addLast(new Row(entry, 0));
        int shown = 0;
        while (!pending.isEmpty() && shown++ < 140) {
            var row = pending.removeFirst();
            var entry = row.entry();
            boolean directory = entry.kind() == KuaYueFiles.Kind.DIRECTORY;
            print("  ".repeat(Math.min(12, row.depth())) + (directory ? "<DIR>  " : "       ") + entry.name());
            if (recursive && directory) {
                for (var child : os.files.children(entry.id()).reversed()) pending.addFirst(new Row(child, row.depth() + 1));
            }
        }
        if (!pending.isEmpty()) print("目录输出过长，请指定更具体的路径。");
    }

    private void openEditor(KuaYueFiles.Entry target, String path) {
        if (target == null && !path.toLowerCase(Locale.ROOT).endsWith(".txt")) {
            target = os.files.resolveAddress(path + ".txt", folder);
        }
        if (target != null && (target.kind() != KuaYueFiles.Kind.TEXT || os.files.inRecycle(target.id()))) {
            throw new IllegalArgumentException("EDIT 只能编辑可用的文本文件。");
        }
        beginEditing(target, target == null ? destination(path) : null);
    }

    private void beginEditing(KuaYueFiles.Entry target, Destination destination) {
        editDestination = destination;
        editedFile = target;
        savedText = target == null ? "" : target.content();
        editNotice = "";
        discardArmed = false;
        textEditor = new OutlinkBodyEditor(font, 6, 38, windowWidth - 20, windowHeight - 63,
                "文本编辑器", "", Math.max(32768, savedText.length()), 0xFF103065, TrsSkin.WHITE);
        textEditor.setValue(savedText);
        textEditor.setFocused(true);
    }

    private void paintEditor(GuiGraphics g) {
        TrsSkin.rect(g, 4, 20, windowWidth - 8, windowHeight - 24, 0xFF103065);
        TrsSkin.rect(g, 6, 22, windowWidth - 12, 15, 0xFFC0C0C0);
        String name = editedFile == null ? editDestination.name() : editedFile.name();
        String title = "EDIT  " + name + (savedText.equals(textEditor.getValue()) ? "" : " *");
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(title, windowWidth - 24), 10, 22, 15, TrsSkin.BLACK);
        textEditor.render(g, -1, -1, 0);
        String status = editNotice.isEmpty() ? "Ctrl+S 保存   F10 返回命令提示符" : editNotice;
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(status, windowWidth - 22), 9, windowHeight - 20, 14, TrsSkin.WHITE);
    }

    private boolean closeEditor() {
        if (!savedText.equals(textEditor.getValue()) && !discardArmed) {
            discardArmed = true;
            KuaYueOsSound.DING.play();
            editNotice = "尚未保存。Ctrl+S 保存，再按 F10 或 Esc 放弃更改。";
            return false;
        }
        textEditor = null;
        editedFile = null;
        editDestination = null;
        return true;
    }

    boolean saveEditorIfDirty() {
        return textEditor == null || savedText.equals(textEditor.getValue()) || saveTextEditor();
    }

    private boolean saveTextEditor() {
        var files = os.files;
        String text = textEditor.getValue();
        try {
            if (editedFile == null) {
                editedFile = files.createExact(editDestination.folder(), KuaYueFiles.Kind.TEXT, editDestination.name(), text);
            } else {
                var current = files.entry(editedFile.id());
                if (current == null || !current.content().equals(savedText)) {
                    throw new IllegalArgumentException("文件已在其他窗口修改或删除。");
                }
                files.save(editedFile.id(), text);
                editedFile = files.entry(editedFile.id());
            }
            savedText = text;
            discardArmed = false;
            editNotice = "已保存。Ctrl+S 保存   F10 返回";
            KuaYueOsSound.NOTIFY.play();
            os.updateDesktopFiles();
            return true;
        } catch (IllegalArgumentException | IOException error) {
            KuaYueOsSound.CHORD.play();
            editNotice = error.getMessage() == null ? "保存失败。" : error.getMessage();
            return false;
        }
    }

    private void bbsCommand(String command, String argument) {
        if (playingMud) {
            if (command.equals("quit") || command.equals("exit")) {
                playingMud = false;
                print("已返回 KYN BBS。输入 mud 继续冒险。");
            } else mud.command(command, argument, this::print, this::printAscii);
            return;
        }
        switch (command) {
            case "mud" -> {
                pendingBoard = null;
                playingMud = true;
                if (mud == null || argument.equalsIgnoreCase("new")) {
                    mud = new KynRailwayMud();
                    mud.enter(this::print);
                } else {
                    print("继续铁路 MUD。输入 help 查询命令。");
                    mud.command("look", "", this::print, this::printAscii);
                }
            }
            case "help", "?" -> print("news 新闻  ads 广告  posts 帖子  read <序号>  post <内容>  ad <内容>  mud [new]  quit");
            case "news", "ads", "posts" -> requestBoard(command);
            case "read" -> {
                int index;
                try { index = Integer.parseInt(argument) - 1; }
                catch (NumberFormatException ignored) { index = -1; }
                if (index < 0 || index >= articles.size()) print("请输入栏目列表里的序号。");
                else {
                    var entry = articles.get(index);
                    print(entry.headline());
                    if (entry.kind() == KynFeed.Kind.OBITUARY) {
                        KynObituary.paragraphs(entry).forEach(this::print);
                        print(KynObituary.closing(entry));
                    } else {
                        String story = entry.story();
                        if (!story.isBlank()) print(story);
                        if (!entry.detail().isBlank() || story.isBlank()) print(entry.text());
                    }
                }
            }
            case "post", "ad" -> {
                if (argument.isBlank()) print("请输入发布内容。");
                else if (!channel(command.equals("post") ? KynNetwork.PostRequest.TYPE.id() : KynNetwork.Request.TYPE.id())) print("服务器未开放此栏目。");
                else {
                    lastSnapshot = KynNetwork.snapshot(connection);
                    pendingBoard = command.equals("post") ? "posts" : "ads";
                    boardDeadline = System.currentTimeMillis() + 8000;
                    PacketDistributor.sendToServer(command.equals("post") ? new KynNetwork.PostRequest(argument) : new KynNetwork.Request(argument));
                    print("已提交，等待服务器回复。");
                }
            }
            case "quit", "disconnect", "exit" -> leaveBbs();
            default -> print("未知 BBS 命令。输入 help 查看帮助。");
        }
    }

    private void leaveBbs() {
        bbs = false;
        playingMud = false;
        pendingBoard = null;
        print("KYN BBS 已断开。");
    }

    private void requestBoard(String board) {
        updateConnection();
        if (!channel(KynNetwork.Request.TYPE.id())) {
            print("当前服务器未启用 KYN BBS 数据服务。");
            return;
        }
        lastSnapshot = KynNetwork.snapshot(connection);
        pendingBoard = board;
        boardDeadline = System.currentTimeMillis() + 8000;
        PacketDistributor.sendToServer(new KynNetwork.Request(""));
    }

    private boolean channel(net.minecraft.resources.ResourceLocation id) {
        var listener = minecraft == null ? null : minecraft.getConnection();
        return listener != null && NetworkRegistry.hasChannel(listener, id);
    }

    private boolean messengerAvailable() { return channel(KynNetwork.MessengerRequest.TYPE.id()); }

    private void updateConnection() {
        var listener = minecraft.getConnection();
        Connection current = listener == null ? null : listener.getConnection();
        if (current != connection) {
            connection = current;
            pendingBoard = null;
            lastSnapshot = null;
            online = List.of();
            presence = new CompoundTag();
            myPresence = 0;
        }
    }

    @Override public void tick() {
        updateConnection();
        if (connection == null) return;
        if (messenger) {
            if (messengerAvailable() && refreshTicks++ % 100 == 0) PacketDistributor.sendToServer(new KynNetwork.MessengerRequest("", ""));
            for (var message : KynNetwork.drainMessages(connection)) receive(message);
        } else if (pendingBoard != null) {
            CompoundTag snapshot = KynNetwork.snapshot(connection);
            if (snapshot == null || snapshot == lastSnapshot) {
                if (System.currentTimeMillis() >= boardDeadline) {
                    print("服务器未响应。");
                    pendingBoard = null;
                }
                return;
            }
            String error = snapshot.getString("status");
            if (!error.isBlank()) print(error);
            articles = List.copyOf(KynFeed.read(snapshot, pendingBoard));
            print("［" + pendingBoard + "］ " + articles.size() + " 条");
            for (int i = 0; i < articles.size(); i++) {
                var entry = articles.get(i);
                print((i + 1) + ". " + (pendingBoard.equals("news") ? entry.headline() : entry.text()));
            }
            pendingBoard = null;
        }
    }

    private void receive(CompoundTag reply) {
        if (reply.contains("contacts", Tag.TAG_LIST)) {
            var list = reply.getList("contacts", Tag.TAG_STRING);
            var names = new ArrayList<String>();
            for (int i = 0; i < list.size(); i++) names.add(list.getString(i));
            online = List.copyOf(names);
            presence = reply.getCompound("presence");
            contacts.addAll(online);
        }
        if (reply.contains("error")) {
            status = reply.getString("error");
            KuaYueOsSound.CHORD.play();
        }
        if (reply.contains("message")) {
            String peer = reply.getString("peer");
            contacts.add(peer);
            var conversation = conversations.computeIfAbsent(peer, ignored -> new ArrayDeque<>());
            if (conversation.size() >= 64) conversation.removeFirst();
            String author = reply.getString("from");
            conversation.addLast(author + "： " + reply.getString("message"));
            boolean incoming = minecraft.player != null && !author.equalsIgnoreCase(minecraft.player.getGameProfile().getName());
            if (incoming && (!chatting || !peer.equals(contact))) unread.add(peer);
            (incoming ? KuaYueOsSound.CHIMES : KuaYueOsSound.NOTIFY).play();
            status = "";
        }
    }

    private void print(String line) {
        appendOutput(line.isEmpty() ? " " : line, false);
    }

    private void printAscii(String line) {
        appendOutput(line, true);
    }

    private void appendOutput(String line, boolean ascii) {
        if (lines.size() >= 160) lines.removeFirst();
        lines.addLast(new OutputLine(line, ascii));
    }
}
