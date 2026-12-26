package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.client.BookingLedger.Reservation;
import cn.kycraft.kuayue.content.booking.client.BookingLedger.ReservedLeg;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Seat;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Train;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeScreen.FareKind;
import com.lowdragmc.lowdraglib2.gui.holder.ModularUIScreen;
import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.math.Size;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;

/** Reservation workstation with its own login and the session's shared ticket inventory. */
final class ReservationScreen extends ModularUIScreen implements KuaYueOsSession.Window {
    private static final int W = KuaYueDesktop.WIDTH;
    private static final int H = KuaYueDesktop.HEIGHT;
    private static final int ROWS = 12;
    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final KuaYueOsSession.Program PROGRAM = KuaYueOsSession.RESERVATION;
    private static final List<String> MODES = List.of("普通订票", "普客到底", "快速到底", "特快到底");
    private static final FareKind[] FARES = {FareKind.FULL, FareKind.CHILD, FareKind.STUDENT, FareKind.DISABLED,
            FareKind.FREE, FareKind.FAMILY_VISIT, FareKind.HALF, FareKind.SINGLE, FareKind.MILITARY};
    private enum Page { ENTRY, CUSTOMER, ORDERS, DETAIL, SUMMARY, CANCEL, PRINT, INVENTORY }

    private enum Field {
        CONTRACT("合同号", 12, 236), DATE("发车日期", 12, 257), PICKUP("取票点", 12, 278),
        TRAIN("车次", 165, 236), FROM("发站", 165, 257), TRANSFER("换乘站", 165, 278),
        TO("终到站", 165, 299), SEAT("席别", 318, 236), COUNT("票数", 318, 257), FARE("票种", 318, 278),
        NAME("客户姓名", 12, 244), QUERY("流水号 / 合同号", 12, 40),
        LOWER("下铺", 344, 111), MIDDLE("中铺", 344, 132), UPPER("上铺", 344, 153);

        final String label;
        final int x;
        final int y;

        Field(String label, int x, int y) {
            this.label = label;
            this.x = x;
            this.y = y;
        }

        int inputX() { return x + (this == QUERY ? 88 : 51); }
        int width() { return this == QUERY ? 132 : x == 344 ? 59 : 88; }
    }

    private record Draft(List<ReservedLeg> legs, FareKind fare, int count, double total, boolean appointment) { }

    private final KuaYueOsSession os;
    private final BookingLedger ledger;
    private final String operator;
    private final EnumMap<Field, String> values = new EnumMap<>(Field.class);
    private Page page = Page.ENTRY;
    private Field field = Field.CONTRACT;
    private boolean replaceInput = true;
    private int mode;
    private boolean choosingMode;
    private boolean adjustingBerths;
    private List<String> options = List.of();
    private int optionIndex;
    private int row;
    private int scroll;
    private String notice = "";
    private Draft draft;
    private Reservation selected;
    private final KuaYueDesktop.WindowBounds bounds = new KuaYueDesktop.WindowBounds();
    @Override public KuaYueDesktop.WindowBounds windowBounds() { return bounds; }
    private int layoutWidth = -1;
    private int layoutHeight = -1;
    private boolean dragging;
    private double dragX;
    private double dragY;

    ReservationScreen(KuaYueOsSession os, String operator) {
        super(ModularUI.of(UI.of(new UIElement(), List.of(),
                        screen -> Size.of(Math.max(1, screen.width), Math.max(1, screen.height)))),
                Component.literal(PROGRAM.title()));
        this.os = os;
        this.ledger = os.ledger;
        this.operator = operator;
        for (var input : Field.values()) values.put(input, "");
        values.put(Field.DATE, TicketOfficeModel.today());
        values.put(Field.FROM, "郑州");
        values.put(Field.COUNT, "1");
        values.put(Field.FARE, "全");
        modularUI.shouldCloseOnEsc(false);
        modularUI.setTickWhileRending(false);
    }

    @Override
    public void init() {
        dragging = false;
        var root = modularUI.ui.rootElement;
        root.layout(layout -> layout.setWidth(Math.max(1, width)).setHeight(Math.max(1, height)));
        root.style(style -> style.backgroundTexture(new Canvas()));
        super.init();
        if (layoutWidth == width && layoutHeight == height) return;
        layoutWidth = width;
        layoutHeight = height;
        bounds.layout(viewport(), 32, 10);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int x, int y, float tick) { }
    @Override public void onClose() { os.close(PROGRAM); }

    private final class Canvas extends ColorRectTexture {
        Canvas() { super(0); }
        @Override public ColorRectTexture copy() { return new Canvas(); }
        @Override protected void drawInternal(GuiGraphics g, float mouseX, float mouseY, float x, float y,
                                              float width, float height, float partialTick) {
            KuaYueDesktop.paintBehindWindow(g, font, ReservationScreen.this.width,
                    ReservationScreen.this.height, os, PROGRAM);
            paintWindow(g, true);
        }
    }

    private KuaYueDesktop.Viewport viewport() { return KuaYueDesktop.viewport(width, height); }
    private float localX(double x) { return bounds.localX(x); }
    private float localY(double y) { return bounds.localY(y); }

    @Override
    public boolean containsWindowPoint(double x, double y) {
        return bounds.ready() && inside(localX(x), localY(y), 0, 0, W, H);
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
        TrsSkin.titleBar(g, 3, 3, W - 6, 16, active);
        TrsSkin.textIn(g, font, "预约预定  ·  " + MODES.get(mode) + "  ·  " + operator, 9, 3, 16, TrsSkin.WHITE);
        KuaYueDesktop.paintWindowButtons(g, font, W, bounds.maximized());
        TrsSkin.closeButton(g, W - 17, 6, 12, 11, false);
        TrsSkin.button(g, font, "订票方式", 7, 22, 68, 17, true, choosingMode);
        TrsSkin.button(g, font, "订单查询[F4]", 79, 22, 84, 17, true, page == Page.ORDERS);
        TrsSkin.button(g, font, "汇总[F5]", 167, 22, 69, 17, true, page == Page.SUMMARY);
        TrsSkin.button(g, font, "车次余票[F7]", 240, 22, 87, 17, true, page == Page.INVENTORY);
        TrsSkin.button(g, font, "返回[Esc]", 399, 22, 72, 17, true, false);
        switch (page) {
            case ENTRY, CUSTOMER -> paintEntry(g);
            case ORDERS -> paintOrders(g);
            case DETAIL, CANCEL -> paintDetail(g);
            case SUMMARY -> paintSummary(g);
            case PRINT -> paintPrint(g);
            case INVENTORY -> paintInventory(g);
        }
        TrsSkin.text(g, font, font.plainSubstrByWidth(notice, 455), 12, 345, TrsSkin.NAVY);
        if (choosingMode) paintOptions(g, MODES, mode);
        else if (!options.isEmpty()) paintOptions(g, options, optionIndex);
        pose.popPose();
        g.disableScissor();
    }

    private void paintEntry(GuiGraphics g) {
        gridHeading(g, 44, "批次       发车日期        车次      发站        换乘站       终到站        席别     票种   张数      金额");
        TrsSkin.rect(g, 7, 60, 466, 144, TrsSkin.FIELD_BG);
        if (draft != null) {
            int y = 62;
            for (var leg : draft.legs()) {
                TrsSkin.textIn(g, font, "  1     " + leg.date() + "     " + leg.train().number() + "     "
                        + leg.train().from() + " → " + leg.train().to() + "    " + leg.seatClass() + "    "
                        + draft.fare().caption + "    " + draft.count(), 10, y, 15, TrsSkin.BLACK);
                y += 15;
            }
            TrsSkin.textRight(g, font, TicketOfficeModel.formatMoney(draft.total()), 460, 66, TrsSkin.NAVY);
        }
        TrsSkin.text(g, font, "已订票数：" + (draft == null ? 0 : draft.count()), 20, 210, TrsSkin.NAVY);
        TrsSkin.textRight(g, font, "款项：" + (draft == null ? "0.00" : TicketOfficeModel.formatMoney(draft.total())),
                455, 210, TrsSkin.NAVY);
        TrsSkin.sunken(g, 7, 224, 466, 113);
        if (page == Page.CUSTOMER) {
            TrsSkin.titleBar(g, 8, 225, 464, 15, true);
            TrsSkin.textIn(g, font, "订户信息", 13, 225, 15, TrsSkin.WHITE);
            paintField(g, Field.NAME);
            TrsSkin.text(g, font, "取票点 " + value(Field.PICKUP) + "     订票编号 " + ledger.nextReservationNumber(),
                    12, 275, TrsSkin.TEAL);
            TrsSkin.button(g, font, "F3 确认返回", 212, 307, 94, 19, true, false);
            TrsSkin.button(g, font, "Esc 取消", 316, 307, 78, 19, true, false);
        } else {
            for (var input : inputs()) paintField(g, input);
            TrsSkin.button(g, font, "提交订票[F3]", 329, 306, 126, 20, true, false);
            TrsSkin.button(g, font, "铺位调整[F9]", 329, 207, 126, 16, true, adjustingBerths);
            TrsSkin.text(g, font, "流水号 " + ledger.nextReservationNumber(), 14, 321, TrsSkin.RED);
            if (adjustingBerths) {
                TrsSkin.windowChrome(g, 336, 86, 130, 99);
                TrsSkin.titleBar(g, 339, 89, 124, 16, true);
                TrsSkin.textIn(g, font, "铺位调整", 344, 89, 16, TrsSkin.WHITE);
                for (var input : berthFields()) paintField(g, input);
            }
        }
    }

    private void gridHeading(GuiGraphics g, int y, String label) {
        TrsSkin.rect(g, 7, y, 466, 16, TrsSkin.TEAL);
        TrsSkin.textIn(g, font, label, 11, y, 16, TrsSkin.WHITE);
    }

    private void paintField(GuiGraphics g, Field input) {
        TrsSkin.textIn(g, font, input.label, input.x, input.y, 17, TrsSkin.BLACK);
        TrsSkin.sunken(g, input.inputX(), input.y, input.width(), 17);
        TrsSkin.rect(g, input.inputX() + 1, input.y + 1, input.width() - 2, 15,
                field == input ? TrsSkin.NAVY : TrsSkin.FIELD_BG);
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(value(input), input.width() - 6, true),
                input.inputX() + 3, input.y, 17, field == input ? TrsSkin.WHITE : TrsSkin.BLACK);
    }

    private void paintOptions(GuiGraphics g, List<String> labels, int selectedIndex) {
        int start = Math.max(0, selectedIndex - 8);
        int end = Math.min(start + 9, labels.size());
        TrsSkin.rect(g, 9, 44, 137, (end - start) * 16 + 4, TrsSkin.SILVER);
        TrsSkin.raised(g, 9, 44, 137, (end - start) * 16 + 4);
        for (int index = start; index < end; index++) {
            int y = 46 + (index - start) * 16;
            boolean selectedOption = index == selectedIndex;
            if (selectedOption) TrsSkin.rect(g, 11, y, 133, 16, TrsSkin.NAVY);
            TrsSkin.textIn(g, font, labels.get(index), 15, y, 16, selectedOption ? TrsSkin.WHITE : TrsSkin.BLACK);
        }
    }

    private List<Reservation> matches() {
        String query = value(Field.QUERY);
        return ledger.reservations().reversed().stream()
                .filter(order -> order.number().contains(query) || order.contract().contains(query)
                        || order.legs().getFirst().date().equals(query)).toList();
    }

    private void paintOrders(GuiGraphics g) {
        paintField(g, Field.QUERY);
        TrsSkin.text(g, font, "可输入流水号、合同号或发车日期", 244, 46, TrsSkin.NAVY);
        gridHeading(g, 64, "流水号               合同号     发车日期      车次      终到站     张数     状态");
        var orders = matches();
        for (int index = scroll; index < Math.min(orders.size(), scroll + ROWS); index++) {
            var order = orders.get(index);
            var train = order.legs().getFirst().train();
            int y = 81 + (index - scroll) * 17;
            if (index == row) TrsSkin.rect(g, 8, y, 464, 17, TrsSkin.NAVY);
            int color = index == row ? TrsSkin.WHITE : TrsSkin.BLACK;
            String[] text = {order.number(), order.contract(), order.legs().getFirst().date(),
                    train.number(), order.legs().getLast().train().to(), Integer.toString(order.quantity()), order.status()};
            int[] columns = {12, 105, 166, 236, 285, 350, 394, 469};
            for (int column = 0; column < text.length; column++) {
                TrsSkin.textIn(g, font, font.plainSubstrByWidth(text[column], columns[column + 1] - columns[column] - 3),
                        columns[column], y, 17, color);
            }
        }
        TrsSkin.button(g, font, "查询[Enter]", 14, 307, 92, 20, true, false);
        TrsSkin.button(g, font, "明细[F3]", 113, 307, 92, 20, !orders.isEmpty(), false);
    }

    private void paintDetail(GuiGraphics g) {
        TrsSkin.text(g, font, "流水号 " + selected.number() + "   合同号 " + selected.contract()
                + "   " + selected.status(), 13, 51, TrsSkin.NAVY);
        TrsSkin.text(g, font, "客户 " + selected.customer() + "   取票点 " + selected.pickup()
                + "   操作员 " + selected.operator(), 13, 69, TrsSkin.BLACK);
        gridHeading(g, 88, "发车日期         车次         区间 / 席位");
        int y = 110;
        for (var leg : selected.legs()) {
            TrsSkin.text(g, font, leg.date() + "   " + leg.train().number() + "   "
                    + leg.train().from() + " → " + leg.train().to() + "   " + leg.seatClass(), 13, y, TrsSkin.BLACK);
            y += 16;
            String seats = String.join("  ", leg.seats().stream()
                    .map(seat -> seat.coach() + "车" + seat.number()).toList());
            while (!seats.isEmpty()) {
                String line = font.plainSubstrByWidth(seats, 442);
                TrsSkin.text(g, font, line, 23, y, TrsSkin.NAVY);
                seats = seats.substring(line.length()).stripLeading();
                y += 13;
            }
        }
        TrsSkin.text(g, font, selected.quantity() + " 张   " + selected.fareKind() + "票   "
                + TicketOfficeModel.formatMoney(selected.total()) + " 元", 13, 277, TrsSkin.NAVY);
        TrsSkin.button(g, font, "取消订单[Del]", 13, 307, 100, 20, !selected.cancelled(), false);
        TrsSkin.button(g, font, "打印预览[F6]", 120, 307, 105, 20, true, false);
        if (page == Page.CANCEL) {
            TrsSkin.windowChrome(g, 131, 130, 218, 94);
            TrsSkin.titleBar(g, 134, 133, 212, 16, true);
            TrsSkin.textIn(g, font, "取消订单", 141, 133, 16, TrsSkin.WHITE);
            TrsSkin.textCentered(g, font, "确认取消 " + selected.number() + "？", 240, 162, TrsSkin.BLACK);
            TrsSkin.button(g, font, "确认[Enter]", 154, 191, 80, 19, true, false);
            TrsSkin.button(g, font, "返回[Esc]", 245, 191, 80, 19, true, false);
        }
    }

    private void paintSummary(GuiGraphics g) {
        gridHeading(g, 44, "订单状态                  单数                张数                金额");
        int y = 66;
        for (String status : List.of("已订座", "已预约", "已取消")) {
            var orders = ledger.reservations().stream().filter(order -> order.status().equals(status)).toList();
            TrsSkin.text(g, font, status, 16, y, TrsSkin.BLACK);
            TrsSkin.text(g, font, Integer.toString(orders.size()), 143, y, TrsSkin.NAVY);
            TrsSkin.text(g, font, Integer.toString(orders.stream().mapToInt(Reservation::quantity).sum()), 235, y, TrsSkin.NAVY);
            TrsSkin.text(g, font, TicketOfficeModel.formatMoney(orders.stream().mapToDouble(Reservation::total).sum()),
                    330, y, TrsSkin.NAVY);
            y += 21;
        }
    }

    private void paintPrint(GuiGraphics g) {
        TrsSkin.rect(g, 31, 51, 418, 277, TrsSkin.WHITE);
        TrsSkin.outline(g, 31, 51, 418, 277, TrsSkin.SILVER_DARK);
        TrsSkin.textCentered(g, font, "预约预定订单", W / 2f, 69, TrsSkin.BLACK);
        TrsSkin.text(g, font, "流水号 " + selected.number() + "   " + selected.status(), 47, 92, TrsSkin.BLACK);
        TrsSkin.text(g, font, "合同号 " + selected.contract() + "   取票点 " + selected.pickup(), 47, 111, TrsSkin.BLACK);
        TrsSkin.text(g, font, "订户 " + selected.customer() + "   操作员 " + selected.operator(), 47, 130, TrsSkin.BLACK);
        int y = 158;
        for (var leg : selected.legs()) {
            TrsSkin.text(g, font, leg.date() + "   " + leg.train().number() + "   " + leg.train().from()
                    + " → " + leg.train().to() + "   " + leg.seatClass(), 47, y, TrsSkin.BLACK);
            y += 18;
        }
        TrsSkin.hline(g, 47, 260, 386, TrsSkin.SILVER_DARK);
        TrsSkin.text(g, font, selected.fareKind() + "票  " + selected.quantity() + " 张   ￥"
                + TicketOfficeModel.formatMoney(selected.total()), 47, 277, TrsSkin.BLACK);
    }

    private void paintInventory(GuiGraphics g) {
        TrsSkin.text(g, font, "按录入区的日期、车次和站名查询。", 13, 46, TrsSkin.NAVY);
        gridHeading(g, 64, "车次       发站          到站          发点              到点              席别 / 余票");
        String from = station(Field.FROM);
        String to = station(Field.TO);
        if (!value(Field.FROM).isBlank() && from.isEmpty() || !value(Field.TO).isBlank() && to.isEmpty()) {
            TrsSkin.text(g, font, "请返回录入区核对站名。", 13, 88, TrsSkin.RED);
            return;
        }
        List<Train> trains = TicketOfficeModel.lookup(value(Field.TRAIN), from, to);
        int y = 83;
        for (var train : trains.stream().limit(14).toList()) {
            TrsSkin.text(g, font, train.number(), 13, y, TrsSkin.NAVY);
            TrsSkin.text(g, font, train.from(), 64, y, TrsSkin.BLACK);
            TrsSkin.text(g, font, train.to(), 121, y, TrsSkin.BLACK);
            TrsSkin.text(g, font, train.departureOn(value(Field.DATE)), 181, y, TrsSkin.BLACK);
            TrsSkin.text(g, font, train.arrivalOn(value(Field.DATE)), 248, y, TrsSkin.BLACK);
            String remaining = String.join(" ", train.fares().stream()
                    .map(fare -> fare.seatClass() + ledger.remaining(train, value(Field.DATE), fare)).toList());
            TrsSkin.text(g, font, font.plainSubstrByWidth(remaining, 151), 315, y, TrsSkin.NAVY);
            y += 16;
        }
        if (trains.isEmpty()) TrsSkin.text(g, font, "没有符合条件的车次。", 13, 88, TrsSkin.RED);
    }

    private List<Field> inputs() {
        return mode == 0
                ? List.of(Field.CONTRACT, Field.DATE, Field.PICKUP, Field.TRAIN, Field.FROM, Field.TO, Field.SEAT, Field.COUNT, Field.FARE)
                : List.of(Field.CONTRACT, Field.DATE, Field.PICKUP, Field.TRAIN, Field.FROM, Field.TRANSFER, Field.TO,
                        Field.SEAT, Field.COUNT, Field.FARE);
    }

    private String value(Field input) { return values.get(input); }

    private void focus(Field input) {
        field = input;
        replaceInput = true;
        options = List.of();
    }

    private void advance() {
        if (field == Field.CONTRACT && value(Field.PICKUP).isBlank()) {
            values.put(Field.PICKUP, os.data.defaultPickup(value(Field.CONTRACT)));
        }
        var inputs = inputs();
        int next = inputs.indexOf(field) + 1;
        if (next < inputs.size()) focus(inputs.get(next));
        else prepare();
    }

    private void showOptions() {
        options = switch (field) {
            case SEAT -> TicketOfficeModel.lookup(value(Field.TRAIN), value(Field.FROM),
                            value(mode == 0 ? Field.TO : Field.TRANSFER)).stream()
                    .flatMap(train -> train.fares().stream()).map(TicketOfficeModel.Fare::seatClass).distinct().toList();
            case FARE -> Arrays.stream(FARES).map(fare -> fare.caption).toList();
            case TRAIN -> TicketOfficeModel.lookup(value(Field.TRAIN), "", "").stream().map(Train::number).distinct().toList();
            case FROM, TO, TRANSFER -> TicketOfficeModel.stationMatches(value(field)).stream()
                    .map(TicketOfficeModel.Station::name).toList();
            default -> List.of();
        };
        optionIndex = Math.max(0, options.indexOf(value(field)));
        if (options.isEmpty()) notice = "没有匹配项。";
    }

    private static List<Field> berthFields() { return List.of(Field.LOWER, Field.MIDDLE, Field.UPPER); }

    private int berthCount(Field field) {
        String value = value(field);
        if (value.isBlank()) return 0;
        try {
            int count = Integer.parseInt(value);
            return count < 0 || count > 20 ? 21 : count;
        } catch (NumberFormatException e) {
            return 21;
        }
    }

    private void toggleBerths() {
        adjustingBerths = !adjustingBerths;
        focus(adjustingBerths ? Field.LOWER : Field.SEAT);
    }

    private boolean buildDraft() {
        LocalDate travel;
        int count;
        try {
            travel = LocalDate.parse(value(Field.DATE), DATE);
            count = Integer.parseInt(value(Field.COUNT));
        } catch (DateTimeParseException | NumberFormatException e) {
            return fail("请输入有效日期（YYYYMMDD）和票数。");
        }
        if (travel.isBefore(RailwayClock.date()) || count < 1 || count > 20) return fail("日期不能早于今天，票数应为 1～20。");
        if (value(Field.CONTRACT).isBlank() || value(Field.PICKUP).isBlank()) return fail("请填写合同号和取票点。");
        String from = station(Field.FROM);
        String to = station(Field.TO);
        String transfer = mode == 0 ? to : station(Field.TRANSFER);
        if (from.isBlank() || to.isBlank() || transfer.isBlank() || from.equals(to)
                || mode != 0 && (from.equals(transfer) || transfer.equals(to))) return fail("请核对发站、换乘站和终到站。");
        String number = value(Field.TRAIN).toUpperCase(Locale.ROOT);
        var first = TicketOfficeModel.lookup(number, from, transfer).stream()
                .filter(train -> train.number().equals(number)).findFirst().orElse(null);
        if (first == null) return fail("没有符合区间的指定车次。");
        if (!first.canSell(value(Field.DATE), RailwayClock.now())) return fail("首程车次已到发车时刻，不能预约或订座。");
        String seatClass = value(Field.SEAT);
        FareKind fare = Arrays.stream(FARES).filter(kind -> kind.caption.equals(value(Field.FARE))).findFirst().orElse(null);
        if (fare == null || seatClass.isBlank()) return fail("请确认席别和票种。");
        int berths = berthFields().stream().mapToInt(this::berthCount).sum();
        if (berths > count || berths > 0 && (!seatClass.equals("硬卧") || fare == FareKind.FREE)) {
            return fail("铺位数量不能超过票数，铺位调整用于占座硬卧票。");
        }
        boolean through = mode != 0;
        if (travel.isAfter(RailwayClock.date().plusDays(os.data.horizon(through, true)))) {
            return fail("发车日期超出可预约范围。");
        }
        boolean appointment = travel.isAfter(RailwayClock.date().plusDays(os.data.horizon(through, false)));
        boolean withoutSeats = appointment || fare == FareKind.FREE;
        var legs = new ArrayList<ReservedLeg>();
        var firstLeg = leg(first, travel, seatClass, count, withoutSeats);
        if (firstLeg == null) return fail("首程没有足够的指定席别。");
        legs.add(firstLeg);
        if (mode != 0) {
            LocalDate arrival = first.arrive().compareTo(first.depart()) < 0 ? travel.plusDays(1) : travel;
            var onward = TicketOfficeModel.lookup("", transfer, to).stream()
                    .filter(train -> TicketOfficeModel.trainTier(train) == mode - 1)
                    .map(train -> leg(train, train.depart().compareTo(first.arrive()) <= 0 ? arrival.plusDays(1) : arrival,
                            seatClass, count, withoutSeats)).filter(java.util.Objects::nonNull).findFirst().orElse(null);
            if (onward == null) return fail("没有符合订票方式和席别的接续车次。");
            legs.add(onward);
        }
        double total = legs.stream().mapToDouble(leg -> leg.seats().isEmpty()
                ? count * fare.price(leg.train(), TicketOfficeModel.seats(leg.train(), seatClass, 1).getFirst())
                : leg.seats().stream().mapToDouble(seat -> fare.price(leg.train(), seat)).sum()).sum();
        draft = new Draft(legs, fare, count, total, appointment);
        return true;
    }

    private ReservedLeg leg(Train train, LocalDate travel, String seatClass, int count, boolean withoutSeats) {
        String date = travel.format(DATE);
        if (TicketOfficeModel.seats(train, seatClass, 1).isEmpty()) return null;
        if (withoutSeats) return new ReservedLeg(train, date, seatClass, List.of());
        var available = new ArrayList<>(ledger.availableSeats(train, date, seatClass, Integer.MAX_VALUE).stream()
                .filter(seat -> !os.pendingSaleSeat(train, date, seat)).toList());
        if (available.size() < count) return null;
        var seats = new ArrayList<Seat>();
        if (seatClass.equals("硬卧")) {
            var fields = berthFields();
            for (int index = 0; index < fields.size(); index++) {
                int berth = index;
                int requested = berthCount(fields.get(index));
                if (requested == 0) continue;
                var matching = available.stream().filter(seat -> (Integer.parseInt(seat.number()) - 1) % 3 == berth)
                        .limit(requested).toList();
                if (matching.size() < requested) return null;
                seats.addAll(matching);
                available.removeAll(matching);
            }
        }
        seats.addAll(available.subList(0, count - seats.size()));
        return new ReservedLeg(train, date, seatClass, seats);
    }

    private String station(Field input) {
        var station = os.data.station(value(input));
        return station == null ? "" : station.name();
    }

    private boolean fail(String reason) {
        notice = reason;
        return false;
    }

    private void prepare() {
        options = List.of();
        adjustingBerths = false;
        if (!buildDraft()) return;
        page = Page.CUSTOMER;
        values.put(Field.NAME, os.data.defaultCustomer(value(Field.CONTRACT), os.user));
        focus(Field.NAME);
        notice = draft.appointment() ? "超出预售期，只登记预约，不锁定席位。" : "核对客户信息后确认订座。";
    }

    private void confirm() {
        if (value(Field.NAME).isBlank()) {
            fail("请输入客户姓名。");
            return;
        }
        if (!buildDraft()) {
            page = Page.ENTRY;
            focus(Field.SEAT);
            return;
        }
        var order = ledger.reserve(value(Field.CONTRACT), value(Field.PICKUP), value(Field.NAME), operator,
                draft.legs(), draft.fare().caption, draft.count(), draft.total(), draft.appointment());
        if (order == null) {
            fail("车次已到发车时刻，请重新查询。");
            page = Page.ENTRY;
            return;
        }
        draft = null;
        page = Page.ENTRY;
        for (var input : List.of(Field.TRAIN, Field.TRANSFER, Field.TO, Field.SEAT)) values.put(input, "");
        for (var input : berthFields()) values.put(input, "");
        focus(Field.TRAIN);
        notice = order.status() + "，流水号 " + order.number();
    }

    private void openPage(Page next) {
        page = next;
        notice = "";
        options = List.of();
        choosingMode = false;
        adjustingBerths = false;
        row = 0;
        scroll = 0;
        focus(next == Page.ORDERS ? Field.QUERY : Field.CONTRACT);
    }

    private void detail() {
        var orders = matches();
        if (orders.isEmpty()) {
            fail("没有符合条件的订单。");
            return;
        }
        selected = orders.get(Math.min(row, orders.size() - 1));
        openPage(Page.DETAIL);
    }

    private void cancel() {
        ledger.cancelReservation(selected);
        openPage(Page.ORDERS);
        notice = "订单 " + selected.number() + " 已取消。";
    }

    private void back() {
        if (adjustingBerths) toggleBerths();
        else if (choosingMode || !options.isEmpty()) {
            choosingMode = false;
            options = List.of();
        } else if (page == Page.CANCEL || page == Page.PRINT) openPage(Page.DETAIL);
        else if (page == Page.DETAIL) openPage(Page.ORDERS);
        else if (page != Page.ENTRY) {
            draft = null;
            openPage(Page.ENTRY);
        } else onClose();
    }

    private void selectMode(int index) {
        mode = index;
        openPage(Page.ENTRY);
        draft = null;
    }

    private void selectOption() {
        values.put(field, options.get(optionIndex));
        options = List.of();
        advance();
    }

    private boolean acceptsText() {
        return !choosingMode && options.isEmpty()
                && (page == Page.ENTRY || page == Page.CUSTOMER || page == Page.ORDERS);
    }

    private void append(String text) {
        String previous = replaceInput ? "" : value(field);
        String clean = text.replaceAll("\\p{Cntrl}", "");
        if (field == Field.TRAIN || field == Field.QUERY) clean = clean.toUpperCase(Locale.ROOT);
        String input = previous + clean;
        values.put(field, input.substring(0, Math.min(input.length(), 40)));
        replaceInput = false;
        if (page == Page.ORDERS) row = scroll = 0;
    }

    @Override
    public boolean charTyped(char character, int modifiers) {
        if (acceptsText() && !Character.isISOControl(character)
                && (modifiers & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) append(String.valueOf(character));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (os != null && os.runShortcut(key, modifiers)) return true;
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (key == GLFW.GLFW_KEY_ESCAPE) { back(); return true; }
        if (choosingMode || !options.isEmpty()) {
            if (enter) {
                if (choosingMode) selectMode(mode);
                else selectOption();
            } else if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
                int delta = key == GLFW.GLFW_KEY_UP ? -1 : 1;
                if (choosingMode) mode = Math.floorMod(mode + delta, MODES.size());
                else optionIndex = Math.floorMod(optionIndex + delta, options.size());
            }
            return true;
        }
        if (page == Page.CANCEL) {
            if (enter) cancel();
            return true;
        }
        if (key == GLFW.GLFW_KEY_F4) openPage(Page.ORDERS);
        else if (key == GLFW.GLFW_KEY_F5) openPage(Page.SUMMARY);
        else if (key == GLFW.GLFW_KEY_F7) openPage(Page.INVENTORY);
        else if (page == Page.DETAIL && key == GLFW.GLFW_KEY_F6) openPage(Page.PRINT);
        else if (page == Page.ENTRY && key == GLFW.GLFW_KEY_F9) toggleBerths();
        else if (page == Page.DETAIL && key == GLFW.GLFW_KEY_DELETE && !selected.cancelled()) page = Page.CANCEL;
        else if (page == Page.ORDERS && (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN)) moveRow(key == GLFW.GLFW_KEY_UP ? -1 : 1);
        else if (page == Page.ORDERS && key == GLFW.GLFW_KEY_F3) detail();
        else if (page == Page.ENTRY && key == GLFW.GLFW_KEY_F3) prepare();
        else if (page == Page.CUSTOMER && (enter || key == GLFW.GLFW_KEY_F3)) confirm();
        else if (acceptsText() && Screen.isPaste(key)) append(minecraft.keyboardHandler.getClipboard());
        else if (acceptsText() && Screen.isSelectAll(key)) replaceInput = true;
        else if (acceptsText() && key == GLFW.GLFW_KEY_BACKSPACE) {
            String current = value(field);
            if (replaceInput) values.put(field, "");
            else if (!current.isEmpty()) values.put(field, current.substring(0, current.offsetByCodePoints(current.length(), -1)));
            replaceInput = false;
            if (page == Page.ORDERS) row = scroll = 0;
        } else if (adjustingBerths && (enter || key == GLFW.GLFW_KEY_TAB)) {
            int next = berthFields().indexOf(field) + 1;
            if (next < berthFields().size()) focus(berthFields().get(next));
            else toggleBerths();
        } else if (page == Page.ENTRY && key == GLFW.GLFW_KEY_DOWN && !adjustingBerths) showOptions();
        else if (page == Page.ENTRY && (enter || key == GLFW.GLFW_KEY_TAB)) {
            if (value(field).isBlank() && List.of(Field.TRAIN, Field.SEAT, Field.FARE, Field.FROM, Field.TO, Field.TRANSFER).contains(field)) {
                showOptions();
            } else advance();
        } else if (page == Page.ORDERS && enter) {
            row = scroll = 0;
            notice = "查询结果：" + matches().size() + " 单";
        }
        return true;
    }

    private void moveRow(int delta) {
        row = Math.clamp(row + delta, 0, Math.max(0, matches().size() - 1));
        scroll = Math.clamp(scroll, Math.max(0, row - ROWS + 1), row);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (page == Page.ORDERS && vertical != 0) moveRow(vertical < 0 ? 1 : -1);
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && os != null) {
            var desktop = KuaYueDesktop.viewport(width, height);
            if (os.desktopRightClick(desktop, mouseX, mouseY)) return true;
        }
        if (button != 0) return true;
        var viewport = viewport();
        if (viewport.handleTaskbar(os, mouseX, mouseY)) return true;
        if (!viewport.insideWorkArea(mouseX, mouseY)) return true;
        if (!containsWindowPoint(mouseX, mouseY)) {
            os.clickDesktop(viewport, mouseX, mouseY);
            return true;
        }
        os.clearShortcutClick();
        float x = localX(mouseX);
        float y = localY(mouseY);
        if (inside(x, y, W - 17, 6, 12, 11)) onClose();
        else if (inside(x, y, W - 41, 6, 12, 11)) os.minimize(PROGRAM);
        else if (inside(x, y, W - 29, 6, 12, 11)) bounds.toggleMaximized();
        else if (inside(x, y, 3, 3, W - 6, 16)) {
            if (bounds.maximized()) return true;
            dragging = true;
            dragX = mouseX - bounds.x();
            dragY = mouseY - bounds.y();
        } else if (page == Page.CANCEL) {
            if (!inside(x, y, 131, 130, 218, 94)) KuaYueOsSound.DING.play();
            else if (inside(x, y, 154, 191, 80, 19)) cancel();
            else if (inside(x, y, 245, 191, 80, 19)) back();
        } else if (choosingMode || !options.isEmpty()) {
            int count = choosingMode ? MODES.size() : options.size();
            int start = choosingMode ? 0 : Math.max(0, optionIndex - 8);
            if (inside(x, y, 11, 46, 133, Math.min(9, count - start) * 16)) {
                int index = start + (int) ((y - 46) / 16);
                if (choosingMode) selectMode(index);
                else { optionIndex = index; selectOption(); }
            } else back();
        } else if (inside(x, y, 7, 22, 68, 17)) choosingMode = true;
        else if (inside(x, y, 79, 22, 84, 17)) openPage(Page.ORDERS);
        else if (inside(x, y, 167, 22, 69, 17)) openPage(Page.SUMMARY);
        else if (inside(x, y, 240, 22, 87, 17)) openPage(Page.INVENTORY);
        else if (inside(x, y, 399, 22, 72, 17)) back();
        else if (page == Page.ENTRY) {
            if (inside(x, y, 329, 207, 126, 16)) { toggleBerths(); return true; }
            if (adjustingBerths) {
                for (var input : berthFields()) {
                    if (inside(x, y, input.inputX(), input.y, input.width(), 17)) { focus(input); return true; }
                }
                toggleBerths();
            }
            for (var input : inputs()) {
                if (inside(x, y, input.inputX(), input.y, input.width(), 17)) { focus(input); return true; }
            }
            if (inside(x, y, 329, 306, 126, 20)) prepare();
        } else if (page == Page.CUSTOMER) {
            if (inside(x, y, 212, 307, 94, 19)) confirm();
            else if (inside(x, y, 316, 307, 78, 19)) back();
            else if (inside(x, y, Field.NAME.inputX(), Field.NAME.y, Field.NAME.width(), 17)) focus(Field.NAME);
        } else if (page == Page.ORDERS) {
            if (inside(x, y, 14, 307, 92, 20)) { row = scroll = 0; notice = "查询结果：" + matches().size() + " 单"; }
            else if (inside(x, y, 113, 307, 92, 20)) detail();
            else if (inside(x, y, Field.QUERY.inputX(), Field.QUERY.y, Field.QUERY.width(), 17)) focus(Field.QUERY);
            else if (inside(x, y, 8, 81, 464, ROWS * 17)) row = Math.min(scroll + (int) ((y - 81) / 17), Math.max(0, matches().size() - 1));
        } else if (page == Page.DETAIL) {
            if (!selected.cancelled() && inside(x, y, 13, 307, 100, 20)) page = Page.CANCEL;
            else if (inside(x, y, 120, 307, 105, 20)) openPage(Page.PRINT);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        var viewport = viewport();
        if (os.dragShortcut(viewport, x, y, button)) return true;
        if (button != 0 || !dragging) return false;
        bounds.move(x - dragX, y - dragY);
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (os.releaseShortcut(viewport(), x, y, button)) return true;
        if (button != 0 || !dragging) return false;
        dragging = false;
        return true;
    }

    private static boolean inside(float x, float y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }
}
