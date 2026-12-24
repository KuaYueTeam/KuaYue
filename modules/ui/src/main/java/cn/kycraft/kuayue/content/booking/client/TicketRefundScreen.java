package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.client.BookingLedger.Refund;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Issued;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.math.Size;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** The refund window shares the sales demo's client-side ticket ledger. */
final class TicketRefundScreen extends ModularUIScreen implements KuaYueOsSession.Window {
    private static final int W = 480;
    private static final int H = 360;
    private static final int TABLE_X = 294;
    private static final int TABLE_Y = 42;
    private static final int TABLE_W = 174;
    private static final int ROW_H = 17;
    private static final int VISIBLE_ROWS = 10;
    private static final List<String> REASONS = List.of("正常", "误售");
    private static final List<String> QUOTAS = List.of("公用", "预留", "专用", "联程", "往返");
    private static final String[] MANUAL_LABELS = {"票号", "乘车日期", "车次", "发站", "到站", "原票价"};
    private static final String[] HEADINGS = {"序号", "原票价", "手续费", "净退款"};
    private static final int[] EDGES = {0, 29, 76, 125, TABLE_W};
    private static final String[] MENU_LABELS = {"退票理由[R]", "用途[U]", "手工退票[M]", "纠错[E]", "报告[B]", "退出"};
    private static final int[] MENU_EDGES = {10, 89, 148, 224, 278, 333, 374};

    private enum Mode { INPUT, MANUAL, CORRECTION, REPORT }
    private enum Prompt { NONE, REFUND, UNDO, INFO }

    private final BookingLedger ledger;
    private final KuaYueOsSession os;
    private final List<Refund> passenger = new ArrayList<>();
    private final String[] manual = new String[MANUAL_LABELS.length];
    private Mode mode = Mode.INPUT;
    private Prompt prompt = Prompt.NONE;
    private Issued ticket;
    private Refund correction;
    private String input = "";
    private String notice = "";
    private int reason;
    private int quota;
    private int menu = -1;
    private int menuIndex;
    private int manualField;
    private int scroll;
    private float scale;
    private float maximizedScaleX;
    private float originX;
    private float originY;
    private boolean draggingWindow;
    private int layoutWidth = -1;
    private int layoutHeight = -1;
    private boolean maximized;
    private float restoreX;
    private float restoreY;
    private double dragOffsetX;
    private double dragOffsetY;
    private float pointerX;
    private float pointerY;
    private boolean mouseDown;

    private final String operator;
    private final Runnable emergencyReturn;

    TicketRefundScreen(BookingLedger ledger) {
        this(ledger, null, "", null);
    }

    TicketRefundScreen(KuaYueOsSession os, String operator) {
        this(os.ledger, os, operator, null);
    }

    TicketRefundScreen(KuaYueOsSession os, String operator, Runnable emergencyReturn) {
        this(os.ledger, os, operator, emergencyReturn);
    }

    private TicketRefundScreen(BookingLedger ledger, KuaYueOsSession os, String operator, Runnable emergencyReturn) {
        super(ModularUI.of(UI.of(new UIElement(), List.of(),
                screen -> Size.of(Math.max(1, screen.width), Math.max(1, screen.height)))),
                Component.literal("退票窗口"));
        this.ledger = ledger;
        this.os = os;
        this.operator = operator;
        this.emergencyReturn = emergencyReturn;
        Arrays.fill(manual, "");
        modularUI.shouldCloseOnEsc(false);
        modularUI.setTickWhileRending(false);
    }

    @Override
    public void init() {
        draggingWindow = false;
        var root = modularUI.ui.rootElement;
        root.layout(layout -> layout.setWidth(Math.max(1, width)).setHeight(Math.max(1, height)));
        root.style(style -> style.backgroundTexture(new Canvas()));
        super.init();
        if (layoutWidth == width && layoutHeight == height) return;
        layoutWidth = width;
        layoutHeight = height;
        scale = Math.min(width / (float) W, height / (float) H);
        if (scale >= 1) scale = (float) Math.floor(scale);
        originX = Math.round((width - W * scale) / 2);
        originY = Math.round((height - H * scale) / 2);
        if (os != null) {
            var viewport = KuaYueDesktop.viewport(width, height);
            scale = viewport.appScale();
            originX = viewport.appX();
            originY = viewport.appY();
            originX += 18 * viewport.scale();
            if (maximized) {
                maximized = false;
                toggleMaximized();
            }
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (os == null) super.renderBackground(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        if (emergencyReturn != null) emergencyReturn.run();
        else if (os == null) super.onClose();
        else os.close(KuaYueOsSession.REFUND);
    }

    private final class Canvas extends ColorRectTexture {
        Canvas() { super(0x00000000); }
        @Override public ColorRectTexture copy() { return new Canvas(); }

        @Override
        protected void drawInternal(GuiGraphics graphics, float mouseX, float mouseY, float x, float y,
                                    float width, float height, float partialTick) {
            pointerX = (mouseX - originX) / (maximized ? maximizedScaleX : scale);
            pointerY = (mouseY - originY) / scale;
            mouseDown = GLFW.glfwGetMouseButton(minecraft.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT)
                    == GLFW.GLFW_PRESS;
            paint(graphics);
        }
    }

    private void paint(GuiGraphics g) {
        if (os == null) TrsSkin.desktop(g, width, height);
        else KuaYueDesktop.paintBehindWindow(g, font, width, height, os, emergencyReturn == null ? KuaYueOsSession.REFUND : KuaYueOsSession.EMERGENCY);
        paintWindow(g, true);
    }

    @Override
    public boolean containsWindowPoint(double x, double y) {
        double localX = (x - originX) / (maximized ? maximizedScaleX : scale);
        double localY = (y - originY) / scale;
        return localX >= 0 && localX < W && localY >= 0 && localY < H;
    }

    @Override
    public void paintWindow(GuiGraphics g, boolean active) {
        if (scale <= 0) return;
        if (os != null) KuaYueDesktop.viewport(width, height).clipWorkArea(g);
        var pose = g.pose();
        pose.pushPose();
        if (os != null && active) pose.translate(0, 0, 200);
        pose.translate(originX, originY, 0);
        pose.scale(maximized ? maximizedScaleX : scale, scale, 1);
        TrsSkin.windowChrome(g, 0, 0, W, H);
        TrsSkin.titleBar(g, 3, 3, W - 6, 16, true);
        String title = switch (mode) {
            case INPUT -> emergencyReturn == null ? "退票窗口" : "应急退票";
            case MANUAL -> "手工退票";
            case CORRECTION -> "纠错窗口";
            case REPORT -> "退票报告";
        };
        TrsSkin.textIn(g, font, title + "   郑州站 101号窗口", 10, 3, 16, TrsSkin.WHITE);
        TrsSkin.textInRight(g, font, RailwayClock.now().format(DateTimeFormatter.ofPattern("MM月dd日 HH:mm")),
                os == null ? W - 10 : W - 46, 3, 16, TrsSkin.WHITE);
        if (os != null) {
            KuaYueDesktop.paintWindowButtons(g, font, W, maximized);
            boolean pressed = mouseDown && pointerX >= W - 17 && pointerX < W - 5
                    && pointerY >= 6 && pointerY < 17;
            TrsSkin.closeButton(g, W - 17, 6, 12, 11, pressed);
        }
        for (int index = 0; index < MENU_LABELS.length; index++) {
            TrsSkin.textIn(g, font, MENU_LABELS[index], MENU_EDGES[index], 20, 17, TrsSkin.BLACK);
        }

        if (mode == Mode.REPORT) {
            paintReport(g);
        } else {
            if (mode == Mode.MANUAL && ticket == null) paintManual(g);
            else paintTicket(g);
            paintAmounts(g);
            String rate = mode == Mode.CORRECTION ? "原退票理由: " + (correction == null ? "" : correction.reason())
                    : "退票率: " + (reason == 0 ? "20%" : "0%") + "    " + REASONS.get(reason) + " / " + QUOTAS.get(quota);
            TrsSkin.text(g, font, rate, 12, 288, TrsSkin.RED);
            String action = ticket == null ? "核对" : mode == Mode.CORRECTION ? "纠错[K]" : "确认[K]";
            button(g, action, 319, 282, 69, true);
            button(g, "取消[Alt+C]", 396, 282, 69, true);
        }
        TrsSkin.textInCentered(g, font, "F1 下一张    F2 下一位旅客    Enter 核对", W / 2f, 330, 18, TrsSkin.RED);
        if (menu >= 0) paintMenu(g);
        if (prompt != Prompt.NONE) paintPrompt(g);
        pose.popPose();
        if (os != null) g.disableScissor();
    }

    private void paintTicket(GuiGraphics g) {
        TrsSkin.text(g, font, mode == Mode.CORRECTION ? "请输入已退票号" : "请输入票号", 12, 61, TrsSkin.RED);
        field(g, input, 10, 77, 275, ticket == null);
        TrsSkin.sunken(g, 10, 102, 275, 165);
        if (ticket == null) return;
        TrsSkin.text(g, font, ticket.number(), 23, 118, TrsSkin.NAVY);
        TrsSkin.textRight(g, font, ticket.from() + "站售", 268, 118, TrsSkin.BLACK);
        TrsSkin.textCentered(g, font, ticket.from() + "     " + ticket.train() + "     " + ticket.to(),
                148, 149, TrsSkin.BLACK);
        TrsSkin.text(g, font, ticket.date() + "  " + ticket.depart() + "开", 23, 182, TrsSkin.BLACK);
        TrsSkin.text(g, font, ticket.coach() + "车  " + ticket.seat() + "号  " + ticket.seatClass()
                + "  " + ticket.kind(), 23, 202, TrsSkin.BLACK);
        TrsSkin.text(g, font, "票价: " + money(fare(ticket)) + " 元", 23, 230, TrsSkin.BLACK);
    }

    private void paintManual(GuiGraphics g) {
        TrsSkin.sunken(g, 10, 52, 275, 215);
        TrsSkin.text(g, font, "原客票", 21, 62, TrsSkin.NAVY);
        for (int index = 0; index < manual.length; index++) {
            int y = 82 + index * 26;
            TrsSkin.textIn(g, font, MANUAL_LABELS[index], 22, y, 16, TrsSkin.BLACK);
            field(g, manual[index], 104, y, 168, index == manualField);
        }
        TrsSkin.text(g, font, "日期输入 YYYYMMDD，回车核对。", 22, 247, TrsSkin.NAVY);
    }

    private void paintAmounts(GuiGraphics g) {
        TrsSkin.sunken(g, TABLE_X - 1, TABLE_Y - 1, TABLE_W + 2, 216);
        for (int column = 0; column < HEADINGS.length; column++) {
            float left = TABLE_X + EDGES[column];
            float right = TABLE_X + EDGES[column + 1];
            TrsSkin.textInCentered(g, font, HEADINGS[column], (left + right) / 2, TABLE_Y, ROW_H, TrsSkin.BLACK);
            if (column > 0) TrsSkin.vline(g, left, TABLE_Y, ROW_H, TrsSkin.WHITE);
        }
        List<Refund> records = mode == Mode.CORRECTION ? (correction == null ? List.of() : List.of(correction)) : passenger;
        boolean hasPreview = ticket != null && mode != Mode.CORRECTION;
        int count = records.size() + (hasPreview ? 1 : 0);
        int start = Math.min(scroll, Math.max(0, count - VISIBLE_ROWS));
        for (int index = start; index < Math.min(count, start + VISIBLE_ROWS); index++) {
            int y = TABLE_Y + (index - start + 1) * ROW_H;
            if (index < records.size()) {
                Refund row = records.get(index);
                amountRow(g, y, Integer.toString(index + 1), row.fare(), row.fee());
            } else {
                amountRow(g, y, Integer.toString(index + 1), fare(ticket), fee(ticket));
            }
        }
        long total = records.stream().mapToLong(Refund::fare).sum() + (hasPreview ? fare(ticket) : 0);
        long fees = records.stream().mapToLong(Refund::fee).sum() + (hasPreview ? fee(ticket) : 0);
        TrsSkin.rect(g, TABLE_X, 238, TABLE_W, ROW_H, TrsSkin.FIELD_BG);
        amountRow(g, 238, Integer.toString(count), total, fees);
    }

    private void amountRow(GuiGraphics g, int y, String label, long fare, long fee) {
        String[] cells = {label, money(fare), money(fee), money(fare - fee)};
        for (int column = 0; column < cells.length; column++) {
            TrsSkin.textInRight(g, font, cells[column], TABLE_X + EDGES[column + 1] - 4, y, ROW_H, TrsSkin.BLACK);
        }
        TrsSkin.hline(g, TABLE_X, y, TABLE_W, TrsSkin.GRID);
    }

    private void paintReport(GuiGraphics g) {
        TrsSkin.sunken(g, 10, 43, W - 20, 249);
        TrsSkin.text(g, font, "退票时间", 17, 51, TrsSkin.NAVY);
        TrsSkin.text(g, font, "票号", 105, 51, TrsSkin.NAVY);
        TrsSkin.text(g, font, "理由", 169, 51, TrsSkin.NAVY);
        TrsSkin.text(g, font, "车次", 220, 51, TrsSkin.NAVY);
        TrsSkin.textRight(g, font, "原票价", 318, 51, TrsSkin.NAVY);
        TrsSkin.textRight(g, font, "手续费", 380, 51, TrsSkin.NAVY);
        TrsSkin.textRight(g, font, "净退款", 453, 51, TrsSkin.NAVY);
        List<Refund> records = ledger.refunds();
        for (int index = scroll; index < Math.min(records.size(), scroll + 12); index++) {
            Refund row = records.get(index);
            int y = 69 + (index - scroll) * ROW_H;
            TrsSkin.text(g, font, row.time().format(RailwayClock.DISPLAY_SECOND), 17, y, TrsSkin.BLACK);
            TrsSkin.text(g, font, row.ticket().number(), 105, y, TrsSkin.BLACK);
            TrsSkin.text(g, font, row.reason(), 169, y, TrsSkin.BLACK);
            TrsSkin.text(g, font, row.ticket().train(), 220, y, TrsSkin.BLACK);
            TrsSkin.textRight(g, font, money(row.fare()), 318, y, TrsSkin.BLACK);
            TrsSkin.textRight(g, font, money(row.fee()), 380, y, TrsSkin.BLACK);
            TrsSkin.textRight(g, font, money(row.net()), 453, y, TrsSkin.BLACK);
        }
        button(g, "返回[Esc]", 396, 300, 69, true);
    }

    private void paintMenu(GuiGraphics g) {
        List<String> options = menu == 0 ? REASONS : QUOTAS;
        int x = menu == 0 ? 10 : 89;
        TrsSkin.sunken(g, x, 37, 78, 4 + options.size() * ROW_H);
        for (int index = 0; index < options.size(); index++) {
            int y = 39 + index * ROW_H;
            boolean selected = index == menuIndex;
            TrsSkin.rect(g, x + 2, y, 74, ROW_H, selected ? TrsSkin.NAVY : TrsSkin.SILVER);
            TrsSkin.textIn(g, font, options.get(index), x + 7, y, ROW_H, selected ? TrsSkin.WHITE : TrsSkin.BLACK);
        }
    }

    private void paintPrompt(GuiGraphics g) {
        TrsSkin.rect(g, 0, 0, W, H, 0x33000000);
        TrsSkin.raised(g, 102, 132, 276, 86);
        TrsSkin.rect(g, 104, 134, 272, 82, TrsSkin.SILVER);
        TrsSkin.titleBar(g, 104, 134, 272, 16, true);
        TrsSkin.textIn(g, font, "提示", 112, 134, 16, TrsSkin.WHITE);
        TrsSkin.textCentered(g, font, notice, 240, 169, TrsSkin.BLACK);
        if (prompt == Prompt.INFO) {
            button(g, "确定", 208, 192, 64, true);
        } else {
            button(g, "是[Y]", 166, 192, 64, true);
            button(g, "否[N]", 250, 192, 64, true);
        }
    }

    private void button(GuiGraphics g, String label, int x, int y, int width, boolean enabled) {
        boolean pressed = enabled && mouseDown && pointerX >= x && pointerX < x + width
                && pointerY >= y && pointerY < y + 18;
        TrsSkin.button(g, font, label, x, y, width, 18, enabled, pressed);
    }

    private void field(GuiGraphics g, String value, int x, int y, int width, boolean focused) {
        TrsSkin.sunken(g, x, y, width, 16);
        TrsSkin.rect(g, x + 1, y + 1, width - 2, 14, TrsSkin.FIELD_BG);
        String text = font.plainSubstrByWidth(value, width - 9);
        TrsSkin.textIn(g, font, text, x + 4, y, 16, TrsSkin.BLACK);
        if (focused && System.currentTimeMillis() / 500 % 2 == 0) {
            TrsSkin.vline(g, x + 4 + font.width(text), y + 3, 10, TrsSkin.BLACK);
        }
    }

    private long fare(Issued issued) { return Math.round(issued.price() * 100); }

    private long fee(Issued issued) {
        long fare = fare(issued);
        return reason == 0 ? Math.min(fare, Math.round(fare / 500.0) * 100) : 0;
    }

    private String money(long cents) { return String.format(Locale.ROOT, "%.2f", cents / 100.0); }

    private void begin(Mode next) {
        mode = next;
        ticket = null;
        correction = null;
        input = "";
        Arrays.fill(manual, "");
        manualField = 0;
        scroll = Math.max(0, passenger.size() - VISIBLE_ROWS + 1);
        if (next == Mode.REPORT) scroll = 0;
    }

    private void info(String message) {
        notice = message;
        prompt = Prompt.INFO;
    }

    private void lookup() {
        String number = (mode == Mode.MANUAL ? manual[0] : input).strip().toUpperCase(Locale.ROOT);
        if (number.isEmpty()) {
            info("请输入票号。");
            return;
        }
        if (mode == Mode.CORRECTION) {
            correction = ledger.findRefund(number);
            if (correction == null) info("未找到该票的退票记录。");
            else ticket = correction.ticket();
            return;
        }
        Issued found = ledger.find(number);
        if (found == null) {
            info(ledger.findRefund(number) == null ? "未找到此票，请核对票号。" : "该票已退，请勿重复办理。");
            return;
        }
        if (!ledger.canRelease(found)) {
            info("关联票或原席位状态不允许退款。");
            return;
        }
        if (mode == Mode.MANUAL && !matchesManual(found)) {
            info("录入信息与原票不符，请重新核对。");
            return;
        }
        input = number;
        ticket = found;
    }

    private boolean matchesManual(Issued found) {
        var from = TicketOfficeModel.resolveStation(manual[3]);
        var to = TicketOfficeModel.resolveStation(manual[4]);
        try {
            return found.date().equals(manual[1]) && found.train().equalsIgnoreCase(manual[2])
                    && from != null && found.from().equals(from.name()) && to != null && found.to().equals(to.name())
                    && new java.math.BigDecimal(manual[5]).movePointRight(2).longValueExact() == fare(found);
        } catch (IllegalArgumentException | ArithmeticException invalidFare) {
            return false;
        }
    }

    private void requestConfirmation() {
        if (ticket == null) return;
        if (mode != Mode.CORRECTION && emergencyReturn != null && ledger.paidByCard(ticket.number())) {
            info("银行卡原票请在应急凭证中开具车票收回凭证。");
            return;
        }
        if (mode != Mode.CORRECTION && (ledger.pendingRefund(ticket.number()) || ledger.pendingRefund(ticket.orderNumber()))) {
            info("该票已于应急凭证受理，请先处理凭证。");
            return;
        }
        prompt = mode == Mode.CORRECTION ? Prompt.UNDO : Prompt.REFUND;
        notice = prompt == Prompt.UNDO ? "确认撤销这张票的退票记录吗？" : "确认办理退票，净退款 "
                + money(fare(ticket) - fee(ticket)) + " 元？";
    }

    private void acceptPrompt() {
        Prompt current = prompt;
        prompt = Prompt.NONE;
        if (current == Prompt.REFUND) {
            Refund result = ledger.refund(ticket, (emergencyReturn == null ? "" : "应急退票：") + REASONS.get(reason), QUOTAS.get(quota), fee(ticket), operator, "郑州");
            if (result != null) passenger.add(result);
            begin(mode);
            info(result == null ? "车票状态已变更，请重新查询。" : "退票成功，净退款 " + money(result.net()) + " 元。");
        } else if (current == Prompt.UNDO) {
            boolean undone = ledger.undo(correction, operator, "郑州");
            if (undone) passenger.remove(correction);
            begin(Mode.CORRECTION);
            info(undone ? "纠错成功，车票已恢复。" : "原席位已被占用或记录已变更，无法撤销。");
        }
    }

    private void openMenu(int next) {
        menu = menu == next ? -1 : next;
        menuIndex = next == 0 ? reason : quota;
    }

    private void chooseOption() {
        if (menu == 0) reason = menuIndex;
        else quota = menuIndex;
        menu = -1;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (os != null && os.runShortcut(key, modifiers)) return true;
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (prompt != Prompt.NONE) {
            if (key == GLFW.GLFW_KEY_Y || (enter && prompt == Prompt.INFO)) acceptPrompt();
            else if (key == GLFW.GLFW_KEY_N || key == GLFW.GLFW_KEY_ESCAPE) prompt = Prompt.NONE;
            return true;
        }
        if (menu >= 0) {
            int count = (menu == 0 ? REASONS : QUOTAS).size();
            if (key == GLFW.GLFW_KEY_UP) menuIndex = Math.floorMod(menuIndex - 1, count);
            if (key == GLFW.GLFW_KEY_DOWN) menuIndex = (menuIndex + 1) % count;
            if (enter) chooseOption();
            if (key == GLFW.GLFW_KEY_ESCAPE) menu = -1;
            return true;
        }
        if (enter && mode != Mode.REPORT) {
            if (ticket == null) lookup();
            else requestConfirmation();
            return true;
        }
        if (mode == Mode.MANUAL && ticket == null && key == GLFW.GLFW_KEY_TAB) {
            manualField = Math.floorMod(manualField + ((modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? -1 : 1), manual.length);
            return true;
        }
        if (key == GLFW.GLFW_KEY_BACKSPACE && mode != Mode.REPORT && ticket == null) {
            String value = activeInput();
            if (!value.isEmpty()) setInput(value.substring(0, value.offsetByCodePoints(value.length(), -1)));
            return true;
        }
        if (key == GLFW.GLFW_KEY_V && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && mode != Mode.REPORT && ticket == null) {
            append(minecraft.keyboardHandler.getClipboard().strip());
            return true;
        }
        switch (key) {
            case GLFW.GLFW_KEY_F1 -> begin(mode == Mode.REPORT ? Mode.INPUT : mode);
            case GLFW.GLFW_KEY_F2 -> { passenger.clear(); begin(Mode.INPUT); }
            case GLFW.GLFW_KEY_ESCAPE -> {
                if (mode == Mode.INPUT && ticket == null && input.isEmpty()) onClose();
                else begin(Mode.INPUT);
            }
            default -> {
                if ((modifiers & GLFW.GLFW_MOD_ALT) != 0 || (key == GLFW.GLFW_KEY_K && ticket != null)) {
                    switch (key) {
                        case GLFW.GLFW_KEY_R -> openMenu(0);
                        case GLFW.GLFW_KEY_U -> openMenu(1);
                        case GLFW.GLFW_KEY_M -> begin(Mode.MANUAL);
                        case GLFW.GLFW_KEY_E -> begin(Mode.CORRECTION);
                        case GLFW.GLFW_KEY_B -> begin(Mode.REPORT);
                        case GLFW.GLFW_KEY_K -> requestConfirmation();
                        case GLFW.GLFW_KEY_C -> begin(mode == Mode.REPORT ? Mode.INPUT : mode);
                        default -> { }
                    }
                }
            }
        }
        return true;
    }

    private String activeInput() { return mode == Mode.MANUAL ? manual[manualField] : input; }

    private void setInput(String value) {
        if (mode == Mode.MANUAL) manual[manualField] = value;
        else input = value;
    }

    private void append(String text) {
        String clean = text.toUpperCase(Locale.ROOT).replaceAll("[^\\p{L}0-9.\\-]", "");
        String joined = activeInput() + clean;
        setInput(joined.substring(0, Math.min(joined.length(), 64)));
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (prompt == Prompt.NONE && menu < 0 && ticket == null && mode != Mode.REPORT
                && (modifiers & (GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_CONTROL)) == 0) {
            append(String.valueOf(character));
        }
        return true;
    }

    private void toggleMaximized() {
        var viewport = KuaYueDesktop.viewport(width, height);
        if (maximized) {
            scale = viewport.appScale();
            originX = viewport.clampAppX(restoreX, 3, W - 6);
            originY = viewport.clampAppY(restoreY, 3);
        } else {
            restoreX = originX;
            restoreY = originY;
            scale = viewport.maximizedScale();
            maximizedScaleX = viewport.scale();
            originX = viewport.x();
            originY = viewport.y();
        }
        maximized = !maximized;
    }

    private boolean beginWindowDrag(double mouseX, double mouseY) {
        if (maximized) return true;
        draggingWindow = true;
        dragOffsetX = mouseX - originX;
        dragOffsetY = mouseY - originY;
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (os != null && os.dragShortcut(KuaYueDesktop.viewport(width, height), mouseX, mouseY, button)) return true;
        if (button != 0 || !draggingWindow) {
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        }
        var viewport = KuaYueDesktop.viewport(width, height);
        originX = viewport.clampAppX(mouseX - dragOffsetX, 3, W - 6);
        originY = viewport.clampAppY(mouseY - dragOffsetY, 3);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (os != null && os.releaseShortcut(KuaYueDesktop.viewport(width, height), mouseX, mouseY, button)) return true;
        if (button == 0 && draggingWindow) {
            draggingWindow = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && os != null) {
            var desktop = KuaYueDesktop.viewport(width, height);
            if (os.desktopRightClick(desktop, mouseX, mouseY)) return true;
        }
        if (os != null) {
            var viewport = KuaYueDesktop.viewport(width, height);
            if (button == 0 && viewport.insideWorkArea(mouseX, mouseY)
                    && !containsWindowPoint(mouseX, mouseY)) {
                os.clickDesktop(viewport, mouseX, mouseY);
                return true;
            }
            os.clearShortcutClick();
            if (button == 0 && viewport.handleTaskbar(os, mouseX, mouseY)) return true;
            if (!viewport.insideWorkArea(mouseX, mouseY)) return true;
        }
        if (button != 0) return true;
        float x = (float) ((mouseX - originX) / (maximized ? maximizedScaleX : scale));
        float y = (float) ((mouseY - originY) / scale);
        if (prompt != Prompt.NONE) {
            if (x < 102 || x >= 378 || y < 132 || y >= 218) KuaYueOsSound.DING.play();
            else if (y >= 192 && y < 210) {
                if (prompt == Prompt.INFO && x >= 208 && x < 272) acceptPrompt();
                else if (prompt != Prompt.INFO && x >= 166 && x < 230) acceptPrompt();
                else if (prompt != Prompt.INFO && x >= 250 && x < 314) prompt = Prompt.NONE;
            }
            return true;
        }
        if (os != null && x >= W - 17 && x < W - 5 && y >= 6 && y < 17) {
            onClose();
            return true;
        }
        if (os != null && y >= 6 && y < 17 && x >= W - 41 && x < W - 17) {
            if (x < W - 29) os.minimize(emergencyReturn == null ? KuaYueOsSession.REFUND : KuaYueOsSession.EMERGENCY);
            else toggleMaximized();
            return true;
        }
        if (os != null && (x >= 3 && x < W - 3 && y >= 3 && y < 19)) {
            return beginWindowDrag(mouseX, mouseY);
        }
        if (menu >= 0) {
            int left = menu == 0 ? 10 : 89;
            int index = (int) ((y - 39) / ROW_H);
            if (x >= left && x < left + 78 && y >= 39 && index < (menu == 0 ? REASONS : QUOTAS).size()) {
                menuIndex = index;
                chooseOption();
                return true;
            }
            menu = -1;
        }
        if (y >= 20 && y < 37) {
            if (x < MENU_EDGES[0] || x >= MENU_EDGES[6]) return true;
            if (x < MENU_EDGES[1]) openMenu(0);
            else if (x < MENU_EDGES[2]) openMenu(1);
            else if (x < MENU_EDGES[3]) begin(Mode.MANUAL);
            else if (x < MENU_EDGES[4]) begin(Mode.CORRECTION);
            else if (x < MENU_EDGES[5]) begin(Mode.REPORT);
            else onClose();
        } else if (mode == Mode.REPORT && x >= 396 && x < 465 && y >= 300 && y < 318) {
            begin(Mode.INPUT);
        } else if (mode != Mode.REPORT && y >= 282 && y < 300) {
            if (x >= 319 && x < 388) {
                if (ticket == null) lookup();
                else requestConfirmation();
            }
            else if (x >= 396 && x < 465) begin(mode);
        } else if (mode == Mode.MANUAL && ticket == null && x >= 104 && x < 272 && y >= 82) {
            int index = (int) (y - 82) / 26;
            if (index < manual.length && (y - 82) % 26 < 16) manualField = index;
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (prompt == Prompt.NONE && menu < 0) {
            int limit = mode == Mode.REPORT ? ledger.refunds().size() - 12
                    : mode == Mode.CORRECTION ? 0 : passenger.size() + (ticket == null ? 0 : 1) - VISIBLE_ROWS;
            scroll = Math.max(0, Math.min(limit, scroll - (int) Math.signum(scrollY)));
        }
        return true;
    }
}
