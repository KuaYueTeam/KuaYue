package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.storage.VolumeFile;
import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.KuaYueFiles;

import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.math.Size;
import net.minecraft.nbt.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

/** Shell file browser, plain text editor and small bitmap editor. */
final class DesktopUtilityScreen extends ModularUIScreen implements KuaYueOsSession.Window {
    private static final int W = KuaYueDesktop.WIDTH;
    private static final int H = KuaYueDesktop.HEIGHT;
    private static final int MENU_Y = 21, MENU_H = 14;
    private static final int TOOL_Y = 37, TOOL_H = 20;
    private static final int ADDRESS_Y = 60;
    private static final int LIST_TOP = 100;
    private static final int LIST_ROW = 16;
    private static final int LIST_VISIBLE = 14;
    private static final int PICTURE_W = 48;
    private static final int PICTURE_H = 32;
    private static final int PIXEL = 8;
    private static final int PICTURE_X = (W - PICTURE_W * PIXEL) / 2;
    private static final int PICTURE_Y = 62;
    private static final int[] COLORS = {0xFFFFFFFF, 0xFF191919, 0xFF858585, 0xFFCFCFCF,
            0xFFAD2D2D, 0xFFEF5244, 0xFFF6943E, 0xFFF5D551, 0xFF275F38, 0xFF65AD59,
            0xFF278480, 0xFF59C7DE, 0xFF294B8D, 0xFF5B8CEE, 0xFF814CA3, 0xFFE088B0};
    private static final List<String> PLACES = List.of(KuaYueFiles.ROOT, KuaYueFiles.DESKTOP, KuaYueFiles.DOCUMENTS, KuaYueFiles.RECYCLE);
    private enum Mode { BROWSER, TEXT, DRAW, WEB, CONTROL }
    private enum Dialog { EMPTY_RECYCLE, CLEAR_CANVAS, REPLACE }
    @FunctionalInterface private interface FileAction { void run() throws IOException; }

    private final KuaYueOsSession os;
    private final KuaYueOsSession.Program program;
    private final KuaYueFiles files;
    private final Mode mode;
    private String folder;
    private final LinkedHashSet<String> selectedEntries = new LinkedHashSet<>();
    private KuaYueMarquee listMarquee;
    private String clickedEntry;
    private long clickNanos;
    private int topRow;
    private String entryId;
    private final StringBuilder text = new StringBuilder();
    private int cursor;
    private int textAnchor;
    private boolean selectingText;
    private int firstLine;
    private final KuaYueWebTickets webTickets;
    private final boolean linkedBrowserWindow;
    private final int cascade;
    private final KynPortal kyn;
    private final KuaYueControlPanel controlPanel;
    private final KuaYueTextField address = new KuaYueTextField(180);
    private final List<String> history = new ArrayList<>();
    private int historyIndex;
    private boolean addressFocused;
    private boolean diskManagement;
    private int pageScroll;
    private final byte[] pixels = new byte[PICTURE_W * PICTURE_H];
    private byte[] undoPixels;
    private int ink = 1;
    private int lastX = -1;
    private int lastY = -1;
    private int strokeInk;
    private boolean dirty;
    private String notice = "";
    private Dialog dialog;
    private Runnable replace;
    private String replaceTarget;
    private TrsSkin.ButtonPress buttonPress;
    private float pointerX;
    private float pointerY;
    private KuaYueFileRename inlineRename;
    private KuaYueContextMenu menu;
    private int menuLabel = -1;
    private float menuX;
    private float menuY;
    private int layoutWidth = -1;
    private int layoutHeight = -1;
    private final KuaYueDesktop.WindowBounds bounds = new KuaYueDesktop.WindowBounds();
    @Override public KuaYueDesktop.WindowBounds windowBounds() { return bounds; }
    private boolean dragging;
    private double dragX;
    private double dragY;

    DesktopUtilityScreen(KuaYueOsSession os, KuaYueOsSession.Program program) {
        this(os, program, program, null, 0);
    }

    DesktopUtilityScreen(KuaYueOsSession os, KuaYueOsSession.Program program, KuaYueOsSession.Program app,
                         String initialAddress, int cascade) {
        super(ModularUI.of(UI.of(new UIElement(), List.of(),
                        screen -> Size.of(Math.max(1, screen.width), Math.max(1, screen.height)))),
                Component.literal(program.title()));
        this.os = os;
        this.program = program;
        files = os.files;
        linkedBrowserWindow = initialAddress != null;
        this.cascade = cascade;
        mode = app.equals(KuaYueOsSession.WEB) ? Mode.WEB : app.equals(KuaYueOsSession.NOTEPAD) ? Mode.TEXT
                : app.equals(KuaYueOsSession.PAINT) ? Mode.DRAW
                : app.equals(KuaYueOsSession.CONTROL_PANEL) ? Mode.CONTROL : Mode.BROWSER;
        webTickets = mode == Mode.WEB ? new KuaYueWebTickets(os, this::showWebAddress) : null;
        kyn = mode == Mode.WEB ? new KynPortal(this::followWebLink) : null;
        controlPanel = mode == Mode.CONTROL ? new KuaYueControlPanel(os) : null;
        folder = app.equals(KuaYueOsSession.COMPUTER) ? KuaYueFiles.ROOT
                : app.equals(KuaYueOsSession.RECYCLE) ? KuaYueFiles.RECYCLE : KuaYueFiles.DOCUMENTS;
        if (mode == Mode.BROWSER) address.set(files.location(folder));
        modularUI.shouldCloseOnEsc(false);
        modularUI.setTickWhileRending(false);
        if (mode == Mode.WEB) {
            history.add(linkedBrowserWindow ? initialAddress : KuaYueLocalPages.HOME);
            synchronizeAddress();
        }
    }

    @Override
    public void presentation(CompoundTag view, boolean restore) {
        if (mode == Mode.CONTROL) {
            controlPanel.presentation(view, restore);
            return;
        }
        if (!restore) {
            view.putInt("menu", menu == null ? -1 : menuLabel);
            if (mode == Mode.WEB || mode == Mode.BROWSER) {
                view.putBoolean("addressFocus", addressFocused);
                address.presentation(view, "address", false);
            }
            if (mode == Mode.WEB) {
                var pages = new ListTag();
                int start = Math.max(0, historyIndex - 63);
                for (int i = start; i < Math.min(start + 128, history.size()); i++)
                    pages.add(net.minecraft.nbt.StringTag.valueOf(history.get(i)));
                view.put("history", pages);
                view.putInt("current", historyIndex - start);
                view.putInt("scroll", pageScroll);
            }
            if (mode == Mode.BROWSER && inlineRename != null) {
                view.putString("renaming", inlineRename.id());
                inlineRename.field.presentation(view, "rename", false);
            }
            return;
        }
        if (mode == Mode.WEB) {
            var pages = view.getList("history", Tag.TAG_STRING);
            int index = view.getInt("current");
            if (index >= 0 && index < pages.size() && pages.size() <= 128
                    && pages.getString(index).equals(history.get(historyIndex))) {
                history.clear();
                for (var page : pages) history.add(page.getAsString());
                historyIndex = index;
            }
            pageScroll = Math.clamp(view.getInt("scroll"), 0, 100000);
        }
        if (mode == Mode.WEB || mode == Mode.BROWSER) {
            addressFocused = view.getBoolean("addressFocus");
            address.presentation(view, "address", true);
        }
        if (mode == Mode.BROWSER) {
            var file = files.entry(view.getString("renaming"));
            if (file == null || !files.children(folder).contains(file)) inlineRename = null;
            else {
                if (inlineRename == null || !file.id().equals(inlineRename.id())) inlineRename = new KuaYueFileRename(file);
                inlineRename.field.presentation(view, "rename", true);
            }
        }
        int label = view.getInt("menu");
        if (menu != null && label == menuLabel) return;
        if (label < 0) {
            if (menuLabel >= 0) menu = null;
            menuLabel = -1;
        } else if (mode == Mode.BROWSER && label < EXPLORER_MENU.length)
            openAppMenu(label, EXPLORER_MENU, explorerMenuItems(label));
        else if (mode == Mode.TEXT && label < TEXT_MENU.length)
            openAppMenu(label, TEXT_MENU, textMenuItems(label));
        else if (mode == Mode.DRAW && label < DRAW_MENU.length)
            openAppMenu(label, DRAW_MENU, drawMenuItems(label));
        else if (mode == Mode.WEB && label < WEB_MENU.length)
            openAppMenu(label, WEB_MENU, webMenuItems(label));
    }

    boolean hasOverlay() {
        return inlineRename != null || menu != null || dialog != null || addressFocused;
    }

    void capture(CompoundTag window) {
        if (mode == Mode.BROWSER) {
            window.putString("Folder", folder);
            window.putInt("Row", topRow);
            var ids = new ListTag();
            selectedEntries.forEach(id -> ids.add(StringTag.valueOf(id)));
            window.put("Selection", ids);
            window.putBoolean("Disks", diskManagement);
        } else if (mode == Mode.WEB) {
            window.putString("Page", history.get(historyIndex));
        } else if (mode == Mode.TEXT || mode == Mode.DRAW) {
            if (entryId != null) window.putString("Entry", entryId);
            window.putBoolean("Dirty", dirty);
            if (mode == Mode.TEXT) {
                window.putString("Text", text.toString());
                window.putInt("Cursor", cursor);
                window.putInt("Anchor", textAnchor);
                window.putInt("First", firstLine);
            } else {
                window.putByteArray("Image", pixels.clone());
                window.putInt("Ink", ink);
            }
        }
    }

    void follow(CompoundTag window) {
        if (mode == Mode.BROWSER) {
            var path = window.getString("Folder");
            if (files.entry(path) != null || KuaYueFiles.system(path)) folder = path;
            address.set(files.location(folder));
            topRow = Math.clamp(window.getInt("Row"), 0, files.children(folder).size());
            selectedEntries.clear();
            for (var id : window.getList("Selection", Tag.TAG_STRING))
                if (files.entry(id.getAsString()) != null) selectedEntries.add(id.getAsString());
            diskManagement = window.getBoolean("Disks");
        } else if (mode == Mode.WEB) {
            String next = window.getString("Page");
            if (!next.isBlank() && !next.equals(history.get(historyIndex))) {
                history.add(next);
                historyIndex = history.size() - 1;
                synchronizeAddress();
            }
        } else if (mode == Mode.TEXT || mode == Mode.DRAW) {
            var entry = files.entry(window.getString("Entry"));
            entryId = entry == null ? null : entry.id();
            dirty = window.getBoolean("Dirty");
            if (mode == Mode.TEXT) {
                text.setLength(0);
                text.append(window.getString("Text"));
                cursor = Math.clamp(window.getInt("Cursor"), 0, text.length());
                textAnchor = Math.clamp(window.getInt("Anchor"), 0, text.length());
                firstLine = Math.clamp(window.getInt("First"), 0, text.length());
            } else {
                var image = window.getByteArray("Image");
                if (image.length == pixels.length)
                    for (int i = 0; i < image.length; i++) pixels[i] = (byte) Math.clamp(image[i], 0, COLORS.length - 1);
                ink = Math.clamp(window.getInt("Ink"), 0, COLORS.length - 1);
            }
        }
    }

    boolean showEntry(String id) {
        if (mode == Mode.CONTROL) return false;
        var entry = files.entry(id);
        if (entry == null || (mode != Mode.BROWSER && files.inRecycle(id))) return false;
        if (mode == Mode.BROWSER && entry.kind() == KuaYueFiles.Kind.DIRECTORY) {
            navigate(id);
            return true;
        }
        if (mode == Mode.TEXT && entry.kind() != KuaYueFiles.Kind.TEXT
                || mode == Mode.DRAW && entry.kind() != KuaYueFiles.Kind.IMAGE || mode == Mode.BROWSER) return false;
        if (id.equals(entryId)) return true;
        if (!saveIfDirty()) return false;
        resetEditor();
        entryId = entry.id();
        if (mode == Mode.TEXT) text.append(entry.content().replace("\t", "    "));
        else for (int index = 0; index < Math.min(pixels.length, entry.content().length()); index++) {
            int color = Character.digit(entry.content().charAt(index), 16);
            pixels[index] = (byte) Math.max(0, color);
        }
        return true;
    }

    @Override
    public void init() {
        buttonPress = null;
        dragging = false;
        listMarquee = null;
        selectingText = false;
        lastX = lastY = -1;
        var root = modularUI.ui.rootElement;
        root.layout(layout -> layout.setWidth(Math.max(1, width)).setHeight(Math.max(1, height)));
        root.style(style -> style.backgroundTexture(new Canvas()));
        super.init();
        if (layoutWidth == width && layoutHeight == height) return;
        layoutWidth = width;
        layoutHeight = height;
        bounds.layout(viewport(), mode == Mode.TEXT ? 10 : mode == Mode.DRAW ? 20 : cascade * 9,
                cascade * 6);
    }

    private final class Canvas extends ColorRectTexture {
        Canvas() { super(0); }
        @Override public ColorRectTexture copy() { return new Canvas(); }
        @Override protected void drawInternal(GuiGraphics g, float mouseX, float mouseY, float x, float y,
                                              float width, float height, float tick) {
            KuaYueDesktop.paintBehindWindow(g, font, DesktopUtilityScreen.this.width, DesktopUtilityScreen.this.height, os, program);
            pointerX = localX(mouseX);
            pointerY = localY(mouseY);
            paintWindow(g, true);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float tick) { }
    @Override public void onClose() { if (saveIfDirty()) os.close(program); }

    private KuaYueDesktop.Viewport viewport() { return KuaYueDesktop.viewport(width, height); }
    private float localX(double rawX) { return bounds.localX(rawX); }
    private float localY(double rawY) { return bounds.localY(rawY); }

    @Override public boolean containsWindowPoint(double rawX, double rawY) {
        return bounds.ready() && inside(localX(rawX), localY(rawY), 0, 0, W, H);
    }

    @Override
    public void paintWindow(GuiGraphics g, boolean active) {
        if (!bounds.ready()) return;
        viewport().clipWorkArea(g);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(bounds.x(), bounds.y(), active ? 200 : 0);
        pose.scale(bounds.scaleX(), bounds.scaleY(), 1);
        TrsSkin.windowChrome(g, 0, 0, W, H);
        TrsSkin.titleBar(g, 3, 3, W - 6, 17, active);
        KuaYueDesktop.programIcon(g, 7, 5, program.icon(), 12);
        String title = getTitle().getString();
        if (mode == Mode.WEB) {
            if (linkedBrowserWindow) title = os.program(KuaYueOsSession.WEB.id()).title();
            title = webPage().title() + " - " + title;
        } else if (mode == Mode.TEXT || mode == Mode.DRAW) {
            var file = files.entry(entryId);
            title += " - " + (file == null ? "未命名" : file.name()) + (dirty ? "*" : "");
        }
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(title, 401), 23, 3, 17, TrsSkin.WHITE);
        KuaYueDesktop.paintWindowButtons(g, font, W, bounds.maximized(), pressed(W - 41, 6), pressed(W - 29, 6));
        TrsSkin.closeButton(g, W - 17, 6, 12, 11, pressed(W - 17, 6));
        if (mode == Mode.WEB) paintWeb(g, active);
        else if (mode == Mode.BROWSER) paintBrowser(g, active);
        else if (mode == Mode.TEXT) paintText(g);
        else if (mode == Mode.DRAW) paintDrawing(g);
        else controlPanel.paint(g, font, active ? buttonPress : null, pointerX, pointerY);
        TrsSkin.text(g, font, font.plainSubstrByWidth(notice, 464), 9, 345, TrsSkin.NAVY);
        if (dialog != null) paintDialog(g);
        if (menu != null && active) menu.paint(g, font);
        pose.popPose();
        g.disableScissor();
    }

    private void button(GuiGraphics g, String label, int x, int width, boolean enabled) {
        button(g, label, x, 24, width, 20, enabled);
    }

    private void button(GuiGraphics g, String label, int x, int y, int width, int height, boolean enabled) {
        TrsSkin.button(g, font, label, x, y, width, height, enabled, pressed(x, y));
    }

    private boolean pressed(int x, int y) {
        return buttonPress != null && buttonPress.drawsPressed(x, y, pointerX, pointerY);
    }

    private boolean pressButton(float px, float py, int x, int y, int width, int height, Runnable action) {
        if (!inside(px, py, x, y, width, height)) return false;
        if (action != null) buttonPress = new TrsSkin.ButtonPress(x, y, width, height, action);
        return true;
    }

    private boolean onTicketSite() {
        return KuaYueLocalPages.isTicketPage(history.get(historyIndex));
    }

    private boolean onKyn() {
        return KynPortal.handles(history.get(historyIndex));
    }

    private KuaYueLocalPages.Page webPage() {
        return KuaYueLocalPages.lookup(KuaYueLocalPages.normalize(history.get(historyIndex)));
    }

    private void followWebLink(String address) {
        if (KuaYueLocalPages.isTicketPage(address) && !onTicketSite()) {
            os.openBrowserWindow(address);
        } else {
            showWebAddress(address);
        }
    }

    private void showWebAddress(String input) {
        String destination = input.strip();
        if (destination.isEmpty()) return;
        String local = KuaYueLocalPages.normalize(destination);
        if (local != null) destination = local;
        if (!destination.equals(history.get(historyIndex))) {
            history.subList(historyIndex + 1, history.size()).clear();
            history.add(destination);
            historyIndex++;
        }
        synchronizeAddress();
    }

    private void synchronizeAddress() {
        address.set(history.get(historyIndex));
        addressFocused = false;
        pageScroll = 0;
        webTickets.openPage(history.get(historyIndex));
        if (onKyn()) kyn.open(history.get(historyIndex));
    }

    private void historyStep(int delta) {
        int next = historyIndex + delta;
        if (next < 0 || next >= history.size()) return;
        historyIndex = next;
        synchronizeAddress();
    }

    private record LinkRow(int y, KuaYueLocalPages.Link link) { }

    private int pageParagraphHeight(KuaYueLocalPages.Page page) {
        int height = 0;
        for (String paragraph : page.paragraphs()) height += font.split(Component.literal(paragraph), 402).size() * 12 + 6;
        return height;
    }

    private List<LinkRow> webLinks(KuaYueLocalPages.Page page) {
        int top = 142 + pageParagraphHeight(page);
        var links = new ArrayList<LinkRow>();
        for (var link : page.links()) {
            links.add(new LinkRow(top, link));
            top += 19;
        }
        return links;
    }

    /** The menu bar of every application window in this shell. */
    private List<KuaYueContextMenu.Item> explorerMenuItems(int index) {
        var items = new ArrayList<KuaYueContextMenu.Item>();
        switch (index) {
            case 0 -> {
                items.add(new KuaYueContextMenu.Item("打开(O)", selectedEntries.size() == 1 ? this::openSelected : null));
                items.add(KuaYueContextMenu.separator());
                items.add(new KuaYueContextMenu.Item("关闭(C)", this::onClose));
            }
            case 1 -> {
                items.add(new KuaYueContextMenu.Item("全选(A)",
                        contents().isEmpty() ? null : () -> selectRows(List.copyOf(contents()))));
                items.add(new KuaYueContextMenu.Item("复制(C)",
                        editableSelection() ? () -> mutate(() -> files.copy(List.copyOf(selectedEntries), false)) : null));
                items.add(new KuaYueContextMenu.Item("剪切(T)",
                        editableSelection() ? () -> mutate(() -> files.copy(List.copyOf(selectedEntries), true)) : null));
                items.add(new KuaYueContextMenu.Item("粘贴(P)",
                        files.canPaste(folder) ? () -> mutate(() -> selectRows(files.paste(folder))) : null));
            }
            case 2 -> {
                items.add(new KuaYueContextMenu.Item("刷新(R)", () -> mutate(files::reload)));
                items.add(KuaYueContextMenu.separator());
                items.add(new KuaYueContextMenu.Item("向上(U)", folder.equals(KuaYueFiles.ROOT) ? null : this::up));
            }
            case 3 -> {
                items.add(new KuaYueContextMenu.Item("属性(R)", this::properties));
                items.add(new KuaYueContextMenu.Item("磁盘管理(D)", () -> {
                    diskManagement = !diskManagement;
                    notice = "";
                }));
            }
            default -> items.add(new KuaYueContextMenu.Item("关于文件管理器(A)…", null));
        }
        return items;
    }

    private void paintMenuBar(GuiGraphics g, String[] labels) {
        for (int index = 0; index < labels.length; index++) {
            int x = menuLabelX(labels, index);
            boolean open = menu != null && menuLabel == index;
            if (open) TrsSkin.rect(g, x - 3, MENU_Y, font.width(labels[index]) + 8, MENU_H, TrsSkin.NAVY);
            TrsSkin.textIn(g, font, labels[index], x, MENU_Y, MENU_H, open ? TrsSkin.WHITE : TrsSkin.BLACK);
        }
    }

    private int menuLabelX(String[] labels, int index) {
        int x = 7;
        for (int i = 0; i < index; i++) x += font.width(labels[i]) + 10;
        return x;
    }

    private int menuLabelAt(String[] labels, float x, float y) {
        if (y < MENU_Y || y >= MENU_Y + MENU_H) return -1;
        for (int index = 0; index < labels.length; index++) {
            int left = menuLabelX(labels, index);
            if (x >= left - 3 && x < left + font.width(labels[index]) + 5) return index;
        }
        return -1;
    }

    private void openAppMenu(int index, String[] labels, List<KuaYueContextMenu.Item> items) {
        menuLabel = index;
        menu = new KuaYueContextMenu(font, menuLabelX(labels, index) - 4, MENU_Y + MENU_H + 1, H, items);
    }

    /** Toolbar button with a 16 pixel glyph on the left and its caption on the right. */
    private void toolButton(GuiGraphics g, int x, int y, int width, String glyph, String label, boolean enabled) {
        boolean down = enabled && pressed(x, y);
        if (down) TrsSkin.sunken(g, x, y, width, TOOL_H);
        paintToolGlyph(g, glyph, x + 4, y + 2, enabled);
        TrsSkin.textIn(g, font, label, x + 22, y, TOOL_H, enabled ? TrsSkin.BLACK : TrsSkin.SILVER_DARK);
    }

    private static void paintToolGlyph(GuiGraphics g, String glyph, int x, int y, boolean enabled) {
        int ink = enabled ? 0xFF1F8B3B : 0xFF9A9A9A;
        switch (glyph) {
            case "back" -> triangle(g, x + 6, y + 8, -1, ink);
            case "forward" -> triangle(g, x + 12, y + 8, 1, ink);
            case "up" -> triangle(g, x + 8, y + 12, 0, enabled ? 0xFFC8A23C : 0xFF9A9A9A);
            case "stop" -> {
                for (int i = 0; i < 8; i++) {
                    TrsSkin.rect(g, x + 4 + i, y + 4 + i, 2, 2, enabled ? 0xFFC42B1C : 0xFF9A9A9A);
                    TrsSkin.rect(g, x + 4 + i, y + 11 - i, 2, 2, enabled ? 0xFFC42B1C : 0xFF9A9A9A);
                }
            }
            case "refresh" -> {
                for (int i = 0; i < 10; i++) {
                    double angle = Math.toRadians(20 + i * 30);
                    TrsSkin.rect(g, x + 8 + (int) Math.round(5 * Math.cos(angle)) - 1,
                            y + 8 + (int) Math.round(5 * Math.sin(angle)) - 1, 2, 2, ink);
                }
                TrsSkin.rect(g, x + 9, y + 2, 5, 2, ink);
                TrsSkin.rect(g, x + 12, y + 4, 2, 2, ink);
            }
            case "home" -> {
                for (int i = 0; i < 6; i++) {
                    TrsSkin.rect(g, x + 8 - i, y + 6 - i + i, 1, 1, 0xFF000000);
                    TrsSkin.rect(g, x + 8 + i, y + 6, 1, 1, 0xFF000000);
                }
                for (int row = 0; row < 5; row++) {
                    TrsSkin.rect(g, x + 3 + row, y + 6 + row, 11 - row * 2, 1, enabled ? 0xFFC42B1C : 0xFF9A9A9A);
                }
                TrsSkin.rect(g, x + 4, y + 10, 9, 3, enabled ? 0xFFF2E2B8 : 0xFF9A9A9A);
                TrsSkin.outline(g, x + 4, y + 10, 9, 3, 0xFF000000);
                TrsSkin.rect(g, x + 7, y + 11, 3, 2, enabled ? 0xFF8C5A2B : 0xFF9A9A9A);
            }
            case "search" -> {
                TrsSkin.outline(g, x + 3, y + 2, 8, 8, 0xFF000000);
                TrsSkin.rect(g, x + 5, y + 4, 4, 4, enabled ? 0xFFBFD8F0 : 0xFF9A9A9A);
                TrsSkin.rect(g, x + 9, y + 9, 5, 2, 0xFF000000);
                TrsSkin.rect(g, x + 11, y + 11, 3, 2, 0xFF000000);
            }
            default -> KuaYueDesktop.paintIcon(g, x, y, 16, glyph);
        }
    }

    /** Filled arrow head; direction -1 left, 1 right, 0 up. */
    private static void triangle(GuiGraphics g, int x, int y, int direction, int argb) {
        for (int row = 0; row < 11; row++) {
            int span = 5 - Math.abs(row - 5);
            if (direction == 0) {
                int half = span / 2 + 1;
                TrsSkin.rect(g, x - half, y - 5 + row, half * 2 + 1, 1, argb);
            } else if (direction < 0) {
                TrsSkin.rect(g, x + 5 - span, y - 5 + row, span + 1, 1, argb);
            } else {
                TrsSkin.rect(g, x - 5, y - 5 + row, span + 1, 1, argb);
            }
        }
    }

    private static final String[] WEB_MENU = {"文件(F)", "编辑(E)", "查看(V)", "收藏(A)", "工具(T)"};

    private void paintWeb(GuiGraphics g, boolean active) {
        paintMenuBar(g, WEB_MENU);
        toolButton(g, 8, TOOL_Y, 58, "back", "后退", historyIndex > 0);
        toolButton(g, 70, TOOL_Y, 58, "forward", "前进", historyIndex < history.size() - 1);
        toolButton(g, 132, TOOL_Y, 50, "stop", "停止", false);
        toolButton(g, 190, TOOL_Y, 50, "refresh", "刷新", true);
        toolButton(g, 248, TOOL_Y, 50, "home", "主页", true);
        TrsSkin.vline(g, 306, TOOL_Y + 2, 16, TrsSkin.SILVER_DARK);
        TrsSkin.vline(g, 307, TOOL_Y + 2, 16, TrsSkin.WHITE);
        KuaYueDesktop.paintIcon(g, 452, TOOL_Y, 16, "web");
        TrsSkin.textIn(g, font, "地址", 10, ADDRESS_Y, 19, TrsSkin.BLACK);
        address.paint(g, font, 42, ADDRESS_Y, 360, 19, active && addressFocused);
        TrsSkin.rect(g, 403, ADDRESS_Y + 1, 14, 17, TrsSkin.SILVER);
        TrsSkin.raised(g, 403, ADDRESS_Y + 1, 14, 17);
        for (int i = 0; i < 4; i++) {
            TrsSkin.rect(g, 407 + i, ADDRESS_Y + 8 + Math.min(i, 3 - i), 1, 1, TrsSkin.BLACK);
        }
        toolButton(g, 420, ADDRESS_Y, 50, "refresh", "转到", true);
        TrsSkin.sunken(g, 8, 84, 464, 246);
        TrsSkin.rect(g, 9, 85, 462, 244, TrsSkin.WHITE);
        // GuiGraphics expects scissor coordinates in the GUI viewport, before the window pose.
        g.enableScissor((int) Math.floor(bounds.x() + 9 * bounds.scaleX()),
                (int) Math.floor(bounds.y() + 85 * bounds.scaleY()),
                (int) Math.ceil(bounds.x() + 471 * bounds.scaleX()),
                (int) Math.ceil(bounds.y() + 329 * bounds.scaleY()));
        if (onKyn()) kyn.paint(g, font, active && !addressFocused);
        else if (onTicketSite()) webTickets.paint(g, font);
        else paintLocalPage(g);
        g.disableScissor();
        TrsSkin.sunken(g, 8, 332, 368, 18);
        TrsSkin.textIn(g, font, "完成", 14, 332, 18, TrsSkin.BLACK);
        TrsSkin.sunken(g, 378, 332, 94, 18);
        TrsSkin.textInRight(g, font, "Internet 区域", 468, 332, 18, TrsSkin.SILVER_DARKER);
    }

    private List<KuaYueContextMenu.Item> webMenuItems(int index) {
        var items = new ArrayList<KuaYueContextMenu.Item>();
        switch (index) {
            case 0 -> {
                items.add(new KuaYueContextMenu.Item("新建窗口(N)", () -> os.open(KuaYueOsSession.WEB)));
                items.add(new KuaYueContextMenu.Item("打开地址(O)…", () -> {
                    addressFocused = true;
                    address.selectAll();
                }));
                items.add(KuaYueContextMenu.separator());
                items.add(new KuaYueContextMenu.Item("关闭(C)", this::onClose));
            }
            case 1 -> items.add(new KuaYueContextMenu.Item("全选地址(A)", () -> {
                addressFocused = true;
                address.selectAll();
            }));
            case 2 -> {
                items.add(new KuaYueContextMenu.Item("后退(B)", () -> historyStep(-1)));
                items.add(new KuaYueContextMenu.Item("前进(F)", () -> historyStep(1)));
                items.add(KuaYueContextMenu.separator());
                items.add(new KuaYueContextMenu.Item("刷新(R)     F5", this::synchronizeAddress));
                items.add(new KuaYueContextMenu.Item("主页(H)", () -> showWebAddress(KuaYueLocalPages.HOME)));
            }
            case 3 -> {
                for (var link : webPage().links()) {
                    items.add(new KuaYueContextMenu.Item(link.label(), () -> followWebLink(link.address())));
                }
            }
            default -> items.add(new KuaYueContextMenu.Item("转到主页", () -> showWebAddress(KuaYueLocalPages.HOME)));
        }
        return items;
    }

    private void paintLocalPage(GuiGraphics g) {
        var page = webPage();
        TrsSkin.rect(g, 9, 85 - pageScroll, 462, 45, 0xFFDAE7F1);
        TrsSkin.hline(g, 9, 129 - pageScroll, 462, 0xFF7F9FB8);
        KuaYueDesktop.paintIcon(g, 22, 94 - pageScroll, 25, "web");
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(page.title(), 389), 57, 93 - pageScroll, 25, 0xFF173A61);
        int paragraphY = 142 - pageScroll;
        for (String paragraph : page.paragraphs()) {
            for (var line : font.split(Component.literal(paragraph), 402)) {
                g.drawString(font, line, 26, paragraphY, TrsSkin.BLACK, false);
                paragraphY += 12;
            }
            paragraphY += 6;
        }
        for (var row : webLinks(page)) {
            String label = font.plainSubstrByWidth(row.link().label(), 402);
            TrsSkin.text(g, font, label, 26, row.y() - pageScroll, 0xFF14498B);
            TrsSkin.hline(g, 26, row.y() - pageScroll + 8, font.width(label), 0xFF14498B);
        }
    }

    private void clickWeb(float x, float y) {
        int menuIndex = menuLabelAt(WEB_MENU, x, y);
        if (menuIndex >= 0) {
            openAppMenu(menuIndex, WEB_MENU, webMenuItems(menuIndex));
            return;
        }
        if (inside(x, y, 42, ADDRESS_Y, 360, 19)) {
            addressFocused = true;
            address.click(font, x - 46, 352);
            return;
        }
        addressFocused = false;
        if (pressButton(x, y, 8, TOOL_Y, 58, TOOL_H, historyIndex > 0 ? () -> historyStep(-1) : null)
                || pressButton(x, y, 70, TOOL_Y, 58, TOOL_H, historyIndex < history.size() - 1 ? () -> historyStep(1) : null)
                || pressButton(x, y, 190, TOOL_Y, 50, TOOL_H, this::synchronizeAddress)
                || pressButton(x, y, 248, TOOL_Y, 50, TOOL_H, () -> showWebAddress(KuaYueLocalPages.HOME))
                || pressButton(x, y, 420, ADDRESS_Y, 50, 20, () -> showWebAddress(address.value()))) return;
        if (inside(x, y, 9, 85, 462, 244)) {
            if (onKyn()) {
                kyn.click(font, x, y);
                return;
            }
            if (onTicketSite()) {
                webTickets.click(font, x, y);
                return;
            }
            for (var row : webLinks(webPage())) {
                if (inside(x, y, 26, row.y() - pageScroll, font.width(font.plainSubstrByWidth(row.link().label(), 402)), 12)) {
                    followWebLink(row.link().address());
                    return;
                }
            }
        }
    }

    private boolean webKey(int key, int mods, boolean enter, boolean control) {
        if (key == GLFW.GLFW_KEY_L && control) {
            addressFocused = true;
            address.selectAll();
        } else if ((mods & GLFW.GLFW_MOD_ALT) != 0 && key == GLFW.GLFW_KEY_LEFT) historyStep(-1);
        else if ((mods & GLFW.GLFW_MOD_ALT) != 0 && key == GLFW.GLFW_KEY_RIGHT) historyStep(1);
        else if (key == GLFW.GLFW_KEY_F5) synchronizeAddress();
        else if (enter && addressFocused) showWebAddress(address.value());
        else if (addressFocused) return address.keyPressed(minecraft, key, mods);
        else if (onKyn()) return kyn.key(minecraft, key, mods, enter);
        else if (onTicketSite()) return webTickets.key(minecraft, key, mods, enter);
        else return false;
        return true;
    }

    private List<KuaYueFiles.Entry> contents() { return files.children(folder); }
    private KuaYueFiles.Entry selected() {
        return selectedEntries.isEmpty() ? null : files.entry(selectedEntries.getFirst());
    }

    private void selectRow(KuaYueFiles.Entry row) {
        selectedEntries.clear();
        if (row != null) selectedEntries.add(row.id());
    }

    private void selectRows(List<KuaYueFiles.Entry> rows) {
        selectedEntries.clear();
        rows.forEach(row -> selectedEntries.add(row.id()));
    }

    private void updateListMarquee(float x, float y) {
        listMarquee.move(Math.clamp(x, 112, 471), Math.clamp(y, LIST_TOP, LIST_TOP + 229));
        selectedEntries.clear();
        var rows = contents();
        for (int index = topRow; index < Math.min(topRow + LIST_VISIBLE, rows.size()); index++) {
            int rowY = LIST_TOP + (index - topRow) * LIST_ROW;
            if (listMarquee.intersects(112, rowY, 360, LIST_ROW)) selectedEntries.add(rows.get(index).id());
        }
    }

    private static final String[] EXPLORER_MENU = {"文件(F)", "编辑(E)", "查看(V)", "工具(T)", "帮助(H)"};

    private void paintBrowser(GuiGraphics g, boolean active) {
        if (files.entry(folder) == null
                || ((KuaYueFiles.USB_DRIVE.equals(folder) || KuaYueFiles.isUsbEntry(folder))
                        && !files.usbPresent())) {
            navigate(KuaYueFiles.ROOT);
        }
        boolean trash = folder.equals(KuaYueFiles.RECYCLE);
        var sel = selected();
        boolean usbFile = isUsbFile(sel);
        boolean pcVfsFile = isPcVfsFile(sel);
        boolean canEject = canEjectUsb();
        paintMenuBar(g, EXPLORER_MENU);
        toolButton(g, 8, TOOL_Y, 58, "up", "向上", !folder.equals(KuaYueFiles.ROOT));
        toolButton(g, 70, TOOL_Y, 58, "refresh", "刷新", true);
        if (usbFile) {
            toolButton(g, 132, TOOL_Y, 58, "harddisk", "拷入", true);
            toolButton(g, 194, TOOL_Y, 58, "text", "删除", true);
        } else {
            toolButton(g, 132, TOOL_Y, 58, "folder", trash ? "还原" : "新建",
                    trash ? sel != null : files.writableFolder(folder));
            toolButton(g, 194, TOOL_Y, 58, pcVfsFile ? "cdrom" : "text",
                    pcVfsFile ? "拷出" : trash ? "清空" : "复制",
                    pcVfsFile ? files.usbPresent() : trash ? !contents().isEmpty() : editableSelection());
        }
        toolButton(g, 256, TOOL_Y, 58, canEject ? "cdrom" : "folder",
                canEject ? "弹出" : "粘贴",
                canEject || files.canPaste(folder));
        toolButton(g, 318, TOOL_Y, 58, "computer", "属性", true);
        toolButton(g, 380, TOOL_Y, 76, "computer", "磁盘管理", true);
        TrsSkin.textIn(g, font, "地址", 10, ADDRESS_Y, 19, TrsSkin.BLACK);
        address.paint(g, font, 43, ADDRESS_Y, 360, 19, active && addressFocused);
        toolButton(g, 418, ADDRESS_Y, 56, "folder", "转到", true);
        // folder pane header and list view header
        TrsSkin.rect(g, 8, 84, 101, 16, 0xFFC6D3DE);
        TrsSkin.textIn(g, font, "文件夹", 13, 84, 16, TrsSkin.NAVY);
        TrsSkin.rect(g, 112, 84, 360, 16, 0xFFD4E1EA);
        TrsSkin.hline(g, 112, 84, 360, TrsSkin.WHITE);
        TrsSkin.textIn(g, font, diskManagement ? "磁盘" : "名称", 118, 84, 16, TrsSkin.NAVY);
        TrsSkin.vline(g, 378, 86, 12, TrsSkin.SILVER_DARK);
        if (!diskManagement) TrsSkin.textIn(g, font, "类型", 384, 84, 16, TrsSkin.NAVY);
        TrsSkin.rect(g, 8, LIST_TOP - 1, 101, 226, 0xFFDFE7ED);
        TrsSkin.rect(g, 112, LIST_TOP - 1, 360, 226, TrsSkin.WHITE);
        for (int index = 0; index < PLACES.size(); index++) {
            String id = PLACES.get(index);
            int rowY = LIST_TOP + 4 + index * 23;
            if (id.equals(folder)) TrsSkin.rect(g, 9, rowY, 99, 20, 0xFFBDCEE4);
            KuaYueDesktop.paintIcon(g, 13, rowY + 2, 16, id.equals(KuaYueFiles.ROOT) ? "computer"
                    : id.equals(KuaYueFiles.RECYCLE) ? "recycle" : "folder");
            TrsSkin.textIn(g, font, files.entry(id).name(), 31, rowY, 20, TrsSkin.BLACK);
        }
        if (diskManagement) {
            paintDisks(g);
            return;
        }
        var contents = contents();
        for (int index = topRow; index < Math.min(contents.size(), topRow + LIST_VISIBLE); index++) {
            var item = contents.get(index);
            int rowY = LIST_TOP + (index - topRow) * LIST_ROW;
            boolean selected = selectedEntries.contains(item.id());
            if (selected) TrsSkin.rect(g, 113, rowY, 358, LIST_ROW, TrsSkin.NAVY);
            if (isDrive(item.id())) paintDriveIcon(g, 118, rowY, item.id());
            else KuaYueDesktop.paintIcon(g, 118, rowY, 16, item.kind().icon);
            int color = selected ? TrsSkin.WHITE : TrsSkin.BLACK;
            if (inlineRename != null && item.id().equals(inlineRename.id())) {
                inlineRename.paint(g, font, 134, rowY, 242, LIST_ROW, active);
            } else TrsSkin.textIn(g, font, font.plainSubstrByWidth(driveLabel(item), 236), 135, rowY, LIST_ROW, color);
            TrsSkin.textIn(g, font, driveStatus(item), 384, rowY, LIST_ROW, color);
        }
        if (listMarquee != null) listMarquee.paint(g, 0, 0, TrsSkin.BLACK);
        TrsSkin.sunken(g, 8, 330, 462, 18);
        String count = selectedEntries.isEmpty() ? contents.size() + " 个对象" : "已选中 " + selectedEntries.size() + " 个对象";
        TrsSkin.textIn(g, font, count, 14, 330, 18, TrsSkin.BLACK);
        if (inlineRename != null && !inlineRename.error.isEmpty()) {
            TrsSkin.textIn(g, font, font.plainSubstrByWidth(inlineRename.error, 318), 150, 330, 18, TrsSkin.RED);
        }
    }

    private static boolean isDrive(String id) {
        return KuaYueFiles.SYSTEM_DISK.equals(id)
                || KuaYueFiles.FLOPPY_DRIVE.equals(id)
                || KuaYueFiles.USB_DRIVE.equals(id);
    }

    private boolean isUsbFile(KuaYueFiles.Entry entry) {
        return os.usesMonitor() && entry != null
                && entry.kind() == KuaYueFiles.Kind.RAIL
                && KuaYueFiles.isUsbEntry(entry.id());
    }

    private boolean isPcVfsFile(KuaYueFiles.Entry entry) {
        return os.usesMonitor() && entry != null
                && entry.kind() == KuaYueFiles.Kind.RAIL
                && KuaYueFiles.isVfsEntry(entry.id());
    }

    private boolean canEjectUsb() {
        var sel = selected();
        return os.usesMonitor() && files.usbPresent()
                && (KuaYueFiles.USB_DRIVE.equals(folder)
                || KuaYueFiles.isUsbEntry(folder)
                || (sel != null && KuaYueFiles.USB_DRIVE.equals(sel.id())));
    }

    private void ejectUsb() {
        os.usbEject();
        if (KuaYueFiles.USB_DRIVE.equals(folder) || KuaYueFiles.isUsbEntry(folder)) {
            navigate(KuaYueFiles.ROOT);
        }
        notice = "正在弹出 U 盘…";
    }

    private static String driveLabel(KuaYueFiles.Entry item) {
        return switch (item.id()) {
            case KuaYueFiles.SYSTEM_DISK -> "本地磁盘 (C:)";
            case KuaYueFiles.FLOPPY_DRIVE -> "软盘驱动器 (A:)";
            case KuaYueFiles.USB_DRIVE -> "可移动磁盘 (E:)";
            default -> item.name();
        };
    }

    private String driveStatus(KuaYueFiles.Entry item) {
        return switch (item.id()) {
            case KuaYueFiles.SYSTEM_DISK -> "就绪";
            case KuaYueFiles.FLOPPY_DRIVE -> "未插入软盘";
            case KuaYueFiles.USB_DRIVE -> files.usbPresent()
                    ? (files.usbId().isEmpty() ? "就绪" : "就绪 (" + files.usbId() + ")")
                    : "未插入 U 盘";
            default -> item.kind().label;
        };
    }

    private static void paintDriveIcon(GuiGraphics g, int x, int y, String driveId) {
        String icon = switch (driveId) {
            case KuaYueFiles.FLOPPY_DRIVE -> "floppy";
            case KuaYueFiles.USB_DRIVE -> "cdrom";
            default -> "harddisk";
        };
        KuaYueDesktop.paintIcon(g, x, y, 16, icon);
    }

    private void paintDisks(GuiGraphics g) {
        long used = files.systemDiskUsedBytes();
        long capacity = os.usesMonitor() ? cn.kycraft.kuayue.storage.ComputerDisks.capacityBytes()
                : KuaYueFiles.SYSTEM_DISK_CAPACITY;
        long free = Math.max(0, capacity - used);
        TrsSkin.rect(g, 121, 106, 342, 58, 0xFFE6EDF2);
        paintDriveIcon(g, 129, 118, KuaYueFiles.SYSTEM_DISK);
        TrsSkin.text(g, font, "本地磁盘 (C:)   就绪", 149, 115, TrsSkin.BLACK);
        TrsSkin.text(g, font, capacity == 0 ? "容量不限" : "容量 %,d MiB   可用 %,d KiB".formatted(capacity >> 20, free >> 10), 149, 130, TrsSkin.BLACK);
        TrsSkin.text(g, font, "文件占用 %,d B".formatted(used), 149, 145, TrsSkin.NAVY);
        button(g, "打开", 399, 136, 55, 19, true);

        TrsSkin.rect(g, 121, 170, 342, 48, 0xFFE6EDF2);
        paintDriveIcon(g, 129, 182, KuaYueFiles.FLOPPY_DRIVE);
        TrsSkin.text(g, font, "软盘驱动器 (A:)", 149, 179, TrsSkin.BLACK);
        TrsSkin.text(g, font, "未插入软盘", 149, 196, TrsSkin.SILVER_DARKER);

        TrsSkin.rect(g, 121, 224, 342, 58, 0xFFE6EDF2);
        paintDriveIcon(g, 129, 236, KuaYueFiles.USB_DRIVE);
        TrsSkin.text(g, font, "可移动磁盘 (E:)   " + (files.usbPresent() ? "就绪" : "未插入"), 149, 233, TrsSkin.BLACK);
        TrsSkin.text(g, font, files.usbPresent()
                ? ("卷 ID: " + (files.usbId().isEmpty() ? "已挂载" : files.usbId()))
                : "请手持 U 盘右击电脑插入", 149, 250, files.usbPresent() ? TrsSkin.NAVY : TrsSkin.SILVER_DARKER);
        if (files.usbPresent()) {
            button(g, "弹出", 338, 254, 55, 19, true);
            button(g, "打开", 399, 254, 55, 19, true);
        }
        button(g, "返回", 399, 297, 55, 19, true);
    }

    private void openFileAddress() {
        var target = files.resolveAddress(address.value(), folder);
        if (target == null) {
            notice = "找不到该路径。";
            KuaYueOsSound.CHORD.play();
        } else if (target.kind() == KuaYueFiles.Kind.DIRECTORY) {
            navigate(target.id());
        } else if (files.inRecycle(target.id())) {
            notice = "请先还原该文件。";
        } else {
            addressFocused = false;
            os.openFile(target);
        }
    }

    private static final String[] TEXT_MENU = {"文件(F)", "编辑(E)", "搜索(S)", "帮助(H)"};

    private void paintText(GuiGraphics g) {
        paintMenuBar(g, TEXT_MENU);
        TrsSkin.sunken(g, 7, 38, 465, 300);
        TrsSkin.rect(g, 8, 39, 463, 298, TrsSkin.WHITE);
        var lines = text.toString().split("\n", -1);
        int index = cursorLine();
        int start = 0;
        for (int line = 0; line < Math.min(firstLine, lines.length); line++) start += lines[line].length() + 1;
        for (int line = firstLine; line < Math.min(lines.length, firstLine + 26); line++) {
            int y = 44 + (line - firstLine) * 11;
            int visibleStart = start + (line == index ? scrollForLine(start) : 0);
            String visible = font.plainSubstrByWidth(text.substring(visibleStart, start + lines[line].length()), 450);
            int visibleEnd = visibleStart + visible.length();
            TrsSkin.text(g, font, visible, 13, y, TrsSkin.BLACK);
            int selectedStart = Math.clamp(Math.min(textAnchor, cursor), visibleStart, visibleEnd);
            int selectedEnd = Math.clamp(Math.max(textAnchor, cursor), visibleStart, visibleEnd);
            if (selectedStart < selectedEnd) {
                int left = 13 + font.width(text.substring(visibleStart, selectedStart));
                String selected = text.substring(selectedStart, selectedEnd);
                TrsSkin.rect(g, left, y - 1, font.width(selected), 10, TrsSkin.NAVY);
                TrsSkin.text(g, font, selected, left, y, TrsSkin.WHITE);
            } else if (line == index && textAnchor == cursor && System.currentTimeMillis() / 500 % 2 == 0) {
                int offset = font.width(text.substring(visibleStart, Math.min(cursor, visibleEnd)));
                TrsSkin.vline(g, 13 + offset, y - 1, 9, TrsSkin.BLACK);
            }
            start += lines[line].length() + 1;
        }
    }

    private List<KuaYueContextMenu.Item> textMenuItems(int index) {
        var items = new ArrayList<KuaYueContextMenu.Item>();
        switch (index) {
            case 0 -> {
                items.add(new KuaYueContextMenu.Item("新建(N)", () -> {
                    if (saveIfDirty()) resetEditor();
                }));
                items.add(new KuaYueContextMenu.Item("打开(O)…",
                        () -> {
                            if (saveIfDirty()) os.openUtility(KuaYueOsSession.FILE_MANAGER, KuaYueFiles.DOCUMENTS);
                        }));
                items.add(new KuaYueContextMenu.Item("保存(S)", this::saveDocument));
                items.add(KuaYueContextMenu.separator());
                items.add(new KuaYueContextMenu.Item("退出(X)", this::onClose));
            }
            case 1 -> {
                items.add(new KuaYueContextMenu.Item("全选(A)", text.isEmpty() ? null : this::selectAllText));
                items.add(new KuaYueContextMenu.Item("时间/日期(D)", this::insertTimestamp));
            }
            case 2 -> items.add(new KuaYueContextMenu.Item("查找(F)…", null));
            default -> items.add(new KuaYueContextMenu.Item("关于记事本(A)…", null));
        }
        return items;
    }

    private void insertTimestamp() {
        String stamp = RailwayClock.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm yyyy-MM-dd"));
        text.replace(cursor, cursor, stamp);
        cursor += stamp.length();
        textAnchor = cursor;
        dirty = true;
    }

    private int scrollForLine(int start) {
        String prefix = text.substring(start, cursor);
        return prefix.length() - font.plainSubstrByWidth(prefix, 450, true).length();
    }

    private static final String[] DRAW_MENU = {"文件(F)", "编辑(E)", "查看(V)", "图像(I)", "颜色(C)"};

    private void paintDrawing(GuiGraphics g) {
        paintMenuBar(g, DRAW_MENU);
        // tool box, two rows of two, in the original paint layout
        paintTool(g, 6, 42, "pencil", ink != 0);
        paintTool(g, 28, 42, "eraser", ink == 0);
        paintTool(g, 6, 63, "undo", undoPixels != null);
        paintTool(g, 28, 63, "clear", true);
        TrsSkin.sunken(g, PICTURE_X - 1, PICTURE_Y - 1, PICTURE_W * PIXEL + 2, PICTURE_H * PIXEL + 2);
        for (int y = 0; y < PICTURE_H; y++) {
            for (int x = 0; x < PICTURE_W; x++) {
                TrsSkin.rect(g, PICTURE_X + x * PIXEL, PICTURE_Y + y * PIXEL, PIXEL, PIXEL,
                        COLORS[pixels[y * PICTURE_W + x]]);
            }
        }
        // colour palette
        TrsSkin.sunken(g, 42, 316, 396, 22);
        TrsSkin.rect(g, 43, 317, 394, 20, TrsSkin.SILVER);
        for (int color = 0; color < COLORS.length; color++) {
            int left = 46 + color * 24;
            TrsSkin.rect(g, left + 2, 320, 18, 14, COLORS[color]);
            TrsSkin.outline(g, left + 1, 319, 20, 16, color == ink ? 0xFF000080 : TrsSkin.SILVER_DARK);
        }
    }

    private void paintTool(GuiGraphics g, int x, int y, String tool, boolean selected) {
        TrsSkin.rect(g, x, y, 19, 19, TrsSkin.SILVER);
        TrsSkin.raised(g, x, y, 19, 19);
        if (selected) TrsSkin.sunken(g, x, y, 19, 19);
        if (!selected && pressed(x, y)) TrsSkin.sunken(g, x, y, 19, 19);
        switch (tool) {
            case "pencil" -> {
                for (int i = 0; i < 7; i++) TrsSkin.rect(g, x + 6 + i, y + 11 - i, 2, 2, 0xFFE0B060);
                TrsSkin.rect(g, x + 5, y + 13, 3, 2, 0xFF404040);
                TrsSkin.rect(g, x + 12, y + 3, 3, 3, 0xFFC8C8C8);
            }
            case "eraser" -> {
                TrsSkin.rect(g, x + 4, y + 7, 11, 7, 0xFFF0B0B8);
                TrsSkin.rect(g, x + 4, y + 12, 11, 2, 0xFFB05060);
                TrsSkin.outline(g, x + 4, y + 7, 11, 7, 0xFF404040);
            }
            case "undo" -> triangle(g, x + 8, y + 9, -1, 0xFF1F8B3B);
            default -> {
                for (int i = 0; i < 6; i++) {
                    TrsSkin.rect(g, x + 6 + i, y + 6 + i, 2, 2, 0xFFC42B1C);
                    TrsSkin.rect(g, x + 6 + i, y + 11 - i, 2, 2, 0xFFC42B1C);
                }
            }
        }
    }

    private void paintDialog(GuiGraphics g) {
        TrsSkin.windowChrome(g, 117, 117, 246, 111);
        TrsSkin.titleBar(g, 120, 120, 240, 18, true);
        String heading = switch (dialog) {
            case REPLACE -> "替换同名文件";
            case EMPTY_RECYCLE -> "清空回收站";
            case CLEAR_CANVAS -> "清空画布";
        };
        TrsSkin.textIn(g, font, heading, 127, 120, 18, TrsSkin.WHITE);
        if (dialog == Dialog.REPLACE) {
            TrsSkin.textCentered(g, font, "是否覆盖目标文件？", W / 2f, 150, TrsSkin.BLACK);
            TrsSkin.textCentered(g, font, font.plainSubstrByWidth(replaceTarget, 225), W / 2f, 167, TrsSkin.BLACK);
        } else TrsSkin.textCentered(g, font, dialog == Dialog.EMPTY_RECYCLE ? "永久删除回收站内的所有文件？" : "确认清空当前画布？",
                W / 2f, 157, TrsSkin.BLACK);
        button(g, "确定", 195, 192, 70, 19, true);
        button(g, "取消", 273, 192, 70, 19, true);
    }

    private void navigate(String id) {
        if (files.inRecycle(id) && !KuaYueFiles.RECYCLE.equals(id)) {
            notice = "请先还原该文件夹。";
            return;
        }
        if (KuaYueFiles.FLOPPY_DRIVE.equals(id)) {
            notice = "A: 未插入软盘。";
            return;
        }
        if (KuaYueFiles.USB_DRIVE.equals(id) && !files.usbPresent()) {
            notice = "E: 未插入 U 盘。";
            return;
        }
        folder = id;
        diskManagement = false;
        addressFocused = false;
        address.set(files.location(folder));
        topRow = 0;
        selectRow(null);
        listMarquee = null;
        inlineRename = null;
        clickedEntry = null;
        notice = "";
    }

    private void up() {
        var current = files.entry(folder);
        navigate(current == null || current.parent().isEmpty() ? KuaYueFiles.ROOT : current.parent());
    }

    private void openSelected() {
        var file = selected();
        if (file == null || selectedEntries.size() != 1) return;
        if (files.inRecycle(file.id())) {
            notice = "请先还原该文件。";
        } else if (file.kind() == KuaYueFiles.Kind.DIRECTORY) {
            navigate(file.id());
        } else os.openFile(file);
    }

    private boolean editableSelection() {
        return !selectedEntries.isEmpty() && selectedEntries.stream().allMatch(id ->
                files.entry(id) != null && !KuaYueFiles.system(id) && !files.inRecycle(id));
    }

    private void restoreSelection() {
        mutate(() -> files.restore(List.copyOf(selectedEntries)));
    }

    private void recycleSelection() {
        mutate(() -> {
            files.recycle(List.copyOf(selectedEntries));
            KuaYueOsSound.RECYCLE.play();
        });
    }

    private void mutate(FileAction action) {
        notice = "";
        try {
            action.run();
            sessionFilesChanged();
        } catch (IOException | IllegalArgumentException e) {
            notice = e.getMessage();
        }
    }

    private void sessionFilesChanged() {
        os.updateDesktopFiles();
        if (files.entry(folder) == null || files.inRecycle(folder) && !KuaYueFiles.RECYCLE.equals(folder)) {
            navigate(KuaYueFiles.DOCUMENTS);
        }
        topRow = Math.clamp(topRow, 0, Math.max(0, contents().size() - LIST_VISIBLE));
        selectedEntries.removeIf(id -> {
            var entry = files.entry(id);
            return entry == null || !entry.parent().equals(folder);
        });
    }

    private boolean canRename() {
        return !diskManagement && selectedEntries.size() == 1 && editableSelection();
    }

    private void chooseRename() {
        if (!canRename()) return;
        var entry = selected();
        int row = contents().indexOf(entry);
        if (row < 0) return;
        topRow = Math.clamp(topRow, Math.max(0, row - LIST_VISIBLE + 1), row);
        addressFocused = false;
        clickedEntry = null;
        notice = "";
        inlineRename = new KuaYueFileRename(entry);
    }

    private boolean commitRename() {
        if (!inlineRename.commit(files)) return false;
        inlineRename = null;
        sessionFilesChanged();
        int row = contents().indexOf(selected());
        if (row >= 0) topRow = Math.clamp(topRow, Math.max(0, row - LIST_VISIBLE + 1), row);
        return true;
    }

    private void confirmEmptyRecycle() {
        if (!files.children(KuaYueFiles.RECYCLE).isEmpty()) {
            menu = null;
            dialog = Dialog.EMPTY_RECYCLE;
        }
    }

    private void copyFile(String path, boolean intoComputer) {
        replace = os.copyOrConfirm(path, intoComputer);
        if (replace == null) {
            notice = "正在复制 " + path;
            return;
        }
        replaceTarget = (intoComputer ? "U 盘 → C:/" : "电脑 → E:/") + path;
        menu = null;
        dialog = Dialog.REPLACE;
    }

    private void confirmDialog() {
        var action = dialog;
        dialog = null;
        switch (action) {
            case REPLACE -> replace.run();
            case EMPTY_RECYCLE -> mutate(os::emptyRecycle);
            case CLEAR_CANVAS -> {
                undoPixels = pixels.clone();
                Arrays.fill(pixels, (byte) 0);
                dirty = true;
            }
        }
    }

    private void showNewMenu() {
        showMenu(KuaYueFiles.CREATABLE_KINDS.stream().map(kind -> item(kind.label,
                () -> mutate(() -> selectRow(files.createDefault(folder, kind))))).toList());
    }

    private void properties() {
        if (selectedEntries.size() > 1) {
            showMenu(List.of(item("已选中 " + selectedEntries.size() + " 个项目", null), item("确定", () -> menu = null)));
            return;
        }
        var entry = selected() == null ? files.entry(folder) : selected();
        showMenu(List.of(item(entry.name(), null), item("类型：" + entry.kind().label, null),
                item("位置：" + files.location(entry.parent()), null),
                item(entry.kind() == KuaYueFiles.Kind.DIRECTORY ? "项目：" + files.children(entry.id()).size()
                        : "大小：" + entry.content().getBytes(java.nio.charset.StandardCharsets.UTF_8).length + " 字节", null),
                item("确定", () -> menu = null)));
    }

    private KuaYueContextMenu.Item item(String label, Runnable action) { return new KuaYueContextMenu.Item(label, action); }
    private void showMenu(List<KuaYueContextMenu.Item> actions) {
        menuLabel = -1;
        menu = new KuaYueContextMenu(font, menuX, menuY, H, actions);
    }

    private void browserMenu(float x, float y) {
        menuX = x;
        menuY = y;
        var row = rowAt(x, y);
        if (row == null || !selectedEntries.contains(row.id())) selectRow(row);
        clickedEntry = null;
        if (folder.equals(KuaYueFiles.RECYCLE)) {
            showMenu(List.of(item("还原", selectedEntries.isEmpty() ? null : this::restoreSelection),
                    item("清空回收站", contents().isEmpty() ? null : this::confirmEmptyRecycle),
                    item("属性", this::properties)));
        } else {
            var actions = new ArrayList<KuaYueContextMenu.Item>();
            actions.add(item("打开", selectedEntries.size() == 1 ? this::openSelected : null));
            actions.add(item("刷新", () -> mutate(files::reload)));
            if (selectedEntries.size() == 1 && isUsbFile(row)) {
                String path = row.content();
                if (VolumeFile.screen(path)) actions.add(item("车务终端选用", () -> os.timetable("usb_board",path)));
                if (path.endsWith(".ky_timetable")) actions.add(item("导入调度中心", () -> os.timetable("import",path)));
                actions.add(item("复制到电脑 (C:)", () -> copyFile(path, true)));
                actions.add(item("从 U 盘删除", () -> { os.usbDelete(path); notice = "正在从 U 盘删除 " + path; }));
            } else if (selectedEntries.size() == 1 && isPcVfsFile(row)) {
                String path = row.content();
                if (VolumeFile.screen(path)) actions.add(item("车务终端选用", () -> os.timetable("board",path)));
                if (path.equals("运行图/列车运行图.nbt")) {
                    actions.add(item("发布到调度中心", () -> os.timetable("publish",path)));
                    actions.add(item("导出发布包",files.usbPresent() ? () -> os.timetable("package",path) : null));
                }
                actions.add(item("发送到 U 盘 (E:)", files.usbPresent()
                        ? () -> copyFile(path, false)
                        : null));
            }
            if (canEjectUsb()) {
                actions.add(item("弹出 U 盘", this::ejectUsb));
            }
            actions.add(item("新建  ►", files.writableFolder(folder) ? this::showNewMenu : null));
            actions.add(item("剪切", editableSelection() ? () -> mutate(() -> files.copy(List.copyOf(selectedEntries), true)) : null));
            actions.add(item("复制", editableSelection() ? () -> mutate(() -> files.copy(List.copyOf(selectedEntries), false)) : null));
            actions.add(item("粘贴", files.canPaste(folder) ? () -> mutate(() -> selectRows(files.paste(folder))) : null));
            actions.add(item("重命名", canRename() ? this::chooseRename : null));
            actions.add(item("删除", editableSelection() ? this::recycleSelection : null));
            actions.add(item("属性", this::properties));
            showMenu(actions);
        }
    }

    private void resetEditor() {
        entryId = null;
        text.setLength(0);
        cursor = firstLine = textAnchor = 0;
        Arrays.fill(pixels, (byte) 0);
        undoPixels = null;
        dirty = false;
    }

    boolean saveIfDirty() { return !dirty || saveDocument(); }

    private boolean saveDocument() {
        if (mode == Mode.BROWSER) return true;
        try {
            String contents;
            if (mode == Mode.TEXT) contents = text.toString();
            else {
                var bits = new StringBuilder(pixels.length);
                for (byte pixel : pixels) bits.append(Character.forDigit(pixel, 16));
                contents = bits.toString();
            }
            if (entryId != null && files.entry(entryId) != null && !files.inRecycle(entryId)) files.save(entryId, contents);
            else entryId = files.create(KuaYueFiles.DOCUMENTS, mode == Mode.TEXT ? KuaYueFiles.Kind.TEXT : KuaYueFiles.Kind.IMAGE,
                    mode == Mode.TEXT ? "新建文本文档" : "新建图画", contents).id();
            dirty = false;
            notice = "已保存到 " + files.location(entryId);
            os.updateDesktopFiles();
            return true;
        } catch (IOException | IllegalArgumentException e) {
            notice = e.getMessage();
            return false;
        }
    }

    private void insert(String input) {
        String clean = input.replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "").replace("\t", "    ");
        int start = Math.min(textAnchor, cursor);
        int end = Math.max(textAnchor, cursor);
        int available = 16000 - text.length() + end - start;
        if (available <= 0) return;
        int length = Math.min(clean.length(), available);
        if (length < clean.length() && length > 0 && Character.isHighSurrogate(clean.charAt(length - 1))) length--;
        text.replace(start, end, clean.substring(0, length));
        cursor = textAnchor = start + length;
        dirty = true;
        scrollCursor();
    }

    private int lineStart() { return cursor == 0 ? 0 : text.lastIndexOf("\n", cursor - 1) + 1; }
    private int lineEnd() { int end = text.indexOf("\n", cursor); return end < 0 ? text.length() : end; }
    private int cursorLine() { return (int) text.substring(0, cursor).chars().filter(c -> c == '\n').count(); }
    private void scrollCursor() { firstLine = Math.clamp(firstLine, Math.max(0, cursorLine() - 24), cursorLine()); }

    private void moveCursor(int key, boolean extend) {
        int column = cursor - lineStart();
        if (!extend && textAnchor != cursor && key == GLFW.GLFW_KEY_LEFT) cursor = Math.min(textAnchor, cursor);
        else if (!extend && textAnchor != cursor && key == GLFW.GLFW_KEY_RIGHT) cursor = Math.max(textAnchor, cursor);
        else if (key == GLFW.GLFW_KEY_LEFT && cursor > 0) cursor = text.offsetByCodePoints(cursor, -1);
        else if (key == GLFW.GLFW_KEY_RIGHT && cursor < text.length()) cursor = text.offsetByCodePoints(cursor, 1);
        else if (key == GLFW.GLFW_KEY_HOME) cursor = lineStart();
        else if (key == GLFW.GLFW_KEY_END) cursor = lineEnd();
        else if (key == GLFW.GLFW_KEY_UP && lineStart() > 0) {
            int end = lineStart() - 1;
            cursor = Math.min(end, text.lastIndexOf("\n", end - 1) + 1 + column);
        } else if (key == GLFW.GLFW_KEY_DOWN && lineEnd() < text.length()) {
            int start = lineEnd() + 1;
            int end = text.indexOf("\n", start);
            cursor = Math.min(end < 0 ? text.length() : end, start + column);
        }
        if (!extend) textAnchor = cursor;
        scrollCursor();
    }

    private void erase(boolean forwards) {
        if (textAnchor != cursor) {
            int start = Math.min(cursor, textAnchor);
            text.delete(start, Math.max(cursor, textAnchor));
            cursor = start;
        } else if (!forwards && cursor > 0) {
            int previous = text.offsetByCodePoints(cursor, -1);
            text.delete(previous, cursor);
            cursor = previous;
        } else if (forwards && cursor < text.length()) text.delete(cursor, text.offsetByCodePoints(cursor, 1));
        else return;
        textAnchor = cursor;
        dirty = true;
        scrollCursor();
    }

    private void selectAllText() {
        textAnchor = 0;
        cursor = text.length();
        scrollCursor();
    }

    private int textPoint(float x, float y) {
        var lines = text.toString().split("\n", -1);
        int row = Math.clamp(firstLine + (int) Math.floor((y - 44) / 11), 0, lines.length - 1);
        int start = 0;
        for (int line = 0; line < row; line++) start += lines[line].length() + 1;
        int skip = row == cursorLine() ? scrollForLine(start) : 0;
        String line = lines[row];
        return start + skip + font.plainSubstrByWidth(line.substring(skip), Math.max(0, Math.round(x) - 13)).length();
    }

    private KuaYueFiles.Entry rowAt(float x, float y) {
        if (!inside(x, y, 112, LIST_TOP, 360, LIST_ROW * LIST_VISIBLE)) return null;
        int row = topRow + (int) ((y - LIST_TOP) / LIST_ROW);
        var rows = contents();
        return row < rows.size() ? rows.get(row) : null;
    }

    private void startStroke(float x, float y, int color) {
        undoPixels = pixels.clone();
        strokeInk = color;
        lastX = (int) ((x - PICTURE_X) / PIXEL);
        lastY = (int) ((y - PICTURE_Y) / PIXEL);
        stroke(lastX, lastY);
    }

    private void stroke(int endX, int endY) {
        if (lastX < 0) return;
        int x = lastX;
        int y = lastY;
        int dx = Math.abs(endX - x);
        int dy = -Math.abs(endY - y);
        int sx = x < endX ? 1 : -1;
        int sy = y < endY ? 1 : -1;
        int error = dx + dy;
        while (true) {
            pixels[y * PICTURE_W + x] = (byte) strokeInk;
            if (x == endX && y == endY) break;
            int twice = 2 * error;
            if (twice >= dy) { error += dy; x += sx; }
            if (twice <= dx) { error += dx; y += sy; }
        }
        lastX = endX;
        lastY = endY;
        dirty = true;
    }

    private void undoPicture() {
        if (undoPixels == null) return;
        System.arraycopy(undoPixels, 0, pixels, 0, pixels.length);
        undoPixels = null;
        dirty = true;
    }

    @Override
    public boolean mouseClicked(double rawX, double rawY, int button) {
        if (buttonPress != null) return true;
        var viewport = viewport();
        float x = localX(rawX);
        float y = localY(rawY);
        if (inlineRename != null && (button == 0 || button == 1)) {
            var row = rowAt(x, y);
            if (row != null && row.id().equals(inlineRename.id()) && x >= 134 && x < 376) {
                if (button == 0) inlineRename.field.click(font, x - 138, 234);
                return true;
            }
            if (!commitRename()) return true;
        }
        if (controlPanel != null && controlPanel.confirming()) {
            if (button == 0) buttonPress = controlPanel.press(x, y);
            return true;
        }
        if (button == 0 && viewport.handleTaskbar(os, rawX, rawY)) return true;
        if (button == 1 && os.desktopRightClick(viewport, rawX, rawY)) return true;
        if (!viewport.insideWorkArea(rawX, rawY)) return true;
        if (!containsWindowPoint(rawX, rawY)) {
            if (button == 0) os.clickDesktop(viewport, rawX, rawY);
            return true;
        }
        if (dialog != null && (button == 0 || button == 1)) {
            if (!inside(x, y, 117, 117, 246, 111)) KuaYueOsSound.DING.play();
            else if (button == 0 && !pressButton(x, y, 195, 192, 70, 19, this::confirmDialog)) {
                pressButton(x, y, 273, 192, 70, 19, () -> dialog = null);
            }
            return true;
        }
        if (button == 1) {
            if (mode == Mode.BROWSER) browserMenu(x, y);
            else if (mode == Mode.DRAW && inPicture(x, y)) startStroke(x, y, 0);
            return true;
        }
        if (button != 0) return true;
        os.clearShortcutClick();
        if (menu != null) {
            var action = menu.action(x, y);
            menu = null;
            menuLabel = -1;
            if (action != null) action.run();
        } else if (pressButton(x, y, W - 17, 6, 12, 11, this::onClose)
                || pressButton(x, y, W - 41, 6, 12, 11, () -> os.minimize(program))
                || pressButton(x, y, W - 29, 6, 12, 11, bounds::toggleMaximized)) return true;
        else if (inside(x, y, 3, 3, W - 6, 17)) {
            if (bounds.maximized()) return true;
            dragging = true;
            dragX = rawX - bounds.x();
            dragY = rawY - bounds.y();
        } else if (mode == Mode.WEB) clickWeb(x, y);
        else if (mode == Mode.BROWSER) clickBrowser(x, y);
        else if (mode == Mode.CONTROL) buttonPress = controlPanel.press(x, y);
        else clickEditor(x, y);
        return true;
    }

    private void clickEditor(float x, float y) {
        if (mode == Mode.DRAW) {
            int menuIndex = menuLabelAt(DRAW_MENU, x, y);
            if (menuIndex >= 0) {
                openAppMenu(menuIndex, DRAW_MENU, drawMenuItems(menuIndex));
                return;
            }
            if (pressButton(x, y, 6, 42, 19, 19, () -> ink = 1)
                    || pressButton(x, y, 28, 42, 19, 19, () -> ink = 0)
                    || pressButton(x, y, 6, 63, 19, 19, undoPixels != null ? this::undoPicture : null)
                    || pressButton(x, y, 28, 63, 19, 19, () -> dialog = Dialog.CLEAR_CANVAS)) return;
            if (inside(x, y, 46, 317, COLORS.length * 24, 17)) ink = (int) ((x - 46) / 24);
            else if (inPicture(x, y)) startStroke(x, y, ink);
            return;
        }
        int menuIndex = menuLabelAt(TEXT_MENU, x, y);
        if (menuIndex >= 0) {
            openAppMenu(menuIndex, TEXT_MENU, textMenuItems(menuIndex));
            return;
        }
        if (inside(x, y, 8, 39, 463, 298)) {
            cursor = textPoint(x, y);
            if (!Screen.hasShiftDown()) textAnchor = cursor;
            selectingText = true;
        }
    }

    private List<KuaYueContextMenu.Item> drawMenuItems(int index) {
        var items = new ArrayList<KuaYueContextMenu.Item>();
        switch (index) {
            case 0 -> {
                items.add(new KuaYueContextMenu.Item("新建(N)", () -> {
                    if (saveIfDirty()) resetEditor();
                }));
                items.add(new KuaYueContextMenu.Item("保存(S)", this::saveDocument));
                items.add(KuaYueContextMenu.separator());
                items.add(new KuaYueContextMenu.Item("退出(X)", this::onClose));
            }
            case 1 -> {
                items.add(new KuaYueContextMenu.Item("撤销(U)", undoPixels != null ? this::undoPicture : null));
                items.add(KuaYueContextMenu.separator());
                items.add(new KuaYueContextMenu.Item("清除图像(C)", () -> dialog = Dialog.CLEAR_CANVAS));
            }
            case 2 -> items.add(new KuaYueContextMenu.Item("查看工具箱(T)", null));
            case 3 -> items.add(new KuaYueContextMenu.Item("清除图像(C)", () -> dialog = Dialog.CLEAR_CANVAS));
            default -> {
                for (int color = 0; color < COLORS.length; color++) {
                    final int value = color;
                    items.add(new KuaYueContextMenu.Item("颜色 " + (color + 1), () -> ink = value));
                }
            }
        }
        return items;
    }

    private void clickBrowser(float x, float y) {
        int menuIndex = menuLabelAt(EXPLORER_MENU, x, y);
        if (menuIndex >= 0) {
            openAppMenu(menuIndex, EXPLORER_MENU, explorerMenuItems(menuIndex));
            return;
        }
        if (inside(x, y, 43, ADDRESS_Y, 360, 19)) {
            addressFocused = true;
            address.click(font, x - 47, 348);
            return;
        }
        if (pressButton(x, y, 418, ADDRESS_Y, 56, 20, this::openFileAddress)) return;
        addressFocused = false;
        if (pressButton(x, y, 380, TOOL_Y, 76, TOOL_H, () -> {
            diskManagement = !diskManagement;
            notice = "";
        })) return;
        if (diskManagement && x >= 112 && y >= LIST_TOP) {
            if (!pressButton(x, y, 399, 136, 55, 19, () -> navigate(KuaYueFiles.SYSTEM_DISK))
                    && !(files.usbPresent() && pressButton(x, y, 399, 254, 55, 19, () -> navigate(KuaYueFiles.USB_DRIVE)))
                    && !(files.usbPresent() && pressButton(x, y, 338, 254, 55, 19, this::ejectUsb))) {
                pressButton(x, y, 399, 297, 55, 19, () -> diskManagement = false);
            }
            return;
        }
        if (pressBrowserToolbar(x, y)) return;
        if (inside(x, y, 9, LIST_TOP + 4, 99, PLACES.size() * 23)) {
            navigate(PLACES.get((int) ((y - LIST_TOP - 4) / 23)));
        } else {
            var row = rowAt(x, y);
            if (row == null || x >= 392 + font.width(driveStatus(row))) {
                selectRow(null);
                clickedEntry = null;
                if (inside(x, y, 112, LIST_TOP, 360, 230)) listMarquee = new KuaYueMarquee(x, y);
                return;
            }
            if (Screen.hasControlDown()) {
                if (!selectedEntries.remove(row.id())) selectedEntries.add(row.id());
                clickedEntry = null;
                return;
            }
            selectRow(row);
            long now = System.nanoTime();
            if (row.id().equals(clickedEntry) && now - clickNanos <= 500_000_000L) {
                clickedEntry = null;
                KuaYueOsSound.DOUBLE_CLICK.play();
                openSelected();
            } else { clickedEntry = row.id(); clickNanos = now; }
        }
    }

    private boolean pressBrowserToolbar(float x, float y) {
        boolean trash = KuaYueFiles.RECYCLE.equals(folder);
        var sel = selected();
        boolean usbFile = isUsbFile(sel);
        boolean pcVfsFile = isPcVfsFile(sel);
        boolean canEject = canEjectUsb();
        Runnable slot3;
        Runnable slot4;
        if (usbFile) {
            String path = sel.content();
            slot3 = () -> copyFile(path, true);
            slot4 = () -> { os.usbDelete(path); notice = "正在从 U 盘删除 " + path; };
        } else {
            slot3 = null;
            if (trash && sel != null) slot3 = this::restoreSelection;
            else if (files.writableFolder(folder)) slot3 = () -> {
                menuX = x;
                menuY = y + 16;
                showNewMenu();
            };
            slot4 = null;
            if (pcVfsFile && files.usbPresent()) {
                String path = sel.content();
                slot4 = () -> copyFile(path, false);
            } else if (trash && !contents().isEmpty()) slot4 = this::confirmEmptyRecycle;
            else if (editableSelection()) slot4 = () -> mutate(() -> files.copy(List.copyOf(selectedEntries), false));
        }
        Runnable slot5 = canEject ? this::ejectUsb
                : files.canPaste(folder) ? () -> mutate(() -> selectRows(files.paste(folder))) : null;
        return pressButton(x, y, 8, TOOL_Y, 58, TOOL_H, folder.equals(KuaYueFiles.ROOT) ? null : this::up)
                || pressButton(x, y, 70, TOOL_Y, 58, TOOL_H, () -> mutate(files::reload))
                || pressButton(x, y, 132, TOOL_Y, 58, TOOL_H, slot3)
                || pressButton(x, y, 194, TOOL_Y, 58, TOOL_H, slot4)
                || pressButton(x, y, 256, TOOL_Y, 58, TOOL_H, slot5)
                || pressButton(x, y, 318, TOOL_Y, 58, TOOL_H, () -> {
                    menuX = x;
                    menuY = y + 16;
                    properties();
                });
    }

    private boolean inPicture(float x, float y) {
        return inside(x, y, PICTURE_X, PICTURE_Y, PICTURE_W * PIXEL, PICTURE_H * PIXEL);
    }

    @Override public void mouseMoved(double rawX, double rawY) {
        if (menu != null) menu.hover(localX(rawX), localY(rawY));
    }

    @Override public boolean mouseDragged(double rawX, double rawY, int button, double dx, double dy) {
        var viewport = viewport();
        if (buttonPress != null) return true;
        if (os.dragShortcut(viewport, rawX, rawY, button)) return true;
        if (button == 0 && listMarquee != null) {
            updateListMarquee(localX(rawX), localY(rawY));
        } else if (button == 0 && dragging) {
            bounds.move(rawX - dragX, rawY - dragY);
        } else if (button == 0 && selectingText) {
            cursor = textPoint(localX(rawX), localY(rawY));
        } else if (mode == Mode.DRAW && lastX >= 0 && inPicture(localX(rawX), localY(rawY))) {
            stroke((int) ((localX(rawX) - PICTURE_X) / PIXEL), (int) ((localY(rawY) - PICTURE_Y) / PIXEL));
        }
        return true;
    }

    @Override public boolean mouseReleased(double rawX, double rawY, int button) {
        if (button == 0 && buttonPress != null) {
            var press = buttonPress;
            buttonPress = null;
            if (viewport().insideWorkArea(rawX, rawY) && press.contains(localX(rawX), localY(rawY))) press.action().run();
            return true;
        }
        if (os.releaseShortcut(viewport(), rawX, rawY, button)) return true;
        if (button == 0) {
            if (listMarquee != null) {
                updateListMarquee(localX(rawX), localY(rawY));
                listMarquee = null;
            }
            dragging = false;
            selectingText = false;
        }
        lastX = lastY = -1;
        return true;
    }

    @Override public boolean mouseScrolled(double rawX, double rawY, double horizontal, double vertical) {
        if (vertical == 0 || dialog != null || inlineRename != null || listMarquee != null || buttonPress != null) return true;
        int delta = vertical < 0 ? 3 : -3;
        if (mode == Mode.CONTROL) controlPanel.scroll(delta);
        else if (mode == Mode.BROWSER) topRow = Math.clamp(topRow + delta, 0, Math.max(0, contents().size() - LIST_VISIBLE));
        else if (mode == Mode.WEB && onKyn()) kyn.scroll(Integer.signum(delta));
        else if (mode == Mode.WEB) {
            var page = webPage();
            pageScroll = Math.clamp(pageScroll + delta * 7, 0,
                    Math.max(0, 144 + pageParagraphHeight(page) + page.links().size() * 19 - 327));
        }
        else if (mode == Mode.TEXT) firstLine = Math.clamp(firstLine + delta, 0, Math.max(0, (int) text.chars().filter(c -> c == '\n').count()));
        return true;
    }

    @Override public boolean charTyped(char c, int modifiers) {
        if (Character.isISOControl(c) || (modifiers & (GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_CONTROL)) != 0) return true;
        if (dialog != null) return true;
        if (inlineRename != null) {
            inlineRename.field.insert(String.valueOf(c));
            inlineRename.error = "";
        } else if (mode == Mode.TEXT) insert(String.valueOf(c));
        else if ((mode == Mode.WEB || mode == Mode.BROWSER) && addressFocused) address.insert(String.valueOf(c));
        else if (mode == Mode.WEB && onKyn()) kyn.type(c);
        else if (mode == Mode.WEB && onTicketSite()) webTickets.type(c);
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        buttonPress = null;
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (inlineRename != null) {
            if (enter) commitRename();
            else if (key == GLFW.GLFW_KEY_ESCAPE) inlineRename = null;
            else if (inlineRename.field.keyPressed(minecraft, key, mods)) inlineRename.error = "";
            return true;
        }
        if (controlPanel != null && controlPanel.confirming()) {
            if (key == GLFW.GLFW_KEY_ESCAPE) controlPanel.cancel();
            else if (enter) controlPanel.uninstall();
            return true;
        }
        if (os.runShortcut(key, mods)) return true;
        if (mode == Mode.CONTROL) {
            if (!controlPanel.keyPressed(key, mods) && key == GLFW.GLFW_KEY_ESCAPE) onClose();
            return true;
        }
        boolean control = (mods & GLFW.GLFW_MOD_CONTROL) != 0;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            if (menu != null) menu = null;
            else if (dialog != null) dialog = null;
            else if (mode == Mode.WEB && !addressFocused && onKyn() && kyn.key(minecraft, key, mods, false)) return true;
            else if (listMarquee != null) {
                listMarquee = null;
                selectRow(null);
            } else onClose();
        } else if (dialog != null) {
            if (enter) confirmDialog();
        } else if (mode == Mode.WEB) {
            webKey(key, mods, enter, control);
        } else if (mode == Mode.BROWSER) {
            if (control && key == GLFW.GLFW_KEY_L) {
                addressFocused = true;
                address.selectAll();
            } else if (addressFocused) {
                if (enter) openFileAddress();
                else address.keyPressed(minecraft, key, mods);
            } else if (enter && !diskManagement) openSelected();
            else if (key == GLFW.GLFW_KEY_BACKSPACE) up();
            else if (key == GLFW.GLFW_KEY_F2) chooseRename();
            else if (key == GLFW.GLFW_KEY_F5) mutate(files::reload);
            else if (key == GLFW.GLFW_KEY_DELETE && editableSelection()) recycleSelection();
            else if ((Screen.isCopy(key) || Screen.isCut(key)) && editableSelection()) mutate(() -> files.copy(List.copyOf(selectedEntries), Screen.isCut(key)));
            else if (Screen.isPaste(key) && files.canPaste(folder)) mutate(() -> selectRows(files.paste(folder)));
            else if (Screen.isSelectAll(key) && !diskManagement) selectRows(contents());
            else if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
                var rows = contents();
                if (!rows.isEmpty()) {
                    int row = Math.clamp(rows.indexOf(selected()) + (key == GLFW.GLFW_KEY_UP ? -1 : 1), 0, rows.size() - 1);
                    selectRow(rows.get(row));
                    topRow = Math.clamp(topRow, Math.max(0, row - LIST_VISIBLE + 1), row);
                }
            }
        } else if (control && key == GLFW.GLFW_KEY_S) saveDocument();
        else if (control && key == GLFW.GLFW_KEY_N) { if (saveIfDirty()) resetEditor(); }
        else if (mode == Mode.DRAW && control && key == GLFW.GLFW_KEY_Z) undoPicture();
        else if (mode == Mode.TEXT) {
            if (Screen.isSelectAll(key)) selectAllText();
            else if ((Screen.isCopy(key) || Screen.isCut(key)) && textAnchor != cursor) {
                minecraft.keyboardHandler.setClipboard(text.substring(Math.min(textAnchor, cursor), Math.max(textAnchor, cursor)));
                if (Screen.isCut(key)) erase(false);
            } else if (Screen.isPaste(key)) insert(minecraft.keyboardHandler.getClipboard());
            else if (enter) insert("\n");
            else if (key == GLFW.GLFW_KEY_TAB) insert("    ");
            else if (key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) erase(key == GLFW.GLFW_KEY_DELETE);
            else if (key >= GLFW.GLFW_KEY_RIGHT && key <= GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_HOME || key == GLFW.GLFW_KEY_END) {
                moveCursor(key, (mods & GLFW.GLFW_MOD_SHIFT) != 0);
            }
        }
        return true;
    }

    private static boolean inside(float x, float y, int left, int top, int width, int height) {
        return x >= left && y >= top && x < left + width && y < top + height;
    }
}
