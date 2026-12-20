package cn.kycraft.kuayue.content.booking;

import net.minecraft.resources.ResourceLocation;
import java.util.List;
import static cn.kycraft.kuayue.content.booking.KuaYueOsSession.Program;

final class BookingSession {
    private static final String FOLDER = "TRS5.0";
    static final Program SALE = new Program(ResourceLocation.fromNamespaceAndPath("kuayue", "sale"), "售票窗口", ResourceLocation.fromNamespaceAndPath("kuayue", "ticket_sale"), 10, FOLDER, TicketOfficeScreen::new);
    static final Program REFUND = new Program(ResourceLocation.fromNamespaceAndPath("kuayue", "refund"), "退票窗口", ResourceLocation.fromNamespaceAndPath("kuayue", "ticket_refund"), 20, FOLDER, TicketOfficeScreen::refundLogin);
    static final Program RESERVATION = new Program(ResourceLocation.fromNamespaceAndPath("kuayue", "reservation"),
            "预约预定", ResourceLocation.fromNamespaceAndPath("kuayue", "program"), 30, FOLDER,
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
            "应急售票", ResourceLocation.fromNamespaceAndPath("kuayue", "ticket_sale"), 150, FOLDER,
            TicketOfficeScreen::emergencyLogin);

    private static Program workstation(String id, String title, int order) {
        var key = ResourceLocation.fromNamespaceAndPath("kuayue", id);
        return new Program(key, title, ResourceLocation.fromNamespaceAndPath("kuayue", "program"), order, FOLDER,
                os -> TicketOfficeScreen.workstationLogin(os, os.program(key)));
    }

    static final List<Program> PROGRAMS = List.of(SALE, REFUND, RESERVATION, RESERVATION_ADMIN, DATA_MAINTENANCE, GENERAL_QUERY, ROUTES, MONITOR, FLASH_REPORT, E_REPORTS, PLANS, TICKET_STOCK, FRONT_AUDIT, REVENUE, EMERGENCY);

    private final KuaYueOsSession os;
    boolean printing;
    final WorkstationData data = new WorkstationData();
    final BookingLedger ledger = new BookingLedger();
    final StationAdministration administration = new StationAdministration(ledger);
    final StationOperations operations = new StationOperations(ledger);

    private BookingSession(KuaYueOsSession os) { this.os = os; }

    static BookingSession of(KuaYueOsSession os) {
        return os.applicationState(BookingSession.class, () -> new BookingSession(os));
    }

    TicketOfficeScreen saleWindow() {
        return os.window(SALE) instanceof TicketOfficeScreen sale ? sale : null;
    }

    void finishReservationLogin(String operator) {
        var screen = new ReservationScreen(os, operator);
        os.replaceWindow(os.program(RESERVATION.id()), screen);
    }

    void finishWorkstationLogin(Program program, String operator) {
        var screen = new WorkstationScreen(os, program, operator);
        os.replaceWindow(program, screen);
    }

    boolean pendingSaleSeat(TicketOfficeModel.Train train, String date, TicketOfficeModel.Seat seat) {
        return pendingSaleSeat(train, date, seat, null);
    }

    boolean pendingSaleSeat(TicketOfficeModel.Train train, String date, TicketOfficeModel.Seat seat,
                            TicketOfficeScreen except) {
        return java.util.stream.Stream.of(os.window(SALE), os.window(EMERGENCY))
                .anyMatch(screen -> screen instanceof TicketOfficeScreen sale && sale != except && sale.pendingSeat(train, date, seat));
    }

    void showEmergencyRefund(TicketOfficeScreen sale, String operator) {
        var screen = new TicketRefundScreen(os, operator, () -> resumeEmergencySale(sale));
        os.replaceWindow(EMERGENCY, screen);
    }

    void showEmergencyVouchers(TicketOfficeScreen sale, String operator) {
        var screen = new WorkstationScreen(os, EMERGENCY, operator, () -> resumeEmergencySale(sale));
        os.replaceWindow(EMERGENCY, screen);
    }

    private void resumeEmergencySale(TicketOfficeScreen sale) {
        os.replaceWindow(EMERGENCY, sale);
    }

    void finishRefundLogin(String operator) {
        var screen = new TicketRefundScreen(os, operator);
        os.replaceWindow(REFUND, screen);
    }

}
