package cn.kycraft.kuayue.content.booking;

import cn.kycraft.kuayue.content.booking.BookingLedger.Reservation;
import cn.kycraft.kuayue.content.booking.BookingLedger.ReservedLeg;
import cn.kycraft.kuayue.content.booking.TicketOfficeModel.Fare;
import cn.kycraft.kuayue.content.booking.TicketOfficeModel.Seat;
import cn.kycraft.kuayue.content.booking.TicketOfficeModel.Train;
import cn.kycraft.kuayue.content.booking.WorkstationData.Directory;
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
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Table-based administration and inquiry programs hosted on the OS desktop. */
final class WorkstationScreen extends ModularUIScreen implements KuaYueOsSession.Window {
    private static final int W = KuaYueDesktop.WIDTH;
    private static final int H = KuaYueDesktop.HEIGHT;
    private static final int ROW_Y = 97;
    private static final int ROW_H = 15;
    private static final int VISIBLE = 14;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss");
    private enum View {
        PERIODS(Directory.PERIODS), CENTERS(Directory.CENTERS), PICKUP(Directory.PICKUP),
        CONTRACTS(Directory.CONTRACTS), STATIONS(Directory.STATIONS), CODES(Directory.CODES),
        ORDERS("订票查询", "流水号", "合同号", "发车日期", "车次", "张数", "金额", "状态"),
        APPOINTMENTS("约单查询", "流水号", "合同号", "发车日期", "车次", "张数", "金额", "状态"),
        CANCELLED("取消票查询", "流水号", "合同号", "发车日期", "车次", "张数", "金额", "状态"),
        WORKLOAD("工作量统计", "工号", "单数", "订座张数", "预约张数", "取消张数", "有效金额"),
        CONTRACT_TOTALS("合同统计", "合同号", "单数", "订座张数", "预约张数", "取消张数", "有效金额"),
        TIMETABLE("车次时刻", "车次", "发站", "到站", "发点", "到点", "历时"),
        FARES("票价查询", "车次", "发站", "到站", "席别", "票价"),
        INVENTORY("余票统计", "车次", "发站", "到站", "席别", "定额", "余票"),
        QUOTAS("票额维护", "车次", "发站", "到站", "席别", "定额", "余票"),
        SEATS("席位查询", "车次", "区间", "车厢", "席位", "席别", "状态"),
        SALES("售退票查询", "票号", "车次", "区间", "席别", "金额", "状态"),
        ROUTES("经由线表", "发站", "经由站", "到站", "首程车次", "经由简称"),
        JOURNEYS("径路测试", "发站", "经由站", "到站", "接续车次", "历时"),
        ROUTE_DIFF("径路对比", "发站", "经由站", "到站", "首程车次", "经由简称", "差异"),
        WINDOW_RIGHTS("窗口权限定义", "售票处", "窗口号", "可售范围", "校验"),
        HELD("压票监控", "售票处", "窗口", "压票(分)", "操作员", "开车日期", "车次", "车厢", "席位", "席别", "票种"),
        DUPLICATES("重票检测", "开车日期", "车次", "区间", "车厢", "席位", "重复张数"),
        CLEANUP_LOG("清理备份日志", "时间", "工号", "操作", "对象", "记录数"),
        SALE_STUBS("售票存根查询", "票号", "售票处", "车次", "发车日期", "区间", "车厢", "席位", "金额"),
        REFUND_STUBS("退票存根查询", "退票窗口", "票号", "车次", "乘车日期", "区间", "净退款", "手续费"),
        TRANSFER("传输监控", "统计日期", "售票记录", "退票记录", "本地报表", "中心状态"),
        AUDIT("业务日志", "时间", "业务", "票号/流水号", "工号", "车次", "张数", "金额"),
        MESSAGES("消息查询", "时间", "发送人", "接收窗口", "内容"),
        EXPORTS("报表输出", "生成时间", "报表", "车站", "统计日期", "输出批次"),
        FLASH("客票速报", "项目", "张数", "票款", "手续费"),
        SALES_DAILY("售票日报", "项目", "张数", "票款", "手续费"),
        REFUNDS_DAILY("退票日报", "项目", "张数", "票款", "手续费"),
        PLANS("票额计划", "计划号", "发车日期", "车次", "区间", "席别", "用途", "票额", "状态"),
        ROLLS("票卷发放", "起始票号", "终止票号", "窗口", "发放人", "已用", "余量", "状态"),
        SETTLEMENTS("窗口日结", "结账时间", "窗口", "工号", "班次", "张数", "票款", "实收", "差额"),
        REVENUE("收入汇总", "项目", "张数", "金额", "手续费"),
        REMITTANCE("解款登记", "解款单号", "登记时间", "窗口", "结账工号", "经办人", "解款金额", "说明"),
        VOUCHERS("应急凭证", "凭证号", "原票/订单", "凭证种类", "联数", "工号", "状态"),
        E_VOUCHERS("受理退票", "凭证号", "原票/订单", "凭证种类", "联数", "工号", "状态"),
        POS_VOUCHERS("车票收回", "凭证号", "原票/订单", "凭证种类", "联数", "工号", "状态"),
        TRAVEL_VOUCHERS("乘车凭证", "凭证号", "原票/订单", "凭证种类", "联数", "工号", "状态");

        final String title;
        final List<String> columns;
        final Directory directory;

        View(Directory directory) {
            this.title = directory.title;
            this.columns = directory.columns;
            this.directory = directory;
        }

        View(String title, String... columns) {
            this.title = title;
            this.columns = List.of(columns);
            directory = null;
        }
    }

    private record MonitorGroup(String name, List<View> views) { }

    private static final List<MonitorGroup> MONITOR_GROUPS = List.of(
            new MonitorGroup("功能定义", List.of(View.WINDOW_RIGHTS)),
            new MonitorGroup("售票监控", List.of(View.HELD, View.ROLLS, View.DUPLICATES)),
            new MonitorGroup("日志监控", List.of(View.SETTLEMENTS, View.AUDIT, View.CLEANUP_LOG)),
            new MonitorGroup("信息查询", List.of(View.SALE_STUBS, View.REFUND_STUBS)),
            new MonitorGroup("传输监控", List.of(View.TRANSFER)),
            new MonitorGroup("消息", List.of(View.MESSAGES)));

    private record Row(List<String> cells, Object key) { }
    private record Quota(Train train, String date, Fare fare) { }
    private record Editor(List<String> labels, List<String> values, Row original) { }
    private record Removal(Row row) { }

    private final KuaYueOsSession os;
    private final BookingSession booking;
    private final KuaYueOsSession.Program program;
    private final String operator;
    private final Runnable returnToProgram;
    private final List<View> views;
    private View view;
    private List<Row> rows = List.of();
    private String keyword = "";
    private String date = TicketOfficeModel.today();
    private String notice = "";
    private int focus;
    private int selection;
    private int scroll;
    private int viewOffset;
    private boolean replaceText = true;
    private Editor editor;
    private Removal removal;
    private Row detail;
    private boolean print;
    private KuaYueContextMenu monitorMenu;
    private boolean timedMonitor;
    private int monitorTicks;
    private boolean restoreConfirm;
    private int editorField;
    private final KuaYueDesktop.WindowBounds bounds = new KuaYueDesktop.WindowBounds();
    private int layoutWidth = -1;
    private int layoutHeight = -1;
    private boolean dragging;
    private double dragX;
    private double dragY;

    WorkstationScreen(KuaYueOsSession os, KuaYueOsSession.Program program, String operator) {
        this(os, program, operator, null);
    }

    WorkstationScreen(KuaYueOsSession os, KuaYueOsSession.Program program, String operator, Runnable returnToProgram) {
        super(ModularUI.of(UI.of(new UIElement(), List.of(),
                        screen -> Size.of(Math.max(1, screen.width), Math.max(1, screen.height)))),
                Component.literal(returnToProgram == null ? program.title() : "应急凭证"));
        this.os = os;
        booking = os == null ? null : BookingSession.of(os);
        this.program = program;
        this.operator = operator;
        this.returnToProgram = returnToProgram;
        if (program.equals(BookingSession.RESERVATION_ADMIN)) {
            views = List.of(View.ORDERS, View.APPOINTMENTS, View.CANCELLED, View.WORKLOAD, View.CONTRACT_TOTALS,
                    View.PERIODS, View.CENTERS, View.PICKUP, View.CONTRACTS);
        } else if (program.equals(BookingSession.DATA_MAINTENANCE)) {
            views = List.of(View.STATIONS, View.CODES, View.TIMETABLE, View.FARES, View.QUOTAS,
                    View.PERIODS, View.CENTERS, View.PICKUP, View.CONTRACTS);
        } else if (program.equals(BookingSession.ROUTES)) {
            views = List.of(View.ROUTES, View.JOURNEYS, View.ROUTE_DIFF);
        } else if (program.equals(BookingSession.MONITOR)) {
            views = List.of(View.WINDOW_RIGHTS, View.HELD, View.ROLLS, View.DUPLICATES, View.SETTLEMENTS, View.AUDIT,
                    View.CLEANUP_LOG, View.SALE_STUBS, View.REFUND_STUBS, View.TRANSFER, View.MESSAGES);
        } else if (program.equals(BookingSession.FLASH_REPORT)) {
            views = List.of(View.FLASH, View.EXPORTS);
        } else if (program.equals(BookingSession.E_REPORTS)) {
            views = List.of(View.SALES_DAILY, View.REFUNDS_DAILY, View.EXPORTS);
        } else if (program.equals(BookingSession.PLANS)) {
            views = List.of(View.PLANS, View.INVENTORY, View.QUOTAS, View.TIMETABLE, View.WORKLOAD);
        } else if (program.equals(BookingSession.TICKET_STOCK)) {
            views = List.of(View.ROLLS, View.SALES, View.SETTLEMENTS);
        } else if (program.equals(BookingSession.FRONT_AUDIT)) {
            views = List.of(View.SETTLEMENTS, View.SALES, View.AUDIT);
        } else if (program.equals(BookingSession.REVENUE)) {
            views = List.of(View.REVENUE, View.SETTLEMENTS, View.REMITTANCE, View.SALES, View.VOUCHERS, View.SALES_DAILY, View.REFUNDS_DAILY);
        } else if (program.equals(BookingSession.EMERGENCY)) {
            views = List.of(View.E_VOUCHERS, View.POS_VOUCHERS, View.TRAVEL_VOUCHERS);
        } else {
            views = List.of(View.TIMETABLE, View.FARES, View.INVENTORY, View.SEATS, View.SALES);
        }
        view = views.getFirst();
        if (isOrderView()) date = "";
        modularUI.shouldCloseOnEsc(false);
        modularUI.setTickWhileRending(false);
        query();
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
        int offset = Math.floorMod((program.order() - 30) / 10, 4) * 12;
        bounds.layout(viewport(), offset, 0);
    }

    private final class Canvas extends ColorRectTexture {
        Canvas() { super(0); }
        @Override public ColorRectTexture copy() { return new Canvas(); }
        @Override protected void drawInternal(GuiGraphics g, float mouseX, float mouseY, float x, float y,
                                              float width, float height, float tick) {
            KuaYueDesktop.paintBehindWindow(g, font, WorkstationScreen.this.width,
                    WorkstationScreen.this.height, os, program);
            paintWindow(g, true);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float tick) { }
    @Override public void onClose() {
        if (returnToProgram == null) os.close(program);
        else returnToProgram.run();
    }

    private KuaYueDesktop.Viewport viewport() { return KuaYueDesktop.viewport(width, height); }
    private float localX(double mouseX) { return bounds.localX(mouseX); }
    private float localY(double mouseY) { return bounds.localY(mouseY); }

    @Override
    public boolean containsWindowPoint(double mouseX, double mouseY) {
        return bounds.ready() && inside(localX(mouseX), localY(mouseY), 0, 0, W, H);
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
        TrsSkin.textIn(g, font, getTitle().getString() + "    101号窗口    " + operator, 9, 3, 16, TrsSkin.WHITE);
        KuaYueDesktop.paintWindowButtons(g, font, W, bounds.maximized());
        TrsSkin.closeButton(g, W - 17, 6, 12, 11, false);
        if (program.equals(BookingSession.MONITOR)) {
            for (int slot = 0; slot < MONITOR_GROUPS.size(); slot++) {
                var group = MONITOR_GROUPS.get(slot);
                TrsSkin.button(g, font, group.name(), 8 + slot * 72, 24, 69, 18, true, group.views().contains(view));
            }
        } else {
            for (int slot = 0; slot < shownViews(); slot++) {
                var item = views.get(viewOffset + slot);
                TrsSkin.button(g, font, item.title, 8 + slot * 72, 24, 69, 18, true, item == view);
            }
            if (views.size() > 6) {
                TrsSkin.button(g, font, viewOffset == 0 ? ">" : "<", 441, 24, 28, 18, true, false);
            }
        }
        if (program.equals(BookingSession.MONITOR)) TrsSkin.rect(g, 7, 46, 465, 33, 0xFF606789);
        int filterColor = program.equals(BookingSession.MONITOR) ? TrsSkin.WHITE : TrsSkin.BLACK;
        String filter = report() != null ? "车站[F1]" : view == View.JOURNEYS ? "发到站[F1]" : "关键词[F1]";
        TrsSkin.textIn(g, font, filter, 9, 51, 17, filterColor);
        input(g, keyword, 71, 51, 146, focus == 0);
        TrsSkin.textIn(g, font, report() != null || view == View.AUDIT || view == View.MESSAGES || view == View.EXPORTS
                || view == View.REVENUE || view == View.SETTLEMENTS || view == View.REMITTANCE || view == View.REFUND_STUBS
                || view == View.CLEANUP_LOG || view == View.TRANSFER || voucherView()
                ? "业务日期[F2]" : "发车日期[F2]", 224, 51, 17, filterColor);
        input(g, date, 302, 51, 83, focus == 1);
        TrsSkin.button(g, font, view == View.HELD ? "一次监控" : "查询[Enter]", 393, 51, 78, 17, true, false);
        if (program.equals(BookingSession.MONITOR)) TrsSkin.text(g, font, view.title, 9, 69, TrsSkin.WHITE);
        paintTable(g);
        paintActions(g);
        if (editor != null) paintEditor(g);
        if (detail != null) paintDetail(g);
        if (removal != null) paintConfirm(g);
        if (restoreConfirm) paintRestoreConfirm(g);
        if (print) paintReport(g);
        if (monitorMenu != null) monitorMenu.paint(g, font);
        pose.popPose();
        g.disableScissor();
    }

    private int shownViews() { return Math.min(6, views.size() - viewOffset); }

    private void input(GuiGraphics g, String value, int x, int y, int width, boolean selected) {
        TrsSkin.sunken(g, x, y, width, 17);
        TrsSkin.rect(g, x + 1, y + 1, width - 2, 15, selected ? TrsSkin.NAVY : TrsSkin.FIELD_BG);
        TrsSkin.textIn(g, font, font.plainSubstrByWidth(value, width - 5, true), x + 3, y, 17,
                selected ? TrsSkin.WHITE : TrsSkin.BLACK);
    }

    private void paintTable(GuiGraphics g) {
        TrsSkin.rect(g, 8, 81, 463, 226, TrsSkin.FIELD_BG);
        TrsSkin.rect(g, 8, 81, 463, 16, 0xFFD9E5F4);
        paintCells(g, view.columns, 81, 0xFF253E69);
        for (int index = scroll; index < Math.min(rows.size(), scroll + VISIBLE); index++) {
            int y = ROW_Y + (index - scroll) * ROW_H;
            if (index == selection) TrsSkin.rect(g, 8, y, 463, ROW_H, TrsSkin.NAVY);
            paintCells(g, rows.get(index).cells(), y, index == selection ? TrsSkin.WHITE : TrsSkin.BLACK);
            TrsSkin.hline(g, 8, y + ROW_H - 1, 463, 0xFFD6DCE5);
        }
        TrsSkin.sunken(g, 7, 80, 465, 228);
    }

    private void paintCells(GuiGraphics g, List<String> values, int y, int color) {
        int columnWidth = 463 / view.columns.size();
        for (int index = 0; index < values.size(); index++) {
            int left = 8 + columnWidth * index;
            if (index > 0) TrsSkin.vline(g, left, y, ROW_H, 0xFFA6B6CB);
            TrsSkin.textIn(g, font, font.plainSubstrByWidth(values.get(index), columnWidth - 6),
                    left + 4, y, ROW_H, color);
        }
    }

    private void paintActions(GuiGraphics g) {
        boolean selected = selected() != null;
        if (view.directory != null || view == View.ROUTES || view == View.PLANS) {
            TrsSkin.button(g, font, "增加[F3]", 9, 313, 65, 19, true, false);
            TrsSkin.button(g, font, "修改[F4]", 78, 313, 65, 19, selected, false);
            TrsSkin.button(g, font, view == View.PLANS ? "撤回[Del]" : "删除[Del]", 147, 313, 71, 19, selected, false);
        } else if (view == View.QUOTAS) {
            TrsSkin.button(g, font, "调整票额[F4]", 78, 313, 82, 19, selected, false);
            TrsSkin.button(g, font, "恢复定额[Del]", 164, 313, 86, 19, selected, false);
        } else if (isOrderView()) {
            TrsSkin.button(g, font, "明细[F4]", 78, 313, 65, 19, selected, false);
            TrsSkin.button(g, font, "取消[Del]", 147, 313, 71, 19, eligibleOrder(false), false);
            TrsSkin.button(g, font, "预约转订座[F6]", 222, 313, 98, 19, eligibleOrder(true), false);
        }
        if (view == View.PLANS) {
            TrsSkin.button(g, font, "执行计划[F6]", 222, 313, 96, 19, selected, false);
        } else if (view == View.ROLLS) {
            TrsSkin.button(g, font, "票卷发放[F3]", 9, 313, 97, 19, true, false);
            TrsSkin.button(g, font, "收回[Del]", 150, 313, 86, 19, selected, false);
            String next = booking.administration.canPrint(1) ? booking.ledger.nextTicketNo : "无可用票卷";
            TrsSkin.textIn(g, font, "下一票号 " + next, 243, 313, 19, TrsSkin.NAVY);
        } else if (view == View.SETTLEMENTS) {
            TrsSkin.button(g, font, "结账表[F4]", 78, 313, 75, 19, selected, false);
            if (program.equals(BookingSession.REVENUE)) {
                TrsSkin.button(g, font, "登记解款[F6]", 218, 313, 95, 19, selected, false);
            }
        } else if (voucherView()) {
            if (view != View.VOUCHERS) TrsSkin.button(g, font, "开具凭证[F3]", 9, 313, 97, 19, true, false);
            TrsSkin.button(g, font, "凭证预览[F4]", 113, 313, 95, 19, selected, false);
            if (view == View.VOUCHERS) TrsSkin.button(g, font, "补办退款[F6]", 218, 313, 95, 19, selected, false);
        } else if (view == View.ROUTES || view == View.ROUTE_DIFF) {
            TrsSkin.button(g, font, "备份[F8]", 222, 313, 70, 19, true, false);
            TrsSkin.button(g, font, "恢复[F9]", 296, 313, 74, 19, true, false);
        } else if (view == View.MESSAGES) {
            TrsSkin.button(g, font, "新建消息[F3]", 9, 313, 100, 19, true, false);
        } else if (report() != null) {
            TrsSkin.button(g, font, "生成文件[F8]", 9, 313, 112, 19, true, false);
            TrsSkin.textIn(g, font, view == View.FLASH ? "前日18:00 至本日18:00" : "业务日 00:00 至次日00:00",
                    136, 313, 19, TrsSkin.NAVY);
        }
        if (view == View.HELD) {
            TrsSkin.button(g, font, timedMonitor ? "停止定时监视" : "启动定时监视", 9, 313, 96, 19, true, false);
            TrsSkin.button(g, font, "压票返库", 111, 313, 75, 19,
                    selected && selected().key() instanceof TicketOfficeScreen.HeldTicket ticket && ticket.releasable(), false);
        }
        TrsSkin.button(g, font, program.equals(BookingSession.MONITOR) ? "打印预览[F7]" : "报表预览[F7]",
                375, 313, 95, 19, true, false);
        TrsSkin.text(g, font, font.plainSubstrByWidth(notice, 373), 10, 343, TrsSkin.NAVY);
        TrsSkin.textRight(g, font, "共 " + rows.size() + " 条", 467, 343, TrsSkin.NAVY);
    }

    private boolean isOrderView() {
        return view == View.ORDERS || view == View.APPOINTMENTS || view == View.CANCELLED;
    }

    private void frame(GuiGraphics g, int left, int top, int width, int height, String title) {
        TrsSkin.windowChrome(g, left, top, width, height);
        TrsSkin.titleBar(g, left + 3, top + 3, width - 6, 16, true);
        TrsSkin.textIn(g, font, title, left + 8, top + 3, 16, TrsSkin.WHITE);
    }

    private void paintEditor(GuiGraphics g) {
        frame(g, 96, 76, 288, 203, view == View.MESSAGES ? "新建站内消息" : "维护记录");
        for (int index = 0; index < editor.labels().size(); index++) {
            int y = 101 + index * 20;
            TrsSkin.textIn(g, font, editor.labels().get(index), 111, y, 17, TrsSkin.BLACK);
            input(g, editor.values().get(index), 205, y, 156, index == editorField);
        }
        TrsSkin.button(g, font, view == View.MESSAGES ? "发送[F5]" : "保存[F5]", 203, 251, 73, 19, true, false);
        TrsSkin.button(g, font, "返回[Esc]", 282, 251, 80, 19, true, false);
    }

    private void paintConfirm(GuiGraphics g) {
        frame(g, 126, 126, 228, 108, "确认");
        String operation = isOrderView() ? "取消订单 " : view == View.QUOTAS ? "恢复票额 "
                : view == View.PLANS ? "撤回计划 " : view == View.ROLLS ? "收回票卷 " : "删除记录 ";
        TrsSkin.textCentered(g, font, operation + removal.row().cells().getFirst() + "？", W / 2f, 166, TrsSkin.BLACK);
        TrsSkin.button(g, font, "确认[Enter]", 145, 200, 94, 19, true, false);
        TrsSkin.button(g, font, "返回[Esc]", 245, 200, 89, 19, true, false);
    }

    private void paintRestoreConfirm(GuiGraphics g) {
        frame(g, 126, 126, 228, 108, "恢复经由备份");
        TrsSkin.textCentered(g, font, "用备份替换当前经由线表？", W / 2f, 166, TrsSkin.BLACK);
        TrsSkin.button(g, font, "恢复[Enter]", 145, 200, 94, 19, true, false);
        TrsSkin.button(g, font, "返回[Esc]", 245, 200, 89, 19, true, false);
    }

    private void paintDetail(GuiGraphics g) {
        if (detail.key() instanceof StationAdministration.Settlement settlement) {
            frame(g, 50, 73, 380, 208, "窗口日结账表（二号表）");
            TrsSkin.rect(g, 57, 96, 366, 175, TrsSkin.WHITE);
            TrsSkin.textCentered(g, font, "窗口日结账表（二号表）", W / 2f, 113, TrsSkin.BLACK);
            String[] lines = {"统计日 " + settlement.time().toLocalDate() + "   窗口 " + settlement.window()
                    + "   班次 " + settlement.shift() + "   工号 " + settlement.operator(),
                    "始票号 " + settlement.firstTicket() + "   止票号 " + settlement.lastTicket(),
                    "已制 " + settlement.tickets() + " 张   票款 " + StationOperations.money(settlement.expected()),
                    "现金 " + StationOperations.money(settlement.cash()) + "   非现金 " + StationOperations.money(settlement.nonCash()),
                    "实收 " + StationOperations.money(settlement.received()) + "   差额 " + StationOperations.money(settlement.difference())};
            for (int i = 0; i < lines.length; i++) TrsSkin.text(g, font, lines[i], 66, 137 + i * 20, TrsSkin.BLACK);
            return;
        }
        if (detail.key() instanceof BookingLedger.Voucher voucher) {
            frame(g, 50, 74, 380, 214, "应急凭证预览");
            TrsSkin.rect(g, 57, 98, 366, 180, TrsSkin.WHITE);
            TrsSkin.textCentered(g, font, voucher.kind().title, W / 2f, 114, TrsSkin.BLACK);
            TrsSkin.text(g, font, "凭证号 " + voucher.number() + "   共 " + voucher.kind().copies + " 联", 66, 137, TrsSkin.BLACK);
            TrsSkin.text(g, font, "原票 / 订单号 " + voucher.reference(), 66, 157, TrsSkin.BLACK);
            TrsSkin.text(g, font, "原因 " + font.plainSubstrByWidth(voucher.reason(), 310), 66, 177, TrsSkin.BLACK);
            TrsSkin.text(g, font, "郑州站 101窗口    工号 " + voucher.operator(), 66, 199, TrsSkin.BLACK);
            TrsSkin.text(g, font, voucher.time().format(CLOCK) + "   " + voucher.status(), 66, 221, TrsSkin.NAVY);
            return;
        }
        frame(g, 50, 85, 380, 190, "订票明细");
        var order = (Reservation) detail.key();
        TrsSkin.text(g, font, order.number() + "  " + order.contract() + "  " + order.customer()
                + "  " + order.status(), 62, 113, TrsSkin.NAVY);
        TrsSkin.text(g, font, "操作员 " + order.operator() + "  取票点 " + order.pickup()
                + "  " + order.quantity() + " 张  " + money(order.total()) + " 元", 62, 130, TrsSkin.BLACK);
        int y = 151;
        for (var leg : order.legs()) {
            TrsSkin.text(g, font, leg.date() + "  " + leg.train().number() + "  " + leg.train().from()
                    + " → " + leg.train().to() + "  " + leg.seatClass(), 62, y, TrsSkin.BLACK);
            y += 14;
            String seats = String.join(" ", leg.seats().stream().map(seat -> seat.coach() + "车" + seat.number()).toList());
            while (!seats.isEmpty()) {
                String line = font.plainSubstrByWidth(seats, 352);
                TrsSkin.text(g, font, line, 62, y, TrsSkin.BLACK);
                seats = seats.substring(line.length()).stripLeading();
                y += 13;
            }
        }
    }

    private void paintReport(GuiGraphics g) {
        frame(g, 16, 43, 448, 285, "报表预览 · " + view.title);
        TrsSkin.rect(g, 24, 64, 432, 239, TrsSkin.WHITE);
        TrsSkin.textCentered(g, font, view.title + "   " + date, W / 2f, 76, TrsSkin.NAVY);
        int columnWidth = 421 / view.columns.size();
        for (int index = 0; index < view.columns.size(); index++) {
            TrsSkin.textIn(g, font, view.columns.get(index), 29 + index * columnWidth, 96, 16, TrsSkin.NAVY);
        }
        TrsSkin.hline(g, 29, 113, 421, TrsSkin.GRID);
        for (int index = scroll; index < Math.min(scroll + 12, rows.size()); index++) {
            var values = rows.get(index).cells();
            for (int column = 0; column < values.size(); column++) {
                TrsSkin.textIn(g, font, font.plainSubstrByWidth(values.get(column), columnWidth - 4),
                        29 + column * columnWidth, 114 + (index - scroll) * 14, 14, TrsSkin.BLACK);
            }
        }
        TrsSkin.textIn(g, font, "共 " + rows.size() + " 条    ↑↓ 浏览    Esc 返回", 28, 306, 17, TrsSkin.BLACK);
    }

    private void query() {
        try {
            if (!date.isBlank()) WorkstationData.parseDate(date);
            if (view == View.SEATS && keyword.isBlank()) {
                rows = List.of();
                notice = "请输入车次或区间，再查询席位。";
            } else {
                rows = loadRows();
                notice = rows.isEmpty() ? "没有符合条件的记录。" : "";
            }
        } catch (DateTimeParseException e) {
            rows = List.of();
            notice = "日期应为 YYYYMMDD，留空则按该查询的默认范围。";
        } catch (IllegalArgumentException | java.io.UncheckedIOException e) {
            rows = List.of();
            notice = e.getMessage();
        }
        selection = scroll = 0;
    }

    private boolean matches(String... values) {
        if (keyword.isBlank()) return true;
        String haystack = String.join(" ", values).toUpperCase(Locale.ROOT);
        for (String part : keyword.toUpperCase(Locale.ROOT).strip().split("\\s+")) {
            if (!haystack.contains(part)) return false;
        }
        return true;
    }

    private List<Row> loadRows() {
        if (view.directory != null) return booking.data.rows(view.directory).stream()
                .filter(values -> matches(values.toArray(String[]::new))).map(cells -> new Row(cells, null)).toList();
        if (isOrderView() || view == View.WORKLOAD || view == View.CONTRACT_TOTALS) return orderRows();
        if (view == View.SALES) return salesRows();
        if (view == View.PLANS || view == View.ROLLS || view == View.SETTLEMENTS || view == View.REVENUE
                || view == View.REMITTANCE || voucherView()) {
            return administrationRows();
        }
        if (view == View.ROUTES || view == View.JOURNEYS || view == View.ROUTE_DIFF) return routeRows();
        if (view == View.WINDOW_RIGHTS || view == View.HELD || view == View.DUPLICATES
                || view == View.CLEANUP_LOG || view == View.SALE_STUBS || view == View.REFUND_STUBS || view == View.TRANSFER
                || view == View.AUDIT || view == View.MESSAGES || view == View.EXPORTS) {
            return monitorRows();
        }
        if (report() != null) return reportRows();
        var result = new ArrayList<Row>();
        String day = effectiveDate();
        for (var train : TicketOfficeModel.timetable()) {
            if (view != View.SEATS && !matches(train.number(), train.from(), train.to(), train.fares().toString())) continue;
            if (view == View.TIMETABLE) {
                result.add(row(null, train.number(), train.from(), train.to(), train.depart(), train.arrive(), train.duration()));
                continue;
            }
            for (var fare : train.fares()) {
                if (view == View.FARES) {
                    result.add(row(null, train.number(), train.from(), train.to(), fare.seatClass(), money(fare.price())));
                } else if (view == View.SEATS) {
                    var available = new java.util.HashSet<>(booking.ledger.availableSeats(train, day, fare.seatClass(),
                            Integer.MAX_VALUE));
                    for (var seat : TicketOfficeModel.seats(train, fare.seatClass(), Integer.MAX_VALUE)) {
                        String route = train.from() + " → " + train.to();
                        if (matches(train.number(), route, fare.seatClass(), seat.coach(), seat.number())) {
                            result.add(row(null, train.number(), route, seat.coach(), seat.number(), seat.seatClass(),
                                    available.contains(seat) ? "可售" : booking.ledger.occupiedStatus(train, day, seat)));
                        }
                    }
                } else {
                    result.add(row(new Quota(train, day, fare), train.number(), train.from(), train.to(), fare.seatClass(),
                            number(booking.ledger.quota(train, day, fare)), number(booking.ledger.remaining(train, day, fare))));
                }
            }
        }
        return List.copyOf(result);
    }

    private boolean voucherView() {
        return view == View.VOUCHERS || view == View.E_VOUCHERS || view == View.POS_VOUCHERS || view == View.TRAVEL_VOUCHERS;
    }

    private BookingLedger.VoucherKind voucherKind() {
        return switch (view) {
            case E_VOUCHERS -> BookingLedger.VoucherKind.ELECTRONIC;
            case POS_VOUCHERS -> BookingLedger.VoucherKind.PAPER_POS;
            case TRAVEL_VOUCHERS -> BookingLedger.VoucherKind.TRAVEL;
            default -> null;
        };
    }

    private List<Row> administrationRows() {
        if (voucherView()) return booking.ledger.vouchers().reversed().stream()
                .filter(item -> (view == View.VOUCHERS || item.kind() == voucherKind()) && dateMatches(item.time().toLocalDate()))
                .filter(item -> matches(item.number(), item.reference(), item.operator(), item.status()))
                .map(item -> row(item, item.number(), item.reference(), item.kind().title, number(item.kind().copies),
                        item.operator(), item.status())).toList();
        return switch (view) {
            case PLANS -> booking.administration.plans().stream().filter(plan -> date.isBlank() || plan.date().equals(date))
                    .filter(plan -> matches(plan.number(), plan.train().number(), plan.train().from(), plan.train().to(),
                            plan.fare().seatClass(), plan.usage(), plan.status().label))
                    .map(plan -> row(plan, plan.number(), plan.date(), plan.train().number(),
                            plan.train().from() + "→" + plan.train().to(), plan.fare().seatClass(), plan.usage(),
                            number(plan.quota()), plan.status().label)).toList();
            case ROLLS -> booking.administration.rolls().stream()
                    .filter(roll -> matches(roll.first(), roll.last(), roll.window(), roll.operator(), roll.state()))
                    .map(roll -> row(roll, roll.first(), roll.last(), roll.window(), roll.operator(), number(roll.consumed()),
                            number(roll.remaining()), roll.state())).toList();
            case SETTLEMENTS -> booking.administration.settlements().reversed().stream()
                    .filter(item -> dateMatches(item.time().toLocalDate()) && matches(item.operator(), item.shift(), item.window()))
                    .map(item -> row(item, item.time().format(CLOCK), item.window(), item.operator(), item.shift(),
                            number(item.tickets()), StationOperations.money(item.expected()), StationOperations.money(item.received()),
                            StationOperations.money(item.difference()))).toList();
            case REVENUE -> revenueRows();
            case REMITTANCE -> booking.administration.remittances().reversed().stream()
                    .filter(item -> dateMatches(item.time().toLocalDate()) && matches(item.number(), item.clerk(),
                            item.settlement().window(), item.settlement().operator(), item.note()))
                    .map(item -> row(item, item.number(), item.time().format(CLOCK), item.settlement().window(),
                            item.settlement().operator(), item.clerk(), StationOperations.money(item.amount()), item.note())).toList();
            default -> List.of();
        };
    }

    private List<Row> revenueRows() {
        var events = booking.ledger.events().stream().filter(event -> dateMatches(event.time().toLocalDate())
                && matches(event.station(), event.operator(), event.train(), event.reference())).toList();
        var totals = StationOperations.totals(events, event -> true);
        var settlements = booking.administration.settlements().stream().filter(item -> dateMatches(item.time().toLocalDate())
                && matches("郑州", item.window(), item.operator())).toList();
        return List.of(total("售票", totals.sales()), total("退票（扣除纠错）", totals.refunds()), total("废票", totals.voids()),
                total("票款净额", totals.net()),
                row(null, "交班实收", "", StationOperations.money(settlements.stream().mapToLong(StationAdministration.Settlement::received).sum()), ""),
                row(null, "交班差额", "", StationOperations.money(settlements.stream().mapToLong(StationAdministration.Settlement::difference).sum()), ""),
                row(null, "登记解款", "", StationOperations.money(booking.administration.remittances().stream()
                        .filter(item -> dateMatches(item.time().toLocalDate()) && matches("郑州", item.clerk(),
                                item.settlement().window(), item.settlement().operator()))
                        .mapToLong(StationAdministration.Remittance::amount).sum()), ""));
    }

    private Path operationsRoot() {
        return minecraft.gameDirectory.toPath().resolve("kuayueos2000").resolve("station");
    }

    private List<Row> routeRows() {
        if (view == View.ROUTES) return booking.operations.routes().stream()
                .filter(route -> matches(route.from(), route.via(), route.to(), route.train(), route.label()))
                .map(route -> row(route, route.from(), route.via(), route.to(), route.train(), route.label())).toList();
        if (view == View.ROUTE_DIFF) {
            try {
                return booking.operations.compareBackup(operationsRoot()).stream().map(difference -> {
                    var route = difference.route();
                    return row(route, route.from(), route.via(), route.to(), route.train(), route.label(), difference.status());
                }).toList();
            } catch (IOException | RuntimeException e) {
                throw new IllegalArgumentException("无法读取经由备份。", e);
            }
        }
        String[] stations = keyword.strip().split("[\\s,，→]+");
        if (stations.length != 2) throw new IllegalArgumentException("输入发站和到站，中间用空格隔开。");
        var from = booking.data.station(stations[0]);
        var to = booking.data.station(stations[1]);
        if (from == null || to == null) throw new IllegalArgumentException("无法识别发站或到站。");
        return booking.operations.findJourneys(from.name(), to.name(), WorkstationData.parseDate(effectiveDate())).stream()
                .map(journey -> row(journey, from.name(), journey.via(), to.name(), journey.numbers(),
                        journey.minutes() / 60 + "时" + journey.minutes() % 60 + "分")).toList();
    }

    private List<Row> monitorRows() {
        return switch (view) {
            case WINDOW_RIGHTS -> matches("郑州站", "101", "本机售票")
                    ? List.of(row(null, "郑州站", "101", "本机售票", "正常")) : List.of();
            case HELD -> heldRows();
            case DUPLICATES -> duplicateRows();
            case CLEANUP_LOG -> booking.ledger.events().reversed().stream()
                    .filter(event -> event.kind() == BookingLedger.EventKind.MAINTENANCE)
                    .filter(event -> dateMatches(event.time().toLocalDate()) && matches(event.operator(), event.category(), event.reference()))
                    .map(event -> row(event, event.time().format(CLOCK), event.operator(), event.category(),
                            event.reference(), number(event.count()))).toList();
            case SALE_STUBS -> booking.ledger.tickets().reversed().stream()
                    .filter(ticket -> date.isBlank() || ticket.date().equals(effectiveDate()))
                    .filter(ticket -> matches(ticket.number(), ticket.train(), ticket.from(), ticket.to()))
                    .map(ticket -> row(ticket, ticket.number(), ticket.number().startsWith("W") ? "网络" : "郑州站",
                            ticket.train(), ticket.date(), ticket.from() + "→" + ticket.to(), ticket.coach(), ticket.seat(),
                            TicketOfficeModel.formatMoney(ticket.price()))).toList();
            case REFUND_STUBS -> booking.ledger.refunds().reversed().stream()
                    .filter(refund -> (date.isBlank() || booking.ledger.events().stream().anyMatch(event ->
                            event.kind() == BookingLedger.EventKind.REFUND && event.reference().equals(refund.ticket().number())
                                    && dateMatches(event.time().toLocalDate())))
                            && matches(refund.ticket().number(), refund.ticket().train(), refund.ticket().from(), refund.ticket().to()))
                    .map(refund -> row(refund, "101", refund.ticket().number(), refund.ticket().train(), refund.ticket().date(),
                            refund.ticket().from() + "→" + refund.ticket().to(), StationOperations.money(refund.net()),
                            StationOperations.money(refund.fee()))).toList();
            case TRANSFER -> {
                LocalDate day = WorkstationData.parseDate(effectiveDate());
                long sales = booking.ledger.events().stream().filter(event -> event.time().toLocalDate().equals(day)
                        && event.kind() == BookingLedger.EventKind.ISSUE).count();
                long refunds = booking.ledger.events().stream().filter(event -> event.time().toLocalDate().equals(day)
                        && event.kind() == BookingLedger.EventKind.REFUND).count();
                long reports = booking.operations.exports().stream().filter(export -> export.date().equals(day)).count();
                yield List.of(row(null, day.toString(), Long.toString(sales), Long.toString(refunds), Long.toString(reports), "未连接"));
            }
            case AUDIT -> booking.ledger.events().reversed().stream().filter(event -> dateMatches(event.time().toLocalDate()))
                    .filter(event -> matches(event.reference(), event.kind().label, event.operator(), event.train(), event.station()))
                    .map(event -> row(event, event.time().format(CLOCK), event.kind().label, event.reference(),
                            event.operator(), event.train(), number(event.count()), StationOperations.money(event.amount()))).toList();
            case MESSAGES -> booking.operations.messages().reversed().stream().filter(message -> dateMatches(message.time().toLocalDate()))
                    .filter(message -> matches(message.window(), message.sender(), message.text()))
                    .map(message -> row(message, message.time().format(CLOCK), message.sender(), message.window(), message.text())).toList();
            case EXPORTS -> booking.operations.exports().reversed().stream().filter(export -> dateMatches(export.date()))
                    .filter(export -> matches(export.title(), export.station(), export.directory().getFileName().toString()))
                    .map(export -> row(export, export.time().format(CLOCK), export.title(), export.station(),
                            export.date().toString(), export.directory().getFileName().toString())).toList();
            default -> List.of();
        };
    }

    private List<Row> heldRows() {
        var sale = booking.saleWindow();
        if (sale == null) return List.of();
        return sale.heldTickets().stream()
                .filter(ticket -> date.isBlank() || ticket.date().equals(effectiveDate()))
                .filter(ticket -> matches(ticket.train(), ticket.operator(), ticket.coach(), ticket.seat(), ticket.seatClass(), ticket.fare()))
                .map(ticket -> row(ticket, "郑州站", "101", Long.toString(ticket.minutes()), ticket.operator(),
                        ticket.date(), ticket.train(), ticket.coach(), ticket.seat(), ticket.seatClass(), ticket.fare())).toList();
    }

    private List<Row> duplicateRows() {
        var counts = new java.util.LinkedHashMap<List<String>, Integer>();
        for (var ticket : booking.ledger.tickets()) {
            if (booking.ledger.findRefund(ticket.number()) != null || !ticket.coach().matches("[0-9]+")
                    || !ticket.seat().matches("[0-9][0-9A-Za-z]*")
                    || !date.isBlank() && !ticket.date().equals(effectiveDate())
                    || !matches(ticket.train(), ticket.from(), ticket.to(), ticket.coach(), ticket.seat())) continue;
            counts.merge(List.of(ticket.date(), ticket.train(), ticket.from() + "→" + ticket.to(),
                    ticket.coach(), ticket.seat()), 1, Integer::sum);
        }
        var duplicates = new ArrayList<Row>();
        counts.forEach((cells, count) -> {
            if (count > 1) {
                var values = new ArrayList<>(cells);
                values.add(number(count));
                duplicates.add(new Row(values, null));
            }
        });
        return duplicates;
    }

    @Override public void tick() {
        super.tick();
        if (view == View.HELD && timedMonitor && !print && ++monitorTicks >= 100) {
            monitorTicks = 0;
            int previousSelection = selection;
            int previousScroll = scroll;
            query();
            selection = Math.min(previousSelection, Math.max(0, rows.size() - 1));
            scroll = Math.min(previousScroll, Math.max(0, rows.size() - VISIBLE));
        }
    }

    private void releaseHeld() {
        var selected = selected();
        var sale = booking.saleWindow();
        if (selected == null || !(selected.key() instanceof TicketOfficeScreen.HeldTicket ticket) || sale == null) return;
        boolean released = sale.releaseHeldTicket(ticket);
        query();
        notice = released ? "该席位已从售票窗口撤回。" : "该记录已变更或正在处理付款，无法返库。";
    }

    private boolean dateMatches(LocalDate day) {
        return date.isBlank() || WorkstationData.parseDate(date).equals(day);
    }

    private StationOperations.Report report() {
        return switch (view) {
            case FLASH -> StationOperations.Report.FLASH;
            case SALES_DAILY -> StationOperations.Report.SALES;
            case REFUNDS_DAILY -> StationOperations.Report.REFUNDS;
            default -> null;
        };
    }

    private String reportStation() {
        if (keyword.isBlank()) return "郑州";
        var station = booking.data.station(keyword.strip());
        if (station == null) throw new IllegalArgumentException("请输入有效的车站名称或代码。");
        return station.name();
    }

    private List<Row> reportRows() {
        var events = booking.operations.events(WorkstationData.parseDate(effectiveDate()), reportStation(), report());
        var totals = StationOperations.totals(events, ignored -> true);
        var output = new ArrayList<Row>();
        if (view != View.REFUNDS_DAILY) {
            output.add(total("售票", totals.sales()));
            output.add(total("废票", totals.voids()));
        }
        if (view != View.SALES_DAILY) output.add(total("退票（扣除纠错）", totals.refunds()));
        output.add(total(view == View.REFUNDS_DAILY ? "退款净额" : "票款净额", view == View.REFUNDS_DAILY
                ? new StationOperations.Total(totals.refunds().count(), totals.refunds().amount() - totals.refunds().fee(),
                totals.refunds().fee()) : totals.net()));
        return List.copyOf(output);
    }

    private static Row total(String title, StationOperations.Total total) {
        return row(null, title, number(total.count()), StationOperations.money(total.amount()), StationOperations.money(total.fee()));
    }

    private void exportOrBackup() {
        try {
            if (report() != null) {
                var day = WorkstationData.parseDate(effectiveDate());
                var station = reportStation();
                Path batch = booking.operations.export(operationsRoot().resolve("outbox"), report(), day, station);
                query();
                notice = "已生成明细和汇总：" + batch.getFileName();
            } else if (view == View.ROUTES || view == View.ROUTE_DIFF) {
                booking.operations.backup(operationsRoot());
                booking.ledger.recordAdministration(BookingLedger.EventKind.MAINTENANCE, "经由线表", operator, "",
                        "备份", booking.operations.routes().size());
                query();
                notice = "经由备份已保存。";
            }
        } catch (IOException | IllegalArgumentException | DateTimeParseException e) {
            notice = "生成失败：" + e.getMessage();
        }
    }

    private void restoreRoutes() {
        restoreConfirm = false;
        try {
            booking.operations.restore(operationsRoot());
            booking.ledger.recordAdministration(BookingLedger.EventKind.MAINTENANCE, "经由线表", operator, "",
                    "恢复", booking.operations.routes().size());
            query();
            notice = "已恢复经由线表。";
        } catch (IOException | RuntimeException e) {
            notice = "恢复失败：" + e.getMessage();
        }
    }

    private List<Row> orderRows() {
        var orders = booking.ledger.reservations().stream()
                .filter(order -> date.isBlank() || order.legs().getFirst().date().equals(date))
                .filter(order -> matches(order.number(), order.contract(), order.operator(), order.customer(), order.pickup(),
                        order.legs().getFirst().train().number(), order.status())).toList();
        if (view == View.WORKLOAD || view == View.CONTRACT_TOTALS) {
            Function<Reservation, String> group = view == View.WORKLOAD ? Reservation::operator : Reservation::contract;
            return orders.stream().collect(Collectors.groupingBy(group, java.util.TreeMap::new, Collectors.toList()))
                    .entrySet().stream().map(entry -> {
                        var items = entry.getValue();
                        return row(null, entry.getKey(), number(items.size()),
                                number(countTickets(items, "已订座")), number(countTickets(items, "已预约")),
                                number(countTickets(items, "已取消")),
                                money(items.stream().filter(item -> !item.cancelled()).mapToDouble(Reservation::total).sum()));
                    }).toList();
        }
        return orders.reversed().stream().filter(order -> switch (view) {
            case APPOINTMENTS -> order.appointment() && !order.cancelled();
            case CANCELLED -> order.cancelled();
            default -> true;
        }).map(order -> {
            var leg = order.legs().getFirst();
            return row(order, order.number(), order.contract(), leg.date(), leg.train().number(),
                    number(order.quantity()), money(order.total()), order.status());
        }).toList();
    }

    private List<Row> salesRows() {
        var result = new ArrayList<Row>();
        for (var ticket : booking.ledger.tickets()) {
            if ((date.isBlank() || ticket.date().equals(date)) && matches(ticket.number(), ticket.train(),
                    ticket.from(), ticket.to(), ticket.passengerName())) {
                result.add(row(null, ticket.number(), ticket.train(), ticket.from() + " → " + ticket.to(),
                        ticket.seatClass(), money(ticket.price()), "已制"));
            }
        }
        for (var refund : booking.ledger.refunds()) {
            var ticket = refund.ticket();
            if ((date.isBlank() || ticket.date().equals(date)) && matches(ticket.number(), ticket.train(),
                    ticket.from(), ticket.to(), ticket.passengerName())) {
                result.add(row(null, ticket.number(), ticket.train(), ticket.from() + " → " + ticket.to(),
                        ticket.seatClass(), money(refund.net() / 100.0), "已退"));
            }
        }
        return List.copyOf(result);
    }

    private static int countTickets(List<Reservation> orders, String status) {
        return orders.stream().filter(order -> order.status().equals(status)).mapToInt(Reservation::quantity).sum();
    }

    private static Row row(Object key, String... values) { return new Row(List.of(values), key); }
    private static String number(int value) { return Integer.toString(value); }
    private static String money(double value) { return TicketOfficeModel.formatMoney(value); }
    private String effectiveDate() { return date.isBlank() ? TicketOfficeModel.today() : date; }
    private Row selected() { return selection < rows.size() ? rows.get(selection) : null; }

    private boolean eligibleOrder(boolean appointment) {
        var row = selected();
        return row != null && row.key() instanceof Reservation order && !order.cancelled()
                && (!appointment || order.appointment());
    }

    private void fulfill() {
        if (!eligibleOrder(true)) return;
        var order = (Reservation) selected().key();
        var legs = new ArrayList<ReservedLeg>();
        for (var leg : order.legs()) {
            LocalDate day = WorkstationData.parseDate(leg.date());
            if (day.isBefore(LocalDate.now()) || day.isAfter(LocalDate.now().plusDays(booking.data.horizon(order.legs().size() > 1, false)))) {
                notice = "发车日期需在预售期内。";
                return;
            }
            List<Seat> seats = order.fareKind().equals("免") ? List.of()
                    : booking.ledger.availableSeats(leg.train(), leg.date(), leg.seatClass(), Integer.MAX_VALUE).stream()
                    .filter(seat -> !booking.pendingSaleSeat(leg.train(), leg.date(), seat)).limit(order.quantity()).toList();
            if (!order.fareKind().equals("免") && seats.size() < order.quantity()) {
                notice = "余票不足，保留原预约。";
                return;
            }
            legs.add(new ReservedLeg(leg.train(), leg.date(), leg.seatClass(), seats));
        }
        if (booking.ledger.fulfillReservation(order, legs)) {
            query();
            notice = order.number() + " 已转订座。";
        }
    }

    private void startEditor(boolean adding) {
        Row row = adding ? null : selected();
        if (!adding && row == null) return;
        if (view.directory != null) {
            var values = adding ? new ArrayList<>(java.util.Collections.nCopies(view.columns.size(), ""))
                    : new ArrayList<>(row.cells());
            editor = new Editor(view.columns, values, row);
        } else if (view == View.ROUTES) {
            var values = adding ? new ArrayList<>(java.util.Collections.nCopies(view.columns.size(), ""))
                    : new ArrayList<>(row.cells());
            editor = new Editor(view.columns, values, row);
        } else if (view == View.MESSAGES && adding) {
            editor = new Editor(List.of("接收窗口", "消息内容"), new ArrayList<>(List.of("101", "")), null);
        } else if (view == View.PLANS) {
            StationAdministration.Plan plan = row == null ? null : (StationAdministration.Plan) row.key();
            if (plan != null && plan.status() != StationAdministration.PlanStatus.DRAFT) {
                notice = "只能修改草稿。";
                return;
            }
            List<String> values = plan == null ? List.of(effectiveDate(), "", "郑州", "", "", "公用", "")
                    : List.of(plan.date(), plan.train().number(), plan.train().from(), plan.train().to(),
                    plan.fare().seatClass(), plan.usage(), number(plan.quota()));
            editor = new Editor(List.of("发车日期", "车次", "发站", "到站", "席别", "用途", "计划票额"),
                    new ArrayList<>(values), row);
        } else if (view == View.ROLLS && adding) {
            editor = new Editor(List.of("起始票号", "终止票号", "窗口"), new ArrayList<>(List.of("", "", "101")), null);
        } else if (voucherView()) {
            if (adding && voucherKind() != null) {
                editor = new Editor(List.of("原票/订单号", "原因"), new ArrayList<>(List.of("", "")), null);
            } else if (row != null) detail = row;
        } else if (view == View.SETTLEMENTS && row != null) {
            detail = row;
        } else if (view == View.QUOTAS && row != null) {
            editor = new Editor(List.of("票额"), new ArrayList<>(List.of(row.cells().get(4))), row);
        } else if (isOrderView() && row != null) {
            detail = row;
        }
        editorField = 0;
        replaceText = true;
    }

    private void save() {
        try {
            if (view == View.QUOTAS) {
                var quota = (Quota) editor.original().key();
                booking.ledger.setQuota(quota.train(), quota.date(), quota.fare(),
                        Integer.parseInt(editor.values().getFirst()));
            } else if (view == View.ROUTES) {
                var values = editor.values();
                var previous = editor.original() == null ? null : (StationOperations.Route) editor.original().key();
                booking.operations.saveRoute(previous, new StationOperations.Route(values.get(0).strip(), values.get(1).strip(),
                        values.get(2).strip(), values.get(3).strip().toUpperCase(Locale.ROOT), values.get(4).strip()));
            } else if (view == View.MESSAGES) {
                booking.operations.send(operator, editor.values().get(0).strip(), editor.values().get(1).strip());
                KuaYueOsSound.CHIMES.play();
            } else if (view == View.PLANS) {
                var values = editor.values();
                String number = values.get(1).strip().toUpperCase(Locale.ROOT);
                var from = booking.data.station(values.get(2).strip());
                var to = booking.data.station(values.get(3).strip());
                if (from == null || to == null || number.isBlank()) throw new IllegalArgumentException("请填写车次和有效区间。");
                var train = TicketOfficeModel.lookup(number, from.name(), to.name()).stream()
                        .filter(item -> item.number().equals(number)).findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("没有符合区间的车次。"));
                var fare = train.fares().stream().filter(item -> item.seatClass().equals(values.get(4).strip()))
                        .findFirst().orElseThrow(() -> new IllegalArgumentException("该车次没有这个席别。"));
                var previous = editor.original() == null ? null : (StationAdministration.Plan) editor.original().key();
                booking.administration.savePlan(previous, values.get(0).strip(), train, fare, Integer.parseInt(values.get(6)),
                        values.get(5).strip(), operator);
            } else if (view == View.ROLLS) {
                var values = editor.values();
                booking.administration.distribute(values.get(0).strip(), values.get(1).strip(), values.get(2).strip(), operator);
            } else if (view == View.SETTLEMENTS) {
                var settlement = (StationAdministration.Settlement) editor.original().key();
                long amount = new java.math.BigDecimal(editor.values().getFirst().strip()).movePointRight(2).longValueExact();
                booking.administration.postRemittance(settlement, operator, amount, editor.values().get(1).strip());
            } else if (voucherView()) {
                var values = editor.values();
                String reference = values.getFirst().strip().toUpperCase(Locale.ROOT);
                if (editor.original() == null) {
                    var voucher = booking.ledger.registerVoucher(reference, voucherKind(), values.get(1).strip(), operator);
                    detail = row(voucher, voucher.number());
                } else {
                    var voucher = (BookingLedger.Voucher) editor.original().key();
                    long fee = new java.math.BigDecimal(values.get(1).strip()).movePointRight(2).longValueExact();
                    var refund = booking.ledger.completeVoucher(voucher, reference, fee, operator);
                    if (refund == null) throw new IllegalArgumentException("核验失败，请检查票号、票款和待处理状态。");
                }
            } else {
                booking.data.put(view.directory, editor.values());
            }
            editor = null;
            query();
            notice = "已保存。";
        } catch (NumberFormatException | ArithmeticException e) {
            notice = "请输入有效的数字。";
        } catch (DateTimeParseException e) {
            notice = "发车日期应为 YYYYMMDD。";
        } catch (IllegalArgumentException e) {
            notice = e.getMessage();
        }
    }

    private void requestRemoval() {
        if (selected() != null && (view.directory != null || view == View.QUOTAS || view == View.ROUTES
                || view == View.ROLLS || view == View.PLANS || eligibleOrder(false))) {
            removal = new Removal(selected());
        }
    }

    private void remove() {
        Row row = removal.row();
        removal = null;
        try {
            if (view == View.QUOTAS) {
                var quota = (Quota) row.key();
                booking.ledger.clearQuota(quota.train(), quota.date(), quota.fare());
            } else if (view == View.ROUTES) booking.operations.deleteRoute((StationOperations.Route) row.key());
            else if (view == View.PLANS) booking.administration.withdraw((StationAdministration.Plan) row.key());
            else if (view == View.ROLLS) booking.administration.collect((StationAdministration.Roll) row.key());
            else if (isOrderView()) booking.ledger.cancelReservation((Reservation) row.key());
            else booking.data.remove(view.directory, row.cells());
            query();
            notice = "操作完成。";
        } catch (IllegalArgumentException e) {
            notice = e.getMessage();
        }
    }

    private void move(int delta) {
        selection = Math.clamp(selection + delta, 0, Math.max(0, rows.size() - 1));
        int visible = print ? 12 : VISIBLE;
        scroll = Math.clamp(scroll, Math.max(0, selection - visible + 1), selection);
    }

    private void choose(View next) {
        view = next;
        keyword = "";
        if (isOrderView() || view == View.WORKLOAD || view == View.CONTRACT_TOTALS || view == View.SALES
                || view == View.SETTLEMENTS || view == View.HELD || voucherView()) date = "";
        query();
        focus(0);
    }

    private void focus(int input) {
        focus = input;
        replaceText = true;
    }

    private String text() { return editor != null ? editor.values().get(editorField) : focus == 0 ? keyword : date; }

    private void setText(String text) {
        if (editor != null) {
            if (editor.original() != null && view.directory != null
                    && (editorField == 0 || view == View.CODES && editorField == 1)) return;
            editor.values().set(editorField, text);
        } else if (focus == 0) keyword = text;
        else date = text;
        replaceText = false;
    }

    private void append(String input) {
        String value = (replaceText ? "" : text()) + input.replaceAll("\\p{Cntrl}", "");
        setText(value.substring(0, value.offsetByCodePoints(0, Math.min(48, value.codePointCount(0, value.length())))));
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        if (!print && !restoreConfirm && removal == null && detail == null && !Character.isISOControl(c)
                && (modifiers & (GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_ALT)) == 0) append(String.valueOf(c));
        return true;
    }

    private void back() {
        if (monitorMenu != null) monitorMenu = null;
        else if (print) print = false;
        else if (restoreConfirm) restoreConfirm = false;
        else if (removal != null) removal = null;
        else if (editor != null) editor = null;
        else if (detail != null) detail = null;
        else onClose();
    }

    private boolean canAdd() {
        return view.directory != null || view == View.ROUTES || view == View.MESSAGES || view == View.PLANS
                || view == View.ROLLS || voucherKind() != null;
    }

    private void primaryAction() {
        if (view == View.PLANS && selected() != null) {
            try {
                booking.administration.apply((StationAdministration.Plan) selected().key());
                query();
                notice = "计划已执行，票额已更新。";
            } catch (IllegalArgumentException e) {
                notice = e.getMessage();
            }
        } else if (view == View.VOUCHERS && selected() != null) {
            var voucher = (BookingLedger.Voucher) selected().key();
            if (voucher.completed() || voucher.kind() == BookingLedger.VoucherKind.TRAVEL) {
                notice = "该凭证没有待补办退款。";
                return;
            }
            editor = new Editor(List.of("核验票号", "手续费(元)"),
                    new ArrayList<>(List.of(voucher.reference(), "0.00")), selected());
            editorField = 0;
            replaceText = true;
            notice = "确认联网/POS已恢复、原票已核验后保存。";
        } else if (view == View.SETTLEMENTS && program.equals(BookingSession.REVENUE) && selected() != null) {
            var settlement = (StationAdministration.Settlement) selected().key();
            editor = new Editor(List.of("现金解款(元)", "差额说明"),
                    new ArrayList<>(List.of(StationOperations.money(settlement.cash()), "")), selected());
            editorField = 0;
            replaceText = true;
        } else if (isOrderView()) fulfill();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (os != null && os.runShortcut(key, mods)) return true;
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (key == GLFW.GLFW_KEY_ESCAPE) { back(); return true; }
        if (restoreConfirm) { if (enter) restoreRoutes(); return true; }
        if (removal != null) { if (enter) remove(); return true; }
        if (detail != null) return true;
        if (print) {
            if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) move(key == GLFW.GLFW_KEY_UP ? -1 : 1);
            return true;
        }
        if (Screen.isPaste(key)) append(minecraft.keyboardHandler.getClipboard());
        else if (Screen.isSelectAll(key)) replaceText = true;
        else if (key == GLFW.GLFW_KEY_BACKSPACE) {
            String current = text();
            setText(replaceText || current.isEmpty() ? "" : current.substring(0, current.offsetByCodePoints(current.length(), -1)));
        } else if (editor != null) {
            if (key == GLFW.GLFW_KEY_TAB || enter) {
                editorField = (editorField + 1) % editor.labels().size();
                replaceText = true;
            } else if (key == GLFW.GLFW_KEY_F5) save();
        } else if (enter) query();
        else if (key == GLFW.GLFW_KEY_F1) focus(0);
        else if (key == GLFW.GLFW_KEY_F2) focus(1);
        else if (key == GLFW.GLFW_KEY_F3 && canAdd()) startEditor(true);
        else if (key == GLFW.GLFW_KEY_F4) startEditor(false);
        else if (key == GLFW.GLFW_KEY_DELETE) requestRemoval();
        else if (key == GLFW.GLFW_KEY_F6) primaryAction();
        else if (key == GLFW.GLFW_KEY_F7) { print = true; selection = scroll = 0; }
        else if (key == GLFW.GLFW_KEY_F8) exportOrBackup();
        else if (key == GLFW.GLFW_KEY_F9 && (view == View.ROUTES || view == View.ROUTE_DIFF)) restoreConfirm = true;
        else if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) move(key == GLFW.GLFW_KEY_UP ? -1 : 1);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (editor == null && removal == null && detail == null && vertical != 0) move(vertical < 0 ? 1 : -1);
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
        if (!containsWindowPoint(mouseX, mouseY)) { os.clickDesktop(viewport, mouseX, mouseY); return true; }
        os.clearShortcutClick();
        float x = localX(mouseX);
        float y = localY(mouseY);
        if (inside(x, y, W - 17, 6, 12, 11)) { onClose(); return true; }
        if (inside(x, y, W - 41, 6, 12, 11)) { os.minimize(program); return true; }
        if (inside(x, y, W - 29, 6, 12, 11)) { bounds.toggleMaximized(); return true; }
        if (inside(x, y, 3, 3, W - 6, 16)) {
            if (bounds.maximized()) return true;
            dragging = true;
            dragX = mouseX - bounds.x();
            dragY = mouseY - bounds.y();
            return true;
        }
        if (restoreConfirm || removal != null) {
            if (!inside(x, y, 126, 126, 228, 108)) KuaYueOsSound.DING.play();
            else if (inside(x, y, 145, 200, 94, 19)) {
                if (restoreConfirm) restoreRoutes();
                else remove();
            } else if (inside(x, y, 245, 200, 89, 19)) back();
        } else if (editor != null) {
            if (!inside(x, y, 96, 76, 288, 203)) KuaYueOsSound.DING.play();
            else if (inside(x, y, 203, 251, 73, 19)) save();
            else if (inside(x, y, 282, 251, 80, 19)) back();
            else for (int index = 0; index < editor.labels().size(); index++) {
                if (inside(x, y, 205, 101 + index * 20, 156, 17)) {
                    editorField = index;
                    replaceText = true;
                }
            }
        } else if (detail != null || print) {
            back();
        } else if (program.equals(BookingSession.MONITOR) && inside(x, y, 8, 24, MONITOR_GROUPS.size() * 72, 18)) {
            int slot = (int) ((x - 8) / 72);
            var group = MONITOR_GROUPS.get(slot);
            monitorMenu = new KuaYueContextMenu(font, 8 + slot * 72, 42, H,
                    group.views().stream().map(item -> new KuaYueContextMenu.Item(item.title, () -> choose(item))).toList());
        } else if (monitorMenu != null) {
            var action = monitorMenu.action(x, y);
            monitorMenu = null;
            if (action != null) action.run();
        } else if (!program.equals(BookingSession.MONITOR) && inside(x, y, 441, 24, 28, 18) && views.size() > 6) {
            viewOffset = viewOffset == 0 ? 6 : 0;
        } else if (inside(x, y, 8, 24, shownViews() * 72, 18)) {
            choose(views.get(viewOffset + (int) ((x - 8) / 72)));
        } else if (inside(x, y, 71, 51, 146, 17)) focus(0);
        else if (inside(x, y, 302, 51, 83, 17)) focus(1);
        else if (inside(x, y, 393, 51, 78, 17)) query();
        else if (inside(x, y, 8, ROW_Y, 463, VISIBLE * ROW_H)) {
            selection = Math.min(scroll + (int) ((y - ROW_Y) / ROW_H), Math.max(0, rows.size() - 1));
        } else if (view == View.HELD && inside(x, y, 9, 313, 96, 19)) {
            timedMonitor = !timedMonitor;
            monitorTicks = 0;
            if (timedMonitor) query();
        } else if (view == View.HELD && inside(x, y, 111, 313, 75, 19)) releaseHeld();
        else if (inside(x, y, 9, 313, 112, 19) && report() != null) exportOrBackup();
        else if (inside(x, y, 9, 313, view == View.MESSAGES || view == View.ROLLS || voucherView() ? 97 : 65, 19)
                && canAdd()) startEditor(true);
        else if (inside(x, y, 113, 313, 95, 19) && voucherView()) startEditor(false);
        else if (inside(x, y, 78, 313, view == View.QUOTAS ? 82 : view == View.SETTLEMENTS ? 75 : 65, 19)) startEditor(false);
        else if (inside(x, y, view == View.QUOTAS ? 164 : 147, 313, view == View.QUOTAS ? 86 : 71, 19)) requestRemoval();
        else if (inside(x, y, 218, 313, 102, 19) && (isOrderView() || view == View.PLANS
                || view == View.VOUCHERS || view == View.SETTLEMENTS)) primaryAction();
        else if (inside(x, y, 222, 313, 70, 19) && (view == View.ROUTES || view == View.ROUTE_DIFF)) exportOrBackup();
        else if (inside(x, y, 296, 313, 74, 19) && (view == View.ROUTES || view == View.ROUTE_DIFF)) restoreConfirm = true;
        else if (inside(x, y, 375, 313, 95, 19)) { print = true; selection = scroll = 0; }
        return true;
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (monitorMenu != null) monitorMenu.hover(localX(mouseX), localY(mouseY));
        super.mouseMoved(mouseX, mouseY);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        var viewport = viewport();
        if (os.dragShortcut(viewport, mouseX, mouseY, button)) return true;
        if (button != 0 || !dragging) return false;
        bounds.move(mouseX - dragX, mouseY - dragY);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (os.releaseShortcut(viewport(), mouseX, mouseY, button)) return true;
        if (button != 0 || !dragging) return false;
        dragging = false;
        return true;
    }

    private static boolean inside(float x, float y, int left, int top, int width, int height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }
}
