package cn.kycraft.kuayue.content.booking;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

import static cn.kycraft.kuayue.content.booking.TicketOfficeModel.*;

final class KuaYueWebTickets implements KuaYueBrowserSite {
    private static final String TICKET_RESULTS = KuaYueLocalPages.TICKETS + "/results/";

    @Override
    public String title(String address) {
        return address.startsWith(TICKET_RESULTS) ? "车票查询结果" : "网络售票";
    }
    private static final int INK = 0xFF20364A;
    private static final int TEAL = 0xFF334A81;
    private static final int LIGHT = 0xFFEDF1F8;
    private static final int BORDER = 0xFFD4DBE8;
    private static final int ORANGE = 0xFF384F88;
    private static final int ROWS = 3;
    private static final int RESULT_TOP = 188;
    private static final int RESULT_HEIGHT = 34;
    private static final List<String> SEAT_COLUMNS = List.of("硬座", "软座", "硬卧", "软卧", "无座");
    private static List<String> quickDates() { return sellingDays().subList(2, 8); }

    private enum View { FORM, RESULTS, CONFIRM, PAYMENT, COMPLETE, ORDERS }

    record Query(Station from, Station to, String date) {
        String address() {
            return (TICKET_RESULTS + from.telegraphCode() + "/" + to.telegraphCode() + "/" + date)
                    .toLowerCase(Locale.ROOT);
        }

        static Query fromAddress(String address) {
            String[] parts = address.substring(TICKET_RESULTS.length()).split("/", -1);
            if (parts.length != 3 || !parts[0].matches("[a-z]{3}") || !parts[1].matches("[a-z]{3}")
                    || !sellingDays().contains(parts[2])) return null;
            var from = resolveStation("-" + parts[0]);
            var to = resolveStation("-" + parts[1]);
            return from == null || to == null || from.equals(to) ? null : new Query(from, to, parts[2]);
        }
    }

    private final KuaYueOsSession os;
    private final BookingSession booking;
    private final Consumer<String> navigate;
    private final List<KuaYueTextField> fields = List.of(new KuaYueTextField(24),
            new KuaYueTextField(24), new KuaYueTextField(8));
    private View view = View.FORM;
    private List<Train> results = List.of();
    private int focus = -1;
    private int page;
    private int seatIndex;
    private Query query;
    private String notice = "";
    private Train train;
    private Issued issued;
    private BookingLedger.OnlineOrder payment;

    KuaYueWebTickets(KuaYueOsSession os, Consumer<String> navigate) {
        this.os = os;
        booking = os == null ? null : BookingSession.of(os);
        this.navigate = navigate;
        fields.get(0).set("郑州");
        fields.get(1).set("北京西");
        fields.get(2).set(today());
    }

    @Override public boolean handles(String address) {
        return KuaYueLocalPages.TICKETS.equals(address)
                || address != null && address.startsWith(TICKET_RESULTS);
    }

    @Override public void openPage(String address) {
        focus = -1;
        if (!handles(address)) return;
        notice = "";
        page = 0;
        if (address.equals(KuaYueLocalPages.TICKETS)) {
            view = View.FORM;
            return;
        }

        view = View.RESULTS;
        query = Query.fromAddress(address);
        if (query == null) {
            results = List.of();
            notice = "查询地址无效或日期已过预售期，请重新查询。";
            return;
        }

        fields.get(0).set(query.from().name());
        fields.get(1).set(query.to().name());
        fields.get(2).set(query.date());
        results = lookup("", query.from().name(), query.to().name());
        if (results.isEmpty()) notice = "该区间暂无直达车次，可修改条件重新查询。";
    }

    private void submitQuery() {
        var from = resolveStation(fields.get(0).value());
        var to = resolveStation(fields.get(1).value());
        String date = fields.get(2).value().strip();
        if (from == null || to == null || from.equals(to)) {
            notice = "请输入不同的出发站和到达站，可使用站名或拼音。";
        } else if (!sellingDays().contains(date)) {
            notice = "请输入预售期内的日期（YYYYMMDD）。";
        } else {
            navigate.accept(new Query(from, to, date).address());
        }
    }

    @Override public void paint(GuiGraphics g, Font font) {
        TrsSkin.rect(g, 9, 77, 462, 250, 0xFFF5F7FB);
        TrsSkin.rect(g, 9, 77, 462, 32, 0xFF233556);
        TrsSkin.textIn(g, font, view == View.RESULTS ? "跨越铁路  /  查询结果" : "跨越铁路  /  车票服务", 21, 77, 32, TrsSkin.WHITE);
        action(g, font, "车票查询", 302, 84, 70, view != View.ORDERS);
        action(g, font, "我的订单", 379, 84, 79, view == View.ORDERS || view == View.PAYMENT);
        switch (view) {
            case FORM -> paintForm(g, font);
            case RESULTS -> paintResults(g, font);
            case CONFIRM -> paintConfirm(g, font);
            case PAYMENT -> paintPayment(g, font);
            case COMPLETE -> paintComplete(g, font);
            case ORDERS -> paintOrders(g, font);
        }
        TrsSkin.text(g, font, font.plainSubstrByWidth(notice, 420), 22, 315, INK);
    }

    private void paintForm(GuiGraphics g, Font font) {
        TrsSkin.text(g, font, "单程车票", 24, 138, INK);
        TrsSkin.hline(g, 24, 154, 430, BORDER);
        paintQueryFields(g, font, 180);
        TrsSkin.text(g, font, "车站支持中文站名或拼音，日期格式为 YYYYMMDD。", 24, 237, INK);
    }

    private void paintQueryFields(GuiGraphics g, Font font, int top) {
        TrsSkin.rect(g, 17, top, 446, 45, TrsSkin.WHITE);
        String[] labels = {"出发站", "到达站", "乘车日期"};
        for (int i = 0; i < fields.size(); i++) {
            int x = fieldX(i);
            TrsSkin.text(g, font, labels[i], x, top + 6, INK);
            fields.get(i).paint(g, font, x, top + 19, 97, 19, focus == i);
        }
        action(g, font, "⇄", 125, top + 19, 15, false);
        action(g, font, "查车票", 391, top + 19, 62, true);
    }

    private void paintResults(GuiGraphics g, Font font) {
        paintQueryFields(g, font, 115);
        if (query == null) return;
        var dates = quickDates();
        for (int i = 0; i < dates.size(); i++) {
            String date = dates.get(i);
            action(g, font, shortDate(date), 18 + i * 74, 164, 72, date.equals(query.date()));
        }
        for (int i = 0; i < ROWS && page * ROWS + i < results.size(); i++) {
            Train row = results.get(page * ROWS + i);
            int y = RESULT_TOP + i * RESULT_HEIGHT;
            TrsSkin.rect(g, 18, y, 444, 32, TrsSkin.WHITE);
            TrsSkin.vline(g, 18, y, 32, TEAL);
            TrsSkin.text(g, font, row.number(), 27, y + 5, TEAL);
            TrsSkin.text(g, font, row.depart() + " " + row.from() + "  →  " + row.arrive() + " " + row.to(), 82, y + 5, INK);
            TrsSkin.text(g, font, row.duration(), 345, y + 5, INK);
            boolean bookable = false;
            for (int seat = 0; seat < SEAT_COLUMNS.size(); seat++) {
                String kind = SEAT_COLUMNS.get(seat);
                var fare = row.fares().stream().filter(item -> item.seatClass().equals(kind)).findFirst();
                int left = fare.map(item -> booking.ledger.remaining(row, query.date(), item)).orElse(0);
                bookable |= left > 0;
                TrsSkin.text(g, font, kind + " " + (fare.isEmpty() ? "—" : left == 0 ? "无" : left),
                        27 + seat * 74, y + 20, left > 0 ? TEAL : TrsSkin.SILVER_DARKER);
            }
            if (bookable) action(g, font, "选席", 403, y + 7, 55, true);
            else TrsSkin.textInCentered(g, font, "售罄", 431, y, 32, TrsSkin.SILVER_DARKER);
        }
        if (!results.isEmpty()) {
            TrsSkin.text(g, font, "共 " + results.size() + " 趟   第 " + (page + 1) + " 页", 22, 299, INK);
        }
        paintPager(g, font, results.size());
    }

    private void paintConfirm(GuiGraphics g, Font font) {
        TrsSkin.text(g, font, "确认订单", 22, 128, TEAL);
        TrsSkin.text(g, font, query.date() + "    " + train.number() + "    " + train.from() + " → " + train.to()
                + "    " + train.depart() + " 开", 22, 150, INK);
        TrsSkin.text(g, font, "乘车人  " + font.plainSubstrByWidth(os.user, 300) + "    普通票 × 1", 22, 173, INK);
        TrsSkin.text(g, font, "选择席别", 22, 197, INK);
        var fares = train.fares();
        for (int i = 0; i < fares.size(); i++) {
            Fare fare = fares.get(i);
            int x = 22 + i * 62;
            int left = booking.ledger.remaining(train, query.date(), fare);
            action(g, font, fare.seatClass(), x, 213, 57, i == seatIndex);
            TrsSkin.textCentered(g, font, "余 " + left, x + 28.5f, 237, INK);
        }
        TrsSkin.text(g, font, "票价  ¥" + formatMoney(fares.get(seatIndex).price()), 22, 263, INK);
        action(g, font, "返回结果", 22, 284, 74, false);
        action(g, font, "提交订单", 369, 284, 83, true);
    }

    private void paintPayment(GuiGraphics g, Font font) {
        TrsSkin.rect(g, 22, 130, 436, 126, TrsSkin.WHITE);
        TrsSkin.text(g, font, "待支付", 35, 144, TEAL);
        TrsSkin.text(g, font, "订单号  " + payment.number(), 35, 167, INK);
        var leg = payment.leg();
        TrsSkin.text(g, font, leg.date() + "   " + leg.train().number() + "   " + leg.seatClass(), 35, 191, INK);
        TrsSkin.text(g, font, "应付  ¥" + formatMoney(payment.seat().price()), 35, 214, INK);
        long seconds = Math.max(0, (payment.expiresAt() - System.currentTimeMillis() + 999) / 1000);
        TrsSkin.text(g, font, seconds == 0 ? "订单已超时" : "席位保留  %02d:%02d".formatted(seconds / 60, seconds % 60),
                35, 235, INK);
        action(g, font, "取消订单", 22, 274, 74, false);
        action(g, font, "模拟支付", 369, 274, 83, true);
    }

    private void paintComplete(GuiGraphics g, Font font) {
        TrsSkin.rect(g, 22, 130, 436, 124, LIGHT);
        TrsSkin.text(g, font, "出票成功", 35, 145, TEAL);
        TrsSkin.text(g, font, "订单号  " + issued.orderNumber(), 35, 167, INK);
        TrsSkin.text(g, font, issued.date() + "    " + issued.train() + "    " + issued.from() + " → " + issued.to(), 35, 187, INK);
        TrsSkin.text(g, font, seatLabel(issued), 35, 208, INK);
        TrsSkin.text(g, font, "票价  ¥" + formatMoney(issued.price()), 35, 229, INK);
        action(g, font, "继续查询", 22, 269, 74, true);
    }

    private void paintOrders(GuiGraphics g, Font font) {
        var orders = orders();
        TrsSkin.text(g, font, "我的网络车票", 22, 127, TEAL);
        var pending = booking.ledger.onlineOrder(os.user);
        if (pending != null) {
            TrsSkin.text(g, font, "待支付  " + pending.leg().train().number(), 190, 127, INK);
            action(g, font, "继续支付", 370, 119, 82, true);
        }
        if (orders.isEmpty() && pending == null) TrsSkin.text(g, font, "当前没有网络订单。", 22, 154, INK);
        for (int i = 0; i < ROWS && page * ROWS + i < orders.size(); i++) {
            var ticket = orders.get(page * ROWS + i);
            int y = 145 + i * 35;
            rowLine(g, y + 12);
            TrsSkin.text(g, font, ticket.date() + "    " + ticket.train() + "    " + ticket.from() + " → " + ticket.to(), 25, y, INK);
            TrsSkin.text(g, font, ticket.orderNumber() + "    " + seatLabel(ticket) + "    "
                    + (booking.ledger.findRefund(ticket.number()) == null ? "已出票" : "已退票"), 25, y + 12, TEAL);
        }
        paintPager(g, font, orders.size());
    }

    private List<Issued> orders() {
        return booking.ledger.tickets().reversed().stream().filter(ticket -> ticket.number().startsWith("W")
                && ticket.passengerName().equals(os.user)).toList();
    }

    private static String seatLabel(Issued ticket) {
        return "无座".equals(ticket.seatClass()) ? "无座"
                : ticket.seatClass() + "  " + ticket.coach() + "车 " + ticket.seat() + "号";
    }

    private static int fieldX(int index) { return 24 + index * 118; }

    private static void rowLine(GuiGraphics g, int y) { TrsSkin.hline(g, 18, y + 22, 444, BORDER); }

    private static void action(GuiGraphics g, Font font, String label, int x, int y, int w, boolean primary) {
        TrsSkin.rect(g, x, y, w, 19, primary ? ORANGE : LIGHT);
        TrsSkin.textInCentered(g, font, label, x + w / 2f, y, 19, primary ? TrsSkin.WHITE : INK);
    }

    private void paintPager(GuiGraphics g, Font font, int count) {
        if (page > 0) action(g, font, "上一页", 335, 295, 54, false);
        if ((page + 1) * ROWS < count) action(g, font, "下一页", 397, 295, 54, false);
    }

    @Override public void click(Font font, float x, float y) {
        focus = -1;
        if (hit(x, y, 302, 84, 70, 19)) {
            navigate.accept(KuaYueLocalPages.TICKETS);
            return;
        }
        if (hit(x, y, 379, 84, 79, 19)) {
            view = View.ORDERS;
            page = 0;
            notice = "";
            return;
        }
        switch (view) {
            case FORM -> clickQueryFields(font, x, y, 199);
            case RESULTS -> {
                if (!clickQueryFields(font, x, y, 134)) clickResults(x, y);
            }
            case CONFIRM -> clickConfirm(x, y);
            case PAYMENT -> clickPayment(x, y);
            case COMPLETE -> { if (hit(x, y, 22, 269, 74, 19)) navigate.accept(KuaYueLocalPages.TICKETS); }
            case ORDERS -> {
                if (hit(x, y, 370, 119, 82, 19) && (payment = booking.ledger.onlineOrder(os.user)) != null) view = View.PAYMENT;
                else clickPager(x, y, orders().size());
            }
        }
    }

    private boolean clickQueryFields(Font font, float x, float y, int inputY) {
        for (int i = 0; i < fields.size(); i++) {
            if (hit(x, y, fieldX(i), inputY, 97, 19)) {
                focus = i;
                fields.get(i).click(font, x - fieldX(i) - 4, 89);
                return true;
            }
        }
        if (hit(x, y, 391, inputY, 62, 19)) {
            submitQuery();
        } else if (hit(x, y, 125, inputY, 15, 19)) {
            String from = fields.get(0).value();
            fields.get(0).set(fields.get(1).value());
            fields.get(1).set(from);
        } else return false;
        return true;
    }

    private void clickResults(float x, float y) {
        if (query == null) return;
        if (hit(x, y, 18, 164, 444, 19)) {
            String date = quickDates().get((int) (x - 18) / 74);
            navigate.accept(new Query(query.from(), query.to(), date).address());
        } else if (hit(x, y, 403, RESULT_TOP, 55, ROWS * RESULT_HEIGHT)) {
            int index = page * ROWS + (int) (y - RESULT_TOP) / RESULT_HEIGHT;
            if (index >= results.size()) return;
            Train candidate = results.get(index);
            for (int i = 0; i < candidate.fares().size(); i++) {
                if (booking.ledger.remaining(candidate, query.date(), candidate.fares().get(i)) > 0) {
                    train = candidate;
                    seatIndex = i;
                    notice = "";
                    view = View.CONFIRM;
                    return;
                }
            }
        } else clickPager(x, y, results.size());
    }

    private void clickConfirm(float x, float y) {
        if (hit(x, y, 22, 284, 74, 19)) {
            view = View.RESULTS;
            notice = "";
        }
        else if (hit(x, y, 369, 284, 83, 19)) {
            if (booking.ledger.onlineOrder(os.user) != null) {
                notice = "请到「我的订单」处理待支付订单。";
                return;
            }
            payment = booking.ledger.holdOnline(os.user, train, query.date(), train.fares().get(seatIndex).seatClass());
            if (payment == null) notice = "该席别已无余票，请选择其他席别。";
            else {
                view = View.PAYMENT;
                notice = "";
            }
        } else {
            for (int i = 0; i < train.fares().size(); i++) {
                if (hit(x, y, 22 + i * 62, 213, 57, 19)) {
                    seatIndex = i;
                    notice = "";
                    return;
                }
            }
        }
    }

    private void clickPayment(float x, float y) {
        if (hit(x, y, 22, 274, 74, 19)) {
            boolean cancelled = booking.ledger.cancelOnline(os.user, payment);
            payment = null;
            view = View.ORDERS;
            page = 0;
            notice = cancelled ? "订单已取消，席位已释放。" : "订单已超时。";
        } else if (hit(x, y, 369, 274, 83, 19)) {
            var player = Minecraft.getInstance().player;
            UUID passengerId = player == null ? Minecraft.getInstance().getUser().getProfileId() : player.getUUID();
            issued = booking.ledger.payOnline(os.user, payment, passengerId);
            payment = null;
            view = issued == null ? View.ORDERS : View.COMPLETE;
            page = 0;
            notice = issued == null ? "订单已超时，请重新预订。" : "";
            if (issued != null) KuaYueOsSound.NOTIFY.play();
        }
    }

    private void clickPager(float x, float y, int count) {
        if (page > 0 && hit(x, y, 335, 295, 54, 19)) page--;
        else if ((page + 1) * ROWS < count && hit(x, y, 397, 295, 54, 19)) page++;
    }

    @Override public boolean key(Minecraft minecraft, int key, int modifiers, boolean enter) {
        if (view != View.FORM && view != View.RESULTS) return false;
        if (key == GLFW.GLFW_KEY_TAB) {
            focus = (focus + 1) % fields.size();
            fields.get(focus).selectAll();
        } else if (enter) submitQuery();
        else if (focus >= 0) return fields.get(focus).keyPressed(minecraft, key, modifiers);
        else return false;
        return true;
    }

    @Override public void type(char character) {
        if ((view == View.FORM || view == View.RESULTS) && focus >= 0) fields.get(focus).insert(String.valueOf(character));
    }

    private static boolean hit(float x, float y, int left, int top, int w, int h) {
        return x >= left && x < left + w && y >= top && y < top + h;
    }
}
