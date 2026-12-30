package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.time.RailwayClock;

import static cn.kycraft.kuayue.driving.card.IckglPaint.*;

import cn.kycraft.kuayue.client.ui.ComputerSkin;
import cn.kycraft.kuayue.driving.client.OfficeIcon;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.TextField;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;

import dev.vfyjxf.taffy.style.TaffyPosition;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** S70 main/screen-card windows and S71 notice editor. No cross-depot software is mixed in. */
final class IckglLayout {
    private static final net.minecraft.resources.ResourceLocation BACKDROP =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                    "kuayue", "textures/gui/office/railway.png");

    enum Page {
        MAIN,
        SCREEN_CARD,
        NOTICES,
        CARD_INFO,
        DUTY
    }

    final IckglSession session;
    final Page page;
    final int width, height;
    final float fontSize;
    final UIElement root = new UIElement(),
            desktop = new cn.kycraft.kuayue.client.ui.SupersampledPanel("card"),
            content = new UIElement();
    private final UIElement modal = new UIElement();
    private boolean modalVisible;
    private NoticeGrid grid;
    private List<IckglNotice> inspectedNotices = List.of();
    private boolean inspected;
    private DutyForm form;
    private int seen = -1;
    private int selectedDisk, selectedCard;
    private float scale = 1, offsetX, offsetY;

    private final Consumer<Page> navigation;

    IckglLayout(IckglSession session, Page page) {
        this(session, page, p -> {});
    }

    IckglLayout(IckglSession session, Page page, Consumer<Page> navigation) {
        this.navigation = navigation;
        this.session = session;
        this.page = page;
        width = page == Page.MAIN ? 652 : page == Page.SCREEN_CARD ? 632 : 1132;
        height = page == Page.MAIN ? 489 : page == Page.SCREEN_CARD ? 434 : 726;
        fontSize = page == Page.MAIN ? 12 : page == Page.SCREEN_CARD ? 14 : 13.5f;
    }

    UI build() {
        root.layout(l -> l.widthPercent(100).heightPercent(100));
        desktop.setId("ickgl_desktop");
        at(root, desktop, 0, 0, width, height);
        at(desktop, content, 0, 0, width, height);
        switch (page) {
            case MAIN -> main();
            case SCREEN_CARD -> screenCard();
            case NOTICES, CARD_INFO, DUTY -> notices();
        }
        at(desktop, modal, 0, 0, width, height);
        modal.style(s -> s.zIndex(100));
        modal.setFocusable(true);
        for (String event :
                List.of(
                        UIEvents.MOUSE_DOWN,
                        UIEvents.MOUSE_UP,
                        UIEvents.CLICK,
                        UIEvents.MOUSE_WHEEL))
            modal.addEventListener(event, e -> e.stopPropagation());
        modal.setDisplay(false);
        return UI.of(
                root,
                List.of(),
                size -> {
                    var screen = ComputerSkin.Monitor.fit(size.width, size.height, width, height, false);
                    scale = screen.scale();
                    offsetX = screen.x();
                    offsetY = screen.y();
                    paint(root, p -> screen.draw(p.g));
                    desktop.layout(l -> l.left(offsetX).top(offsetY));
                    desktop.transform(t -> t.pivot(0, 0).scale(scale));
                    return size;
                });
    }

    private void main() {
        paint(
                content,
                p -> {
                    p.title(
                            I18n.get(
                                    "screen.kuayue.card.ic_card_management_and_transfer_henan_thinker"),
                            width,
                            height,
                            24);
                    p.g.blit(BACKDROP, 3, 88, 646, 383, 0, 0, 323, 192, 323, 192);
                    p.bevel(3, 471, 646, 16, true);
                    p.fit(I18n.get("screen.kuayue.card.version_4_1_0_0"), 5, 474, 190, BLACK);
                    p.fit(
                            RailwayClock.now()
                                    .format(
                                            java.time.format.DateTimeFormatter.ofPattern(
                                                    "yyyy-MM-dd   HH:mm:ss")),
                            201,
                            474,
                            246,
                            BLACK);
                    p.fill(198, 473, 1, 12, SHADOW);
                    p.fill(447, 473, 1, 12, SHADOW);
                });
        chromeButtons();
        String[] menu = {
            I18n.get("screen.kuayue.card.login_l"),
            I18n.get("screen.kuayue.card.settings_f"),
            I18n.get("screen.kuayue.card.transfer_z"),
            I18n.get("screen.kuayue.card.edit_e"),
            I18n.get("screen.kuayue.card.ic_card_i"),
            I18n.get("screen.kuayue.card.view_v")
        };
        int[] mx = {7, 55, 123, 171, 219, 268};
        for (int i = 0; i < menu.length; i++) {
            String label = menu[i];
            boolean settings = i == 1 && session.remote();
            button(
                    content,
                    "menu_" + i,
                    label,
                    mx[i],
                    25,
                    i == 1 ? 68 : 48,
                    15,
                    false,
                    settings ? this::settings : () -> unavailable(label));
        }
        String[] names = {
            I18n.get("screen.kuayue.card.notice_editor"),
            I18n.get("screen.kuayue.card.reader_transfer"),
            I18n.get("screen.kuayue.card.ic_card_transfer"),
            I18n.get("screen.kuayue.card.end_duty"),
            I18n.get("screen.kuayue.card.check_ic_card"),
            I18n.get("screen.kuayue.card.duty_information"),
            I18n.get("screen.kuayue.card.write_display_data"),
            I18n.get("screen.kuayue.card.exit")
        };
        int[] xs = {4, 74, 157, 226, 295, 365, 434, 513};
        int[] widths = {69, 82, 68, 68, 69, 69, 69, 72};
        OfficeIcon[] glyphs = {
            OfficeIcon.NOTICE,
            OfficeIcon.TRANSFER_READER,
            OfficeIcon.TRANSFER_CARD,
            OfficeIcon.RETURN,
            OfficeIcon.CARD_CHECK,
            OfficeIcon.DUTY,
            OfficeIcon.SCREEN_WRITE,
            OfficeIcon.EXIT
        };
        for (int i = 0; i < names.length; i++) {
            int at = i;
            var button =
                    button(
                            content,
                            "main_tool_" + i,
                            "",
                            xs[i],
                            41,
                            widths[i],
                            47,
                            true,
                            () -> {
                                switch (at) {
                                    case 0 -> navigate(Page.NOTICES);
                                    case 4 -> navigate(Page.CARD_INFO);
                                    case 5 -> navigate(Page.DUTY);
                                    case 2, 6 -> navigate(Page.SCREEN_CARD);
                                    case 7 -> close();
                                    default -> unavailable(names[at]);
                                }
                            });
            button.style(
                    s ->
                            s.overlayTexture(
                                    texture(
                                            p -> {
                                                glyphs[at].draw(p.g, (widths[at] - 16) / 2, 7);
                                                p.center(names[at], 0, 26, widths[at], TEAL);
                                            })));
        }
    }

    private void screenCard() {
        paint(
                content,
                p -> {
                    p.title(I18n.get("screen.kuayue.card.write_display_data"), width, height, 31);
                    p.line(2, 57, width - 4, SHADOW);
                    p.fill(84, 62, 1, 23, SHADOW);
                    p.fill(203, 62, 1, 23, SHADOW);
                    p.group(I18n.get("screen.kuayue.card.disk_files"), 8, 98, 301, 216);
                    p.group(I18n.get("screen.kuayue.card.card_files"), 318, 98, 304, 216);
                    fileTable(p, false);
                    fileTable(p, true);
                    p.group(I18n.get("screen.kuayue.card.port"), 9, 332, 123, 94);
                    p.group(I18n.get("screen.kuayue.card.reader_type"), 136, 328, 158, 98);
                    p.group("", 318, 328, 305, 98);
                    p.fit(I18n.get("screen.kuayue.card.overall_progress"), 327, 341, 78, BLACK);
                    p.fit(I18n.get("screen.kuayue.card.current_file"), 327, 362, 78, BLACK);
                    p.fit(I18n.get("screen.kuayue.card.free_space"), 327, 383, 78, BLACK);
                    for (int row = 0; row < 3; row++) {
                        p.bevel(407, 337 + row * 21, 209, 21, true);
                        float progress = session.progress();
                        int bars = row == 0 ? (int) (progress * 20) : 0;
                        if (row == 1) p.fit(session.currentFile(), 410, 361, 200, BLACK);
                        if (row == 2)
                            p.fit(
                                    session.remote()
                                            ? I18n.get("screen.kuayue.card.no_capacity_limit")
                                            : "",
                                    410,
                                    382,
                                    200,
                                    BLACK);
                        for (int n = 0; n < bars; n++)
                            p.fill(410 + n * 10, 340 + row * 21, 8, 15, SELECT);
                    }
                });
        chromeButtons();
        String[] menus = {
            I18n.get("screen.kuayue.card.file_w"),
            I18n.get("screen.kuayue.card.view_x"),
            I18n.get("screen.kuayue.card.tools_y"),
            I18n.get("screen.kuayue.card.help_z")
        };
        for (int i = 0; i < menus.length; i++) {
            int index = i;
            button(
                    content,
                    "screen_menu_" + i,
                    menus[i],
                    7 + i * 76,
                    29,
                    74,
                    26,
                    false,
                    () -> {
                        if (index == 0) filePicker();
                        else unavailable(menus[index]);
                    });
        }
        OfficeIcon[] glyphs = {
            OfficeIcon.OPEN,
            OfficeIcon.WRITE,
            OfficeIcon.CARD_CHECK,
            OfficeIcon.SAVE_CARD,
            OfficeIcon.ERASE,
            OfficeIcon.EXIT,
            OfficeIcon.HELP
        };
        int[] positions = {14, 43, 104, 136, 163, 223, 251};
        Runnable[] actions = {
            this::filePicker,
            () -> run(session::beginFileWrite),
            () ->
                    message(
                            I18n.get("screen.kuayue.card.check_ic_card"),
                            I18n.get("screen.kuayue.card.card_contains")
                                    + session.cardFiles().size()
                                    + I18n.get("screen.kuayue.card.files")),
            () -> run(session::copyCardFilesToDisk),
            this::eraseCard,
            () -> navigate(Page.MAIN),
            () -> unavailable(I18n.get("screen.kuayue.card.help"))
        };
        for (int i = 0; i < positions.length; i++)
            glyphButton("screen_tool_" + i, glyphs[i], positions[i], 61, 27, 25, actions[i]);
        rowHit(false);
        rowHit(true);
        button(
                content,
                "select_all_card",
                I18n.get("screen.kuayue.card.select_all"),
                330,
                313,
                70,
                24,
                true,
                session::selectAllCard);
        button(
                content,
                "clear_card_selection",
                I18n.get("screen.kuayue.card.clear_selection"),
                404,
                313,
                100,
                24,
                true,
                session::clearCardSelection);
        button(
                content,
                "delete_selected_card",
                I18n.get("screen.kuayue.card.delete_selected"),
                508,
                313,
                106,
                24,
                true,
                () -> run(session::deleteSelectedCard));
        var port =
                button(
                        content,
                        "port",
                        "",
                        22,
                        356,
                        91,
                        24,
                        true,
                        () -> run(() -> session.port(session.port() % 4 + 1)));
        port.style(
                s ->
                        s.overlayTexture(
                                texture(
                                        p -> {
                                            p.text("COM" + session.port(), 3, 4, BLACK);
                                            p.triangle(76, 10, 2, BLACK);
                                        })));
        String[] readers = {
            I18n.get("screen.kuayue.card.serial_reader"),
            I18n.get("screen.kuayue.card.thinker_usb_reader"),
            I18n.get("screen.kuayue.card.zhuzhou_usb_reader"),
            I18n.get("screen.kuayue.card.zhuzhou_usb_2_0")
        };
        for (int i = 0; i < readers.length; i++) {
            int index = i;
            var radio =
                    button(
                            content,
                            "reader_" + i,
                            "",
                            145,
                            348 + i * 19,
                            146,
                            19,
                            false,
                            () -> run(() -> session.reader(index)));
            radio.style(
                    s ->
                            s.overlayTexture(
                                    texture(
                                            p -> {
                                                p.radio(3, 2, session.reader() == index);
                                                p.fit(readers[index], 18, 1, 126, BLACK);
                                            })));
        }
    }

    private void fileTable(IckglPaint p, boolean card) {
        int x = card ? 329 : 12, w = 286;
        var files = card ? session.cardFiles() : session.diskFiles();
        p.field(x, 117, w, 169);
        p.fill(x + 1, 118, w - 2, 21, FACE);
        int[] cols = card ? new int[] {104, 168, 202, 285} : new int[] {104, 173, 285};
        String[] headings =
                card
                        ? new String[] {
                            I18n.get("screen.kuayue.card.file_name"),
                            I18n.get("screen.kuayue.card.length"),
                            I18n.get("screen.kuayue.card.type"),
                            I18n.get("screen.kuayue.card.time")
                        }
                        : new String[] {
                            I18n.get("screen.kuayue.card.file_name"),
                            I18n.get("screen.kuayue.card.length"),
                            I18n.get("screen.kuayue.card.time")
                        };
        int previous = 0;
        for (int i = 0; i < cols.length; i++) {
            p.fit(headings[i], x + previous + 2, 121, cols[i] - previous - 2, BLACK);
            p.fill(x + cols[i], 118, 1, 20, SHADOW);
            previous = cols[i];
        }
        p.fill(
                x + 1,
                139
                        + 20
                                * Math.min(
                                        card ? selectedCard : selectedDisk,
                                        Math.max(0, files.size() - 1)),
                w - 2,
                20,
                SELECT);
        for (int i = 0; i < files.size() && i < 7; i++) {
            var file = files.get(i);
            int color = i == (card ? selectedCard : selectedDisk) ? (card ? BLACK : WHITE) : BLACK;
            p.fit(
                    (card && session.selectedCard(file.name()) ? "✓" : "") + file.name(),
                    x + 2,
                    141 + 20 * i,
                    cols[0] - 2,
                    color);
            p.fit("" + file.size(), x + cols[0] + 2, 141 + 20 * i, cols[1] - cols[0] - 2, color);
            if (card)
                p.fit(
                        I18n.get("screen.kuayue.card.file"),
                        x + cols[1] + 1,
                        141 + 20 * i,
                        33,
                        color);
            p.fit(
                    file.date(),
                    x + cols[card ? 2 : 1] + 2,
                    141 + 20 * i,
                    w - cols[card ? 2 : 1] - 3,
                    color);
        }
        p.field(x, 288, w, 23);
        int bytes = files.stream().mapToInt(IckglSession.ScreenFile::size).sum();
        String summary =
                card
                        ? I18n.get(
                                "screen.kuayue.card.file_summary",
                                files.size(),
                                bytes,
                                session.containerBytes())
                        : files.isEmpty()
                                ? ""
                                : I18n.get("screen.kuayue.card.disk_summary", files.size(), bytes);
        p.fit(summary, x + 1, 292, w - 2, BLACK);
    }

    private void rowHit(boolean card) {
        var hit = new UIElement();
        at(content, hit, card ? 329 : 12, 139, 286, 147);
        hit.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    var mouse = hit.getLocalMouse(e.x, e.y);
                    int row = (int) ((mouse.y - hit.getPositionY()) / 20);
                    var files = card ? session.cardFiles() : session.diskFiles();
                    if (row < files.size() && row >= 0) {
                        if (card) {
                            selectedCard = row;
                            session.toggleCard(files.get(row).name());
                        } else selectedDisk = row;
                    }
                    e.stopPropagation();
                });
    }

    // Notice windows and the original file-selection dialog are built below.
    private void notices() {
        buildNotices();
    }

    private void filePicker() {
        buildFilePicker();
    }

    private void chromeButtons() {
        OfficeIcon[] glyphs = {OfficeIcon.MINIMIZE, OfficeIcon.MAXIMIZE, OfficeIcon.CLOSE};
        int start = width - (page == Page.MAIN ? 59 : page == Page.SCREEN_CARD ? 88 : 72);
        int gap = page == Page.MAIN ? 19 : page == Page.SCREEN_CARD ? 29 : 23;
        int size = page == Page.MAIN ? 17 : page == Page.SCREEN_CARD ? 24 : 21;
        for (int i = 0; i < 3; i++) {
            int index = i;
            glyphButton(
                    "window_" + i,
                    glyphs[i],
                    start + i * gap + (page == Page.SCREEN_CARD && i == 2 ? 1 : 0),
                    page == Page.MAIN ? 5 : page == Page.SCREEN_CARD ? 4 : 6,
                    size,
                    size,
                    () -> {
                        if (index == 2) back();
                        else
                            unavailable(
                                    index == 0
                                            ? I18n.get("screen.kuayue.card.minimize")
                                            : I18n.get("screen.kuayue.card.maximize"));
                    });
        }
    }

    void glyphButton(String id, OfficeIcon glyph, int x, int y, int w, int h, Runnable action) {
        button(content, id, "", x, y, w, h, id.startsWith("window_"), action)
                .style(
                        s ->
                                s.overlayTexture(
                                        texture(p -> glyph.draw(p.g, (w - 16) / 2, (h - 16) / 2))));
    }

    UIElement button(
            UIElement parent,
            String id,
            String text,
            int x,
            int y,
            int w,
            int h,
            boolean border,
            Runnable action) {
        var control = new UIElement();
        control.setId(id);
        at(parent, control, x, y, w, h);
        control.setFocusable(true);
        boolean[] pressed = {false};
        paint(
                control,
                p -> {
                    if (border) {
                        p.fill(0, 0, w, h, BUTTON);
                        p.bevel(0, 0, w, h, pressed[0]);
                    }
                    p.center(
                            text,
                            pressed[0] ? 1 : 0,
                            (int) ((h - fontSize) / 2) + (pressed[0] ? 1 : 0),
                            w,
                            BLACK);
                });
        control.addEventListener(
                UIEvents.MOUSE_LEAVE,
                e -> {
                    pressed[0] = false;
                });
        control.addEventListener(
                UIEvents.MOUSE_DOWN,
                e -> {
                    if (e.button == 0) {
                        pressed[0] = true;
                        control.focus();
                    }
                    e.stopPropagation();
                });
        control.addEventListener(
                UIEvents.MOUSE_UP,
                e -> {
                    pressed[0] = false;
                    e.stopPropagation();
                });
        control.addEventListener(
                UIEvents.CLICK,
                e -> {
                    if (e.button == 0) action.run();
                    e.stopPropagation();
                });
        control.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (e.keyCode == GLFW.GLFW_KEY_ENTER || e.keyCode == GLFW.GLFW_KEY_SPACE) {
                        action.run();
                        e.stopPropagation();
                    }
                });
        return control;
    }

    TextField input(UIElement parent, String id, String value, int x, int y, int w, int h) {
        var field = new TextField();
        field.setId(id);
        at(parent, field, x, y, w, h);
        field.setValue(value, false);
        field.setTextValidator(s -> s.length() <= 120);
        field.layout(l -> l.paddingHorizontal(3).paddingVertical(2));
        field.textFieldStyle(
                s ->
                        s.placeholder(net.minecraft.network.chat.Component.empty())
                                .fontSize(fontSize)
                                .textColor(BLACK)
                                .textShadow(false)
                                .cursorColor(BLACK)
                                .focusOverlay(IGuiTexture.EMPTY));
        paint(field, p -> p.field(0, 0, w, h));
        return field;
    }

    void label(UIElement parent, String text, int x, int y, int w) {
        var label = new UIElement();
        at(parent, label, x, y, w, 18);
        label.setAllowHitTest(false);
        paint(label, p -> p.fit(text, 0, 0, w, BLACK));
    }

    void paint(UIElement element, Consumer<IckglPaint> painter) {
        element.style(s -> s.backgroundTexture(texture(painter)));
    }

    IGuiTexture texture(Consumer<IckglPaint> painter) {
        return (g, mx, my, x, y, w, h, tick) -> {
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            painter.accept(new IckglPaint(g, fontSize));
            g.pose().popPose();
        };
    }

    static void at(UIElement parent, UIElement child, int x, int y, int w, int h) {
        child.layout(l -> l.positionType(TaffyPosition.ABSOLUTE).left(x).top(y).width(w).height(h));
        parent.addChild(child);
    }

    static final class Clipped extends UIElement {
        @Override
        public void drawBackgroundTexture(GUIContext context) {
            context.graphics.flush();
            context.enableScissor(getPositionX(), getPositionY(), getSizeWidth(), getSizeHeight());
            try {
                super.drawBackgroundTexture(context);
                context.graphics.flush();
            } finally {
                context.disableScissor();
            }
        }
    }

    UIElement startModal(int w, int h) {
        desktop.getModularUI().clearFocus();
        modal.clearAllChildren();
        modalVisible = true;
        modal.setDisplay(true);
        content.setActive(false);
        modal.focus();
        var panel = new UIElement();
        at(modal, panel, (width - w) / 2, (height - h) / 2, w, h);
        return panel;
    }

    void dismissModal() {
        awaitingChart = false;
        modalVisible = false;
        modal.setDisplay(false);
        content.setActive(true);
        desktop.getModularUI().clearFocus();
    }

    void message(String title, String text) {
        var panel = startModal(380, 146);
        paint(
                panel,
                p -> {
                    p.title(title, 380, 146);
                    p.fit(text, 18, 55, 344, BLACK);
                });
        button(
                panel,
                "message_ok",
                I18n.get("screen.kuayue.card.ok"),
                144,
                100,
                92,
                28,
                true,
                this::dismissModal);
    }

    private void eraseCard() {
        var panel = startModal(380, 170);
        paint(
                panel,
                p -> {
                    p.title(I18n.get("screen.kuayue.card.erase_ic_card"), 380, 170);
                    p.text(
                            I18n.get("screen.kuayue.card.delete_every_file_on_the_card"),
                            25,
                            55,
                            BLACK);
                });
        button(
                        panel,
                        "erase_cancel",
                        I18n.get("screen.kuayue.card.cancel"),
                        140,
                        115,
                        100,
                        28,
                        true,
                        this::dismissModal)
                .focus();
        button(
                panel,
                "erase_confirm",
                I18n.get("screen.kuayue.card.ok"),
                255,
                115,
                100,
                28,
                true,
                () -> {
                    run(session::eraseFiles);
                    dismissModal();
                });
    }

    void unavailable(String title) {
        message(
                title,
                I18n.get(
                        "screen.kuayue.card.the_original_interface_for_this_window_is_unavailable"));
    }

    void run(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException error) {
            message(
                    I18n.get("screen.kuayue.card.notice"),
                    cn.kycraft.kuayue.driving.data.LkjWorkspace.failureText(error).getString());
        }
    }

    void presentation(net.minecraft.nbt.CompoundTag view, boolean restore) {
        if (!restore) {
            var selected = new net.minecraft.nbt.ListTag();
            var files = session.cardFiles();
            for (var f : files) if (session.selectedCard(f.name()))
                selected.add(net.minecraft.nbt.StringTag.valueOf(f.name()));
            view.put("files", selected);
            view.putString("card", selectedCard < files.size() ? files.get(selectedCard).name() : "");
            var disk = session.diskFiles();
            view.putString("disk", selectedDisk < disk.size() ? disk.get(selectedDisk).name() : "");
        } else {
            var selected = new java.util.HashSet<String>();
            for (var f : view.getList("files", net.minecraft.nbt.Tag.TAG_STRING)) selected.add(f.getAsString());
            session.clearCardSelection();
            for (int i = 0; i < session.cardFiles().size(); i++) {
                String name = session.cardFiles().get(i).name();
                if (selected.contains(name)) session.toggleCard(name);
                if (name.equals(view.getString("card"))) selectedCard = i;
            }
            for (int i = 0; i < session.diskFiles().size(); i++)
                if (view.getString("disk").equals(session.diskFiles().get(i).name())) selectedDisk = i;
        }
        if (form != null) form.presentation(view, restore);
        if (grid != null) grid.presentation(view, restore);
    }

    void tick() {
        if (session.sheetsResult != null) {
            var result = session.sheetsResult;
            session.sheetsResult = null;
            String selected = result.getFirst();
            var sheets = result.subList(1, result.size());
            if (sheets.isEmpty()) message("测绘图", "请先用扫描与打印将测绘图存入电脑。");
            else if (pickingRange && sheets.contains(selected)) session.listPaths("");
            else
                choose(
                        "选择测绘图",
                        sheets.stream()
                                .map(
                                        f ->
                                                (f.equals(selected) ? "●  " : "    ")
                                                        + f.substring(f.lastIndexOf('/') + 1))
                                .toList(),
                        i -> session.listPaths(sheets.get(i)),
                        0);
        }
        if (session.pathResult != null) {
            var options = session.pathResult;
            session.pathResult = null;
            if (pickingRange && page == Page.NOTICES) {
                if (options.size() == 1) loadPath(options.getFirst());
                else
                    choose(
                            "测绘图 — 选择走向",
                            options.stream().map(IckglSession.RouteOption::label).toList(),
                            i -> loadPath(options.get(i)),
                            0);
            }
        }
        if (session.folderResult != null) {
            var folders = session.folderResult;
            session.folderResult = null;
            if (folders.isEmpty()) message("系统设置", "本机没有完整的 2KDATA，请先用 DMKF2000 编译。");
            else
                choose(
                        "系统设置 — 选择 2KDATA 编译输出目录",
                        folders.stream()
                                .map(s -> (s.equals(session.directory()) ? "●  " : "    ") + s)
                                .toList(),
                        i -> session.selectDirectory(folders.get(i)),
                        0);
        }
        if (session.chartResult != null) {
            var chart = session.chartResult;
            session.chartResult = null;
            if (page == Page.NOTICES && awaitingChart && modalVisible) {
                awaitingChart = false;
                new NoticeChart(this, chart, rangeRow).open();
            }
        }
        if (session.remote() && seen != session.change) {
            seen = session.change;
            inspected = session.checked != null;
            inspectedNotices = session.cardNotices();
            if (grid != null) {
                grid.cancelEdit();
                grid.move(-100000);
            }
        }
        if (session.remote() && session.takeResult())
            message(I18n.get("screen.kuayue.card.file_transfer_result"), session.result());
        if (session.tickWrite())
            message(
                    page == Page.SCREEN_CARD
                            ? I18n.get("screen.kuayue.card.save_to_ic_card")
                            : I18n.get("screen.kuayue.card.write_card"),
                    I18n.get("screen.kuayue.card.card_written_successfully"));
    }

    void cancel() {
        session.cancelWrite();
    }

    void navigate(Page target) {
        if (session.busy()) {
            message(
                    I18n.get("screen.kuayue.card.notice"),
                    I18n.get(
                            "screen.kuayue.card.writing_to_card_wait_for_completion_or_press_esc_to_cancel"));
            return;
        }
        if (grid != null && !grid.commit()) return;
        if (form != null) form.remember();
        if (target == Page.NOTICES) session.listNoticeFiles();
        if (target == Page.DUTY && session.stops.isEmpty() && session.hasCompiledFiles())
            session.catalog(session.directory());
        Minecraft.getInstance().tell(() -> navigation.accept(target));
    }

    void escape() {
        if (modalVisible) {
            dismissModal();
            return;
        }
        if (grid != null && grid.cancelEdit()) return;
        if (session.busy()) {
            session.cancelWrite();
            message(
                    I18n.get("screen.kuayue.card.write_card"),
                    I18n.get("screen.kuayue.card.transfer_cancelled_completed_files_are_retained"));
            return;
        }
        back();
    }

    void back() {
        if (page == Page.MAIN) close();
        else navigate(page == Page.CARD_INFO ? Page.NOTICES : Page.MAIN);
    }

    void close() {
        Minecraft.getInstance().screen.onClose();
    }

    double screenX(double x) {
        return offsetX + scale * x;
    }

    double screenY(double y) {
        return offsetY + scale * y;
    }

    void afterInput(Runnable task) {
        Minecraft.getInstance().tell(task);
    }

    boolean shiftDown() {
        return net.minecraft.client.gui.screens.Screen.hasShiftDown();
    }

    boolean modalVisible() {
        return modalVisible;
    }

    List<IckglNotice> readback() {
        return inspectedNotices;
    }

    private void buildNotices() {
        boolean card = page == Page.CARD_INFO || page == Page.DUTY;
        paint(
                content,
                p -> {
                    p.title(
                            session.remote()
                                    ? (page == Page.DUTY ? "出勤信息" : "行车安全揭示输入")
                                            + "－－"
                                            + session.noticeFile
                                    : I18n.get(
                                            "screen.kuayue.card.operating_safety_notice_input_mileage_chain_speed_restriction_te"),
                            width,
                            height,
                            30);
                    p.bevel(3, 697, width - 6, 26, true);
                    p.fit(
                            I18n.get(
                                    "screen.kuayue.card.direction_1_down_2_up_3_both_train_type_0_passenger_freight_1_pa"),
                            9,
                            705,
                            837,
                            BLACK);
                    p.fill(854, 699, 1, 22, SHADOW);
                    p.fit(
                            page == Page.CARD_INFO
                                    ? inspected
                                            ? I18n.get("screen.kuayue.card.card_contains_64")
                                                    + inspectedNotices.size()
                                                    + I18n.get("screen.kuayue.card.notices")
                                            : I18n.get(
                                                    "screen.kuayue.card.read_the_card_to_inspect_it")
                                    : I18n.get("screen.kuayue.card.total")
                                            + session.notices().size()
                                            + I18n.get("screen.kuayue.card.notices"),
                            861,
                            705,
                            260,
                            BLACK);
                    if (session.busy()) {
                        p.fill(855, 699, 273, 23, FACE);
                        p.fill(858, 701, (int) (267 * session.progress()), 18, SELECT);
                        p.center(I18n.get("screen.kuayue.card.writing_card"), 860, 704, 260, BLACK);
                    }
                });
        chromeButtons();
        String[] tabs = {
            I18n.get("screen.kuayue.card.temporary_speed_restriction"),
            I18n.get("screen.kuayue.card.advisory_notice"),
            I18n.get("screen.kuayue.card.halt_notice"),
            I18n.get("screen.kuayue.card.notice_categories"),
            I18n.get("screen.kuayue.card.card_information"),
            I18n.get("screen.kuayue.card.query")
        };
        int[] tx = {7, 107, 194, 280, 383, 486};
        int[] tw = {100, 87, 86, 103, 103, 60};
        for (int i = 0; i < tabs.length; i++) {
            int index = i;
            boolean selected =
                    page == Page.CARD_INFO && index == 4
                            || page == Page.NOTICES && index == session.kind.ordinal();
            button(
                    content,
                    "notice_tab_" + i,
                    tabs[i],
                    tx[i],
                    selected ? 71 : 74,
                    tw[i],
                    selected ? 25 : 22,
                    true,
                    () -> {
                        if (index <= 2) {
                            if (!grid.commit()) return;
                            session.kind = IckglNotice.Kind.values()[index];
                            navigate(Page.NOTICES);
                        } else if (index == 4) {
                            if (page != Page.CARD_INFO) navigate(Page.CARD_INFO);
                        } else if (index == 5 && session.remote()) {
                            if (grid.commit()) queryNotices();
                        } else unavailable(tabs[index]);
                    });
        }
        grid =
                new NoticeGrid(
                        this,
                        card ? 22 : 9,
                        card ? 284 : 98,
                        card ? 1052 : 1117,
                        card ? 277 : 596,
                        card,
                        () ->
                                page == Page.CARD_INFO
                                        ? inspectedNotices
                                        : page == Page.DUTY
                                                ? session.notices()
                                                : session.editorRows());
        if (card) cardInformation();
        grid.build();
        navigationButtons(card);
        if (!card && session.remote()) {
            button(content, "notice_chart", "", 876, 72, 122, 24, true, this::pickRange)
                    .style(
                            s ->
                                    s.overlayTexture(
                                            texture(
                                                    p -> {
                                                        OfficeIcon.PROFILE.draw(p.g, 6, 4);
                                                        p.center("图上选点…", 25, 5, 91, BLACK);
                                                    })));
            button(
                    content,
                    "notice_survey",
                    "选择测绘图…",
                    1004,
                    72,
                    114,
                    24,
                    true,
                    () -> {
                        if (grid.commit()) selectSurvey();
                    });
            if (session.kind != IckglNotice.Kind.LIMIT)
                button(
                        content,
                        "notice_text",
                        "揭示内容…",
                        764,
                        74,
                        94,
                        22,
                        true,
                        () -> {
                            if (grid.commit() && !session.editorRows().isEmpty())
                                noticeText(session.sourceRow(grid.selected()));
                        });
        }
    }

    private void navigationButtons(boolean card) {
        int[] navX = card ? new int[] {44, 134, 224, 314} : new int[] {21, 57, 93, 129};
        OfficeIcon[] navigation = {
            OfficeIcon.NAV_FIRST, OfficeIcon.NAV_PREVIOUS, OfficeIcon.NAV_NEXT, OfficeIcon.NAV_LAST
        };
        for (int i = 0; i < 4; i++) {
            int direction = i;
            glyphButton(
                    "notice_nav_" + i,
                    navigation[i],
                    navX[i],
                    39,
                    25,
                    24,
                    () ->
                            grid.move(
                                    direction == 0
                                            ? -100000
                                            : direction == 3 ? 100000 : direction == 1 ? -1 : 1));
        }
        if (!card) {
            glyphButton(
                    "notice_add",
                    OfficeIcon.NAV_ADD,
                    165,
                    39,
                    25,
                    24,
                    () -> {
                        if (grid.commit())
                            run(
                                    () -> {
                                        session.addNotice();
                                        grid.move(100000);
                                    });
                    });
            glyphButton(
                    "notice_delete",
                    OfficeIcon.NAV_DELETE,
                    201,
                    39,
                    25,
                    24,
                    () -> {
                        if (grid.commit() && !session.editorRows().isEmpty())
                            run(
                                    () -> {
                                        session.deleteNotice(session.sourceRow(grid.selected()));
                                        grid.move(0);
                                    });
                    });
            glyphButton("notice_edit", OfficeIcon.NAV_EDIT, 237, 39, 25, 24, grid::editSelected);
            glyphButton("notice_commit", OfficeIcon.NAV_COMMIT, 273, 39, 25, 24, grid::commit);
            glyphButton("notice_cancel", OfficeIcon.NAV_CANCEL, 309, 39, 25, 24, grid::cancelEdit);
            glyphButton(
                    "notice_refresh",
                    OfficeIcon.NAV_REFRESH,
                    345,
                    39,
                    25,
                    24,
                    () -> {
                        if (grid.commit())
                            run(
                                    () -> {
                                        session.loadNotices();
                                        grid.move(-100000);
                                    });
                    });
        }
        OfficeIcon[] glyphs = {
            OfficeIcon.READ_NOTICE,
            OfficeIcon.SAVE_NOTICE,
            OfficeIcon.WRITE_NOTICE,
            OfficeIcon.PRINT,
            OfficeIcon.EXIT
        };
        String[] names = {
            I18n.get("screen.kuayue.card.read_file"),
            I18n.get("screen.kuayue.card.write_file"),
            I18n.get("screen.kuayue.card.write_card"),
            "",
            ""
        };
        int[] xs = {400, 478, 574, 651, 709};
        int[] widths = {76, 84, 72, 42, 42};
        for (int i = 0; i < xs.length; i++) {
            int index = i;
            var control =
                    button(
                            content,
                            "notice_tool_" + i,
                            "",
                            xs[i],
                            38,
                            widths[i],
                            28,
                            false,
                            () -> {
                                if (index == 4) {
                                    navigate(Page.MAIN);
                                    return;
                                }
                                if (page == Page.DUTY && index == 2) {
                                    form.write();
                                    return;
                                }
                                if (page == Page.DUTY && index == 0) {
                                    noticeFile(false, false);
                                    return;
                                }
                                if (card && index < 3) return;
                                if (!grid.commit()) return;
                                if (session.remote() && index < 2) {
                                    noticeFile(index == 1, false);
                                    return;
                                }
                                if (session.remote() && index == 2) {
                                    navigate(Page.DUTY);
                                    return;
                                }
                                switch (index) {
                                    case 0 ->
                                            run(
                                                    () -> {
                                                        session.loadNotices();
                                                        grid.move(-100000);
                                                    });
                                    case 1 ->
                                            run(
                                                    () -> {
                                                        session.saveNotices();
                                                        message(
                                                                I18n.get(
                                                                        "screen.kuayue.card.write_file"),
                                                                I18n.get(
                                                                        "screen.kuayue.card.notice_file_saved"));
                                                    });
                                    case 2 -> run(session::beginNoticeWrite);
                                    case 3 -> unavailable(I18n.get("screen.kuayue.card.print"));
                                    default -> {}
                                }
                            });
            control.style(
                    s ->
                            s.overlayTexture(
                                    texture(
                                            p -> {
                                                glyphs[index].draw(
                                                        p.g,
                                                        (index > 2 ? (widths[index] - 16) / 2 : 3),
                                                        6);
                                                p.fit(
                                                        names[index],
                                                        23,
                                                        5,
                                                        widths[index] - 24,
                                                        (page == Page.CARD_INFO && index < 3
                                                                        || page == Page.DUTY
                                                                                && index == 1)
                                                                ? SHADOW
                                                                : BLACK);
                                            })));
        }
        var check = new UIElement();
        at(content, check, 771, 43, 13, 13);
        check.setAllowHitTest(false);
        paint(check, p -> OfficeIcon.CHECKBOX.draw(p.g, -1, -1));
        label(
                content,
                I18n.get("screen.kuayue.card.edit_status_for_advisory_and_halt_notices"),
                787,
                44,
                320);
    }

    private void spinner(IckglPaint p, int x, int y) {
        p.fill(x, y, 15, 19, BUTTON);
        p.bevel(x, y, 15, 10, false);
        p.bevel(x, y + 10, 15, 9, false);
        for (int i = 0; i < 4; i++) p.fill(x + 7 - i, y + 3 + i, 2 * i + 1, 1, BLACK);
        p.triangle(x + 4, y + 13, 2, BLACK);
    }

    private void cardInformation() {
        var fields = new UIElement();
        at(content, fields, 9, 106, 1098, 455);
        fields.setAllowHitTest(false);
        paint(
                fields,
                p -> {
                    var d = page == Page.DUTY ? session.duty : session.checked;
                    boolean freight = form != null ? form.freight() : d == null || d.freight();
                    boolean helper = form != null ? form.helper() : d != null && d.helper();
                    p.group(I18n.get("screen.kuayue.card.duty_assignment"), 7, 0, 112, 79);
                    p.radio(17, 24, true);
                    p.text(I18n.get("screen.kuayue.card.train_crew_duty"), 32, 23, BLACK);
                    p.radio(17, 54, false);
                    p.text(I18n.get("screen.kuayue.card.supervisory_ride"), 32, 53, BLACK);
                    p.group("", 127, 0, 81, 79);
                    p.text(I18n.get("screen.kuayue.card.cardholder"), 142, 24, BLACK);
                    p.field(145, 47, 47, 22);
                    p.fit(d == null ? "0" : d.driver(), 148, 51, 41, BLACK);
                    p.group("", 216, 0, 176, 79);
                    p.text(I18n.get("screen.kuayue.card.driver"), 223, 24, BLACK);
                    p.text(I18n.get("screen.kuayue.card.assistant_driver"), 223, 53, BLACK);
                    p.field(280, 18, 104, 23);
                    p.field(280, 48, 104, 23);
                    p.fit(d == null ? "0" : d.driver(), 283, 22, 50, BLACK);
                    p.fit(d == null ? "0" : d.assistant(), 283, 52, 50, BLACK);
                    p.group("", 400, 0, 129, 79);
                    p.text(I18n.get("screen.kuayue.card.journey_number"), 406, 24, BLACK);
                    p.text(I18n.get("screen.kuayue.card.station_code"), 406, 53, BLACK);
                    p.field(464, 18, 56, 23);
                    p.field(464, 48, 56, 23);
                    p.fit(d == null ? "0" : "" + d.section(), 465, 22, 39, BLACK);
                    p.fit(d == null ? "0" : "" + d.station(), 465, 52, 39, BLACK);
                    if (page == Page.CARD_INFO) {
                        spinner(p, 503, 20);
                        spinner(p, 503, 50);
                    }
                    p.group("", 537, 0, 360, 79);
                    p.text(I18n.get("screen.kuayue.card.train_prefix"), 544, 24, BLACK);
                    p.field(592, 18, 65, 23);
                    if (d != null) {
                        p.text(d.train().replaceAll("[0-9]", ""), 595, 22, BLACK);
                        if (page == Page.CARD_INFO)
                            p.text(
                                    d.direction()
                                                    == cn.kycraft.kuayue.driving.data.LkjData
                                                            .LineDirection.DOWN
                                            ? "下行"
                                            : "上行",
                                    930,
                                    23,
                                    BLACK);
                    }
                    p.text(I18n.get("screen.kuayue.card.train_number"), 671, 24, BLACK);
                    p.field(729, 18, 56, 23);
                    p.fit(d == null ? "0" : d.train().replaceAll("[A-Z]", ""), 732, 22, 50, BLACK);
                    p.text(I18n.get("screen.kuayue.card.equivalent_length"), 790, 24, BLACK);
                    p.field(833, 18, 57, 23);
                    p.fit(d == null ? "0" : DutyForm.displayLength(d.length()), 836, 22, 50, BLACK);
                    p.text(I18n.get("screen.kuayue.card.total_weight"), 544, 53, BLACK);
                    p.field(584, 48, 72, 23);
                    p.fit(d == null ? "0" : d.weight(), 587, 52, 50, BLACK);
                    p.text(I18n.get("screen.kuayue.card.total_92"), 671, 53, BLACK);
                    p.field(729, 48, 56, 23);
                    p.fit(d == null ? "0" : d.cars(), 732, 52, 50, BLACK);
                    p.group(I18n.get("screen.kuayue.card.lead_helper"), 0, 91, 200, 44);
                    p.radio(10, 114, !helper);
                    p.text(I18n.get("screen.kuayue.card.lead"), 26, 112, BLACK);
                    p.radio(103, 114, helper);
                    p.text(I18n.get("screen.kuayue.card.helper"), 119, 112, BLACK);
                    p.group(I18n.get("screen.kuayue.card.passenger_freight"), 208, 91, 216, 44);
                    p.radio(219, 114, freight);
                    p.text(I18n.get("screen.kuayue.card.freight"), 235, 112, BLACK);
                    p.radio(324, 114, !freight);
                    p.text(I18n.get("screen.kuayue.card.passenger"), 340, 112, BLACK);
                    p.group(I18n.get("screen.kuayue.card.operating_notices"), 10, 157, 1057, 298);
                });
        if (page == Page.DUTY) {
            form = new DutyForm(this);
            return;
        }
        var read =
                button(
                        content,
                        "read_card",
                        "",
                        440,
                        209,
                        98,
                        29,
                        true,
                        () -> {
                            if (session.remote()) {
                                session.inspect();
                                return;
                            }
                            inspectedNotices = List.copyOf(session.cardNotices());
                            inspected = true;
                            grid.move(-100000);
                        });
        read.style(
                s ->
                        s.overlayTexture(
                                texture(
                                        p -> {
                                            OfficeIcon.READBACK.draw(p.g, 5, 3);
                                            p.fit(
                                                    I18n.get(
                                                            "screen.kuayue.card.read_and_inspect_card"),
                                                    27,
                                                    7,
                                                    70,
                                                    BLACK);
                                        })));
        var save =
                button(
                        content,
                        "save_card_notices",
                        "",
                        545,
                        209,
                        154,
                        29,
                        true,
                        () -> {
                            if (!inspected)
                                message(
                                        I18n.get("screen.kuayue.card.notice"),
                                        I18n.get(
                                                "screen.kuayue.card.read_and_inspect_the_card_first"));
                            else if (session.remote()) noticeFile(true, true);
                            else
                                run(
                                        () -> {
                                            session.saveCardNotices(inspectedNotices);
                                            message(
                                                    I18n.get("screen.kuayue.card.write_file"),
                                                    I18n.get(
                                                            "screen.kuayue.card.card_notice_file_saved"));
                                        });
                        });
        save.style(
                s ->
                        s.overlayTexture(
                                texture(
                                        p -> {
                                            OfficeIcon.SAVE_CARD.draw(p.g, 6, 3);
                                            p.fit(
                                                    I18n.get(
                                                            "screen.kuayue.card.export_card_notices"),
                                                    27,
                                                    7,
                                                    126,
                                                    BLACK);
                                        })));
    }

    private void queryNotices() {
        var rows =
                page == Page.CARD_INFO
                        ? inspectedNotices
                        : page == Page.DUTY ? session.notices() : session.editorRows();
        choose(
                "查询",
                rows.stream()
                        .map(
                                n ->
                                        n.command()
                                                + "    "
                                                + n.kind().label
                                                + "    "
                                                + n.direction().label
                                                + "    "
                                                + n.start().display()
                                                + "—"
                                                + n.end().display()
                                                + "  "
                                                + n.text())
                        .toList(),
                i -> grid.move(i - grid.selected()),
                0);
    }

    private boolean awaitingChart;
    private int rangeRow;

    private boolean pickingRange;

    private void settings() {
        choose(
                "系统设置",
                List.of("揭示编辑 — 选择测绘图…", "出勤及屏显写卡 — 选择 2KDATA 目录…"),
                i -> {
                    if (i == 0) selectSurvey();
                    else dataFolder();
                },
                0);
    }

    private void selectSurvey() {
        pickingRange = false;
        session.listSheets();
    }

    private void pickRange() {
        if (!grid.commit()) return;
        rangeRow = session.editorRows().isEmpty() ? -1 : session.sourceRow(grid.selected());
        pickingRange = true;
        session.listSheets();
    }

    private void loadPath(IckglSession.RouteOption path) {
        var panel = startModal(320, 84);
        paint(
                panel,
                p -> {
                    p.title("测绘图", 320, 84);
                    p.text("正在读取测绘图…", 16, 45, BLACK);
                });
        awaitingChart = true;
        session.loadChart(path);
    }

    void dataFolder() {
        session.listFolders();
    }

    private void prompt(String title, String label, String initial, Consumer<String> apply) {
        var panel = startModal(480, 154);
        paint(panel, p -> p.title(title, 480, 154));
        label(panel, label, 18, 54, 110);
        var input = input(panel, "notice_value", initial, 126, 49, 334, 25);
        button(
                panel,
                "notice_accept",
                "确定",
                258,
                104,
                94,
                28,
                true,
                () -> {
                    String value = input.getRawText().strip();
                    dismissModal();
                    run(() -> apply.accept(value));
                });
        button(panel, "notice_cancel_prompt", "取消", 364, 104, 94, 28, true, this::dismissModal);
        input.focus();
    }

    void noticeFile(boolean save, boolean export) {
        if (!save && !session.noticeFiles.isEmpty()) {
            choose(
                    "读文件",
                    session.noticeFiles,
                    i -> {
                        session.noticeFile = session.noticeFiles.get(i);
                        session.loadNotices();
                    },
                    0);
            return;
        }
        prompt(
                save ? "写文件" : "读文件",
                "揭示文件名",
                session.noticeFile,
                name -> {
                    if (name.isBlank()) throw new IllegalArgumentException("请输入文件名");
                    session.noticeFile = name.endsWith(".nbt") ? name : name + ".nbt";
                    if (export) session.saveCardNotices(inspectedNotices);
                    else if (save) session.saveNotices();
                    else session.loadNotices();
                });
    }

    void noticeText(int index) {
        var n = session.notices().get(index);
        if (n.kind() == IckglNotice.Kind.LIMIT) return;
        prompt(n.kind().label, "揭示内容", n.text(), text -> session.edit(index, 19, text));
    }

    void choose(
            String title, List<String> items, java.util.function.IntConsumer select, int offset) {
        if (items.isEmpty()) {
            message(title, "没有记录");
            return;
        }
        int end = Math.min(offset + 10, items.size());
        int h = (end - offset) * 26 + 104;
        var panel = startModal(480, h);
        paint(
                panel,
                p -> {
                    p.title(title, 480, h);
                    p.field(15, 36, 450, h - 98);
                });
        for (int i = offset; i < end; i++) {
            int index = i;
            button(
                            panel,
                            "pick_" + index,
                            "",
                            18,
                            39 + (i - offset) * 26,
                            444,
                            26,
                            false,
                            () -> {
                                dismissModal();
                                run(() -> select.accept(index));
                            })
                    .style(
                            s ->
                                    s.overlayTexture(
                                            texture(
                                                    p ->
                                                            p.fit(
                                                                    items.get(index),
                                                                    6,
                                                                    5,
                                                                    430,
                                                                    BLACK))));
        }
        if (offset > 0)
            button(
                    panel,
                    "pick_previous",
                    "上页",
                    16,
                    h - 44,
                    80,
                    27,
                    true,
                    () -> choose(title, items, select, offset - 10));
        if (end < items.size())
            button(
                    panel,
                    "pick_next",
                    "下页",
                    106,
                    h - 44,
                    80,
                    27,
                    true,
                    () -> choose(title, items, select, end));
        button(panel, "pick_close", "取消", 370, h - 44, 94, 27, true, this::dismissModal);
    }

    private void buildFilePicker() {
        if (session.busy()) {
            message(
                    I18n.get("screen.kuayue.card.open"),
                    I18n.get("screen.kuayue.card.writing_to_card_wait_for_completion"));
            return;
        }
        var panel = startModal(600, 352);
        var selected = new java.util.LinkedHashSet<>(session.availableFiles());
        paint(
                panel,
                p -> {
                    p.title(I18n.get("screen.kuayue.card.open"), 600, 352);
                    p.text(I18n.get("screen.kuayue.card.file_name_n"), 12, 44, BLACK);
                    p.text(I18n.get("screen.kuayue.card.folder_f"), 250, 44, BLACK);
                    p.fit(session.directory(), 250, 69, 224, BLACK);
                    p.field(12, 105, 205, 147);
                    p.field(250, 105, 220, 147);
                    for (int i = 0; i < session.availableFiles().size(); i++) {
                        var file = session.availableFiles().get(i);
                        if (selected.contains(file)) p.fill(14, 108 + i * 20, 201, 20, SELECT);
                        p.text(
                                file.name(),
                                16,
                                110 + i * 20,
                                selected.contains(file) ? WHITE : BLACK);
                    }
                    for (int i = 0; i < 3; i++) {
                        OfficeIcon.OPEN.draw(p.g, 257 + i * 7, 111 + i * 25);
                        p.text(
                                i == 0
                                        ? I18n.get("screen.kuayue.card.work_disk")
                                        : i == 1
                                                ? I18n.get(
                                                        "screen.kuayue.card.relative_path_on_the_work_disk")
                                                : session.directory(),
                                284 + i * 7,
                                115 + i * 25,
                                BLACK);
                    }
                    p.text(I18n.get("screen.kuayue.card.file_type_t"), 12, 268, BLACK);
                    p.text(I18n.get("screen.kuayue.card.drive_d"), 250, 268, BLACK);
                    p.field(12, 295, 205, 27);
                    p.text("*.*", 18, 301, BLACK);
                    p.triangle(200, 307, 2, BLACK);
                    p.field(250, 295, 220, 27);
                    p.text(I18n.get("screen.kuayue.card.current_work_disk"), 259, 301, BLACK);
                    p.triangle(451, 307, 2, BLACK);
                });
        var filename =
                input(
                        panel,
                        "file_names",
                        session.availableFiles().stream()
                                .map(IckglSession.ScreenFile::name)
                                .collect(java.util.stream.Collectors.joining(" ")),
                        12,
                        68,
                        205,
                        27);
        for (int i = 0; i < session.availableFiles().size(); i++) {
            var file = session.availableFiles().get(i);
            button(
                    panel,
                    "file_choice_" + i,
                    "",
                    14,
                    108 + i * 20,
                    201,
                    20,
                    false,
                    () -> {
                        if (!selected.remove(file)) selected.add(file);
                        filename.setValue(
                                selected.stream()
                                        .map(IckglSession.ScreenFile::name)
                                        .collect(java.util.stream.Collectors.joining(" ")),
                                false);
                    });
        }
        Runnable accept =
                () -> {
                    try {
                        var chosen = new ArrayList<IckglSession.ScreenFile>();
                        if (filename.getRawText().isBlank()) {
                            session.selectFiles(List.of());
                            dismissModal();
                            return;
                        }
                        for (String name : filename.getRawText().strip().split("\\s+")) {
                            var file =
                                    session.availableFiles().stream()
                                            .filter(f -> f.name().equalsIgnoreCase(name))
                                            .findFirst()
                                            .orElseThrow(
                                                    () ->
                                                            new IllegalArgumentException(
                                                                    I18n.get(
                                                                                    "screen.kuayue.card.file_not_found")
                                                                            + name));
                            if (!chosen.contains(file)) chosen.add(file);
                        }
                        session.selectFiles(chosen);
                        selectedDisk = 0;
                        dismissModal();
                    } catch (IllegalArgumentException error) {
                        // Keep the filename and selection intact so the user can correct it.
                        filename.textFieldStyle(s -> s.textColor(0xffc00000));
                    }
                };
        filename.addEventListener(
                UIEvents.KEY_DOWN,
                e -> {
                    if (e.keyCode == GLFW.GLFW_KEY_ENTER) {
                        accept.run();
                        e.stopPropagation();
                    }
                });
        button(
                panel,
                "files_select_all",
                I18n.get("screen.kuayue.card.select_all_114"),
                486,
                172,
                103,
                30,
                true,
                () -> {
                    selected.clear();
                    selected.addAll(session.availableFiles());
                    filename.setValue(
                            selected.stream()
                                    .map(IckglSession.ScreenFile::name)
                                    .collect(java.util.stream.Collectors.joining(" ")),
                            false);
                });
        button(
                panel,
                "files_clear_selection",
                I18n.get("screen.kuayue.card.clear_selection"),
                486,
                213,
                103,
                30,
                true,
                () -> {
                    selected.clear();
                    filename.setValue("", false);
                });
        button(
                panel,
                "files_delete",
                I18n.get("screen.kuayue.card.delete_selected"),
                486,
                254,
                103,
                30,
                true,
                () -> {
                    var names = List.copyOf(selected);
                    var confirmation = startModal(420, 180);
                    paint(
                            confirmation,
                            p -> {
                                p.title(
                                        I18n.get("screen.kuayue.card.delete_work_disk_files"),
                                        420,
                                        180);
                                p.text(
                                        I18n.get("screen.kuayue.card.delete_the_selected")
                                                + names.size()
                                                + I18n.get("screen.kuayue.card.work_disk_files"),
                                        20,
                                        55,
                                        BLACK);
                            });
                    button(
                                    confirmation,
                                    "delete_disk_cancel",
                                    I18n.get("screen.kuayue.card.cancel"),
                                    175,
                                    125,
                                    100,
                                    28,
                                    true,
                                    this::dismissModal)
                            .focus();
                    button(
                            confirmation,
                            "delete_disk_confirm",
                            I18n.get("screen.kuayue.card.ok"),
                            290,
                            125,
                            100,
                            28,
                            true,
                            () -> {
                                session.deleteDiskFiles(names);
                                dismissModal();
                            });
                });
        button(
                panel,
                "file_open",
                I18n.get("screen.kuayue.card.ok"),
                486,
                44,
                103,
                30,
                true,
                accept);
        button(
                panel,
                "file_cancel",
                I18n.get("screen.kuayue.card.cancel"),
                486,
                84,
                103,
                30,
                true,
                this::dismissModal);
        button(
                panel,
                "file_network",
                I18n.get("screen.kuayue.card.select_directory"),
                486,
                128,
                103,
                30,
                true,
                () -> {
                    var folder = startModal(600, 190);
                    paint(
                            folder,
                            p -> {
                                p.title(
                                        I18n.get("screen.kuayue.card.work_disk_directory"),
                                        600,
                                        190);
                                p.text(
                                        I18n.get(
                                                "screen.kuayue.card.enter_a_relative_path_on_the_work_disk"),
                                        20,
                                        48,
                                        BLACK);
                            });
                    var path =
                            input(folder, "disk_directory", session.directory(), 20, 76, 560, 28);
                    button(
                            folder,
                            "directory_apply",
                            I18n.get("screen.kuayue.card.read_directory"),
                            350,
                            133,
                            110,
                            30,
                            true,
                            () -> {
                                session.directory(path.getValue());
                                dismissModal();
                            });
                    button(
                            folder,
                            "directory_cancel",
                            I18n.get("screen.kuayue.card.cancel"),
                            475,
                            133,
                            105,
                            30,
                            true,
                            this::dismissModal);
                });
    }
}
