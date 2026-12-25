package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Fare;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Issued;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Seat;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Train;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.math.Size;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The 售票窗口 of the TRS 5.0 station terminal, rebuilt from the 2006 multimedia tutorial.
 *
 * <p>Layout, colours, wording, function-key strip, grid columns and the three button rows follow the
 * recording; the window is painted on a single LDLib2 canvas so every bevel, caret and selection bar is
 * under direct control. All measurements live in a 480x360 design space (the video's 640x480 pixels times
 * 0.75) which is then scaled by a whole number, keeping the bitmap font crisp.</p>
 *
 * <p>Interaction follows the original as well: F1..F5 walk the entry boxes, Enter commits and steps to the
 * next box, F1 opens the date list and F3/F4 accept station codes, the 售票 menu switches the selling kind, and the
 * bracket letters on the buttons stay live while no entry box owns the caret.</p>
 */
public final class TicketOfficeScreen extends ModularUIScreen implements KuaYueOsSession.Window {
    // ---------------------------------------------------------------- design space
    private static final float W = 480f;
    private static final float H = 360f;

    private static final float TITLE_T = 3f;
    private static final float TITLE_H = 17f;
    private static final float MENU_T = 20f;
    private static final float MENU_H = 16f;
    private static final float FKEY_T = 36f;
    private static final float FKEY_H = 16f;
    private static final float ENTRY_T = 53f;
    private static final float ENTRY_H = 21f;
    private static final float HEAD_T = 75f;
    private static final float HEAD_H = 17f;
    private static final float LIST_T = 92f;
    private static final float LIST_B = 274f;
    private static final float TOTAL_T = 275f;
    private static final float BUTTON_T = 297f;
    private static final float PRINT_X = 95f;
    private static final float PRINT_WIDTH = 59f;
    private static final float BUTTON_HEIGHT = 18f;
    private static final float ROW_H = 16f;
    private static final String[] AVAILABILITY_COLUMNS = {
            "序号", "车次", "发站", "发点", "到站", "到点", "无座", "硬座", "软座", "一等", "二等", "硬卧", "软卧"
    };
    private static final int[] AVAILABILITY_WIDTHS = {28, 38, 52, 36, 52, 36, 29, 29, 29, 29, 29, 29, 29};
    private static final float CELL_L = 5f;
    private static final float GRID_R = W - 3f;
    private static final float SCROLL_W = 15f;
    private static final float SCROLL_X = GRID_R - 1f - SCROLL_W;
    private static final float MENU_ITEM_H = 17f;

    // 序号 日期 车次 发站 发点 到站 到时 车厢 席位 席别 票价 备注 票种 事由 状态 — the column order the
    // shipping sTRS window uses, with the 2006 recording's proportions.
    private static final String[] COLUMNS = {
            "序号", "日期", "车次", "发站", "发点", "到站", "到时", "车厢", "席位", "席别", "票价", "备注", "票种",
            "事由", "状态"};
    private static final float[] COLUMN_X = {
            5f, 26f, 62f, 96f, 126f, 160f, 190f, 224f, 246f, 268f, 294f, 328f, 352f, 376f, 398f};
    private static final float STATUS_COLUMN_WIDTH = 28f;
    private static final boolean[] COLUMN_NUMERIC = {
            true, false, false, false, false, false, false, true, true, false, true, false, false, false, false};

    private static final String[] MENU_NAMES = {
            "售票[G]", "辅助[A]", "制票[V]", "处理[L]", "查询[U]", "交班[X]", "帮助[B]"};
    private static final int[] MENU_ACCEL = {
            GLFW.GLFW_KEY_G, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_L,
            GLFW.GLFW_KEY_U, GLFW.GLFW_KEY_X, GLFW.GLFW_KEY_B};

    private static final List<List<MenuItem>> MENUS = List.of(
            List.of(
                    MenuItem.mode("售普通票[S]", "Alt+S", TicketOfficeModel.Mode.NORMAL),
                    MenuItem.separator(),
                    MenuItem.mode("售普客到底通票[P]", "Alt+P", TicketOfficeModel.Mode.THROUGH),
                    MenuItem.mode("售普快到底通票[K]", "Alt+K", TicketOfficeModel.Mode.DIRECT),
                    MenuItem.mode("售特快到底通票[I]", "Alt+T", TicketOfficeModel.Mode.EXPRESS),
                    MenuItem.separator(),
                    MenuItem.mode("普客到底签证[Q]", "Ctrl+P", TicketOfficeModel.Mode.THROUGH_VISA),
                    MenuItem.mode("普快到底签证[1]", "Ctrl+K", TicketOfficeModel.Mode.DIRECT_VISA),
                    MenuItem.mode("特快到底签证[2]", "Ctrl+T", TicketOfficeModel.Mode.EXPRESS_VISA),
                    MenuItem.mode("中途下车签证[4]", "Ctrl+H", TicketOfficeModel.Mode.STOPOVER_VISA),
                    MenuItem.separator(),
                    MenuItem.mode("始发签证[Z]", "Alt+Z", TicketOfficeModel.Mode.ORIGIN_VISA),
                    MenuItem.separator(),
                    MenuItem.mode("售同席孩票[H]", "Alt+H", TicketOfficeModel.Mode.CHILD),
                    MenuItem.separator(),
                    MenuItem.mode("售团体票[Y]", "Ctrl+Y", TicketOfficeModel.Mode.GROUP),
                    MenuItem.mode("售优惠票[U]", "Ctrl+U", TicketOfficeModel.Mode.DISCOUNT),
                    MenuItem.mode("售联程票[L]", "Ctrl+L", TicketOfficeModel.Mode.VIA)),
            List.of(
                    MenuItem.action("取票点信息[D]", "Alt+D", Action.POINT),
                    MenuItem.action("25%窗口[W]", "Alt+W", Action.QUARTER),
                    MenuItem.separator(),
                    MenuItem.action("修改口令[P]", "Alt+P", Action.PASSWORD),
                    MenuItem.action("换班[T]", "Alt+T", Action.SHIFT)),
            List.of(
                    MenuItem.action("印票[N]", "Alt+N", Action.PRINT),
                    MenuItem.separator(),
                    MenuItem.action("重印[R]", "Alt+R", Action.REPRINT),
                    MenuItem.action("废票[V]", "Alt+V", Action.VOID),
                    MenuItem.separator(),
                    MenuItem.action("换票号[C]", "Alt+C", Action.NUMBER)),
            List.of(
                    MenuItem.action("退票[T]", "Alt+T", Action.REFUND),
                    MenuItem.action("应急凭证[Y]", "Alt+Y", Action.EMERGENCY_VOUCHER),
                    MenuItem.action("恢复联网[J]", "Alt+J", Action.EMERGENCY_EXIT),
                    MenuItem.action("改签[G]", "Alt+G", Action.CHANGE),
                    MenuItem.action("签证[Q]", "Alt+Q", Action.VISA),
                    MenuItem.separator(),
                    MenuItem.action("取消当前票[E]", "Alt+E", Action.CLEAR)),
            List.of(
                    MenuItem.action("车次余额查询[L]", "Alt+L", Action.BALANCE),
                    MenuItem.action("售票查询[S]", "Alt+S", Action.SALES),
                    MenuItem.separator(),
                    MenuItem.action("当前席位[C]", "Alt+C", Action.SEAT_INFO)),
            List.of(
                    MenuItem.action("暂停售票[Z]", "", Action.PAUSE_SALES),
                    MenuItem.action("结账退出[J]", "", Action.SHIFT),
                    MenuItem.action("不结账退出[T]", "", Action.EXIT)),
            List.of(
                    MenuItem.action("使用说明[H]", "Alt+H", Action.HELP),
                    MenuItem.action("关于售票窗口[A]", "Alt+A", Action.ABOUT)));

    private static final List<String> DISCOUNT_MODES =
            List.of("默认", "演示九折", "学生票", "伤残军人票", "儿童票");
    private static final List<String> SEAT_FILTERS = List.of("硬座", "软座", "硬卧", "软卧", "无座");
    private static final String SEAT_CODES = "1234W";

    // ---------------------------------------------------------------- nested types
    private enum Entry {
        DATE, TRAIN, FROM, TO, TYPE, LEG, TERMINUS, CHILD, ORIGINAL, OTHER, MONEY, DISCOUNT
    }

    private enum Action {
        NONE, PRINT, REPRINT, VOID, NUMBER, REFUND, EMERGENCY_VOUCHER, EMERGENCY_EXIT, CHANGE, VISA, CLEAR, BALANCE, SALES, SEAT_INFO,
        SHIFT, SHIFT_CONFIRM, SHIFT_EXIT, PAUSE_SALES, STATS, EXIT, HELP, ABOUT, POINT, QUARTER, PASSWORD
    }

    private enum DialogKind {
        MESSAGE, CONFIRM, SEAT, PAY, TICKET, ABOUT, SHIFT, CARD_METHOD, CARD_DEBIT, CARD_SUCCESS, CARD_COMPLETE;

        boolean isCardPayment() {
            return this == CARD_METHOD || this == CARD_DEBIT || this == CARD_SUCCESS || this == CARD_COMPLETE;
        }
    }

    private enum Child {
        NONE, BALANCE, SALES
    }

    private record Box(Entry entry, String caption, float x1, float x2) {
        float width() {
            return x2 - x1;
        }
    }

    private record MenuItem(String label, String accelerator, TicketOfficeModel.Mode mode, Action action,
                            boolean divider) {
        static MenuItem mode(String label, String accelerator, TicketOfficeModel.Mode mode) {
            return new MenuItem(label, accelerator, mode, Action.NONE, false);
        }

        static MenuItem action(String label, String accelerator, Action action) {
            return new MenuItem(label, accelerator, null, action, false);
        }

        static MenuItem separator() {
            return new MenuItem("", "", null, Action.NONE, true);
        }
    }

    private List<List<MenuRow>> menuLayout = List.of();

    private record MenuRow(MenuItem item, float x, float y, float width, float height) {
    }

    /** One line of the seat grid. */
    enum FareKind {
        FULL("全"), CHILD("孩"), STUDENT("学"), DISABLED("残"), FREE("免"),
        FAMILY_VISIT("探"), HALF("半"), SINGLE("单"), MILITARY("军"), RED("红");

        private static final List<FareKind> THROUGH_KINDS =
                List.of(FULL, CHILD, STUDENT, DISABLED, HALF, MILITARY, RED);

        final String caption;

        FareKind(String caption) {
            this.caption = caption;
        }

        double price(Train train, Seat seat) {
            double full = seat.price();
            return switch (this) {
                case FREE -> 0;
                case DISABLED, HALF -> full / 2;
                case CHILD, STUDENT -> {
                    boolean sleeping = seat.seatClass().endsWith("卧");
                    double base = full;
                    if (sleeping || this == STUDENT) {
                        String baseClass = this == CHILD && seat.seatClass().equals("软卧") ? "软座" : "硬座";
                        double seated = TicketOfficeModel.seatFare(train, baseClass);
                        if (seated == 0) seated = TicketOfficeModel.seatFare(train, "硬座");
                        if (seated > 0) base = Math.min(full, seated);
                    }
                    yield sleeping ? full - base / 2 : base / 2;
                }
                // These historical codes alone do not establish a lower fare.
                default -> full;
            };
        }
    }

    private static final class GridRow {
        final String date;
        final Train train;
        final String from;
        final String to;
        final Seat seat;
        final TicketOfficeModel.Mode mode;
        final FareKind fareKind;
        final double charge;
        final long preparedAt = System.nanoTime();
        String fareMark;
        BookingLedger.Connection connection;
        String original = "";
        String relation = "";
        boolean selected;
        boolean issued;
        String ticketNo = "";

        GridRow(String date, Train train, Seat seat, TicketOfficeModel.Mode mode, FareKind fareKind, double charge) {
            this.date = date;
            this.train = train;
            this.from = train.from();
            this.to = train.to();
            this.seat = seat;
            this.mode = mode;
            this.fareKind = fareKind;
            this.charge = charge;
            fareMark = mode == TicketOfficeModel.Mode.CHILD ? FareKind.CHILD.caption
                    : fareKind == FareKind.FULL ? "" : fareKind.caption;
        }

        String ticketKind() {
            return fareKind == FareKind.FULL ? mode.ticketKind : fareKind.caption;
        }

        double price() {
            return charge;
        }
    }

    // ---------------------------------------------------------------- state
    private final Map<FareKind, String> fareQuantities = new EnumMap<>(FareKind.class);
    private FareKind fareKind = FareKind.FULL;
    private final Map<Entry, String> values = new EnumMap<>(Entry.class);
    private final Map<Entry, Integer> carets = new EnumMap<>(Entry.class);
    private final List<GridRow> rows = new ArrayList<>();
    private final BookingLedger ledger;
    private final KuaYueOsSession os;
    private final boolean refundLogin;
    private final KuaYueOsSession.Program workstation;
    private final List<Issued> issued;
    private final Font font = Minecraft.getInstance().font;

    private TicketOfficeModel.Mode mode = TicketOfficeModel.Mode.NORMAL;
    private Entry active = Entry.DATE;
    private boolean selecting;
    private int selectionAnchor;
    private String confirmedTrain = "";

    private int menuOpen = -1;
    private int submenuHighlight = -1;

    private List<String> popupItems;
    private List<Train> routeTrainChoices = List.of();
    private Entry popupEntry;
    private int popupIndex;
    private int popupScroll;

    private DialogKind dialog;
    private String dialogTitle = "";
    private List<String> dialogLines = List.of();
    private String dialogConfirmLabel = "确定";
    private String dialogCancelLabel = "取消";
    private boolean dialogHasCancel = true;
    private List<String> dialogOptions = List.of();
    private int dialogIndex;
    private Action dialogAction = Action.NONE;
    private double dialogAmount;
    private boolean pointsPayment;
    private boolean cardPaid;
    private final java.util.Set<String> nonCashTickets;
    private static final String[] CASH_LABELS = {"100元", "50元", "20元", "10元", "5元", "1元", "5角", "1角"};
    private static final int[] CASH_CENTS = {10000, 5000, 2000, 1000, 500, 100, 50, 10};
    private static final String[] SHIFT_LABELS = {"支票", "结算单", "借出款", "代付款", "待收款", "其他", "窗口借款", "结余款"};
    private final String[] shiftEntries = new String[CASH_LABELS.length + SHIFT_LABELS.length];
    private int shiftField;
    private boolean shiftSelectAll;
    private String ticketPreviewNo;
    private int ticketPreviewRow = -1;

    private Child child = Child.NONE;
    private int rowScroll;
    private int gridSelection = -1;

    private String ticketNo;
    private String seatFilter = "硬座";
    private boolean discount;
    private long lastResponseMs;
    private int shiftTickets;
    private double shiftMoney;
    private boolean removed;
    private enum Access { LOGIN, SHIFT, SELLING, PAUSED }
    private Access access = Access.LOGIN;
    private String operatorId = "";
    private String operatorName = "";
    private final StringBuilder passwordInput = new StringBuilder();
    private com.google.common.hash.HashCode unlockCode;
    private boolean editingPassword;
    private boolean nightShift;
    private String accessError = "";

    private float scale = 1f;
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

    public TicketOfficeScreen() {
        this(new BookingLedger());
    }

    TicketOfficeScreen(BookingLedger ledger) {
        this(ledger, false, null);
    }

    TicketOfficeScreen(KuaYueOsSession os) {
        this(os.ledger, false, os);
    }

    static TicketOfficeScreen refundLogin(BookingLedger ledger) {
        return new TicketOfficeScreen(ledger, true, null);
    }

    static TicketOfficeScreen refundLogin(KuaYueOsSession os) {
        return new TicketOfficeScreen(os.ledger, true, os);
    }

    static TicketOfficeScreen reservationLogin(KuaYueOsSession os) {
        return workstationLogin(os, KuaYueOsSession.RESERVATION);
    }

    static TicketOfficeScreen emergencyLogin(KuaYueOsSession os) {
        return workstationLogin(os, KuaYueOsSession.EMERGENCY);
    }

    private boolean emergency() { return KuaYueOsSession.EMERGENCY.equals(workstation); }

    static TicketOfficeScreen workstationLogin(KuaYueOsSession os, KuaYueOsSession.Program program) {
        return new TicketOfficeScreen(os.ledger, false, program, os);
    }

    private TicketOfficeScreen(BookingLedger ledger, boolean refundLogin, KuaYueOsSession os) {
        this(ledger, refundLogin, null, os);
    }

    private TicketOfficeScreen(BookingLedger ledger, boolean refundLogin, KuaYueOsSession.Program workstation, KuaYueOsSession os) {
        super(ModularUI.of(UI.of(new UIElement(), List.of(),
                        screen -> Size.of(Math.max(1, screen.width), Math.max(1, screen.height)))),
                Component.literal(workstation != null ? workstation.title() : refundLogin ? "退票窗口" : "售票窗口"));
        this.ledger = ledger;
        this.os = os;
        this.refundLogin = refundLogin;
        this.workstation = workstation;
        if (emergency()) seatFilter = "无座";
        issued = ledger.issuedThisShift;
        nonCashTickets = ledger.nonCashTickets;
        ticketNo = ledger.nextTicketNo;
        shiftTickets = issued.size();
        shiftMoney = issued.stream().mapToDouble(Issued::price).sum();
        for (Entry entry : Entry.values()) {
            String value = switch (entry) {
                case DATE -> TicketOfficeModel.today();
                case FROM -> "郑州";
                default -> "";
            };
            values.put(entry, value);
            carets.put(entry, value.length());
        }
        modularUI.setTickWhileRending(false);
        modularUI.shouldCloseOnEsc(false);
    }

    @Override
    public void init() {
        draggingWindow = false;
        UIElement root = modularUI.ui.rootElement;
        root.layout(layout -> layout.setWidth(Math.max(1, width)).setHeight(Math.max(1, height)));
        root.style(style -> style.backgroundTexture(new CanvasTexture()));
        super.init();
        if (!refundLogin && (workstation == null || emergency())) {
            var layout = new ArrayList<List<MenuRow>>(MENUS.size());
            for (int index = 0; index < MENUS.size(); index++) {
                layout.add(buildMenuRows(index));
            }
            menuLayout = List.copyOf(layout);
        }
        if (layoutWidth == width && layoutHeight == height) return;
        layoutWidth = width;
        layoutHeight = height;
        float fit = Math.min(width / W, height / H);
        scale = fit >= 1f ? Math.max(1f, (float) Math.floor(fit)) : Math.max(0.3f, fit);
        originX = Math.round((width - W * scale) / 2f);
        originY = Math.round((height - H * scale) / 2f);
        if (os != null) {
            var viewport = KuaYueDesktop.viewport(width, height);
            scale = viewport.appScale();
            originX = viewport.appX();
            originY = viewport.appY();
            if (refundLogin) originX += 18 * viewport.scale();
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

    boolean canCloseForSession() {
        if (pendingCount() > 0) {
            message("提示", List.of("请先印票或取消待制车票，再返回桌面。"));
            return false;
        }
        return true;
    }

    @Override
    public void onClose() {
        if (os == null) {
            super.onClose();
        } else if (canCloseForSession()) {
            os.close(program());
        }
    }

    @Override
    public void removed() {
        if (!removed) {
            removed = true;
            try {
                modularUI.clearFocus();
                modularUI.onRemoved();
            } finally {
                modularUI.setScreen(null);
            }
        }
        super.removed();
    }

    /** The terminal itself: one texture filling the screen, painting every control by hand. */
    private final class CanvasTexture extends ColorRectTexture {
        CanvasTexture() {
            super(0x00000000);
        }

        @Override
        public ColorRectTexture copy() {
            return new CanvasTexture();
        }

        @Override
        protected void drawInternal(GuiGraphics graphics, float mouseX, float mouseY, float x, float y,
                                    float width, float height, float partialTick) {
            pointerX = designX(mouseX);
            pointerY = designY(mouseY);
            mouseDown = GLFW.glfwGetMouseButton(Minecraft.getInstance().getWindow().getWindow(),
                    GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
            paint(graphics);
        }
    }

    // ---------------------------------------------------------------- painting
    private void paint(GuiGraphics graphics) {
        if (scale <= 0) {
            return;
        }
        if (os == null) TrsSkin.desktop(graphics, width, height);
        else KuaYueDesktop.paintBehindWindow(graphics, font, width, height, os, program());
        paintWindow(graphics, true);
    }

    @Override
    public boolean containsWindowPoint(double x, double y) {
        float localX = designX(x);
        float localY = designY(y);
        if (access != Access.SELLING) {
            return inside(localX, localY, ACCESS_X - 3, ACCESS_Y - 19, ACCESS_W + 6, 280);
        }
        return inside(localX, localY, 0, 0, W, H);
    }

    @Override
    public void paintWindow(GuiGraphics graphics, boolean active) {
        if (scale <= 0) return;
        if (os != null) KuaYueDesktop.viewport(width, height).clipWorkArea(graphics);
        var pose = graphics.pose();
        pose.pushPose();
        if (os != null && active) pose.translate(0, 0, 200);
        pose.translate((double) originX, (double) originY, 0.0);
        pose.scale(maximized ? maximizedScaleX : scale, scale, 1f);

        if (access != Access.SELLING) {
            paintAccessScreen(graphics);
            pose.popPose();
            if (os != null) graphics.disableScissor();
            return;
        }
        TrsSkin.windowChrome(graphics, 0, 0, W, H);
        paintTitleBar(graphics);
        paintMenuBar(graphics);
        paintEntries(graphics);
        if (popupEntry == Entry.TRAIN) {
            paintAvailabilityGrid(graphics);
        } else {
            paintGrid(graphics);
        }
        paintTotals(graphics);
        paintButtons(graphics);

        if (menuOpen >= 0) {
            paintMenu(graphics);
        }
        if (popupItems != null && popupEntry != Entry.TRAIN) {
            paintPopup(graphics);
        }
        if (child != Child.NONE) {
            paintChild(graphics);
        }
        if (dialog != null) {
            paintDialog(graphics);
        }
        pose.popPose();
        if (os != null) graphics.disableScissor();
    }

    private void paintTitleBar(GuiGraphics graphics) {
        TrsSkin.titleBar(graphics, TITLE_T, 3, W - 6, TITLE_H, true);
        TrsSkin.text(graphics, font, "郑州站0", 8, 8, TrsSkin.WHITE);
        TrsSkin.text(graphics, font, "101号窗口", 49, 8, TrsSkin.WHITE);
        TrsSkin.text(graphics, font, nightShift ? "夜班" : "白班", 105, 8, TrsSkin.WHITE);
        TrsSkin.text(graphics, font, emergency() ? "应急售票" : mode.title, W / 2f - font.width(emergency() ? "应急售票" : mode.title) / 2f, 8, TrsSkin.WHITE);
        TrsSkin.textRight(graphics, font, "公用", W - (os == null ? 8 : 46), 8, TrsSkin.WHITE);
        if (os != null) {
            KuaYueDesktop.paintWindowButtons(graphics, font, (int) W, maximized);
            TrsSkin.closeButton(graphics, W - 17, 6, 12, 11, pressedAt(W - 17, 6, 12, 11));
        }
    }

    private static final int ACCESS_X = 68;
    private static final int ACCESS_Y = 58;
    private static final int ACCESS_W = 344;
    private static final int ACCESS_FORM_X = 242;
    private static final int LOGIN_ID_Y = 183;
    private static final int LOGIN_NAME_Y = 201;
    private static final int LOGIN_PASSWORD_Y = 219;
    private static final int LOGIN_SUBMIT_Y = 237;
    private static final int RESUME_PASSWORD_Y = 194;
    private static final int RESUME_SUBMIT_Y = 216;
    private static final int SHIFT_SELECTION_W = 274;
    private static final int SHIFT_SELECTION_H = 128;
    private static final float SHIFT_SELECTION_X = (W - SHIFT_SELECTION_W) / 2;
    private static final float SHIFT_SELECTION_Y = (H - SHIFT_SELECTION_H) / 2;

    private void paintAccessScreen(GuiGraphics graphics) {
        int x = ACCESS_X;
        int y = ACCESS_Y;
        if (os != null) {
            TrsSkin.windowChrome(graphics, x - 3, y - 19, ACCESS_W + 6, 280);
            TrsSkin.titleBar(graphics, x, y - 16, ACCESS_W, 16, true);
            TrsSkin.textIn(graphics, font, getTitle().getString(), x + 5, y - 16, 16, TrsSkin.WHITE);
            int closeX = x + ACCESS_W - 15;
            TrsSkin.closeButton(graphics, closeX, y - 14, 12, 11, pressedAt(closeX, y - 14, 12, 11));
        }
        graphics.blit(TrsSkin.STATION_ART, x, y, ACCESS_W, 258, 0, 0, 687, 515, 687, 515);
        if (access == Access.PAUSED) {
            TrsSkin.text(graphics, font, "作业暂停", x + 22, y + 212, TrsSkin.BLACK);
            TrsSkin.textInRight(graphics, font, "输入密码", x + ACCESS_FORM_X - 7, y + RESUME_PASSWORD_Y, 16, TrsSkin.BLACK);
            paintAccessInput(graphics, "*".repeat(passwordInput.length()), x + ACCESS_FORM_X, y + RESUME_PASSWORD_Y, true);
            button(graphics, "恢复售票", x + ACCESS_FORM_X, y + RESUME_SUBMIT_Y, 89, 18, true);
        } else if (access == Access.SHIFT) {
            paintShiftSelection(graphics);
        } else {
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(x + 12, y + 167, 0);
            pose.scale(2f, 2f, 1f);
            TrsSkin.text(graphics, font, "TRS", 0, 0, 0xFFF2EBCE);
            pose.popPose();
            TrsSkin.text(graphics, font, "V5.0", x + 53, y + 172, TrsSkin.WHITE);
            String windowTitle = getTitle().getString();
            pose.pushPose();
            pose.translate(x + ACCESS_W / 2f, y + 168, 0);
            pose.scale(1.75f, 1.75f, 1f);
            TrsSkin.textCentered(graphics, font, windowTitle, 1, 1, 0xFF29221D);
            TrsSkin.textCentered(graphics, font, windowTitle, 0, 0, 0xFFF2EBCE);
            pose.popPose();
            TrsSkin.text(graphics, font, "KuaYue Team (C) 2026", x + 12, y + 237, TrsSkin.BLACK);
            if (!refundLogin && workstation == null) {
                TrsSkin.textCentered(graphics, font, "下一票号", x + 157, y + 205, TrsSkin.BLACK);
                TrsSkin.sunken(graphics, x + 124, y + 218, 66, 16);
                TrsSkin.textInCentered(graphics, font, ticketNo, x + 157, y + 218, 16, TrsSkin.RED);
            }
            int nameY = refundLogin ? LOGIN_PASSWORD_Y : LOGIN_NAME_Y;
            int passwordY = loginPasswordY();
            TrsSkin.textInRight(graphics, font, "工号[G]", x + ACCESS_FORM_X - 7, y + LOGIN_ID_Y, 16, TrsSkin.BLACK);
            TrsSkin.textInRight(graphics, font, "姓名", x + ACCESS_FORM_X - 7, y + nameY, 16, TrsSkin.BLACK);
            TrsSkin.textInRight(graphics, font, "密码[M]", x + ACCESS_FORM_X - 7, y + passwordY, 16, TrsSkin.BLACK);
            paintAccessInput(graphics, "*".repeat(operatorId.length()), x + ACCESS_FORM_X, y + LOGIN_ID_Y, !editingPassword);
            paintAccessInput(graphics, operatorName, x + ACCESS_FORM_X, y + nameY, false);
            paintAccessInput(graphics, "*".repeat(passwordInput.length()), x + ACCESS_FORM_X, y + passwordY, editingPassword);
            button(graphics, "登录", x + ACCESS_FORM_X, y + LOGIN_SUBMIT_Y, 89, 18, true);
        }
        TrsSkin.text(graphics, font, accessError, x + 12, y + 249, TrsSkin.RED);
    }

    private int loginPasswordY() {
        return refundLogin ? LOGIN_NAME_Y : LOGIN_PASSWORD_Y;
    }

    private void paintShiftSelection(GuiGraphics graphics) {
        float x = SHIFT_SELECTION_X;
        float y = SHIFT_SELECTION_Y;
        TrsSkin.raised(graphics, x, y, SHIFT_SELECTION_W, SHIFT_SELECTION_H);
        TrsSkin.rect(graphics, x + 2, y + 2, SHIFT_SELECTION_W - 4, SHIFT_SELECTION_H - 4, TrsSkin.SILVER);
        TrsSkin.titleBar(graphics, x + 2, y + 2, SHIFT_SELECTION_W - 4, 16, true);
        TrsSkin.textIn(graphics, font, "班次设定", x + 8, y + 2, 16, TrsSkin.WHITE);

        TrsSkin.sunken(graphics, x + 12, y + 29, 92, 62);
        button(graphics, (nightShift ? "● " : "○ ") + "夜班[2]", x + 16, y + 36, 84, 18, true);
        button(graphics, (!nightShift ? "● " : "○ ") + "白班[3]", x + 16, y + 64, 84, 18, true);

        LocalDateTime now = RailwayClock.now();
        String date = now.format(DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        String time = now.format(RailwayClock.DISPLAY_SECOND);
        TrsSkin.textInRight(graphics, font, "记账日期", x + 166, y + 30, 16, TrsSkin.BLACK);
        TrsSkin.textInRight(graphics, font, "上班日期", x + 166, y + 52, 16, TrsSkin.BLACK);
        TrsSkin.textInRight(graphics, font, "当前时间", x + 166, y + 74, 16, TrsSkin.BLACK);
        paintAccessInput(graphics, date, x + 173, y + 30, false);
        paintAccessInput(graphics, date, x + 173, y + 52, false);
        paintAccessInput(graphics, time, x + 173, y + 74, false);
        button(graphics, "确定[Q]", x + 173, y + 100, 89, 18, true);
    }

    private void paintAccessInput(GuiGraphics graphics, String value, float x, float y, boolean focused) {
        TrsSkin.sunken(graphics, x, y, 89, 16);
        TrsSkin.rect(graphics, x + 1, y + 1, 87, 14, TrsSkin.NAVY);
        String visible = fit(value, 79);
        TrsSkin.textIn(graphics, font, visible, x + 4, y, 16, TrsSkin.WHITE);
        if (focused && (System.currentTimeMillis() / 500) % 2 == 0) {
            TrsSkin.vline(graphics, x + 4 + font.width(visible), y + 4, 8, TrsSkin.WHITE);
        }
    }

    private void focusLoginPassword() {
        if (operatorId.isBlank()) {
            editingPassword = false;
            accessError = "请输入工号。";
            return;
        }
        var player = Minecraft.getInstance().player;
        operatorName = player == null ? "售票员" : player.getName().getString();
        editingPassword = true;
        accessError = "";
    }

    private void submitAccess() {
        if (access == Access.SHIFT) {
            access = Access.SELLING;
            if (os != null) {
                var viewport = KuaYueDesktop.viewport(width, height);
                originX = viewport.clampAppX(originX, 3, W - 6);
                originY = viewport.clampAppY(originY, 3);
            }
            return;
        }
        if (access == Access.LOGIN && !editingPassword) {
            focusLoginPassword();
            return;
        }
        if (access == Access.LOGIN && refundLogin) {
            passwordInput.setLength(0);
            if (os == null) Minecraft.getInstance().setScreen(new TicketRefundScreen(ledger));
            else os.finishRefundLogin(operatorId);
            return;
        }
        if (access == Access.LOGIN && workstation != null) {
            if (emergency()) unlockCode = com.google.common.hash.Hashing.sha256().hashUnencodedChars(passwordInput);
            passwordInput.setLength(0);
            if (emergency()) {
                access = Access.SELLING;
                var viewport = KuaYueDesktop.viewport(width, height);
                originX = viewport.clampAppX(originX, 3, W - 6);
                originY = viewport.clampAppY(originY, 3);
            } else if (workstation.equals(KuaYueOsSession.RESERVATION)) os.finishReservationLogin(operatorId);
            else os.finishWorkstationLogin(workstation, operatorId);
            return;
        }
        var code = com.google.common.hash.Hashing.sha256().hashUnencodedChars(passwordInput);
        passwordInput.setLength(0);
        if (access == Access.PAUSED && !code.equals(unlockCode)) {
            accessError = "密码不正确。";
            return;
        }
        if (access == Access.LOGIN) {
            unlockCode = code;
            access = Access.SHIFT;
        } else {
            access = Access.SELLING;
        }
        accessError = "";
    }

    private void clickAccess(float mouseX, float mouseY) {
        float x = mouseX - ACCESS_X;
        float y = mouseY - ACCESS_Y;
        switch (access) {
            case LOGIN -> {
                if (inside(x, y, ACCESS_FORM_X, LOGIN_ID_Y, 89, 16)) editingPassword = false;
                if (inside(x, y, ACCESS_FORM_X, loginPasswordY(), 89, 16)) focusLoginPassword();
                if (inside(x, y, ACCESS_FORM_X, LOGIN_SUBMIT_Y, 89, 18)) submitAccess();
            }
            case SHIFT -> {
                float sx = mouseX - SHIFT_SELECTION_X;
                float sy = mouseY - SHIFT_SELECTION_Y;
                if (inside(sx, sy, 16, 36, 84, 18)) nightShift = true;
                if (inside(sx, sy, 16, 64, 84, 18)) nightShift = false;
                if (inside(sx, sy, 173, 100, 89, 18)) submitAccess();
            }
            case PAUSED -> {
                if (inside(x, y, ACCESS_FORM_X, RESUME_SUBMIT_Y, 89, 18)) submitAccess();
            }
            case SELLING -> { }
        }
    }

    private void accessKey(int key, int modifiers) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            submitAccess();
        } else if (access == Access.SHIFT) {
            switch (key) {
                case GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_KP_2 -> nightShift = true;
                case GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_KP_3 -> nightShift = false;
                case GLFW.GLFW_KEY_Q -> submitAccess();
                case GLFW.GLFW_KEY_ESCAPE -> access = Access.LOGIN;
                default -> { }
            }
        } else if (key == GLFW.GLFW_KEY_ESCAPE && access == Access.LOGIN) {
            onClose();
        } else if (access == Access.LOGIN && key == GLFW.GLFW_KEY_TAB) {
            if (editingPassword) editingPassword = false;
            else focusLoginPassword();
        } else if (access == Access.LOGIN && (modifiers & GLFW.GLFW_MOD_ALT) != 0) {
            if (key == GLFW.GLFW_KEY_G) editingPassword = false;
            if (key == GLFW.GLFW_KEY_M) focusLoginPassword();
        } else if (key == GLFW.GLFW_KEY_BACKSPACE) {
            if (access == Access.PAUSED || editingPassword) {
                if (!passwordInput.isEmpty()) passwordInput.deleteCharAt(passwordInput.length() - 1);
            } else if (!operatorId.isEmpty()) {
                operatorId = operatorId.substring(0, operatorId.length() - 1);
                operatorName = "";
                passwordInput.setLength(0);
            }
        }
    }

    private void paintMenuBar(GuiGraphics graphics) {
        float y = MENU_T;
        TrsSkin.rect(graphics, 3, y, W - 6, MENU_H, TrsSkin.SILVER);
        float x = 9;
        for (int index = 0; index < MENU_NAMES.length; index++) {
            float itemWidth = menuItemWidth(MENU_NAMES[index]);
            if (menuOpen == index) {
                TrsSkin.sunken(graphics, x, y + 1, itemWidth, MENU_H - 2);
            }
            TrsSkin.textIn(graphics, font, MENU_NAMES[index], x + 4, y + 1, MENU_H - 2, TrsSkin.BLACK);
            x += itemWidth + 2;
        }
        String clock = RailwayClock.now().format(DateTimeFormatter.ofPattern("MM月dd日HH:mm"));
        TrsSkin.textInRight(graphics, font, clock, W - 8, y, MENU_H, TrsSkin.NAVY);
        TrsSkin.hline(graphics, 3, y + MENU_H, W - 6, TrsSkin.SILVER_DARK);
        TrsSkin.hline(graphics, 3, y + MENU_H + 1, W - 6, TrsSkin.WHITE);
    }

    private float menuItemWidth(String label) {
        return Math.max(46f, font.width(label) + 11f);
    }

    private float menuLeft(int index) {
        float x = 9;
        for (int i = 0; i < index; i++) {
            x += menuItemWidth(MENU_NAMES[i]) + 2;
        }
        return x;
    }

    private List<MenuItem> visibleMenuItems(int index) {
        return MENUS.get(index).stream().filter(item -> emergency()
                        || item.action() != Action.EMERGENCY_VOUCHER && item.action() != Action.EMERGENCY_EXIT)
                .filter(item -> !emergency() || item.mode() == null || emergencyMode(item.mode()))
                .map(item -> emergency() && item.action() == Action.REFUND
                        ? MenuItem.action("应急退票[T]", item.accelerator(), Action.REFUND) : item)
                .toList();
    }

    private static boolean emergencyMode(TicketOfficeModel.Mode mode) {
        return mode == TicketOfficeModel.Mode.NORMAL || mode.isThroughSale()
                || mode.isVisa() && mode != TicketOfficeModel.Mode.ORIGIN_VISA;
    }

    private float menuWidth(int index) {
        float width = 110f;
        for (MenuItem item : visibleMenuItems(index)) {
            if (item.divider()) {
                continue;
            }
            float needed = font.width(item.label()) + font.width(item.accelerator()) + 34f;
            width = Math.max(width, needed);
        }
        return width;
    }

    private List<MenuRow> menuRows(int index) {
        return menuLayout.get(index);
    }

    private List<MenuRow> buildMenuRows(int index) {
        List<MenuRow> result = new ArrayList<>();
        float x = menuLeft(index);
        float y = MENU_T + MENU_H;
        float width = menuWidth(index);
        for (MenuItem item : visibleMenuItems(index)) {
            if (item.divider()) {
                result.add(new MenuRow(item, x, y, width, 5f));
                y += 5f;
            } else {
                result.add(new MenuRow(item, x, y, width, MENU_ITEM_H));
                y += MENU_ITEM_H;
            }
        }
        return List.copyOf(result);
    }

    private void paintMenu(GuiGraphics graphics) {
        List<MenuRow> entries = menuRows(menuOpen);
        if (entries.isEmpty()) {
            return;
        }
        MenuRow first = entries.get(0);
        MenuRow last = entries.get(entries.size() - 1);
        float x = first.x();
        float y = first.y();
        float width = first.width();
        float height = last.y() + last.height() - y;
        TrsSkin.rect(graphics, x, y, width, height, TrsSkin.SILVER);
        TrsSkin.raised(graphics, x, y, width, height);
        TrsSkin.rect(graphics, x + 2, y + 2, width - 4, height - 4, TrsSkin.SILVER);
        for (MenuRow row : entries) {
            MenuItem item = row.item();
            if (item.divider()) {
                TrsSkin.hline(graphics, row.x() + 3, row.y() + 2, row.width() - 6, TrsSkin.SILVER_DARK);
                TrsSkin.hline(graphics, row.x() + 3, row.y() + 3, row.width() - 6, TrsSkin.WHITE);
                continue;
            }
            boolean highlight = entries.indexOf(row) == submenuHighlight;
            if (highlight) {
                TrsSkin.rect(graphics, row.x() + 3, row.y(), row.width() - 6, row.height(), TrsSkin.NAVY);
            }
            int color = highlight ? TrsSkin.WHITE : TrsSkin.BLACK;
            TrsSkin.textIn(graphics, font, item.label(), row.x() + 6, row.y(), row.height(), color);
            TrsSkin.textInRight(graphics, font, item.accelerator(), row.x() + row.width() - 6, row.y(),
                    row.height(), highlight ? TrsSkin.WHITE : TrsSkin.SILVER_DARK);
        }
    }

    private List<Box> boxes() {
        if (mode.isThroughSale() || mode == TicketOfficeModel.Mode.VIA) {
            Box ticketField = mode == TicketOfficeModel.Mode.VIA
                    ? new Box(Entry.CHILD, fareCaption(), 412, 477)
                    : new Box(Entry.TYPE, fareCaption(), 412, 477);
            return List.of(
                    new Box(Entry.DATE, "F1.日期", 9, 85),
                    new Box(Entry.TRAIN, "F2.车次", 87, 155),
                    new Box(Entry.FROM, "F3.乘车站", 157, 225),
                    new Box(Entry.TO, "F4.换乘站", 227, 290),
                    new Box(Entry.LEG, "接续车次", 292, 340),
                    new Box(Entry.TERMINUS, "F6.终到站", 342, 410),
                    ticketField);
        }
        if (mode.isVisa() || mode == TicketOfficeModel.Mode.CHILD) {
            return List.of(
                    new Box(Entry.DATE, "F1.日期", 9, 79),
                    new Box(Entry.TRAIN, "F2.车次", 81, 149),
                    new Box(Entry.FROM, "F3.发站", 151, 222),
                    new Box(Entry.TO, "F4.到站", 224, 294),
                    new Box(Entry.ORIGINAL, "F6.原票号", 296, 399),
                    new Box(Entry.TYPE, fareCaption(), 401, 477));
        }
        return List.of(
                new Box(Entry.DATE, "F1.日 期", 9, 89),
                new Box(Entry.TRAIN, "F2.车次", 91, 171),
                new Box(Entry.FROM, "F3.发 站", 174, 266),
                new Box(Entry.TO, "F4.到 站", 268, 358),
                new Box(Entry.TYPE, fareCaption(), 360, 477));
    }

    private String fareCaption() {
        if (mode == TicketOfficeModel.Mode.CHILD || mode.isVisa()) return "F5.张数";
        StringBuilder caption = new StringBuilder("F5.");
        for (FareKind kind : fareKinds()) {
            if (hasFareQuantity(kind) || (kind == fareKind && active == fareEntry())) {
                caption.append(kind.caption);
            }
        }
        return caption.length() == 3 ? "F5.票种票额" : caption.toString();
    }

    private String fareQuantity(FareKind kind) {
        return kind == fareKind ? values.get(fareEntry()) : fareQuantities.getOrDefault(kind, "");
    }

    private boolean hasFareQuantity(FareKind kind) {
        String quantity = fareQuantity(kind);
        return !quantity.isBlank() && quantity.chars().anyMatch(digit -> digit != '0');
    }

    private Entry fareEntry() {
        return mode == TicketOfficeModel.Mode.VIA ? Entry.CHILD : Entry.TYPE;
    }

    private void cycleFareKind(int direction) {
        fareQuantities.put(fareKind, values.get(active));
        List<FareKind> kinds = fareKinds();
        fareKind = kinds.get(Math.floorMod(kinds.indexOf(fareKind) + direction, kinds.size()));
        String quantity = fareQuantities.getOrDefault(fareKind, "");
        values.put(active, quantity);
        carets.put(active, quantity.length());
        selectEntryText();
    }

    private List<FareKind> fareKinds() {
        if (mode.isVisa() || mode == TicketOfficeModel.Mode.CHILD) return List.of(FareKind.FULL);
        return mode.isThroughSale() ? FareKind.THROUGH_KINDS : List.of(FareKind.values());
    }

    private void paintEntries(GuiGraphics graphics) {
        TrsSkin.rect(graphics, 3, FKEY_T, W - 6, FKEY_H + ENTRY_H + 2, TrsSkin.SILVER);
        for (Box box : boxes()) {
            String caption = font.plainSubstrByWidth(box.caption(), (int) box.width() - 4);
            TrsSkin.text(graphics, font, caption, box.x1() + 2, FKEY_T + 4, TrsSkin.TEAL);
            paintEntry(graphics, box);
        }
    }

    private void paintEntry(GuiGraphics graphics, Box box) {
        float y = ENTRY_T;
        TrsSkin.sunken(graphics, box.x1(), y, box.width(), ENTRY_H);
        TrsSkin.rect(graphics, box.x1() + 1, y + 1, box.width() - 2, ENTRY_H - 2, TrsSkin.FIELD_BG);
        String value = values.get(box.entry());
        float textX = box.x1() + 4;
        float textY = y + (ENTRY_H - 8) / 2f;
        boolean focused = dialog == null && active == box.entry();
        if (box.entry() == fareEntry() && (!focused || isSeatPopup())) {
            String quantities = String.join(" ", fareKinds().stream()
                    .filter(this::hasFareQuantity).map(this::fareQuantity).toList());
            TrsSkin.text(graphics, font, font.plainSubstrByWidth(quantities, (int) box.width() - 8),
                    textX, textY, TrsSkin.BLACK);
            return;
        }
        if (focused && selecting) {
            int caret = Math.min(carets.get(box.entry()), value.length());
            int from = Math.min(selectionAnchor, caret);
            int to = Math.max(selectionAnchor, caret);
            String pre = value.substring(0, from);
            String chosen = value.substring(from, to);
            String post = value.substring(to);
            TrsSkin.text(graphics, font, pre, textX, textY, TrsSkin.BLACK);
            float chosenX = textX + font.width(pre);
            TrsSkin.rect(graphics, chosenX - 1, y + 4, font.width(chosen) + 1, ENTRY_H - 8, TrsSkin.NAVY);
            TrsSkin.text(graphics, font, chosen, chosenX, textY, TrsSkin.WHITE);
            TrsSkin.text(graphics, font, post, chosenX + font.width(chosen), textY, TrsSkin.BLACK);
        } else {
            TrsSkin.text(graphics, font, value, textX, textY, TrsSkin.BLACK);
        }
        if (focused && (System.currentTimeMillis() / 500) % 2 == 0) {
            int caret = Math.min(carets.get(box.entry()), value.length());
            float caretX = textX + font.width(value.substring(0, caret));
            TrsSkin.rect(graphics, caretX, y + 5, 1, ENTRY_H - 10, TrsSkin.BLACK);
        }
    }

    private float cellRight() {
        return (rows.size() > visibleRows() ? SCROLL_X : GRID_R - 1f) - 1f;
    }

    private float columnLeft(int column) {
        float last = COLUMN_X[COLUMN_X.length - 1];
        float available = cellRight() - STATUS_COLUMN_WIDTH - CELL_L;
        return CELL_L + Math.round((COLUMN_X[column] - CELL_L) * available / (last - CELL_L));
    }

    private float columnRight(int column) {
        return column + 1 < COLUMN_X.length ? columnLeft(column + 1) : cellRight();
    }

    private void paintGrid(GuiGraphics graphics) {
        paintGridFrame(graphics);
        for (int column = 0; column < COLUMNS.length; column++) {
            paintGridHeading(graphics, COLUMNS[column], columnLeft(column), columnRight(column), column > 0);
        }

        int visible = visibleRows();
        int first = Math.max(0, Math.min(rowScroll, Math.max(0, rows.size() - visible)));
        for (int slot = 0; slot < visible && first + slot < rows.size(); slot++) {
            paintGridRow(graphics, rows.get(first + slot), first + slot, HEAD_T + HEAD_H + slot * ROW_H);
        }
        paintScrollbar(graphics);
    }

    private void paintGridFrame(GuiGraphics graphics) {
        TrsSkin.sunken(graphics, CELL_L - 2, HEAD_T, GRID_R - CELL_L + 2, LIST_B - HEAD_T + 1);
        TrsSkin.rect(graphics, CELL_L - 1, HEAD_T + 1, GRID_R - CELL_L, HEAD_H - 1, TrsSkin.SILVER);
        TrsSkin.hline(graphics, CELL_L - 1, HEAD_T + HEAD_H - 1, GRID_R - CELL_L, TrsSkin.SILVER_DARK);
        TrsSkin.rect(graphics, CELL_L - 1, LIST_T, GRID_R - CELL_L, LIST_B - LIST_T, TrsSkin.SILVER);
    }

    private void paintGridHeading(GuiGraphics graphics, String heading, float left, float right, boolean separator) {
        TrsSkin.textInCentered(graphics, font, heading, (left + right) / 2f, HEAD_T + 1, HEAD_H - 2, TrsSkin.BLACK);
        if (separator) {
            TrsSkin.vline(graphics, left, HEAD_T + 2, HEAD_H - 3, TrsSkin.SILVER_DARK);
            TrsSkin.vline(graphics, left + 1, HEAD_T + 2, HEAD_H - 3, TrsSkin.WHITE);
        }
    }

    private void paintGridRow(GuiGraphics graphics, GridRow row, int index, float y) {
        boolean highlight = row.selected || gridSelection == index;
        if (highlight) {
            TrsSkin.rect(graphics, CELL_L - 1, y, cellRight() - CELL_L + 2, ROW_H, TrsSkin.NAVY);
        }
        String[] cells = {
                Integer.toString(index + 1),
                TicketOfficeModel.shortDate(row.date),
                row.train.number(),
                row.from,
                row.train.depart(),
                row.to,
                row.train.arrivalOn(row.date),
                row.seat.coach(),
                row.seat.number(),
                row.fareKind == FareKind.FREE ? "-" : row.seat.seatClass(),
                TicketOfficeModel.formatMoney(row.price()),
                row.connection != null ? row.connection.train().to() : row.original.isEmpty() ? "-" : row.original,
                row.ticketKind(),
                "",
                row.issued ? "V" : ""};
        int color = highlight ? TrsSkin.WHITE : TrsSkin.BLACK;
        for (int column = 0; column < COLUMNS.length; column++) {
            float x1 = columnLeft(column);
            float x2 = columnRight(column);
            String cell = cells[column];
            if (!cell.isEmpty()) {
                if (column == 6) {
                    paintTimeCell(graphics, cell, x1, x2, y, color);
                } else if (column == COLUMNS.length - 1) {
                    TrsSkin.textInCentered(graphics, font, cell, (x1 + x2) / 2f, y, ROW_H,
                            highlight ? TrsSkin.WHITE : TrsSkin.RED);
                } else if (COLUMN_NUMERIC[column]) {
                    TrsSkin.textInRight(graphics, font, cell, x2 - 3, y, ROW_H, color);
                } else {
                    TrsSkin.textIn(graphics, font, fit(cell, x2 - x1 - 3), x1 + 2, y, ROW_H, color);
                }
            }
            if (column > 0 && !highlight) {
                TrsSkin.vline(graphics, x1, y + 1, ROW_H - 1, TrsSkin.GRID);
            }
        }
        if (!highlight) {
            TrsSkin.hline(graphics, CELL_L - 1, y + ROW_H - 1, cellRight() - CELL_L + 2, TrsSkin.GRID);
        }
    }

    private int visibleRows() {
        return (int) ((LIST_B - HEAD_T - HEAD_H - 2) / ROW_H);
    }

    private void paintScrollbar(GuiGraphics graphics) {
        paintScrollbar(graphics, rows.size(), rowScroll);
    }

    private void paintScrollbar(GuiGraphics graphics, int rowCount, int scroll) {
        int visible = visibleRows();
        if (rowCount <= visible) {
            return;
        }
        float x = SCROLL_X;
        float top = HEAD_T + HEAD_H;
        float bottom = LIST_B;
        TrsSkin.rect(graphics, x, top, SCROLL_W, bottom - top, TrsSkin.SILVER);
        TrsSkin.raised(graphics, x, top, SCROLL_W, 11);
        TrsSkin.textInCentered(graphics, font, "^", x + SCROLL_W / 2f, top, 11, TrsSkin.BLACK);
        TrsSkin.raised(graphics, x, bottom - 11, SCROLL_W, 11);
        TrsSkin.textInCentered(graphics, font, "v", x + SCROLL_W / 2f, bottom - 11, 11, TrsSkin.BLACK);
        float trackTop = top + 12;
        float trackHeight = Math.max(1f, bottom - 11 - trackTop - 1);
        TrsSkin.rect(graphics, x + 1, trackTop, SCROLL_W - 2, trackHeight, 0xFFE4E4E4);
        float thumbHeight = Math.max(10f, trackHeight * visible / rowCount);
        float thumbTop = trackTop + (trackHeight - thumbHeight) * scroll / (rowCount - visible);
        TrsSkin.raised(graphics, x + 1, thumbTop, SCROLL_W - 2, thumbHeight);
    }

    private void paintTotals(GuiGraphics graphics) {
        float y = TOTAL_T + 4;
        int printed = 0;
        double printedMoney = 0;
        int batch = 0;
        double batchMoney = 0;
        for (GridRow row : rows) {
            if (row.issued) {
                printed++;
                printedMoney += row.price();
            }
            if (row.selected || row.issued) {
                batch++;
                batchMoney += row.price();
            }
        }
        TrsSkin.text(graphics, font, "已制", 62, y, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, Integer.toString(printed), 92, y, TrsSkin.NAVY);
        TrsSkin.text(graphics, font, "张", 106, y, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, "票价", 122, y, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, TicketOfficeModel.formatMoney(printedMoney), 152, y, TrsSkin.NAVY);
        TrsSkin.text(graphics, font, "元", 190, y, TrsSkin.BLACK);

        TrsSkin.text(graphics, font, "共", 268, y, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, Integer.toString(batch), 282, y, TrsSkin.NAVY);
        TrsSkin.text(graphics, font, "张", 296, y, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, "票价", 312, y, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, TicketOfficeModel.formatMoney(batchMoney), 342, y, TrsSkin.NAVY);
        TrsSkin.text(graphics, font, "元", 380, y, TrsSkin.BLACK);
    }

    private void paintButtons(GuiGraphics graphics) {
        float row1 = BUTTON_T;
        boolean pending = pendingCount() > 0;
        button(graphics, seatFilter + "[R]", 13, row1, 75, 18, hasConfirmedTrain());
        button(graphics, "印票[N]", PRINT_X, row1, PRINT_WIDTH, BUTTON_HEIGHT, pending);
        boolean completed = hasCompletedBatch();
        button(graphics, completed ? "下一笔[F2]" : "取消[E]", 159, row1, 67, 18, pending || completed);
        TrsSkin.textIn(graphics, font, "其 它", 234, row1, 18, TrsSkin.BLACK);
        paintSubField(graphics, Entry.OTHER, 268, row1, 69, 18);
        TrsSkin.textIn(graphics, font, "应收:", 341, row1, 18, TrsSkin.BLACK);
        double batchMoney = rows.stream().filter(row -> row.selected || row.issued).mapToDouble(GridRow::price).sum();
        TrsSkin.text(graphics, font, TicketOfficeModel.formatMoney(batchMoney), 366, row1 + 5,
                TrsSkin.NAVY);

        float row2 = row1 + 20;
        button(graphics, "刷卡[Ctrl+4]", 13, row2, 74, 18, pending && !cardPaid);
        String nextTicketLabel = "下一张票号：";
        TrsSkin.textIn(graphics, font, nextTicketLabel, 95, row2, 18, TrsSkin.BLACK);
        float ticketNumberX = 95 + font.width(nextTicketLabel) + 4;
        String nextNumber = displayNextTicket();
        TrsSkin.sunken(graphics, ticketNumberX, row2 + 2, Math.max(54, font.width(nextNumber) + 8), 14);
        TrsSkin.textIn(graphics, font, nextNumber, ticketNumberX + 4, row2, 18, TrsSkin.RED);
        TrsSkin.textIn(graphics, font, "收 款", 234, row2, 18, TrsSkin.BLACK);
        paintSubField(graphics, Entry.MONEY, 268, row2, 69, 18);

        float row3 = row2 + 20;
        if (mode == TicketOfficeModel.Mode.DISCOUNT) {
            TrsSkin.textIn(graphics, font, "指定优惠[1]", 13, row3, 18, TrsSkin.BLACK);
            TrsSkin.sunken(graphics, 70, row3 + 3, 18, 13);
            TrsSkin.rect(graphics, 71, row3 + 4, 16, 11, TrsSkin.FIELD_BG);
            TrsSkin.textInCentered(graphics, font, discount ? "是" : "否", 79, row3 + 3, 13, TrsSkin.NAVY);
            TrsSkin.textIn(graphics, font, "优惠方式[2]", 94, row3, 18, TrsSkin.BLACK);
            TrsSkin.sunken(graphics, 147, row3 + 2, 80, 15);
            TrsSkin.rect(graphics, 148, row3 + 3, 78, 13, TrsSkin.FIELD_BG);
            TrsSkin.textIn(graphics, font, values.get(Entry.DISCOUNT), 151, row3 + 2, 15, TrsSkin.BLACK);
        }
        TrsSkin.textRight(graphics, font, "响应时间" + lastResponseMs + "毫秒", W - 8, row3 + 8, TrsSkin.SILVER_DARK);
    }

    private void paintSubField(GuiGraphics graphics, Entry entry, float x, float y, float width, float height) {
        TrsSkin.sunken(graphics, x, y, width, height);
        TrsSkin.rect(graphics, x + 1, y + 1, width - 2, height - 2, TrsSkin.FIELD_BG);
        String value = values.get(entry);
        TrsSkin.textIn(graphics, font, value, x + 4, y, height, TrsSkin.BLACK);
        if (active == entry && (System.currentTimeMillis() / 500) % 2 == 0) {
            int caret = Math.min(carets.get(entry), value.length());
            TrsSkin.rect(graphics, x + 4 + font.width(value.substring(0, caret)), y + 4, 1, height - 8,
                    TrsSkin.BLACK);
        }
    }

    private void button(GuiGraphics graphics, String label, float x, float y, float width, float height,
                        boolean enabled) {
        TrsSkin.button(graphics, font, label, x, y, width, height, enabled,
                enabled && pressedAt(x, y, width, height));
    }

    private boolean pressedAt(float x, float y, float width, float height) {
        return mouseDown && inside(pointerX, pointerY, x, y, width, height);
    }

    private int pendingCount() {
        int count = 0;
        for (GridRow row : rows) {
            if (row.selected && !row.issued) {
                count++;
            }
        }
        return count;
    }

    private double pendingMoney() {
        double total = 0;
        for (GridRow row : rows) {
            if (row.selected && !row.issued) {
                total += row.price();
            }
        }
        return total;
    }

    private String fit(String value, float maxWidth) {
        if (font.width(value) <= maxWidth) {
            return value;
        }
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < value.length(); index++) {
            if (font.width(builder.toString() + value.charAt(index)) > maxWidth) {
                break;
            }
            builder.append(value.charAt(index));
        }
        return builder.toString();
    }

    // ---------------------------------------------------------------- popups
    private void paintTimeCell(GuiGraphics graphics, String value, float left, float right, float y, int color) {
        float center = (left + right) / 2;
        int split = value.indexOf(' ');
        if (split < 0 || font.width(value) <= right - left - 3) {
            TrsSkin.textInCentered(graphics, font, value, center, y, ROW_H, color);
            return;
        }
        // The sTRS grid has fixed, five-character time columns.
        graphics.pose().pushPose();
        graphics.pose().translate(center, y + 1, 0);
        graphics.pose().scale(.8f, .8f, 1);
        TrsSkin.textCentered(graphics, font, value.substring(0, split), 0, 0, color);
        TrsSkin.textCentered(graphics, font, value.substring(split + 1), 0, 9, color);
        graphics.pose().popPose();
    }

    private void paintAvailabilityGrid(GuiGraphics graphics) {
        float left = CELL_L - 1;
        float right = routeTrainChoices.size() > visibleRows() ? SCROLL_X : GRID_R - 1;
        float width = right - CELL_L;
        paintGridFrame(graphics);
        float totalWidth = 0;
        for (int columnWidth : AVAILABILITY_WIDTHS) totalWidth += columnWidth;
        float[] edges = new float[AVAILABILITY_COLUMNS.length + 1];
        edges[0] = CELL_L;
        for (int column = 0; column < AVAILABILITY_COLUMNS.length; column++) {
            edges[column + 1] = edges[column] + width * AVAILABILITY_WIDTHS[column] / totalWidth;
            paintGridHeading(graphics, AVAILABILITY_COLUMNS[column], edges[column], edges[column + 1], column > 0);
        }
        for (int slot = 0; slot < visibleRows() && popupScroll + slot < routeTrainChoices.size(); slot++) {
            int index = popupScroll + slot;
            Train train = routeTrainChoices.get(index);
            float y = LIST_T + slot * ROW_H;
            boolean selected = index == popupIndex;
            int color = selected ? TrsSkin.WHITE : TrsSkin.BLACK;
            if (selected) TrsSkin.rect(graphics, left, y, right - left, ROW_H, TrsSkin.NAVY);
            String[] cells = {String.format(Locale.ROOT, "%03d", index + 1), train.number(), train.from(),
                    train.departureOn(values.get(Entry.DATE)), train.to(), train.arrivalOn(values.get(Entry.DATE))};
            for (int column = 0; column < AVAILABILITY_COLUMNS.length; column++) {
                float x = edges[column];
                float cellWidth = edges[column + 1] - x;
                String value = column < cells.length ? cells[column] : availability(train, AVAILABILITY_COLUMNS[column]);
                if (column == 3 || column == 5) {
                    paintTimeCell(graphics, value, x, edges[column + 1], y, color);
                } else {
                    TrsSkin.textInCentered(graphics, font, fit(value, cellWidth - 4), x + cellWidth / 2, y, ROW_H, color);
                }
                if (column > 0 && !selected) TrsSkin.vline(graphics, x, y + 1, ROW_H - 1, TrsSkin.GRID);
            }
            if (!selected) TrsSkin.hline(graphics, left, y + ROW_H - 1, right - left, TrsSkin.GRID);
        }
        paintScrollbar(graphics, routeTrainChoices.size(), popupScroll);
    }

    private String availability(Train train, String seatClass) {
        for (var fare : train.fares()) {
            if (fare.seatClass().equals(seatClass)) return Integer.toString(
                    ledger.remaining(train, values.get(Entry.DATE), fare));
        }
        return "";
    }

    private void paintPopup(GuiGraphics graphics) {
        float[] bounds = popupBounds();
        float x = bounds[0];
        float y = bounds[1];
        float width = bounds[2];
        float height = bounds[3];
        int background = isSeatPopup() ? TrsSkin.SILVER : TrsSkin.FIELD_BG;
        TrsSkin.rect(graphics, x, y, width, height, background);
        TrsSkin.raised(graphics, x, y, width, height);
        TrsSkin.rect(graphics, x + 2, y + 2, width - 4, height - 4, background);
        int visible = popupVisibleRows();
        for (int slot = 0; slot < visible && popupScroll + slot < popupItems.size(); slot++) {
            int index = popupScroll + slot;
            float rowY = y + 2 + slot * 14f;
            boolean highlight = index == popupIndex;
            if (highlight) {
                TrsSkin.rect(graphics, x + 2, rowY, width - 4, 14, TrsSkin.NAVY);
            }
            String caption = popupItems.get(index);
            if (isSeatPopup()) caption = SEAT_CODES.charAt(index) + "     " + caption;
            if (isStationEntry(popupEntry)) {
                var station = TicketOfficeModel.stationByName(caption);
                caption += "   " + station.pinyinCode() + "   -" + station.telegraphCode();
            }
            TrsSkin.text(graphics, font, caption, x + 6, rowY + 3,
                    highlight ? TrsSkin.WHITE : TrsSkin.BLACK);
        }
        if (popupItems.size() > visible) {
            TrsSkin.rect(graphics, x + width - 13, y + 2, 11, height - 4, TrsSkin.SILVER);
            TrsSkin.raised(graphics, x + width - 13, y + 2, 11, 10);
            TrsSkin.textInCentered(graphics, font, "^", x + width - 7.5f, y + 2, 10, TrsSkin.BLACK);
            TrsSkin.raised(graphics, x + width - 13, y + height - 12, 11, 10);
            TrsSkin.textInCentered(graphics, font, "v", x + width - 7.5f, y + height - 12, 10, TrsSkin.BLACK);
            float trackTop = y + 13;
            float trackHeight = height - 26;
            float thumbHeight = Math.max(8f, trackHeight * visible / popupItems.size());
            float thumbTop = trackTop + (trackHeight - thumbHeight) * popupScroll
                    / Math.max(1f, popupItems.size() - visible);
            TrsSkin.raised(graphics, x + width - 12, thumbTop, 9, thumbHeight);
        }
    }

    private float[] popupBounds() {
        Box box = boxFor(popupEntry);
        float x = box == null ? 9 : box.x1();
        if (isSeatPopup()) x = CELL_L;
        float width = isSeatPopup() ? 90 : Math.max(box == null ? 110 : box.width() + 26, 96);
        if (isStationEntry(popupEntry)) width = Math.max(width, 148);
        x = Math.min(x, W - width - 5);
        int visible = popupVisibleRows();
        float height = 4 + visible * 14f;
        float y = ENTRY_T + ENTRY_H + 2;
        if (y + height > LIST_B) {
            height = LIST_B - y - 2;
        }
        return new float[]{x, y, width, height};
    }

    private int popupVisibleRows() {
        if (popupEntry == Entry.TRAIN) return visibleRows();
        return Math.min(12, Math.max(3, popupItems == null ? 3 : popupItems.size()));
    }

    private Box boxFor(Entry entry) {
        for (Box box : boxes()) {
            if (box.entry() == entry) {
                return box;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- child windows
    private float[] childBounds() {
        return child == Child.BALANCE ? new float[]{90, 120, 300, 150} : new float[]{70, 110, 340, 170};
    }

    private void paintChild(GuiGraphics graphics) {
        float[] bounds = childBounds();
        float x = bounds[0];
        float y = bounds[1];
        float width = bounds[2];
        float height = bounds[3];
        TrsSkin.rect(graphics, x, y, width, height, TrsSkin.SILVER);
        TrsSkin.outline(graphics, x, y, width, height, TrsSkin.BLACK);
        float titleHeight = 15;
        TrsSkin.titleBar(graphics, x + 1, y + 1, width - 2, titleHeight, true);
        String title = child == Child.BALANCE ? "车次余额查询" : "售票查询";
        TrsSkin.text(graphics, font, title, x + 5, y + 5, TrsSkin.WHITE);
        float closeX = x + width - 16;
        TrsSkin.closeButton(graphics, closeX, y + 2, 13, 13, pressedAt(closeX, y + 2, 13, 13));

        if (child == Child.BALANCE) {
            paintBalanceChild(graphics, x, y + titleHeight + 2, width, height - titleHeight - 3);
        } else {
            paintSalesChild(graphics, x, y + titleHeight + 2, width, height - titleHeight - 3);
        }
    }

    private void paintBalanceChild(GuiGraphics graphics, float x, float y, float width, float height) {
        TrsSkin.rect(graphics, x + 1, y, width - 2, height, TrsSkin.SILVER);
        String[] columns = {"车次", "发站", "发点", "到站", "席别", "总数"};
        float[] left = {x + 6, x + 46, x + 92, x + 161, x + 206, x + 254};
        TrsSkin.sunken(graphics, x + 4, y + 3, width - 8, 15);
        TrsSkin.rect(graphics, x + 5, y + 4, width - 10, 13, TrsSkin.SILVER);
        for (int column = 0; column < columns.length; column++) {
            TrsSkin.text(graphics, font, columns[column], left[column], y + 7, TrsSkin.BLACK);
        }
        Train train = TicketOfficeModel.byNumber(values.get(Entry.TRAIN));
        float rowY = y + 20;
        if (train != null) {
            for (Fare fare : train.fares()) {
                if (rowY > y + height - 18) {
                    break;
                }
                TrsSkin.text(graphics, font, train.number(), left[0], rowY, TrsSkin.BLACK);
                TrsSkin.text(graphics, font, train.from(), left[1], rowY, TrsSkin.BLACK);
                TrsSkin.text(graphics, font, train.departureOn(values.get(Entry.DATE)), left[2], rowY, TrsSkin.BLACK);
                TrsSkin.text(graphics, font, train.to(), left[3], rowY, TrsSkin.BLACK);
                TrsSkin.text(graphics, font, fare.seatClass(), left[4], rowY, TrsSkin.BLACK);
                TrsSkin.textRight(graphics, font, Integer.toString(fare.remaining()), x + width - 12, rowY,
                        TrsSkin.BLACK);
                TrsSkin.hline(graphics, x + 4, rowY + 10, width - 8, TrsSkin.GRID);
                rowY += 14;
            }
        }
    }

    private void paintSalesChild(GuiGraphics graphics, float x, float y, float width, float height) {
        TrsSkin.rect(graphics, x + 1, y, width - 2, height, TrsSkin.SILVER);
        String[] columns = {"票号", "日期", "车次", "发站", "到站", "席别", "票价"};
        float[] left = {x + 6, x + 62, x + 108, x + 150, x + 196, x + 240, x + 284};
        TrsSkin.sunken(graphics, x + 4, y + 3, width - 8, 15);
        TrsSkin.rect(graphics, x + 5, y + 4, width - 10, 13, TrsSkin.SILVER);
        for (int column = 0; column < columns.length; column++) {
            TrsSkin.text(graphics, font, columns[column], left[column], y + 7, TrsSkin.BLACK);
        }
        float rowY = y + 20;
        if (issued.isEmpty()) {
            TrsSkin.text(graphics, font, "本次当班尚未制票。", x + 8, rowY + 4, TrsSkin.SILVER_DARK);
            return;
        }
        for (int index = issued.size() - 1; index >= 0 && rowY < y + height - 18; index--) {
            Issued ticket = issued.get(index);
            TrsSkin.text(graphics, font, ticket.number(), left[0], rowY, TrsSkin.BLACK);
            TrsSkin.text(graphics, font, TicketOfficeModel.shortDate(ticket.date()), left[1], rowY, TrsSkin.BLACK);
            TrsSkin.text(graphics, font, ticket.train(), left[2], rowY, TrsSkin.BLACK);
            TrsSkin.text(graphics, font, ticket.from(), left[3], rowY, TrsSkin.BLACK);
            TrsSkin.text(graphics, font, ticket.to(), left[4], rowY, TrsSkin.BLACK);
            TrsSkin.text(graphics, font, ticket.seatClass(), left[5], rowY, TrsSkin.BLACK);
            TrsSkin.textRight(graphics, font, TicketOfficeModel.formatMoney(ticket.price()), x + width - 12, rowY,
                    TrsSkin.BLACK);
            TrsSkin.hline(graphics, x + 4, rowY + 10, width - 8, TrsSkin.GRID);
            rowY += 14;
        }
    }

    // ---------------------------------------------------------------- dialogs
    private float[] dialogBounds() {
        float width;
        float height;
        switch (dialog) {
            case SEAT -> {
                width = 210;
                height = 168;
            }
            case PAY -> {
                width = 210;
                height = 108;
            }
            case TICKET -> {
                width = 300;
                height = 234;
            }
            case ABOUT -> {
                width = 286;
                height = 130;
            }
            case SHIFT -> {
                width = 270;
                height = 176;
            }
            default -> {
                width = Math.max(200, dialogMessageWidth() + 40);
                height = 76 + dialogLines.size() * 12;
            }
        }
        return new float[]{(W - width) / 2f, (H - height) / 2f, width, height};
    }

    private float dialogMessageWidth() {
        float width = 0;
        for (String line : dialogLines) {
            width = Math.max(width, font.width(line));
        }
        return width;
    }

    private void paintDialog(GuiGraphics graphics) {
        if (dialog.isCardPayment()) {
            paintCardPayment(graphics);
            return;
        }
        if (dialog == DialogKind.SHIFT) {
            paintShiftForm(graphics);
            return;
        }
        float[] bounds = dialogBounds();
        float x = bounds[0];
        float y = bounds[1];
        float width = bounds[2];
        float height = bounds[3];
        TrsSkin.rect(graphics, 0, 0, W, H, 0x40000000);
        TrsSkin.rect(graphics, x, y, width, height, TrsSkin.SILVER);
        TrsSkin.raised(graphics, x, y, width, height);
        TrsSkin.rect(graphics, x + 2, y + 2, width - 4, height - 4, TrsSkin.SILVER);
        TrsSkin.titleBar(graphics, x + 2, y + 2, width - 4, 14, true);
        TrsSkin.text(graphics, font, dialogTitle, x + 6, y + 6, TrsSkin.WHITE);
        float closeX = x + width - 16;
        TrsSkin.closeButton(graphics, closeX, y + 4, 12, 11, pressedAt(closeX, y + 4, 12, 11));

        float body = y + 20;
        switch (dialog) {
            case SEAT -> paintSeatBody(graphics, x, body, width, height);
            case PAY -> paintPayBody(graphics, x, body, width, height);
            case TICKET -> paintTicketBody(graphics, x, body, width);
            case ABOUT -> paintAboutBody(graphics, x, body, width);
            default -> paintMessageBody(graphics, x, body, width, height);
        }
        paintDialogButtons(graphics, x, y, width, height);
    }

    private void paintAboutBody(GuiGraphics graphics, float x, float y, float width) {
        int pictureX = Math.round(x + 12);
        int pictureY = Math.round(y + 9);
        TrsSkin.sunken(graphics, pictureX - 2, pictureY - 2, 103, 65);
        graphics.blit(TrsSkin.STATION_ART, pictureX, pictureY, 99, 61, 155, 55, 420, 259, 687, 515);
        float textX = x + 124;
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(textX, y + 10, 0);
        pose.scale(1.5f, 1.5f, 1f);
        TrsSkin.text(graphics, font, "TRS V5.0", 0, 0, TrsSkin.NAVY);
        pose.popPose();
        TrsSkin.text(graphics, font, "铁路客票发售和预订系统", textX, y + 28, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, "售票窗口程序  版本 5.0", textX, y + 43, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, "郑州站 101号窗口", textX, y + 58, TrsSkin.BLACK);
        TrsSkin.hline(graphics, x + 12, y + 80, width - 24, TrsSkin.SILVER_DARK);
        TrsSkin.hline(graphics, x + 12, y + 81, width - 24, TrsSkin.WHITE);
        TrsSkin.text(graphics, font, "KuaYue Team (C) 2026", x + 12, y + 92, TrsSkin.SILVER_DARKER);
    }

    private static final float CARD_X = (W - 216) / 2;
    private static final float CARD_Y = 98;
    private static final int CARD_PANEL = 0xFFE1E1E1;

    private void paintCardPayment(GuiGraphics graphics) {
        float x = CARD_X;
        float y = CARD_Y;
        if (dialog == DialogKind.CARD_METHOD) {
            TrsSkin.rect(graphics, x, y + 25, 216, 88, CARD_PANEL);
            button(graphics, "银行卡支付[C]", x + 12, y + 40, 82, 28, true);
            button(graphics, "积分支付[J]", x + 125, y + 40, 77, 28, true);
            TrsSkin.textCentered(graphics, font, "请选择支付方式", x + 108, y + 85, TrsSkin.RED);
            return;
        }
        boolean complete = dialog != DialogKind.CARD_DEBIT;
        TrsSkin.rect(graphics, x, y, 216, 171, CARD_PANEL);
        String amount = String.format(Locale.ROOT, "%.2f", dialogAmount);
        String[] labels = {"POS类型[S]", "卡类型[T]", "扣款金额[A]", "应收金额", "已收金额", "相差金额"};
        String[] amounts = {pointsPayment ? "积分终端" : "POS1-银行卡", pointsPayment ? "积分卡" : "银行卡",
                amount, amount, "0.00", amount};
        for (int index = 0; index < labels.length; index++) {
            float top = y + 18 + index * 17;
            TrsSkin.textIn(graphics, font, labels[index], x + 18, top, 14, TrsSkin.BLACK);
            if (index < 3) {
                TrsSkin.sunken(graphics, x + 103, top, 87, 14);
                TrsSkin.rect(graphics, x + 104, top + 1, 85, 12, complete ? TrsSkin.SILVER : TrsSkin.FIELD_BG);
            }
            if (index < 2) {
                int color = complete ? TrsSkin.SILVER_DARK : TrsSkin.BLACK;
                TrsSkin.textIn(graphics, font, amounts[index], x + 106, top, 14, color);
                TrsSkin.textInCentered(graphics, font, "▾", x + 182, top, 14, color);
            } else {
                TrsSkin.textInRight(graphics, font, amounts[index], x + 188, top, 14, TrsSkin.BLACK);
                TrsSkin.textIn(graphics, font, "元", x + 192, top, 14, TrsSkin.BLACK);
            }
        }
        if (complete) {
            button(graphics, "返回[F]", x + 26, y + 122, 59, 18, true);
        } else {
            button(graphics, "扣款[K]", x + 26, y + 122, 59, 18, true);
            button(graphics, "取消[C]", x + 129, y + 122, 59, 18, true);
        }
        String status = complete ? "扣款完成！" : pointsPayment ? "此窗口实现积分支付扣款！" : "此窗口实现银行卡支付扣款！";
        TrsSkin.text(graphics, font, status, x + 18, y + 150, TrsSkin.RED);
        if (dialog == DialogKind.CARD_SUCCESS) {
            TrsSkin.raised(graphics, x - 6, y + 24, 228, 109);
            TrsSkin.rect(graphics, x - 4, y + 26, 224, 105, CARD_PANEL);
            TrsSkin.titleBar(graphics, x - 4, y + 26, 224, 14, true);
            TrsSkin.text(graphics, font, "提示", x + 2, y + 29, TrsSkin.WHITE);
            TrsSkin.text(graphics, font, "扣款成功！", x + 8, y + 45, TrsSkin.BLACK);
            TrsSkin.text(graphics, font, "1. 请旅客在POS单据指定位置签名。", x + 8, y + 58, TrsSkin.BLACK);
            TrsSkin.text(graphics, font, "2. 将客户存根交由旅客保管。", x + 8, y + 70, TrsSkin.BLACK);
            TrsSkin.text(graphics, font, "3. 操作员请妥善保管商户存根。", x + 8, y + 82, TrsSkin.BLACK);
            button(graphics, "确定", x + 82, y + 104, 52, 18, true);
        }
    }

    private void paintMessageBody(GuiGraphics graphics, float x, float y, float width, float height) {
        float textY = y + 10;
        for (String line : dialogLines) {
            TrsSkin.textCentered(graphics, font, line, x + width / 2f, textY, TrsSkin.BLACK);
            textY += 12;
        }
    }

    private void paintSeatBody(GuiGraphics graphics, float x, float y, float width, float height) {
        TrsSkin.text(graphics, font, "席别          票价      余额", x + 12, y + 4, TrsSkin.NAVY);
        TrsSkin.sunken(graphics, x + 10, y + 16, width - 20, Math.max(24, height - 62));
        TrsSkin.rect(graphics, x + 12, y + 18, width - 24, Math.max(20, height - 66), TrsSkin.FIELD_BG);
        for (int index = 0; index < dialogOptions.size(); index++) {
            float rowY = y + 20 + index * 13;
            if (rowY > y + height - 50) {
                break;
            }
            if (index == dialogIndex) {
                TrsSkin.rect(graphics, x + 12, rowY - 1, width - 24, 13, TrsSkin.NAVY);
            }
            TrsSkin.text(graphics, font, dialogOptions.get(index), x + 16, rowY,
                    index == dialogIndex ? TrsSkin.WHITE : TrsSkin.BLACK);
        }
    }

    private void paintPayBody(GuiGraphics graphics, float x, float y, float width, float height) {
        TrsSkin.text(graphics, font, "应收款:", x + 14, y + 8, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, TicketOfficeModel.formatMoney(dialogAmount), x + 62, y + 8, TrsSkin.NAVY);
        TrsSkin.text(graphics, font, "收 款:", x + 14, y + 26, TrsSkin.BLACK);
        TrsSkin.sunken(graphics, x + 62, y + 24, 90, 14);
        TrsSkin.rect(graphics, x + 63, y + 25, 88, 12, TrsSkin.FIELD_BG);
        TrsSkin.text(graphics, font, values.get(Entry.MONEY), x + 66, y + 26, TrsSkin.BLACK);
        double paid = parseMoney(values.get(Entry.MONEY));
        TrsSkin.text(graphics, font, "找 零:", x + 14, y + 44, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, TicketOfficeModel.formatMoney(paid - dialogAmount), x + 62, y + 44,
                paid >= dialogAmount ? TrsSkin.NAVY : TrsSkin.RED);
    }

    private void paintTicketBody(GuiGraphics graphics, float x, float y, float width) {
        Issued ticket = issued.isEmpty() ? null : issued.get(issued.size() - 1);
        if (ticket == null) {
            TrsSkin.textCentered(graphics, font, "没有可预览的车票。", x + width / 2f, y + 20, TrsSkin.BLACK);
            return;
        }
        float cardX = x + 12;
        float cardY = y + 4;
        float cardW = width - 24;
        float left = cardX + 12;
        float center = cardX + cardW / 2;
        float right = cardX + cardW - 12;
        BookingLedger.Connection connection = ledger.connection(ticket.number());
        boolean through = connection != null;
        String destination = through ? connection.train().to() : ticket.to();
        TicketOfficeModel.ThroughTicketExample example = through
                ? TicketOfficeModel.throughTicketExample(ticket.train(), ticket.from(), ticket.to(), destination) : null;
        int detailOffset = through ? 12 : 0;
        TrsSkin.rect(graphics, cardX, cardY, cardW, 166 + detailOffset, TrsSkin.WHITE);
        TrsSkin.outline(graphics, cardX, cardY, cardW, 166 + detailOffset, TrsSkin.GRID);
        TrsSkin.text(graphics, font, ticket.number(), left, cardY + 9, TrsSkin.TICKET_RED);
        if (through) {
            String issuer = example != null ? example.issuer() : "郑州站";
            TrsSkin.textRight(graphics, font, issuer + " 售", right, cardY + 9, TrsSkin.SILVER_DARK);
        }

        String stationSuffix = example != null ? "" : "站";
        paintTicketRouteText(graphics, ticket.from() + stationSuffix, cardX + 56, cardY + 26);
        paintTicketRouteText(graphics, through ? ticket.train() + "次" : ticket.train(), center, cardY + 26);
        paintTicketRouteText(graphics, destination + stationSuffix, cardX + cardW - 56, cardY + 26);
        TrsSkin.hline(graphics, center - 20, cardY + 42, 40, TrsSkin.BLACK);
        TrsSkin.textCentered(graphics, font, TicketOfficeModel.stationByName(ticket.from()).pinyin(),
                cardX + 56, cardY + 44, TrsSkin.SILVER_DARK);
        TrsSkin.textCentered(graphics, font, TicketOfficeModel.stationByName(destination).pinyin(),
                cardX + cardW - 56, cardY + 44, TrsSkin.SILVER_DARK);
        if (through) {
            String trainType = throughTierName(connection.tier());
            TrsSkin.text(graphics, font, "（经由" + connection.routeLabel() + "）",
                    left, cardY + 56, TrsSkin.BLACK);
            TrsSkin.textRight(graphics, font, "（" + trainType + "至" + destination + "）",
                    right, cardY + 56, TrsSkin.BLACK);
        }

        LocalDate departure = LocalDate.parse(ticket.date(), DateTimeFormatter.BASIC_ISO_DATE);
        String seat = ticket.coach().equals("-") ? "-" : ticket.coach() + "车" + ticket.seat() + "号";
        TrsSkin.text(graphics, font, departure.format(DateTimeFormatter.ofPattern("yyyy年MM月dd日"))
                + " " + ticket.depart() + "开", left, cardY + 59 + detailOffset, TrsSkin.BLACK);
        TrsSkin.textRight(graphics, font, seat, right, cardY + 59 + detailOffset, TrsSkin.BLACK);
        String price = through ? String.format(Locale.ROOT, "%.2f", ticket.price())
                : TicketOfficeModel.formatMoney(ticket.price());
        TrsSkin.text(graphics, font, "￥" + price + "元", left, cardY + 73 + detailOffset, TrsSkin.BLACK);
        if (!ticket.fareMark().isEmpty()) {
            paintTicketFareMark(graphics, ticket.fareMark(), center, cardY + 77 + detailOffset);
        }
        String seatClass = ticket.seatClass().equals("不占席") ? "-" : ticket.seatClass();
        if (through) seatClass += "  至" + ticket.to();
        TrsSkin.textRight(graphics, font, seatClass, right, cardY + 73 + detailOffset, TrsSkin.BLACK);
        String travelNotice = example != null ? "限乘当日当次车  在" + example.validityDays() + "日内到有效"
                : through ? "首段限乘当日当次车，换乘时办理签证" : "限乘当日当次车";
        TrsSkin.text(graphics, font, travelNotice, left, cardY + 88 + detailOffset, TrsSkin.BLACK);
        paintTicketFooter(graphics, ticket, left, right, cardY + 104 + detailOffset,
                example == null ? "郑州站售" : example.issuer() + "售");
    }

    private void paintTicketFooter(GuiGraphics graphics, Issued ticket, float left, float right, float y, String seller) {
        String maskedId = "";
        if (ticket.passengerId() != null) {
            String[] groups = ticket.passengerId().toString().split("-");
            groups[2] = "****";
            groups[3] = "****";
            maskedId = String.join("-", groups) + "  ";
        }
        String identity = maskedId + ticket.passengerName();
        float boxWidth = right - left - 50;
        float textScale = Math.min(1f, boxWidth / Math.max(1, font.width(identity)));
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(left, y + 1, 0);
        pose.scale(textScale, textScale, 1f);
        TrsSkin.text(graphics, font, identity, 0, 0, TrsSkin.BLACK);
        pose.popPose();

        float boxTop = y + 14;
        int boxHeight = 28;
        for (int offset = 0; offset < boxWidth; offset += 6) {
            float dash = Math.min(4, boxWidth - offset);
            TrsSkin.hline(graphics, left + offset, boxTop, dash, TrsSkin.BLACK);
            TrsSkin.hline(graphics, left + offset, boxTop + boxHeight - 1, dash, TrsSkin.BLACK);
        }
        for (int offset = 0; offset < boxHeight; offset += 6) {
            int dash = Math.min(4, boxHeight - offset);
            TrsSkin.vline(graphics, left, boxTop + offset, dash, TrsSkin.BLACK);
            TrsSkin.vline(graphics, left + boxWidth - 1, boxTop + offset, dash, TrsSkin.BLACK);
        }
        float center = left + boxWidth / 2;
        TrsSkin.textCentered(graphics, font, "买票请到12306  发货请到95306", center, boxTop + 4, TrsSkin.BLACK);
        TrsSkin.textCentered(graphics, font, "中国铁路祝您旅途愉快", center, boxTop + 16, TrsSkin.BLACK);
        TrsSkin.text(graphics, font, ticket.orderNumber() + ticket.number(), left, y + 49, TrsSkin.BLACK);
        TrsSkin.textRight(graphics, font, seller, right, y + 49, TrsSkin.BLACK);
        paintTicketCodeDecoration(graphics, right - 38, y + 2, ticket.number());
    }

    private void paintTicketCodeDecoration(GuiGraphics graphics, float x, float y, String ticketNumber) {
        // Decorative pixel pattern. It carries no encoded ticket or passenger data.
        var pattern = new java.util.Random(ticketNumber.hashCode());
        for (int row = 0; row < 19; row++) {
            for (int column = 0; column < 19; column++) {
                if ((row < 7 && (column < 7 || column >= 12)) || (row >= 12 && column < 7)) continue;
                if (pattern.nextBoolean()) TrsSkin.rect(graphics, x + column * 2, y + row * 2, 2, 2, TrsSkin.BLACK);
            }
        }
        for (int corner = 0; corner < 3; corner++) {
            float px = x + (corner == 1 ? 26 : 0);
            float py = y + (corner == 2 ? 26 : 0);
            TrsSkin.rect(graphics, px, py, 12, 12, TrsSkin.BLACK);
            TrsSkin.rect(graphics, px + 2, py + 2, 8, 8, TrsSkin.WHITE);
            TrsSkin.rect(graphics, px + 4, py + 4, 4, 4, TrsSkin.BLACK);
        }
    }

    private void paintTicketRouteText(GuiGraphics graphics, String value, float center, float y) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(center, y, 0);
        pose.scale(1.5f, 1.5f, 1f);
        TrsSkin.textCentered(graphics, font, value, 0, 0, TrsSkin.BLACK);
        pose.popPose();
    }

    private void paintTicketFareMark(GuiGraphics graphics, String mark, float center, float y) {
        for (int dy = -7; dy <= 7; dy++) {
            int outer = (int) Math.sqrt(56 - dy * dy);
            if (Math.abs(dy) >= 7) {
                TrsSkin.hline(graphics, center - outer, y + dy, outer * 2 + 1, TrsSkin.BLACK);
            } else {
                int inner = (int) Math.sqrt(42 - dy * dy);
                TrsSkin.hline(graphics, center - outer, y + dy, outer - inner + 1, TrsSkin.BLACK);
                TrsSkin.hline(graphics, center + inner, y + dy, outer - inner + 1, TrsSkin.BLACK);
            }
        }
        TrsSkin.textInCentered(graphics, font, mark, center, y - 7, 15, TrsSkin.BLACK);
    }

    private static final float SHIFT_X = (W - 430) / 2;
    private static final float SHIFT_Y = 48;
    private double shiftCash;
    private boolean shiftSummed;

    private void paintShiftForm(GuiGraphics graphics) {
        float x = SHIFT_X;
        float y = SHIFT_Y;
        TrsSkin.raised(graphics, x, y, 430, 246);
        TrsSkin.rect(graphics, x + 2, y + 2, 426, 242, TrsSkin.SILVER);
        TrsSkin.titleBar(graphics, x + 2, y + 2, 426, 16, true);
        TrsSkin.text(graphics, font, "本班窗口结束", x + 7, y + 6, TrsSkin.WHITE);
        TrsSkin.raised(graphics, x + 8, y + 24, 92, 16);
        TrsSkin.textInCentered(graphics, font, "面额 数量(张)[Z]", x + 54, y + 24, 16, TrsSkin.NAVY);
        TrsSkin.raised(graphics, x + 105, y + 24, 316, 16);
        TrsSkin.textInCentered(graphics, font, "请正确交班，否则下一班人员无法开班",
                x + 263, y + 24, 16, 0xFFA03C8F);
        TrsSkin.sunken(graphics, x + 8, y + 42, 92, 192);
        TrsSkin.sunken(graphics, x + 105, y + 42, 316, 145);
        TrsSkin.sunken(graphics, x + 105, y + 192, 316, 42);

        String first = issued.isEmpty() ? ticketNo : issued.get(0).number();
        String last = issued.isEmpty() ? ticketNo : issued.get(issued.size() - 1).number();
        String[] labels = {"统计日", "售票处", "窗口号", "操作员", "始票号", "止票号"};
        String[] details = {TicketOfficeModel.today(), "郑州站", "101", operatorId, first, last};
        for (int index = 0; index < labels.length; index++) {
            float px = x + 111 + index % 3 * 103;
            float py = y + 48 + index / 3 * 20;
            TrsSkin.textIn(graphics, font, labels[index], px, py, 14, TrsSkin.BLACK);
            paintShiftOutput(graphics, details[index], px + 41, py, 57);
        }
        for (int index = 0; index < shiftEntries.length; index++) {
            float[] bounds = shiftFieldBounds(index);
            float px = bounds[0];
            float py = bounds[1];
            boolean cash = index < CASH_LABELS.length;
            String label = cash ? CASH_LABELS[index] : SHIFT_LABELS[index - CASH_LABELS.length];
            if (cash) {
                TrsSkin.textInRight(graphics, font, label, px - 5, py, 14, TrsSkin.BLACK);
            } else {
                TrsSkin.textIn(graphics, font, label, px - 42, py, 14, TrsSkin.BLACK);
            }
            TrsSkin.sunken(graphics, px, py, bounds[2], 14);
            boolean highlighted = index == shiftField && shiftSelectAll;
            TrsSkin.rect(graphics, px + 2, py + 2, bounds[2] - 4, 10,
                    highlighted ? TrsSkin.NAVY : TrsSkin.FIELD_BG);
            TrsSkin.textInRight(graphics, font, shiftEntries[index], px + bounds[2] - 4, py, 14,
                    highlighted ? TrsSkin.WHITE : TrsSkin.BLACK);
            if (index == shiftField && !highlighted && (System.currentTimeMillis() / 500) % 2 == 0) {
                TrsSkin.vline(graphics, px + bounds[2] - 3, py + 3, 8, TrsSkin.BLACK);
            }
        }
        TrsSkin.textIn(graphics, font, "非现金", x + 317, y + 134, 14, TrsSkin.BLACK);
        paintShiftOutput(graphics, shiftAmount(shiftNonCash()), x + 358, y + 134, 57);
        TrsSkin.textIn(graphics, font, "现  金", x + 111, y + 158, 14, TrsSkin.BLACK);
        paintShiftOutput(graphics, shiftSummed ? shiftAmount(shiftCash) : "", x + 152, y + 158, 76);
        TrsSkin.textIn(graphics, font, "实收款总计", x + 246, y + 158, 14, TrsSkin.BLACK);
        paintShiftOutput(graphics, shiftSummed ? shiftAmount(shiftTotal()) : "", x + 312, y + 158, 103);
        button(graphics, "汇总[H]", x + 129, y + 204, 60, 17, true);
        button(graphics, "交班[J]", x + 191, y + 204, 60, 17, true);
        button(graphics, "返回[F]", x + 348, y + 204, 60, 17, true);
    }

    private void paintShiftOutput(GuiGraphics graphics, String value, float x, float y, float width) {
        TrsSkin.sunken(graphics, x, y, width, 14);
        TrsSkin.rect(graphics, x + 1, y + 1, width - 2, 12, TrsSkin.TEAL);
        TrsSkin.textInRight(graphics, font, value, x + width - 4, y, 14, 0xFFFFFF00);
    }

    private float[] shiftFieldBounds(int index) {
        if (index < CASH_LABELS.length) return new float[]{SHIFT_X + 49, SHIFT_Y + 48 + index * 23, 46};
        int item = index - CASH_LABELS.length;
        return new float[]{SHIFT_X + 152 + item % 3 * 103, SHIFT_Y + 94 + item / 3 * 20, 57};
    }

    private void paintDialogButtons(GuiGraphics graphics, float x, float y, float width, float height) {
        float buttonY = y + height - 22;
        if (dialogOptions.isEmpty() || dialog == DialogKind.SEAT) {
            float right = x + width - 10;
            boolean cancelDefault = dialogAction == Action.SHIFT_CONFIRM || dialogAction == Action.SHIFT_EXIT;
            if (dialogHasCancel) {
                button(graphics, dialogCancelLabel, right - 56, buttonY, 52, 16, true);
                if (cancelDefault) TrsSkin.focusDots(graphics, right - 53, buttonY + 3, 46, 10, TrsSkin.SILVER_DARK);
                right -= 60;
            }
            button(graphics, dialogConfirmLabel, right - 56, buttonY, 52, 16, true);
            if (!cancelDefault) TrsSkin.focusDots(graphics, right - 53, buttonY + 3, 46, 10, TrsSkin.SILVER_DARK);
        }
    }

    // ---------------------------------------------------------------- canvas entry point
    private float designX(double mouseX) {
        return (float) ((mouseX - originX) / (maximized ? maximizedScaleX : scale));
    }

    private float designY(double mouseY) {
        return (float) ((mouseY - originY) / scale);
    }

    private static boolean inside(float x, float y, float left, float top, float width, float height) {
        return x >= left && y >= top && x < left + width && y < top + height;
    }

    // ---------------------------------------------------------------- hit helpers
    private boolean clickEntry(float x, float y) {
        for (Box box : boxes()) {
            if (inside(x, y, box.x1(), ENTRY_T, box.width(), ENTRY_H)) {
                active = box.entry();
                carets.put(box.entry(), values.get(box.entry()).length());
                if (isStationEntry(active) || active == Entry.TRAIN || active == fareEntry()) selectEntryText();
                else {
                    selecting = false;
                    openPopupFor(active);
                }
                return true;
            }
        }
        return false;
    }

    private void openPopupFor(Entry entry) {
        List<String> items = switch (entry) {
            case DATE -> {
                // The original list numbers the selling days ("0. 20060211", "4. 20060215").
                List<String> numbered = new ArrayList<>();
                List<String> sellingDays = TicketOfficeModel.sellingDays();
                for (int index = 0; index < sellingDays.size(); index++) {
                    numbered.add(index + ". " + sellingDays.get(index));
                }
                yield numbered;
            }
            case FROM, TO, TERMINUS -> {
                if (selecting || TicketOfficeModel.stationMatches(values.get(entry)).stream()
                        .anyMatch(station -> station.name().equals(values.get(entry)))) yield List.of();
                yield TicketOfficeModel.stationMatches(values.get(entry)).stream()
                        .map(TicketOfficeModel.Station::name).toList();
            }
            default -> List.of();
        };
        showPopup(entry, items);
    }

    private void showPopup(Entry entry, List<String> items) {
        if (items.isEmpty()) {
            closePopup();
            return;
        }
        popupItems = items;
        popupEntry = entry;
        popupIndex = Math.max(0, indexOfPopupValue(items, values.get(entry)));
        popupScroll = Math.max(0, Math.min(popupIndex - 4, Math.max(0, items.size() - popupVisibleRows())));
        menuOpen = -1;
    }

    private int indexOfPopupValue(List<String> items, String value) {
        for (int index = 0; index < items.size(); index++) {
            String candidate = items.get(index);
            int dot = candidate.indexOf(". ");
            if (dot > 0) {
                candidate = candidate.substring(dot + 2);
            }
            if (candidate.equals(value)) {
                return index;
            }
        }
        return 0;
    }

    private void closePopup() {
        routeTrainChoices = List.of();
        popupItems = null;
        popupEntry = null;
    }

    private boolean clickPopup(float x, float y) {
        if (popupEntry == Entry.TRAIN && inside(x, y, CELL_L - 2, HEAD_T, GRID_R - CELL_L + 2, LIST_B - HEAD_T)) {
            if (routeTrainChoices.size() > visibleRows() && x >= SCROLL_X) {
                if (y >= LIST_T && y < LIST_T + 11) popupScroll = Math.max(0, popupScroll - 1);
                if (y >= LIST_B - 11) popupScroll = Math.min(routeTrainChoices.size() - visibleRows(), popupScroll + 1);
                return true;
            }
            if (y >= LIST_T) {
                int slot = (int) ((y - LIST_T) / ROW_H);
                int index = popupScroll + slot;
                if (slot < visibleRows() && index < routeTrainChoices.size()) choosePopup(index);
            }
            return true;
        }
        if (popupEntry == Entry.TRAIN) {
            closePopup();
            return false;
        }
        float[] bounds = popupBounds();
        if (!inside(x, y, bounds[0], bounds[1], bounds[2], bounds[3])) {
            closePopup();
            return false;
        }
        int slot = (int) ((y - bounds[1] - 2) / 14f);
        int index = popupScroll + slot;
        if (index >= 0 && index < popupItems.size()) {
            choosePopup(index);
        }
        return true;
    }

    private boolean isSeatPopup() {
        return popupEntry == Entry.TYPE || popupEntry == Entry.CHILD;
    }

    private void choosePopup(int index) {
        String value = popupItems.get(index);
        if (isSeatPopup()) {
            seatFilter = value;
            active = null;
            selecting = false;
            query(true);
            return;
        }
        int marker = value.indexOf(". ");
        if (marker > 0) {
            value = value.substring(marker + 2);
        }
        values.put(popupEntry, value);
        carets.put(popupEntry, value.length());
        active = popupEntry;
        Entry chosen = popupEntry;
        closePopup();
        if (chosen == Entry.DATE) {
            focusEntry(Entry.TRAIN);
        } else if (chosen == Entry.TRAIN) {
            confirmedTrain = value;
            focusEntry(fareEntry());
        } else if (isStationEntry(chosen)) {
            commitEntry();
        }
    }

    private boolean clickMenuBar(float x, float y) {
        float left = 9;
        for (int index = 0; index < MENU_NAMES.length; index++) {
            float width = menuItemWidth(MENU_NAMES[index]);
            if (x >= left && x < left + width) {
                menuOpen = menuOpen == index ? -1 : index;
                submenuHighlight = -1;
                closePopup();
                return true;
            }
            left += width + 2;
        }
        menuOpen = -1;
        return false;
    }

    private boolean clickMenu(float x, float y) {
        for (MenuRow row : menuRows(menuOpen)) {
            if (row.item().divider()) {
                continue;
            }
            if (inside(x, y, row.x(), row.y(), row.width(), row.height())) {
                chooseMenuItem(row.item());
                return true;
            }
        }
        return false;
    }

    private void chooseMenuItem(MenuItem item) {
        menuOpen = -1;
        submenuHighlight = -1;
        if (item.mode() != null) {
            switchMode(item.mode());
            return;
        }
        run(item.action());
    }

    private void switchMode(TicketOfficeModel.Mode next) {
        if (emergency() && !emergencyMode(next)) {
            message("提示", List.of("应急窗口仅办理普通票、通票和中转签证。"));
            return;
        }
        closePopup();
        if (mode == next) return;
        if (pendingCount() > 0) {
            message("提示", List.of("请先印票或取消待制车票，再切换业务。"));
            return;
        }
        clearForm();
        rows.clear();
        rowScroll = 0;
        active = null;
        selecting = false;
        mode = next;
        discount = false;
        values.put(Entry.DISCOUNT, next == TicketOfficeModel.Mode.DISCOUNT ? DISCOUNT_MODES.get(0) : "");
        fareQuantities.clear();
        fareKind = FareKind.FULL;
        values.put(Entry.TYPE, "");
        values.put(Entry.CHILD, "");
        values.put(Entry.ORIGINAL, "");
        values.put(Entry.LEG, "");
        values.put(Entry.TERMINUS, "");
    }

    private boolean handleSaleShortcut(int keyCode, int modifiers) {
        if (keyCode < GLFW.GLFW_KEY_A || keyCode > GLFW.GLFW_KEY_Z) return false;
        String prefix = switch (modifiers) {
            case GLFW.GLFW_MOD_ALT -> "Alt+";
            case GLFW.GLFW_MOD_CONTROL -> "Ctrl+";
            default -> "";
        };
        if (prefix.isEmpty()) return false;
        String shortcut = prefix + (char) ('A' + keyCode - GLFW.GLFW_KEY_A);
        for (MenuItem item : MENUS.getFirst()) {
            if (item.mode() != null && item.accelerator().equals(shortcut)) {
                chooseMenuItem(item);
                return true;
            }
        }
        return false;
    }

    private void run(Action action) {
        switch (action) {
            case PRINT -> print();
            case REPRINT -> message("提示", List.of("请选择已制车票后使用重印。"));
            case VOID -> voidTicket();
            case NUMBER -> message("票号查询", List.of("下一张票号：" + displayNextTicket() + "。"));
            case REFUND -> {
                if (pendingCount() > 0) {
                    message("提示", List.of("请先印票或取消待制车票，再进入退票。"));
                } else if (emergency()) {
                    os.showEmergencyRefund(this, operatorId);
                } else if (os != null) {
                    os.open(KuaYueOsSession.REFUND);
                } else {
                    Minecraft.getInstance().setScreen(refundLogin(ledger));
                }
            }
            case EMERGENCY_VOUCHER -> {
                if (pendingCount() > 0) message("提示", List.of("请先结束当前出票业务。"));
                else os.showEmergencyVouchers(this, operatorId);
            }
            case EMERGENCY_EXIT -> {
                if (pendingCount() > 0) {
                    message("提示", List.of("请先完成待制车票。"));
                } else if (!issued.isEmpty()) {
                    openShiftForm();
                } else {
                    os.close(KuaYueOsSession.EMERGENCY);
                    os.open(KuaYueOsSession.SALE);
                }
            }
            case CHANGE, VISA -> message("提示", List.of("该业务需在退票／签证窗口办理。"));
            case CLEAR -> clearForm();
            case BALANCE -> {
                child = Child.BALANCE;
                closePopup();
                menuOpen = -1;
            }
            case SALES -> {
                child = Child.SALES;
                closePopup();
                menuOpen = -1;
            }
            case SEAT_INFO -> message("当前席位", List.of("当前席别筛选：" + seatFilter, "下次查询按此席别列出余票。"));
            case SHIFT -> openShiftForm();
            case PAUSE_SALES -> {
                closePopup();
                passwordInput.setLength(0);
                accessError = "";
                access = Access.PAUSED;
            }
            case STATS -> message("当班统计", List.of("已制 " + issued.size() + " 张", "票款 "
                    + TicketOfficeModel.formatMoney(shiftMoney) + " 元", "下一张票号 " + ticketNo));
            case EXIT -> openExit();
            case HELP -> message("使用说明", List.of(
                    "F1..F5 进入日期/车次/发站/到站/票种输入框",
                    "回车确认并跳到下一项，Esc 返回主界面",
                    "R 选席别  N 印票  E 取消  Ctrl+4 刷卡",
                    "指定优惠 Ctrl+1，优惠方式 Ctrl+2"));
            case ABOUT -> {
                openDialog(DialogKind.ABOUT, "关于售票窗口", List.of());
                dialogHasCancel = false;
            }
            case POINT -> message("取票点信息", List.of(
                    "取票点代码：0662    取票点名称：郑州站",
                    "代售点代码：101     经办人：售票员",
                    "证件有效期：2006-02-01 - 2008-02-01"));
            case QUARTER -> message("25%窗口", List.of("窗口按票价的 25% 收取票款。", "该选项由车站管理员设置。"));
            case PASSWORD -> message("修改口令", List.of("口令由车站值班员统一维护。"));
            default -> {
            }
        }
    }

    // ---------------------------------------------------------------- buttons
    private boolean clickButtons(float x, float y) {
        float row1 = BUTTON_T;
        float row2 = row1 + 20;
        float row3 = row2 + 20;
        if (hasConfirmedTrain() && inside(x, y, 13, row1, 75, 18)) {
            openSeatChoices();
            return true;
        }
        if (isPrintButton(x, y)) {
            print();
            return true;
        }
        if (inside(x, y, 159, row1, 67, 18)) {
            if (hasCompletedBatch()) {
                startNextSale();
                return true;
            }
            if (pendingCount() > 0) {
                clearForm();
                return true;
            }
        }
        if (inside(x, y, 268, row1, 69, 18)) {
            active = Entry.OTHER;
            carets.put(Entry.OTHER, values.get(Entry.OTHER).length());
            return true;
        }
        if (pendingCount() > 0 && !cardPaid && inside(x, y, 13, row2, 74, 18)) {
            cardSwipe();
            return true;
        }
        if (inside(x, y, 268, row2, 69, 18)) {
            active = Entry.MONEY;
            carets.put(Entry.MONEY, values.get(Entry.MONEY).length());
            return true;
        }
        if (mode != TicketOfficeModel.Mode.DISCOUNT) return false;
        if (inside(x, y, 70, row3 + 3, 18, 13)) {
            discount = !discount;
            return true;
        }
        if (inside(x, y, 147, row3 + 2, 80, 15)) {
            cycleDiscountMode();
            return true;
        }
        return false;
    }

    private boolean hasConfirmedTrain() {
        return !confirmedTrain.isEmpty() && confirmedTrain.equals(values.get(Entry.TRAIN));
    }

    private void queryRouteAvailability() {
        if (!hasValidTravelDate() || !resolveStationEntry(Entry.FROM) || !resolveStationEntry(Entry.TO)) return;
        String from = values.get(Entry.FROM);
        String to = values.get(Entry.TO);
        if (from.isBlank() || to.isBlank()) {
            focusEntry(from.isBlank() ? Entry.FROM : Entry.TO);
            return;
        }
        LocalDateTime now = RailwayClock.now();
        List<Train> matches = TicketOfficeModel.lookup("", from, to).stream()
                .filter(train -> train.canSell(values.get(Entry.DATE), now))
                .sorted(java.util.Comparator.comparing(Train::depart)).toList();
        if (matches.isEmpty()) {
            message("余票查询", List.of(values.get(Entry.DATE) + " " + from + " → " + to,
                    "没有找到该区间尚未发车的车次。"));
            return;
        }
        focusEntry(Entry.TRAIN);
        routeTrainChoices = matches;
        showPopup(Entry.TRAIN, matches.stream().map(Train::number).toList());
    }

    private void openSeatChoices() {
        if (!hasConfirmedTrain()) {
            focusEntry(Entry.TRAIN);
            return;
        }
        menuOpen = -1;
        selecting = false;
        popupEntry = mode == TicketOfficeModel.Mode.VIA ? Entry.CHILD : Entry.TYPE;
        popupItems = emergency() ? List.of("无座") : SEAT_FILTERS;
        popupIndex = Math.max(0, popupItems.indexOf(seatFilter));
        popupScroll = 0;
    }

    // ---------------------------------------------------------------- actions
    private boolean resolveStationEntry(Entry entry) {
        String input = values.get(entry);
        if (input.isBlank()) return true;
        var station = TicketOfficeModel.resolveStation(input);
        if (station == null) {
            message("提示", List.of("无法确定车站：" + input + "。请补全代码或选择匹配结果。"));
            return false;
        }
        values.put(entry, station.name());
        carets.put(entry, station.name().length());
        return true;
    }

    private void query() {
        if (mode == TicketOfficeModel.Mode.NORMAL) {
            closePopup();
            queryRouteAvailability();
        } else {
            query(false);
        }
    }

    private boolean hasValidTravelDate() {
        try {
            LocalDate day = LocalDate.parse(values.get(Entry.DATE), DateTimeFormatter.BASIC_ISO_DATE);
            if (day.isBefore(RailwayClock.date())) {
                focusEntry(Entry.DATE);
                message("提示", List.of("乘车日期已过，请选择今天或将来。"));
                return false;
            }
            return true;
        } catch (DateTimeParseException invalidDate) {
            focusEntry(Entry.DATE);
            message("提示", List.of("请输入或选择有效的乘车日期。"));
            return false;
        }
    }

    private void query(boolean prepareTickets) {
        closePopup();
        if (!resolveStationEntry(Entry.FROM) || !resolveStationEntry(Entry.TO)) return;
        String date = values.get(Entry.DATE);
        if (!hasValidTravelDate()) return;
        if (values.get(Entry.FROM).isBlank() || values.get(Entry.TO).isBlank()) {
            message("提示", List.of("请先填写发站和到站。"));
            return;
        }
        long started = System.nanoTime();
        Train train = TicketOfficeModel.byNumber(values.get(Entry.TRAIN));
        if (train == null) {
            message("提示", List.of("没有找到车次 " + values.get(Entry.TRAIN) + "。"));
            return;
        }
        Train route = TicketOfficeModel.lookup(train.number(), values.get(Entry.FROM), values.get(Entry.TO))
                .stream().filter(candidate -> candidate.number().equals(train.number())).findFirst().orElse(null);
        if (route == null) {
            message("提示", List.of("该车次没有此区间的示例数据。"));
            return;
        }
        if (!route.canSell(date, RailwayClock.now())) {
            message("停售", List.of("该车次在乘车站的发车时刻已到，不能售票。"));
            return;
        }
        if (!prepareTickets) {
            message("余票查询", route.fares().stream()
                    .map(fare -> fare.seatClass() + "  " + availability(route, fare.seatClass()) + " 张  "
                            + TicketOfficeModel.formatMoney(fare.price()) + " 元").toList());
            return;
        }
        if (rows.stream().anyMatch(row -> row.selected && !row.issued)) {
            message("提示", List.of("请先印票或取消当前批次。"));
            return;
        }
        List<FareKind> requested = new ArrayList<>();
        for (FareKind kind : fareKinds()) {
            String quantity = fareQuantity(kind);
            int count;
            try {
                count = quantity.isBlank() ? 0 : Integer.parseInt(quantity);
            } catch (NumberFormatException invalidQuantity) {
                message("提示", List.of("票额必须是有效张数。"));
                return;
            }
            if (count < 0 || count > 99 || requested.size() + count > 99) {
                message("提示", List.of("本次最多录入 99 张车票。"));
                return;
            }
            for (int index = 0; index < count; index++) requested.add(kind);
        }
        if (requested.isEmpty()) {
            message("提示", List.of("请输入至少一张车票的票额。"));
            return;
        }
        List<GridRow> prepared = prepareSale(route, date, requested);
        if (prepared.isEmpty()) return;
        rows.clear();
        cardPaid = false;
        gridSelection = -1;
        rowScroll = 0;
        prepared.forEach(row -> row.selected = true);
        rows.addAll(prepared);
        lastResponseMs = Math.max(0, (System.nanoTime() - started) / 1_000_000L);
    }

    private List<GridRow> prepareSale(Train route, String date, List<FareKind> requested) {
        if (!route.canSell(date, RailwayClock.now())) return saleError("该车次的发车时刻已到，不能售票。");
        if (emergency() && !route.from().equals("郑州")) return saleError("应急窗口只能发售本站无座票。");
        if (emergency()) seatFilter = "无座";
        if (mode == TicketOfficeModel.Mode.GROUP && requested.size() < 20) {
            return saleError("团体票须同日期、车次、区间和席别至少 20 人。");
        }
        if (mode.isVisa() || mode == TicketOfficeModel.Mode.CHILD) {
            if (requested.size() != 1) return saleError("每张原票一次办理一张。");
            return prepareLinkedSale(route, date);
        }

        List<GridRow> first = allocateRows(route, date, requested);
        if (first.isEmpty() || (!mode.isThroughSale() && mode != TicketOfficeModel.Mode.VIA)) return first;
        if (!resolveStationEntry(Entry.TERMINUS)) return List.of();
        String destination = values.get(Entry.TERMINUS);
        if (destination.isBlank() || destination.equals(route.to()) || destination.equals(route.from())) {
            return saleError("请选择有效的终到站，终到站须与发站和换乘站不同。");
        }
        String nextNumber = values.get(Entry.LEG).strip();
        int tier = mode.throughTier();
        List<Train> connections = TicketOfficeModel.lookup("", route.to(), destination).stream()
                .filter(train -> !train.number().equals(route.number())).toList();
        List<Train> eligible = connections.stream()
                .filter(train -> tier < 0 || TicketOfficeModel.trainTier(train) == tier).toList();
        Train onward = eligible.stream()
                .filter(train -> nextNumber.isEmpty() || train.number().equalsIgnoreCase(nextNumber))
                .min(java.util.Comparator.comparing(train -> onwardTime(route, train, date))).orElse(null);
        if (onward == null) {
            List<String> details = new ArrayList<>();
            Train entered = connections.stream().filter(train -> train.number().equalsIgnoreCase(nextNumber))
                    .findFirst().orElse(null);
            if (entered != null && tier >= 0) {
                details.add(entered.number() + "是" + throughTierName(TicketOfficeModel.trainTier(entered))
                        + "，本业务需要" + throughTierName(tier) + "接续。");
            } else if (!nextNumber.isEmpty()) {
                details.add(nextNumber + "不能接续" + route.to() + "至" + destination + "。");
            }
            if (eligible.isEmpty()) {
                String tierLabel = tier < 0 ? "" : throughTierName(tier);
                details.add(route.to() + "至" + destination + "没有" + tierLabel + "接续车次。");
            } else {
                String choices = String.join("、", eligible.stream().map(Train::number).distinct().limit(4).toList());
                details.add("可用接续车次：" + choices + "。留空可自动选择。");
            }
            focusEntry(Entry.LEG);
            message("接续车次", details);
            return List.of();
        }
        String nextDate = onwardTime(route, onward, date).toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE);
        if (mode == TicketOfficeModel.Mode.VIA) {
            List<GridRow> second = allocateRows(onward, nextDate, requested);
            if (second.isEmpty()) return List.of();
            List<GridRow> journey = new ArrayList<>(first);
            journey.addAll(second);
            return journey;
        }
        double base = TicketOfficeModel.seatFare(onward, "硬座");
        if (base <= 0) return saleError("接续车次没有可用的通票基价。");
        Seat baseSeat = new Seat("", "", "硬座", base);
        List<GridRow> through = new ArrayList<>();
        for (GridRow row : first) {
            double prepaid = quote(onward, baseSeat, row.fareKind);
            GridRow coupon = new GridRow(date, route, row.seat, mode, row.fareKind, row.price() + prepaid);
            coupon.fareMark = row.fareMark;
            coupon.connection = new BookingLedger.Connection(onward, nextDate, tier, prepaid,
                    os == null ? TicketOfficeModel.throughRouteLabel(route, onward) : os.operations.routeLabel(route, onward));
            through.add(coupon);
        }
        return through;
    }

    private List<GridRow> allocateRows(Train route, String date, List<FareKind> requested) {
        int occupied = (int) requested.stream().filter(kind -> kind != FareKind.FREE).count();
        List<Seat> seats = allocatableSeats(route, date, seatFilter, occupied);
        if (seats.size() < occupied) {
            return saleError(route.number() + " " + seatFilter + " 余票不足，无法生成本批车票。");
        }
        List<GridRow> result = new ArrayList<>();
        int seatIndex = 0;
        for (FareKind kind : requested) {
            Seat seat = kind == FareKind.FREE ? new Seat("-", "-", "不占席", 0) : seats.get(seatIndex++);
            GridRow row = new GridRow(date, route, seat, mode, kind, quote(route, seat, kind));
            FareKind appliedKind = appliedFareKind(kind);
            row.fareMark = usesDemoDiscount(kind) ? "惠" : appliedKind == FareKind.FULL ? "" : appliedKind.caption;
            result.add(row);
        }
        return result;
    }

    private List<GridRow> prepareLinkedSale(Train route, String date) {
        Issued original = ledger.find(values.get(Entry.ORIGINAL).strip().toUpperCase(Locale.ROOT));
        if (original == null) return saleError("请输入有效的原票号。");
        boolean sameRoute = original.from().equals(route.from()) && original.to().equals(route.to());
        String relation = mode == TicketOfficeModel.Mode.CHILD ? "同席" : "签证";
        if (ledger.hasLinkedTicket(original.number(), relation)
                || ledger.hasLinkedTicket(original.number(), BookingLedger.ORIGIN_VISA)
                || (mode == TicketOfficeModel.Mode.ORIGIN_VISA && ledger.hasLinkedTicket(original.number(), ""))) {
            return saleError("该原票已有不能并行办理的关联票。");
        }
        if (mode == TicketOfficeModel.Mode.CHILD) {
            if (!sameRoute || !original.date().equals(date) || !original.train().equals(route.number())
                    || original.seat().equals("-") || original.kind().equals("孩") || original.price() == 0) {
                return saleError("同席孩票须与已出票的同行车票同日期、同车次、同区间。");
            }
            String baseClass = original.seatClass().startsWith("软") ? "软座" : "硬座";
            double base = TicketOfficeModel.seatFare(route, baseClass);
            if (base == 0) base = TicketOfficeModel.seatFare(route, "硬座");
            if (base == 0) return saleError("原票区间没有可用的同席孩票基价。");
            Seat shared = new Seat(original.coach(), original.seat(), "同席", base);
            GridRow row = new GridRow(date, route, shared, mode, FareKind.FULL, halfYuan(base / 2));
            row.original = original.number();
            row.relation = relation;
            return List.of(row);
        }
        BookingLedger.Connection connection = ledger.connection(original.number());
        boolean followsSignature = false;
        if (mode == TicketOfficeModel.Mode.STOPOVER_VISA && connection == null && original.kind().equals("签")) {
            connection = ledger.priorConnection(original.number());
            followsSignature = connection != null;
        }
        double credit;
        if (mode == TicketOfficeModel.Mode.ORIGIN_VISA) {
            if (!sameRoute || original.seat().equals("-") || original.seatClass().equals("同席")
                    || (original.date().equals(date) && original.train().equals(route.number()))) {
                return saleError("始发签证须维持原发到站，并改乘其他车次或日期。");
            }
            credit = original.price() - (connection == null ? 0 : connection.prepaid());
        } else {
            if (connection == null) return saleError("此签证须使用已发售的通票。");
            Train authorized = connection.train();
            boolean fromTransfer = authorized.from().equals(route.from());
            boolean intermediateStop = !fromTransfer && authorized.number().equals(route.number())
                    && route.depart().compareTo(authorized.depart()) > 0
                    && route.arrive().equals(authorized.arrive());
            if (!connection.date().equals(date) || !authorized.to().equals(route.to())
                    || (mode == TicketOfficeModel.Mode.STOPOVER_VISA ? !intermediateStop : !fromTransfer)
                    || (mode.throughTier() >= 0 && (connection.tier() != mode.throughTier()
                            || TicketOfficeModel.trainTier(route) != mode.throughTier()))) {
                return saleError("签证区间、日期或列车等级与原通票不符。");
            }
            credit = connection.prepaid() + (followsSignature ? original.price() : 0);
        }
        List<Seat> seats = allocatableSeats(route, date, seatFilter, 1);
        if (seats.isEmpty()) return saleError("签证车次没有该席别余票。");
        Seat seat = seats.getFirst();
        FareKind originalKind = java.util.Arrays.stream(FareKind.values())
                .filter(kind -> kind.caption.equals(original.fareMark())).findFirst().orElse(FareKind.FULL);
        double newFare = original.fareMark().equals("惠") ? seat.price() * .9 : originalKind.price(route, seat);
        GridRow row = new GridRow(date, route, seat, mode, FareKind.FULL,
                Math.max(0, halfYuan(newFare - credit)));
        row.fareMark = original.fareMark();
        row.original = original.number();
        row.relation = mode == TicketOfficeModel.Mode.ORIGIN_VISA ? BookingLedger.ORIGIN_VISA : relation;
        if (mode == TicketOfficeModel.Mode.ORIGIN_VISA && connection != null) {
            String connectionDate = onwardTime(route, connection.train(), date).toLocalDate()
                    .format(DateTimeFormatter.BASIC_ISO_DATE);
            row.connection = new BookingLedger.Connection(connection.train(), connectionDate, connection.tier(),
                    connection.prepaid(), connection.routeLabel());
        }
        return List.of(row);
    }

    private LocalDateTime onwardTime(Train first, Train second, String date) {
        LocalDate day = LocalDate.parse(date, DateTimeFormatter.BASIC_ISO_DATE);
        var arrival = java.time.LocalTime.parse(first.arrive());
        if (first.arrive().compareTo(first.depart()) < 0) day = day.plusDays(1);
        var departure = java.time.LocalTime.parse(second.depart());
        if (!departure.isAfter(arrival)) day = day.plusDays(1);
        return day.atTime(departure);
    }

    private String throughTierName(int tier) {
        return switch (tier) {
            case 0 -> "普客";
            case 1 -> "普快";
            case 2 -> "特快";
            default -> "";
        };
    }

    private double quote(Train train, Seat seat, FareKind kind) {
        return halfYuan(usesDemoDiscount(kind) ? seat.price() * .9 : appliedFareKind(kind).price(train, seat));
    }

    private boolean usesDemoDiscount(FareKind kind) {
        return kind == FareKind.FULL && mode == TicketOfficeModel.Mode.DISCOUNT && discount
                && values.get(Entry.DISCOUNT).equals("演示九折");
    }

    private FareKind appliedFareKind(FareKind kind) {
        if (kind != FareKind.FULL || mode != TicketOfficeModel.Mode.DISCOUNT || !discount) return kind;
        return switch (values.get(Entry.DISCOUNT)) {
            case "学生票" -> FareKind.STUDENT;
            case "伤残军人票" -> FareKind.DISABLED;
            case "儿童票" -> FareKind.CHILD;
            default -> kind;
        };
    }

    private double halfYuan(double value) {
        return Math.round(value * 2) / 2.0;
    }

    private List<GridRow> saleError(String message) {
        message("提示", List.of(message));
        return List.of();
    }

    private KuaYueOsSession.Program program() {
        if (workstation != null) return workstation;
        return refundLogin ? KuaYueOsSession.REFUND : KuaYueOsSession.SALE;
    }

    boolean pendingSeat(Train train, String date, Seat seat) {
        return rows.stream().anyMatch(row -> !row.issued && row.date.equals(date) && row.train.equals(train)
                && row.seat.coach().equals(seat.coach()) && row.seat.number().equals(seat.number())
                && row.seat.seatClass().equals(seat.seatClass()));
    }

    private List<Seat> allocatableSeats(Train train, String date, String seatClass, int limit) {
        if (os == null) return ledger.availableSeats(train, date, seatClass, limit);
        return ledger.availableSeats(train, date, seatClass, Integer.MAX_VALUE).stream()
                .filter(seat -> !os.pendingSaleSeat(train, date, seat, this)).limit(limit).toList();
    }

    private String displayNextTicket() {
        return os != null && !os.administration.canPrint(1) ? "无票卷" : ledger.nextTicketNo;
    }

    private void print() {
        List<GridRow> pending = new ArrayList<>();
        for (GridRow row : rows) {
            if (row.selected && !row.issued) {
                pending.add(row);
            }
        }
        if (pending.isEmpty()) {
            message("提示", List.of("请先在席位列表中选取要制票的席位。"));
            return;
        }
        if (!checkPendingDeparture()) return;
        if (pending.stream().anyMatch(row -> !row.seat.number().equals("-") && row.mode != TicketOfficeModel.Mode.CHILD
                && !allocatableSeats(row.train, row.date, row.seat.seatClass(), Integer.MAX_VALUE).contains(row.seat))) {
            message("票额变更", List.of("部分席位已不可用，请重新取票。"));
            return;
        }
        if (os != null && !os.administration.canPrint(pending.size())) {
            message("票卷不足", List.of("请先在票卷管理为101号窗口发放票卷。"));
            return;
        }
        ticketNo = ledger.nextTicketNo;
        String orderNumber = ledger.nextOrderNumber();
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        var passengerId = player == null ? minecraft.getUser().getProfileId() : player.getUUID();
        String passengerName = player == null ? minecraft.getUser().getName() : player.getGameProfile().getName();
        for (GridRow row : pending) {
            row.issued = true;
            row.ticketNo = ticketNo;
            row.selected = false;
            ledger.issue(new Issued(ticketNo, row.date, row.train.number(), row.from, row.to, row.train.depart(),
                    row.seat.coach(), row.seat.number(), row.seat.seatClass(), row.price(),
                    row.ticketKind(), row.fareMark, emergency() ? "应急已制" : "已制", orderNumber, passengerId, passengerName), operatorId, "郑州");
            ledger.link(ticketNo, row.connection, row.original, row.relation);
            if (cardPaid) ledger.recordCardPayment(ticketNo);
            ledger.nextTicketNo = nextTicketNo(ticketNo);
            if (os != null) os.administration.printed(ticketNo);
            ticketNo = ledger.nextTicketNo;
            shiftTickets++;
            shiftMoney += row.price();
        }
        ticketPreviewNo = issued.get(issued.size() - 1).number();
        openDialog(DialogKind.TICKET, "制票", List.of());
        if (mode == TicketOfficeModel.Mode.NORMAL) {
            focusEntry(Entry.TRAIN);
            return;
        }
        // The original jumps straight into the cash box after the stub comes out of the printer.
        active = Entry.MONEY;
        carets.put(Entry.MONEY, values.get(Entry.MONEY).length());
    }

    private void toggleTicketSelection(GridRow row) {
        // A group or connection must be issued as one batch, and payment covers the selected batch.
        if (!row.issued && !cardPaid && mode != TicketOfficeModel.Mode.GROUP && mode != TicketOfficeModel.Mode.VIA) {
            row.selected = !row.selected;
        }
    }

    private String nextTicketNo(String current) {
        String prefix = current.replaceAll("[0-9]+$", "");
        String digits = current.substring(prefix.length());
        long value = digits.isEmpty() ? 0 : Long.parseLong(digits);
        String next = Long.toString(value + 1);
        while (next.length() < digits.length()) {
            next = "0" + next;
        }
        return prefix + next;
    }

    private void clearForm() {
        cardPaid = false;
        rows.removeIf(row -> !row.issued);
        for (GridRow row : rows) {
            row.selected = false;
        }
        gridSelection = -1;
        values.put(Entry.OTHER, "");
        values.put(Entry.MONEY, "");
        carets.put(Entry.OTHER, 0);
        carets.put(Entry.MONEY, 0);
        closePopup();
    }

    record HeldTicket(long id, String date, String train, String coach, String seat, String seatClass, String fare,
                      String operator, long minutes, boolean releasable) { }

    List<HeldTicket> heldTickets() {
        return rows.stream().filter(row -> !row.issued && row.selected)
                .map(this::heldTicket).toList();
    }

    private HeldTicket heldTicket(GridRow row) {
        return new HeldTicket(row.preparedAt, row.date, row.train.number(), row.seat.coach(), row.seat.number(),
                row.seat.seatClass(), row.ticketKind(), operatorId,
                (System.nanoTime() - row.preparedAt) / 60_000_000_000L, !cardPaid && dialog == null);
    }

    boolean releaseHeldTicket(HeldTicket ticket) {
        if (cardPaid || dialog != null) return false;
        for (int index = 0; index < rows.size(); index++) {
            var row = rows.get(index);
            if (!row.selected || row.issued) continue;
            if (row.preparedAt != ticket.id()) continue;
            rows.remove(index);
            rowScroll = 0;
            gridSelection = -1;
            return true;
        }
        return false;
    }

    private boolean hasCompletedBatch() {
        return pendingCount() == 0 && rows.stream().anyMatch(row -> row.issued);
    }

    private void startNextSale() {
        clearForm();
        rows.clear();
        rowScroll = 0;
        confirmedTrain = "";
        fareQuantities.clear();
        fareKind = FareKind.FULL;
        discount = false;
        for (Entry entry : List.of(Entry.TRAIN, Entry.TO, Entry.TYPE, Entry.CHILD, Entry.LEG, Entry.TERMINUS,
                Entry.ORIGINAL, Entry.DISCOUNT)) {
            values.put(entry, entry == Entry.DISCOUNT && mode == TicketOfficeModel.Mode.DISCOUNT
                    ? DISCOUNT_MODES.getFirst() : "");
            carets.put(entry, 0);
        }
        focusEntry(Entry.TRAIN);
    }

    private void voidTicket() {
        for (int index = rows.size() - 1; index >= 0; index--) {
            GridRow row = rows.get(index);
            if (row.issued) {
                Issued ticket = ledger.find(row.ticketNo);
                if (ticket == null || !ledger.canRelease(ticket)) {
                    message("提示", List.of("关联票或原席位状态不允许作废。"));
                    return;
                }
                ledger.voidTicket(row.ticketNo, operatorId, "郑州");
                row.issued = false;
                row.ticketNo = "";
                shiftTickets = issued.size();
                shiftMoney = issued.stream().mapToDouble(Issued::price).sum();
                return;
            }
        }
        message("提示", List.of("没有可作废的车票。"));
    }

    /** Recheck the whole prepared batch against one railway-clock snapshot before any payment or issue. */
    private boolean checkPendingDeparture() {
        LocalDateTime now = RailwayClock.now();
        boolean expired = rows.stream().filter(row -> row.selected && !row.issued)
                .anyMatch(row -> !row.train.canSell(row.date, now)
                        || row.connection != null && !row.connection.train().canSell(row.connection.date(), now));
        if (!expired) return true;
        clearForm();
        message("停售", List.of("本批次有车次已到发车时刻，待制票已取消，请重新查询。"));
        return false;
    }

    private void cardSwipe() {
        if (!checkPendingDeparture()) return;
        if (emergency()) {
            message("提示", List.of("当前为应急售票，请使用现金。"));
            return;
        }
        if (cardPaid) return;
        double due = pendingMoney();
        if (due <= 0) {
            message("刷卡", List.of("当前没有待收款的票。"));
            return;
        }
        dialogAmount = due;
        dialog = DialogKind.CARD_METHOD;
    }

    private void chooseCardMethod(boolean points) {
        pointsPayment = points;
        dialog = DialogKind.CARD_DEBIT;
    }

    private void debitCard() {
        if (!checkPendingDeparture()) return;
        cardPaid = true;
        values.put(Entry.MONEY, TicketOfficeModel.formatMoney(dialogAmount));
        carets.put(Entry.MONEY, values.get(Entry.MONEY).length());
        dialog = DialogKind.CARD_SUCCESS;
    }

    private boolean isPrintButton(float x, float y) {
        return pendingCount() > 0 && inside(x, y, PRINT_X, BUTTON_T, PRINT_WIDTH, BUTTON_HEIGHT);
    }

    private void returnFromCardPayment() {
        closeDialog();
        active = null;
        selecting = false;
    }

    private void settle() {
        if (!checkPendingDeparture()) return;
        double due = pendingMoney();
        if (due <= 0) {
            message("收款", List.of("当前没有待收款的票。"));
            return;
        }
        double paid = parseMoney(values.get(Entry.MONEY));
        if (paid + 1e-6 < due) {
            message("收款", List.of("收款 " + TicketOfficeModel.formatMoney(paid) + " 元不足，应收 "
                    + TicketOfficeModel.formatMoney(due) + " 元。"));
            return;
        }
        openDialog(DialogKind.PAY, "收款", List.of());
    }

    private double parseMoney(String value) {
        try {
            return Double.parseDouble(value.trim());
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- dialogs
    private void openShiftForm() {
        if (pendingCount() > 0) {
            message("提示", List.of("请先印票或取消待制车票，再结账退出。"));
            return;
        }
        java.util.Arrays.fill(shiftEntries, "");
        shiftField = 0;
        shiftSelectAll = false;
        shiftSummed = false;
        dialog = DialogKind.SHIFT;
    }

    private String shiftAmount(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private double shiftNonCash() {
        return issued.stream().filter(ticket -> nonCashTickets.contains(ticket.number())).mapToDouble(Issued::price).sum();
    }

    private void summarizeShift() {
        long cents = 0;
        for (int index = 0; index < CASH_CENTS.length; index++) {
            if (!shiftEntries[index].isEmpty()) cents += Long.parseLong(shiftEntries[index]) * CASH_CENTS[index];
        }
        shiftCash = cents / 100.0;
        shiftSummed = true;
    }

    private double shiftTotal() {
        int start = CASH_LABELS.length;
        return shiftCash + shiftNonCash() + parseMoney(shiftEntries[start])
                + parseMoney(shiftEntries[start + 1]) + parseMoney(shiftEntries[start + 5]);
    }

    private void shiftQuestion(Action action, String question) {
        message("提示", List.of(question));
        dialog = DialogKind.CONFIRM;
        dialogAction = action;
        dialogHasCancel = true;
        dialogConfirmLabel = "是[Y]";
        dialogCancelLabel = "否[N]";
    }

    private void requestShiftConfirmation() {
        summarizeShift();
        shiftQuestion(Action.SHIFT_CONFIRM, "确认进行结账操作吗？");
    }

    private void finishShift() {
        if (os != null) os.administration.settle(operatorId,
                emergency() ? "应急" : nightShift ? "夜班" : "白班",
                issued.size(), Math.round(issued.stream().mapToDouble(Issued::price).sum() * 100),
                Math.round(shiftCash * 100), Math.round(shiftNonCash() * 100), Math.round(shiftTotal() * 100), emergency());
        System.getLogger(TicketOfficeScreen.class.getName()).log(System.Logger.Level.INFO,
                "窗口101交班，统计日 " + TicketOfficeModel.today() + "，已制 " + shiftTickets
                        + " 张，票款 " + shiftAmount(shiftMoney) + "，现金 " + shiftAmount(shiftCash)
                        + "，非现金 " + shiftAmount(shiftNonCash()) + "，实收 " + shiftAmount(shiftTotal()));
        shiftTickets = 0;
        shiftMoney = 0;
        ledger.nextShift(operatorId, "郑州");
        clearForm();
        rows.clear();
        shiftQuestion(Action.SHIFT_EXIT, "交班日志记录完毕，关闭售票窗口吗？");
    }

    private void cancelDialog() {
        boolean returnToShift = dialogAction == Action.SHIFT_CONFIRM;
        closeDialog();
        if (returnToShift) dialog = DialogKind.SHIFT;
    }

    private void message(String title, List<String> lines) {
        KuaYueOsSound.DING.play();
        dialog = DialogKind.MESSAGE;
        dialogTitle = title;
        dialogLines = lines;
        dialogConfirmLabel = "确定";
        dialogHasCancel = false;
        dialogOptions = List.of();
        dialogAction = Action.NONE;
    }

    private void openExit() {
        dialog = DialogKind.CONFIRM;
        dialogTitle = "售票窗口";
        dialogLines = List.of("确认退出售票窗口吗？");
        dialogConfirmLabel = "是";
        dialogCancelLabel = "否";
        dialogHasCancel = true;
        dialogOptions = List.of();
        dialogAction = Action.EXIT;
    }

    private void openDialog(DialogKind kind, String title, List<String> options) {
        dialog = kind;
        dialogTitle = title;
        dialogLines = List.of();
        dialogOptions = options;
        dialogIndex = 0;
        dialogHasCancel = true;
        dialogConfirmLabel = kind == DialogKind.TICKET ? "打印" : "确定";
        dialogAmount = pendingMoney();
        dialogAction = switch (kind) {
            case SEAT -> Action.NONE;
            case PAY -> Action.NONE;
            case TICKET -> Action.NONE;
            case SHIFT -> Action.SHIFT;
            default -> Action.NONE;
        };
    }

    private boolean clickDialog(float x, float y) {
        if (dialog == DialogKind.SHIFT) {
            if (!inside(x, y, SHIFT_X, SHIFT_Y, 430, 246)) {
                KuaYueOsSound.DING.play();
                return true;
            }
            for (int index = 0; index < shiftEntries.length; index++) {
                float[] bounds = shiftFieldBounds(index);
                if (inside(x, y, bounds[0], bounds[1], bounds[2], 14)) {
                    shiftField = index;
                    shiftSelectAll = true;
                    return true;
                }
            }
            if (inside(x, y, SHIFT_X + 129, SHIFT_Y + 204, 60, 17)) summarizeShift();
            if (inside(x, y, SHIFT_X + 191, SHIFT_Y + 204, 60, 17)) requestShiftConfirmation();
            if (inside(x, y, SHIFT_X + 348, SHIFT_Y + 204, 60, 17)) closeDialog();
            return true;
        }
        if (dialog.isCardPayment()) {
            boolean onPanel = dialog == DialogKind.CARD_METHOD
                    ? inside(x, y, CARD_X, CARD_Y + 25, 216, 88)
                    : inside(x, y, CARD_X, CARD_Y, 216, 171);
            if (!onPanel) {
                KuaYueOsSound.DING.play();
                return true;
            }
            switch (dialog) {
                case CARD_METHOD -> {
                    if (inside(x, y, CARD_X + 12, CARD_Y + 40, 82, 28)) chooseCardMethod(false);
                    if (inside(x, y, CARD_X + 125, CARD_Y + 40, 77, 28)) chooseCardMethod(true);
                }
                case CARD_DEBIT -> {
                    if (inside(x, y, CARD_X + 26, CARD_Y + 122, 59, 18)) debitCard();
                    if (inside(x, y, CARD_X + 129, CARD_Y + 122, 59, 18)) closeDialog();
                }
                case CARD_SUCCESS -> {
                    if (inside(x, y, CARD_X + 82, CARD_Y + 104, 52, 18)) dialog = DialogKind.CARD_COMPLETE;
                }
                case CARD_COMPLETE -> {
                    if (isPrintButton(x, y)) {
                        returnFromCardPayment();
                        print();
                    } else if (inside(x, y, CARD_X + 26, CARD_Y + 122, 59, 18)) {
                        returnFromCardPayment();
                    }
                }
                default -> { }
            }
            return true;
        }
        float[] bounds = dialogBounds();
        float px = bounds[0];
        float py = bounds[1];
        float width = bounds[2];
        float height = bounds[3];
        if (!inside(x, y, px, py, width, height)) {
            KuaYueOsSound.DING.play();
            return true;
        }
        float buttonY = py + height - 22;
        float right = px + width - 10;
        if (dialogHasCancel) {
            if (inside(x, y, right - 56, buttonY, 52, 16)) {
                cancelDialog();
                return true;
            }
            right -= 60;
        }
        if (inside(x, y, right - 56, buttonY, 52, 16)) {
            confirmDialog();
            return true;
        }
        if (inside(x, y, px + width - 16, py + 4, 12, 11)) {
            cancelDialog();
            return true;
        }
        if (dialog == DialogKind.SEAT) {
            float listTop = py + 20 + 16;
            if (inside(x, y, px + 10, listTop, width - 20, height - 60)) {
                int index = (int) ((y - listTop) / 13f);
                if (index >= 0 && index < dialogOptions.size()) {
                    dialogIndex = index;
                }
                return true;
            }
        }
        return true;
    }

    private void closeDialog() {
        dialog = null;
        dialogLines = List.of();
        dialogOptions = List.of();
        dialogAction = Action.NONE;
    }

    private void confirmDialog() {
        DialogKind kind = dialog;
        Action action = dialogAction;
        int index = dialogIndex;
        double amount = dialogAmount;
        closeDialog();
        if (action == Action.EXIT || action == Action.SHIFT_EXIT) {
            onClose();
            return;
        }
        if (action == Action.SHIFT_CONFIRM) {
            finishShift();
            return;
        }
        switch (kind) {
            case SEAT -> {
                if (index >= 0 && index < rows.size()) {
                    gridSelection = index;
                }
            }
            case PAY -> message("收款", List.of("实收 " + TicketOfficeModel.formatMoney(parseMoney(values.get(Entry.MONEY)))
                    + " 元，找零 " + TicketOfficeModel.formatMoney(parseMoney(values.get(Entry.MONEY)) - amount)
                    + " 元。"));
            default -> {
            }
        }
    }

    // ---------------------------------------------------------------- input: mouse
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
        boolean loginWindow = access != Access.SELLING;
        originX = viewport.clampAppX(mouseX - dragOffsetX, loginWindow ? ACCESS_X : 3,
                loginWindow ? ACCESS_W : W - 6);
        originY = viewport.clampAppY(mouseY - dragOffsetY, loginWindow ? ACCESS_Y - 16 : 3);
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
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        float x = designX(mouseX);
        float y = designY(mouseY);
        if (access != Access.SELLING) {
            if (os != null && inside(x, y, ACCESS_X + ACCESS_W - 15, ACCESS_Y - 14, 12, 11)) {
                onClose();
                return true;
            }
            if (os != null && inside(x, y, ACCESS_X, ACCESS_Y - 16, ACCESS_W, 16)) {
                return beginWindowDrag(mouseX, mouseY);
            }
            clickAccess(x, y);
            return true;
        }
        if (dialog != null) {
            return clickDialog(x, y);
        }
        if (os != null && inside(x, y, W - 17, 6, 12, 11)) {
            onClose();
            return true;
        }
        if (os != null && y >= 6 && y < 17 && x >= W - 41 && x < W - 17) {
            if (x < W - 29) os.minimize(program());
            else toggleMaximized();
            return true;
        }
        if (os != null && (inside(x, y, 3, 3, W - 6, TITLE_H))) {
            return beginWindowDrag(mouseX, mouseY);
        }
        if (child != Child.NONE) {
            float[] bounds = childBounds();
            if (inside(x, y, bounds[0] + bounds[2] - 16, bounds[1] + 2, 13, 13)) {
                child = Child.NONE;
                return true;
            }
            if (inside(x, y, bounds[0], bounds[1], bounds[2], bounds[3])) {
                return true;
            }
            child = Child.NONE;
        }
        if (popupItems != null && clickPopup(x, y)) {
            return true;
        }
        if (menuOpen >= 0) {
            if (clickMenu(x, y)) {
                return true;
            }
            menuOpen = -1;
            submenuHighlight = -1;
        }
        if (y >= MENU_T && y < MENU_T + MENU_H) {
            if (clickMenuBar(x, y)) {
                return true;
            }
        }
        if (clickEntry(x, y)) {
            return true;
        }
        if (clickGridArea(x, y)) {
            return true;
        }
        if (clickButtons(x, y)) {
            return true;
        }
        active = null;
        selecting = false;
        return true;
    }

    private boolean clickGridArea(float x, float y) {
        if (rows.size() > visibleRows() && inside(x, y, SCROLL_X, HEAD_T + HEAD_H, SCROLL_W, 11)) {
            rowScroll = Math.max(0, rowScroll - 1);
            return true;
        }
        if (rows.size() > visibleRows() && inside(x, y, SCROLL_X, LIST_B - 11, SCROLL_W, 11)) {
            rowScroll = Math.min(Math.max(0, rows.size() - visibleRows()), rowScroll + 1);
            return true;
        }
        if (!inside(x, y, CELL_L - 1, HEAD_T + HEAD_H, cellRight() - CELL_L + 2, LIST_B - HEAD_T - HEAD_H)) {
            return false;
        }
        int slot = (int) ((y - HEAD_T - HEAD_H) / ROW_H);
        int index = rowScroll + slot;
        if (index < 0 || index >= rows.size()) {
            return true;
        }
        GridRow row = rows.get(index);
        toggleTicketSelection(row);
        gridSelection = index;
        active = null;
        selecting = false;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (access != Access.SELLING) return true;
        float x = designX(mouseX);
        float y = designY(mouseY);
        if (popupItems != null) {
            popupScroll = clamp(popupScroll - (int) Math.signum(scrollY), 0,
                    Math.max(0, popupItems.size() - popupVisibleRows()));
            return true;
        }
        if (inside(x, y, CELL_L, HEAD_T, GRID_R - CELL_L, LIST_B - HEAD_T)) {
            rowScroll = clamp(rowScroll - (int) Math.signum(scrollY), 0,
                    Math.max(0, rows.size() - visibleRows()));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (access != Access.SELLING) return;
        float x = designX(mouseX);
        float y = designY(mouseY);
        submenuHighlight = -1;
        if (menuOpen >= 0) {
            List<MenuRow> entries = menuRows(menuOpen);
            for (int index = 0; index < entries.size(); index++) {
                MenuRow row = entries.get(index);
                if (!row.item().divider() && inside(x, y, row.x(), row.y(), row.width(), row.height())) {
                    submenuHighlight = index;
                    break;
                }
            }
        }
        super.mouseMoved(mouseX, mouseY);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    // ---------------------------------------------------------------- input: keyboard
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (os != null && os.runShortcut(keyCode, modifiers)) return true;
        if (access != Access.SELLING) {
            accessKey(keyCode, modifiers);
            return true;
        }
        if (dialog != null) {
            if (dialog == DialogKind.SHIFT) {
                switch (keyCode) {
                    case GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_F -> closeDialog();
                    case GLFW.GLFW_KEY_H -> summarizeShift();
                    case GLFW.GLFW_KEY_J -> requestShiftConfirmation();
                    case GLFW.GLFW_KEY_Z -> {
                        shiftField = 0;
                        shiftSelectAll = true;
                    }
                    case GLFW.GLFW_KEY_TAB, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                        int direction = (modifiers & GLFW.GLFW_MOD_SHIFT) == 0 ? 1 : -1;
                        shiftField = Math.floorMod(shiftField + direction, shiftEntries.length);
                        shiftSelectAll = true;
                    }
                    case GLFW.GLFW_KEY_BACKSPACE, GLFW.GLFW_KEY_DELETE -> {
                        String value = shiftEntries[shiftField];
                        if (!value.isEmpty()) {
                            shiftEntries[shiftField] = shiftSelectAll || keyCode == GLFW.GLFW_KEY_DELETE
                                    ? "" : value.substring(0, value.length() - 1);
                            shiftSummed = false;
                        }
                        shiftSelectAll = false;
                    }
                    default -> { }
                }
                return true;
            }
            if (dialogAction == Action.SHIFT_CONFIRM || dialogAction == Action.SHIFT_EXIT) {
                if (keyCode == GLFW.GLFW_KEY_Y) confirmDialog();
                if (keyCode == GLFW.GLFW_KEY_N || keyCode == GLFW.GLFW_KEY_ESCAPE
                        || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) cancelDialog();
                return true;
            }
            if (dialog.isCardPayment()) {
                boolean enter = keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER;
                boolean escape = keyCode == GLFW.GLFW_KEY_ESCAPE;
                switch (dialog) {
                    case CARD_METHOD -> {
                        if (enter || keyCode == GLFW.GLFW_KEY_C) chooseCardMethod(false);
                        if (keyCode == GLFW.GLFW_KEY_J) chooseCardMethod(true);
                        if (escape) closeDialog();
                    }
                    case CARD_DEBIT -> {
                        if (enter || keyCode == GLFW.GLFW_KEY_K) debitCard();
                        if (escape || keyCode == GLFW.GLFW_KEY_C) closeDialog();
                    }
                    case CARD_SUCCESS -> {
                        if (enter || escape) dialog = DialogKind.CARD_COMPLETE;
                    }
                    case CARD_COMPLETE -> {
                        if (keyCode == GLFW.GLFW_KEY_N) {
                            returnFromCardPayment();
                            print();
                        } else if (enter || escape || keyCode == GLFW.GLFW_KEY_F) {
                            returnFromCardPayment();
                        }
                    }
                    default -> { }
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                closeDialog();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                confirmDialog();
                return true;
            }
            return true;
        }
        if (handleSaleShortcut(keyCode, modifiers)) return true;
        if (popupItems != null) {
            if (isSeatPopup() && modifiers == 0) {
                int seatIndex = switch (keyCode) {
                    case GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_KP_1 -> 0;
                    case GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_KP_2 -> 1;
                    case GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_KP_3 -> 2;
                    case GLFW.GLFW_KEY_4, GLFW.GLFW_KEY_KP_4 -> 3;
                    case GLFW.GLFW_KEY_W -> 4;
                    default -> -1;
                };
                if (seatIndex >= 0) {
                    choosePopup(seatIndex);
                    return true;
                }
            }
            switch (keyCode) {
                case GLFW.GLFW_KEY_ESCAPE -> {
                    closePopup();
                    return true;
                }
                case GLFW.GLFW_KEY_DOWN -> {
                    popupIndex = Math.min(popupItems.size() - 1, popupIndex + 1);
                    ensurePopupVisible();
                    return true;
                }
                case GLFW.GLFW_KEY_UP -> {
                    popupIndex = Math.max(0, popupIndex - 1);
                    ensurePopupVisible();
                    return true;
                }
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                    choosePopup(popupIndex);
                    return true;
                }
                default -> {
                    if (keyCode >= GLFW.GLFW_KEY_F1 && keyCode <= GLFW.GLFW_KEY_F6) {
                        closePopup();
                        break;
                    }
                    if (!isStationEntry(popupEntry)) return true;
                }
            }
        }
        if (menuOpen >= 0) {
            List<MenuRow> entries = menuRows(menuOpen);
            if ("交班[X]".equals(MENU_NAMES[menuOpen])) {
                int index = switch (keyCode) {
                    case GLFW.GLFW_KEY_Z -> 0;
                    case GLFW.GLFW_KEY_J -> 1;
                    case GLFW.GLFW_KEY_T -> 2;
                    default -> -1;
                };
                if (index >= 0) {
                    chooseMenuItem(entries.get(index).item());
                    return true;
                }
            }
            switch (keyCode) {
                case GLFW.GLFW_KEY_ESCAPE -> {
                    menuOpen = -1;
                    submenuHighlight = -1;
                    return true;
                }
                case GLFW.GLFW_KEY_DOWN -> {
                    submenuHighlight = nextMenuRow(entries, submenuHighlight, 1);
                    return true;
                }
                case GLFW.GLFW_KEY_UP -> {
                    submenuHighlight = nextMenuRow(entries, submenuHighlight, -1);
                    return true;
                }
                case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                    if (submenuHighlight >= 0 && submenuHighlight < entries.size()) {
                        chooseMenuItem(entries.get(submenuHighlight).item());
                    }
                    return true;
                }
                default -> {
                    return true;
                }
            }
        }
        if (child != Child.NONE) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                child = Child.NONE;
                return true;
            }
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            openExit();
            return true;
        }
        if ((modifiers & GLFW.GLFW_MOD_ALT) != 0) {
            for (int index = 0; index < MENU_ACCEL.length; index++) {
                if (keyCode == MENU_ACCEL[index]) {
                    menuOpen = index;
                    submenuHighlight = -1;
                    closePopup();
                    return true;
                }
            }
        }
        if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
            switch (keyCode) {
                case GLFW.GLFW_KEY_1 -> {
                    if (mode != TicketOfficeModel.Mode.DISCOUNT) return false;
                    discount = !discount;
                    return true;
                }
                case GLFW.GLFW_KEY_2 -> {
                    if (mode != TicketOfficeModel.Mode.DISCOUNT) return false;
                    cycleDiscountMode();
                    return true;
                }
                case GLFW.GLFW_KEY_4 -> {
                    cardSwipe();
                    return true;
                }
                case GLFW.GLFW_KEY_A -> {
                    if (active != null) {
                        selecting = true;
                        selectionAnchor = 0;
                        carets.put(active, values.get(active).length());
                    }
                    return true;
                }
                default -> {
                }
            }
        }
        switch (keyCode) {
            case GLFW.GLFW_KEY_F1 -> {
                focusBox(0);
                return true;
            }
            case GLFW.GLFW_KEY_F2 -> {
                if (hasCompletedBatch()) startNextSale();
                else focusBox(1);
                return true;
            }
            case GLFW.GLFW_KEY_F3 -> {
                focusBox(2);
                return true;
            }
            case GLFW.GLFW_KEY_F4 -> {
                focusBox(3);
                return true;
            }
            case GLFW.GLFW_KEY_F5 -> {
                focusEntry(mode == TicketOfficeModel.Mode.VIA ? Entry.CHILD : Entry.TYPE);
                return true;
            }
            case GLFW.GLFW_KEY_F6 -> {
                focusEntry(mode.isVisa() || mode == TicketOfficeModel.Mode.CHILD ? Entry.ORIGINAL : Entry.TERMINUS);
                return true;
            }
            case GLFW.GLFW_KEY_F12 -> {
                query();
                return true;
            }
            default -> {
            }
        }
        if (active != null) {
            boolean handled = editKey(keyCode, modifiers);
            if (!hasConfirmedTrain()) confirmedTrain = "";
            return handled;
        }
        if (modifiers == 0) {
            switch (keyCode) {
                case GLFW.GLFW_KEY_G -> {
                    openMenu(0);
                    return true;
                }
                case GLFW.GLFW_KEY_A -> {
                    openMenu(1);
                    return true;
                }
                case GLFW.GLFW_KEY_D -> {
                    openMenu(2);
                    return true;
                }
                case GLFW.GLFW_KEY_L -> {
                    openMenu(3);
                    return true;
                }
                case GLFW.GLFW_KEY_U -> {
                    openMenu(4);
                    return true;
                }
                case GLFW.GLFW_KEY_B -> {
                    openMenu(6);
                    return true;
                }
                case GLFW.GLFW_KEY_X -> {
                    openMenu(5);
                    return true;
                }
                case GLFW.GLFW_KEY_R -> {
                    openSeatChoices();
                    return true;
                }
                case GLFW.GLFW_KEY_N -> {
                    print();
                    return true;
                }
                case GLFW.GLFW_KEY_E -> {
                    clearForm();
                    return true;
                }
                case GLFW.GLFW_KEY_1 -> {
                    if (mode != TicketOfficeModel.Mode.DISCOUNT) return false;
                    discount = !discount;
                    return true;
                }
                case GLFW.GLFW_KEY_2 -> {
                    if (mode != TicketOfficeModel.Mode.DISCOUNT) return false;
                    cycleDiscountMode();
                    return true;
                }
                case GLFW.GLFW_KEY_DOWN -> {
                    gridSelection = Math.min(rows.size() - 1, gridSelection + 1);
                    return true;
                }
                case GLFW.GLFW_KEY_UP -> {
                    gridSelection = Math.max(0, gridSelection - 1);
                    return true;
                }
                case GLFW.GLFW_KEY_SPACE -> {
                    if (gridSelection >= 0 && gridSelection < rows.size()) {
                        toggleTicketSelection(rows.get(gridSelection));
                    }
                    return true;
                }
                default -> {
                }
            }
        }
        return true;
    }

    /** Opens a pull-down from a bare letter, so the menu bar does not depend on the Alt key in game. */
    private void openMenu(int index) {
        menuOpen = index;
        submenuHighlight = 0;
        closePopup();
    }

    private void cycleDiscountMode() {
        int index = DISCOUNT_MODES.indexOf(values.get(Entry.DISCOUNT));
        values.put(Entry.DISCOUNT, DISCOUNT_MODES.get((index + 1) % DISCOUNT_MODES.size()));
    }

    private int nextMenuRow(List<MenuRow> entries, int current, int direction) {
        int index = current;
        for (int step = 0; step < entries.size(); step++) {
            index += direction;
            if (index < 0) {
                index = entries.size() - 1;
            }
            if (index >= entries.size()) {
                index = 0;
            }
            if (!entries.get(index).item().divider()) {
                return index;
            }
        }
        return current;
    }

    private void ensurePopupVisible() {
        int visible = popupVisibleRows();
        if (popupIndex < popupScroll) {
            popupScroll = popupIndex;
        } else if (popupIndex >= popupScroll + visible) {
            popupScroll = popupIndex - visible + 1;
        }
    }

    private void focusBox(int index) {
        List<Box> boxes = boxes();
        if (index >= boxes.size()) {
            return;
        }
        active = boxes.get(index).entry();
        carets.put(active, values.get(active).length());
        selecting = false;
        closePopup();
        if (isStationEntry(active) || active == Entry.TRAIN || active == fareEntry()) selectEntryText();
        else openPopupFor(active);
    }

    private static boolean isStationEntry(Entry entry) {
        return entry == Entry.FROM || entry == Entry.TO || entry == Entry.TERMINUS;
    }

    private void selectEntryText() {
        closePopup();
        selectionAnchor = 0;
        selecting = !values.get(active).isEmpty();
    }

    private void updateStationCandidates() {
        if (isStationEntry(active)) openPopupFor(active);
    }

    private void focusEntry(Entry entry) {
        List<Box> fields = boxes();
        for (int index = 0; index < fields.size(); index++) {
            if (fields.get(index).entry() == entry) {
                focusBox(index);
                return;
            }
        }
    }

    private boolean editKey(int keyCode, int modifiers) {
        String value = values.get(active);
        int caret = Math.min(carets.get(active), value.length());
        switch (keyCode) {
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (selecting) {
                    deleteSelection();
                } else if (caret > 0) {
                    values.put(active, value.substring(0, caret - 1) + value.substring(caret));
                    carets.put(active, caret - 1);
                }
                updateStationCandidates();
                return true;
            }
            case GLFW.GLFW_KEY_DELETE -> {
                if (selecting) {
                    deleteSelection();
                } else if (caret < value.length()) {
                    values.put(active, value.substring(0, caret) + value.substring(caret + 1));
                }
                updateStationCandidates();
                return true;
            }
            case GLFW.GLFW_KEY_LEFT -> {
                if (active == fareEntry()) {
                    cycleFareKind(-1);
                    return true;
                }
                carets.put(active, Math.max(0, caret - 1));
                selecting = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0 && selecting;
                return true;
            }
            case GLFW.GLFW_KEY_RIGHT -> {
                if (active == fareEntry()) {
                    cycleFareKind(1);
                    return true;
                }
                carets.put(active, Math.min(value.length(), caret + 1));
                return true;
            }
            case GLFW.GLFW_KEY_HOME -> {
                carets.put(active, 0);
                return true;
            }
            case GLFW.GLFW_KEY_END -> {
                carets.put(active, value.length());
                return true;
            }
            case GLFW.GLFW_KEY_TAB -> {
                if (!isStationEntry(active) || resolveStationEntry(active)) {
                    stepBox((modifiers & GLFW.GLFW_MOD_SHIFT) != 0 ? -1 : 1);
                }
                return true;
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                commitEntry();
                return true;
            }
            case GLFW.GLFW_KEY_DOWN -> {
                openPopupFor(active);
                return true;
            }
            default -> {
                return true;
            }
        }
    }

    private void deleteSelection() {
        String value = values.get(active);
        int caret = Math.min(carets.get(active), value.length());
        int from = Math.min(selectionAnchor, caret);
        int to = Math.max(selectionAnchor, caret);
        values.put(active, value.substring(0, from) + value.substring(to));
        carets.put(active, from);
        selecting = false;
    }

    private void stepBox(int direction) {
        List<Box> boxes = boxes();
        int index = 0;
        for (int i = 0; i < boxes.size(); i++) {
            if (boxes.get(i).entry() == active) {
                index = i;
                break;
            }
        }
        int next = index + direction;
        if (next < 0 || next >= boxes.size()) {
            active = null;
            selecting = false;
            closePopup();
            return;
        }
        active = boxes.get(next).entry();
        carets.put(active, values.get(active).length());
        selecting = false;
        closePopup();
        if (isStationEntry(active) || active == Entry.TRAIN) selectEntryText();
    }

    private void commitEntry() {
        if (isStationEntry(active) && !resolveStationEntry(active)) return;
        if (active == Entry.TO && mode == TicketOfficeModel.Mode.NORMAL && values.get(Entry.TRAIN).isBlank()) {
            queryRouteAvailability();
            return;
        }
        if (active == Entry.TRAIN) {
            confirmedTrain = "";
            String number = values.get(Entry.TRAIN).strip();
            Train train = TicketOfficeModel.timetable().stream()
                    .filter(candidate -> candidate.number().equalsIgnoreCase(number)).findFirst().orElse(null);
            if (train == null) {
                message("提示", List.of("没有找到车次 " + number + "。"));
                return;
            }
            values.put(Entry.TRAIN, train.number());
            if (mode != TicketOfficeModel.Mode.NORMAL && values.get(Entry.FROM).isBlank()) {
                values.put(Entry.FROM, train.from());
            }
            if (mode == TicketOfficeModel.Mode.NORMAL
                    && (values.get(Entry.FROM).isBlank() || !resolveStationEntry(Entry.FROM))) {
                if (values.get(Entry.FROM).isBlank()) focusEntry(Entry.FROM);
                return;
            }
            confirmedTrain = train.number();
            focusEntry(Entry.TO);
            if (mode == TicketOfficeModel.Mode.NORMAL) {
                List<String> destinations = TicketOfficeModel.lookup(train.number(), values.get(Entry.FROM), "")
                        .stream().filter(route -> route.number().equals(train.number()))
                        .map(Train::to).distinct().toList();
                if (!destinations.contains(values.get(Entry.TO))) {
                    values.put(Entry.TO, "");
                    carets.put(Entry.TO, 0);
                    selecting = false;
                }
                showPopup(Entry.TO, destinations);
            }
            return;
        }
        if (active == Entry.TYPE || active == Entry.CHILD) {
            openSeatChoices();
            return;
        }
        if (active == Entry.MONEY) {
            settle();
            return;
        }
        stepBox(1);
        if (active == null) {
            query();
        }
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (access != Access.SELLING) {
            if (access == Access.PAUSED || (access == Access.LOGIN && editingPassword)) {
                int passwordLimit = os == null ? 16 : KuaYueOsAccounts.MAX_PASSWORD_LENGTH;
                if (!Character.isISOControl(character) && passwordInput.length() < passwordLimit) passwordInput.append(character);
            } else if (access == Access.LOGIN && character >= '0' && character <= '9' && operatorId.length() < 12) {
                operatorId += character;
                operatorName = "";
                passwordInput.setLength(0);
            }
            return true;
        }
        if (dialog == DialogKind.SHIFT) {
            String value = shiftSelectAll ? "" : shiftEntries[shiftField];
            boolean digit = character >= '0' && character <= '9';
            boolean decimal = character == '.' && shiftField >= CASH_LABELS.length && !value.contains(".");
            if ((digit || decimal) && value.length() < 7) {
                shiftEntries[shiftField] = value + character;
                shiftSelectAll = false;
                shiftSummed = false;
            }
            return true;
        }
        if (dialog != null || isSeatPopup() || popupEntry == Entry.TRAIN) {
            return true;
        }
        if (active == null || active == Entry.DISCOUNT) {
            return true;
        }
        if (!accepts(active, character)) {
            return true;
        }
        if (active == Entry.TRAIN && hasCompletedBatch()) startNextSale();
        String value = values.get(active);
        if (active == fareEntry() && !selecting && value.length() >= 2) return true;
        int caret = Math.min(carets.get(active), value.length());
        if (selecting) {
            deleteSelection();
            value = values.get(active);
            caret = Math.min(carets.get(active), value.length());
        }
        if (active == Entry.TRAIN || active == Entry.LEG || active == Entry.ORIGINAL || isStationEntry(active)) {
            if (character >= 'Ａ' && character <= 'Ｚ') {
                character = (char) ('A' + character - 'Ａ');
            } else if (character >= 'ａ' && character <= 'ｚ') {
                character = (char) ('A' + character - 'ａ');
            } else if (character >= 'a' && character <= 'z') {
                character = Character.toUpperCase(character);
            }
        }
        String addition = String.valueOf(character);
        values.put(active, value.substring(0, caret) + addition + value.substring(caret));
        if (active == Entry.TRAIN) confirmedTrain = "";
        carets.put(active, caret + 1);
        selecting = false;
        updateStationCandidates();
        return true;
    }

    private boolean accepts(Entry entry, char character) {
        if (Character.isISOControl(character)) {
            return false;
        }
        return switch (entry) {
            case DATE, MONEY -> Character.isDigit(character) || (entry == Entry.MONEY && character == '.');
            case TYPE, CHILD -> character >= '0' && character <= '9';
            case TRAIN, LEG, ORIGINAL -> Character.isLetterOrDigit(character) || character == '-';
            default -> character >= ' ' && character != 127;
        };
    }
}
