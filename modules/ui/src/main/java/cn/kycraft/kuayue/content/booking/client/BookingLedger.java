package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Issued;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Seat;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Train;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Client-side ticket records shared by the two preview windows. */
final class BookingLedger {
    enum EventKind {
        ISSUE("售票"), REFUND("退票"), VOID("废票"), UNDO_REFUND("退票纠错"),
        RESERVE("订座"), APPOINT("预约"), FULFILL("预约兑现"), CANCEL("取消订单"), SHIFT("交班"),
        VOUCHER("应急凭证"), MAINTENANCE("数据维护"), PLAN("票额计划"), STOCK("票卷管理");

        final String label;
        EventKind(String label) { this.label = label; }
    }

    record Event(LocalDateTime time, EventKind kind, String reference, String station, String operator,
                 String train, String category, int count, long amount, long fee) { }
    enum VoucherKind {
        ELECTRONIC("受理退票凭证", 3), PAPER_POS("车票收回凭证", 2), TRAVEL("应急乘车凭证", 1);
        final String title;
        final int copies;
        VoucherKind(String title, int copies) { this.title = title; this.copies = copies; }
    }
    record Voucher(String number, String reference, VoucherKind kind, String reason,
                   String operator, LocalDateTime time, boolean completed) {
        String status() {
            return kind == VoucherKind.TRAVEL ? "已开具" : completed ? "已办理" : "待处理";
        }
    }
    static final String ORIGIN_VISA = "始发签证";
    record Connection(Train train, String date, int tier, double prepaid, String routeLabel) { }
    record ReservedLeg(Train train, String date, String seatClass, List<Seat> seats) {
        ReservedLeg {
            seats = List.copyOf(seats);
        }

        boolean matches(String day, String number, String from, String to, String kind) {
            return date.equals(day) && train.number().equals(number) && train.from().equals(from)
                    && train.to().equals(to) && seatClass.equals(kind);
        }
    }
    record Reservation(String number, String contract, String pickup, String customer, String operator,
                       List<ReservedLeg> legs, String fareKind, int quantity, double total,
                       boolean appointment, boolean cancelled) {
        Reservation {
            legs = List.copyOf(legs);
        }

        String status() { return cancelled ? "已取消" : appointment ? "已预约" : "已订座"; }
    }
    private record LinkedTicket(String original, String relation) { }
    record Refund(Issued ticket, String reason, String quota, long fare, long fee, LocalDateTime time, int shift) {
        long net() {
            return fare - fee;
        }
    }

    private final Map<String, Issued> tickets = new LinkedHashMap<>();
    private record QuotaKey(String date, Train train, String seatClass) { }
    private final Map<QuotaKey, Integer> quotas = new LinkedHashMap<>();
    private final Map<String, Reservation> reservations = new LinkedHashMap<>();
    private int reservationSequence = 100060900;
    private final Map<String, Refund> refunds = new LinkedHashMap<>();
    private final Map<String, Connection> connections = new LinkedHashMap<>();
    private final Map<String, LinkedTicket> links = new LinkedHashMap<>();
    private final java.util.Set<String> orderNumbers = new java.util.HashSet<>();
    final List<Issued> issuedThisShift = new ArrayList<>();
    final java.util.Set<String> nonCashTickets = new java.util.HashSet<>();
    private final java.util.Set<String> cardTickets = new java.util.HashSet<>();
    private final List<Voucher> vouchers = new ArrayList<>();
    String nextTicketNo = "A043161";
    private int shift;
    private final List<Event> events = new ArrayList<>();

    String nextOrderNumber() {
        String number;
        do {
            number = Long.toString(java.util.concurrent.ThreadLocalRandom.current()
                    .nextLong(10_000_000_000_000L, 100_000_000_000_000L));
        } while (!orderNumbers.add(number));
        return number;
    }

    void issue(Issued ticket) {
        issue(ticket, "", ticket.from());
    }

    void issue(Issued ticket, String operator, String station) {
        tickets.put(ticket.number(), ticket);
        issuedThisShift.add(ticket);
        ticketEvent(EventKind.ISSUE, ticket, operator, station, 0);
    }

    private static final long HOLD_NANOS = 900_000_000_000L;
    private final LongSupplier nanoTime;
    private final Supplier<LocalDateTime> railwayNow;

    BookingLedger() {
        this(System::nanoTime, RailwayClock::now);
    }

    BookingLedger(LongSupplier nanoTime) {
        this(nanoTime, RailwayClock::now);
    }

    BookingLedger(LongSupplier nanoTime, Supplier<LocalDateTime> railwayNow) {
        this.nanoTime = nanoTime;
        this.railwayNow = railwayNow;
    }

    long remainingSeconds(OnlineOrder order) {
        return Math.max(0, Math.ceilDiv(order.expiresAtNanos() - nanoTime.getAsLong(), 1_000_000_000L));
    }

    record OnlineOrder(String number, ReservedLeg leg, long expiresAtNanos) {
        Seat seat() { return leg.seats().getFirst(); }
    }

    private final Map<String, OnlineOrder> onlineOrders = new LinkedHashMap<>();

    OnlineOrder onlineOrder(String user) {
        var order = onlineOrders.get(user);
        if (order != null && (remainingSeconds(order) == 0
                || !order.leg().train().canSell(order.leg().date(), railwayNow.get()))) {
            onlineOrders.remove(user);
            return null;
        }
        return order;
    }

    OnlineOrder holdOnline(String user, Train train, String date, String seatClass) {
        if (onlineOrder(user) != null) throw new IllegalArgumentException("请先处理已有待支付订单。");
        if (!train.canSell(date, railwayNow.get())) return null;
        var seats = availableSeats(train, date, seatClass, 1);
        if (seats.isEmpty()) return null;
        var order = new OnlineOrder(nextOrderNumber(), new ReservedLeg(train, date, seatClass, seats),
                nanoTime.getAsLong() + HOLD_NANOS);
        onlineOrders.put(user, order);
        return order;
    }

    boolean cancelOnline(String user, OnlineOrder expected) {
        return onlineOrder(user) != null && onlineOrders.remove(user, expected);
    }

    Issued payOnline(String user, OnlineOrder expected, java.util.UUID passengerId) {
        if (!cancelOnline(user, expected)) return null;
        var leg = expected.leg();
        var train = leg.train();
        if (!train.canSell(leg.date(), railwayNow.get())) return null;
        var seat = expected.seat();
        var ticket = new Issued("W" + expected.number(), leg.date(), train.number(), train.from(), train.to(),
                train.depart(), seat.coach(), seat.number(), seat.seatClass(), seat.price(), "普通票", "全",
                "网络已出票", expected.number(), passengerId, user);
        tickets.put(ticket.number(), ticket);
        ticketEvent(EventKind.ISSUE, ticket, user, "网络售票", 0);
        return ticket;
    }

    String nextReservationNumber() {
        return "F" + reservationSequence;
    }

    Reservation reserve(String contract, String pickup, String customer, String operator,
                        List<ReservedLeg> legs, String fareKind, int quantity, double total, boolean appointment) {
        LocalDateTime now = railwayNow.get();
        if (legs.stream().anyMatch(leg -> !leg.train().canSell(leg.date(), now))) return null;
        var reservation = new Reservation(nextReservationNumber(), contract, pickup, customer, operator, legs,
                fareKind, quantity, total, appointment, false);
        reservations.put(reservation.number(), reservation);
        reservationSequence++;
        reservationEvent(appointment ? EventKind.APPOINT : EventKind.RESERVE, reservation);
        return reservation;
    }

    List<Reservation> reservations() {
        return List.copyOf(reservations.values());
    }

    List<Issued> tickets() { return List.copyOf(tickets.values()); }
    List<Voucher> vouchers() { return List.copyOf(vouchers); }

    void recordCardPayment(String ticket) {
        nonCashTickets.add(ticket);
        cardTickets.add(ticket);
    }

    boolean paidByCard(String ticket) { return cardTickets.contains(ticket); }

    boolean pendingRefund(String ticketOrOrder) {
        return vouchers.stream().anyMatch(item -> !item.completed() && item.kind() != VoucherKind.TRAVEL
                && item.reference().equals(ticketOrOrder));
    }

    Voucher registerVoucher(String reference, VoucherKind kind, String reason, String operator) {
        if (reference.isBlank() || reason.isBlank()) throw new IllegalArgumentException("请填写原票号或订单号及原因。");
        var known = find(reference);
        if (kind == VoucherKind.PAPER_POS && (known == null || !paidByCard(reference))) {
            throw new IllegalArgumentException("收回凭证须使用本机记录中的银行卡纸票号。");
        }
        if (kind != VoucherKind.TRAVEL && (pendingRefund(reference) || findRefund(reference) != null
                || known != null && pendingRefund(known.orderNumber())
                || tickets.values().stream().anyMatch(ticket -> ticket.orderNumber().equals(reference)
                && pendingRefund(ticket.number())))) {
            throw new IllegalArgumentException("该原票已退或已有待处理凭证。");
        }
        var voucher = new Voucher("YJ%06d".formatted(vouchers.size() + 1), reference, kind, reason, operator,
                RailwayClock.now(), false);
        vouchers.add(voucher);
        events.add(new Event(voucher.time(), EventKind.VOUCHER, voucher.number(), "郑州", operator,
                known == null ? "" : known.train(), kind.title, 1, 0, 0));
        return voucher;
    }

    Refund completeVoucher(Voucher voucher, String ticketNumber, long fee, String operator) {
        int index = vouchers.indexOf(voucher);
        var ticket = find(ticketNumber);
        if (index < 0 || voucher.completed() || voucher.kind() == VoucherKind.TRAVEL || ticket == null
                || !(voucher.reference().equals(ticketNumber) || voucher.reference().equals(ticket.orderNumber()))
                || fee < 0 || fee > Math.round(ticket.price() * 100)) return null;
        vouchers.set(index, new Voucher(voucher.number(), voucher.reference(), voucher.kind(), voucher.reason(),
                voucher.operator(), voucher.time(), true));
        var result = refund(ticket, "应急补退：" + voucher.reason(), "公用", fee, operator, "郑州");
        if (result == null) vouchers.set(index, voucher);
        return result;
    }

    void setQuota(Train train, String date, TicketOfficeModel.Fare fare, int quantity) {
        if (quantity < 0 || quantity > fare.remaining()) throw new IllegalArgumentException("票额超过基础席位数。");
        if (quantity < occupiedCount(train, date, fare)) throw new IllegalArgumentException("票额不能低于已售和已订席位数。");
        quotas.put(new QuotaKey(date, train, fare.seatClass()), quantity);
    }

    void clearQuota(Train train, String date, TicketOfficeModel.Fare fare) {
        quotas.remove(new QuotaKey(date, train, fare.seatClass()));
    }

    Integer quotaOverride(Train train, String date, TicketOfficeModel.Fare fare) {
        return quotas.get(new QuotaKey(date, train, fare.seatClass()));
    }

    int quota(Train train, String date, TicketOfficeModel.Fare fare) {
        return quotas.getOrDefault(new QuotaKey(date, train, fare.seatClass()), fare.remaining());
    }

    String occupiedStatus(Train train, String date, Seat seat) {
        boolean held = heldLegs(train.number(), date, train.from(), train.to(), seat.seatClass())
                .flatMap(leg -> leg.seats().stream()).anyMatch(seat::equals);
        if (held) return "已订";
        if (seatTaken(date, train.number(), train.from(), train.to(),
                seat.coach(), seat.number(), seat.seatClass())) return "已售";
        return "限售";
    }

    void cancelReservation(Reservation order) {
        if (!order.cancelled() && reservations.replace(order.number(), order, new Reservation(order.number(), order.contract(), order.pickup(),
                order.customer(), order.operator(), order.legs(), order.fareKind(), order.quantity(), order.total(),
                order.appointment(), true))) reservationEvent(EventKind.CANCEL, order);
    }

    boolean fulfillReservation(Reservation order, List<ReservedLeg> legs) {
        if (!order.appointment() || order.cancelled()) return false;
        LocalDateTime now = railwayNow.get();
        if (legs.stream().anyMatch(leg -> !leg.train().canSell(leg.date(), now))) return false;
        boolean applied = reservations.replace(order.number(), order, new Reservation(order.number(), order.contract(),
                order.pickup(), order.customer(), order.operator(), legs, order.fareKind(), order.quantity(),
                order.total(), false, false));
        if (applied) reservationEvent(EventKind.FULFILL, order);
        return applied;
    }

    void link(String number, Connection connection, String original, String relation) {
        if (connection != null) connections.put(number, connection);
        if (!original.isEmpty()) links.put(number, new LinkedTicket(original, relation));
    }

    Connection connection(String number) {
        return connections.get(number);
    }

    Connection priorConnection(String number) {
        LinkedTicket link = links.get(number);
        return link == null ? null : connections.get(link.original());
    }

    boolean hasLinkedTicket(String original, String relation) {
        return links.entrySet().stream().anyMatch(entry -> tickets.containsKey(entry.getKey())
                && entry.getValue().original().equals(original)
                && (relation.isEmpty() || entry.getValue().relation().equals(relation)));
    }

    boolean canRelease(Issued ticket) {
        if (hasLinkedTicket(ticket.number(), "")) return false;
        LinkedTicket link = links.get(ticket.number());
        if (link == null || !link.relation().equals(ORIGIN_VISA)) return true;
        Issued original = tickets.get(link.original());
        return original != null && !seatTaken(original.date(), original.train(), original.from(), original.to(),
                original.coach(), original.seat(), original.seatClass());
    }

    Issued find(String number) {
        return tickets.get(number);
    }

    Refund findRefund(String number) {
        return refunds.get(number);
    }

    List<Refund> refunds() {
        return List.copyOf(refunds.values());
    }

    void voidTicket(String number) {
        voidTicket(number, "", "郑州");
    }

    void voidTicket(String number, String operator, String station) {
        Issued ticket = tickets.remove(number);
        issuedThisShift.remove(ticket);
        nonCashTickets.remove(number);
        cardTickets.remove(number);
        connections.remove(number);
        links.remove(number);
        if (ticket != null) ticketEvent(EventKind.VOID, ticket, operator, station, 0);
    }

    Refund refund(Issued ticket, String reason, String quota, long fee) {
        return refund(ticket, reason, quota, fee, "", "郑州");
    }

    Refund refund(Issued ticket, String reason, String quota, long fee, String operator, String station) {
        if (pendingRefund(ticket.number()) || pendingRefund(ticket.orderNumber())) return null;
        if (!canRelease(ticket)) return null;
        if (!tickets.remove(ticket.number(), ticket)) return null;
        int ticketShift = issuedThisShift.remove(ticket) ? shift : -1;
        Refund refund = new Refund(ticket, reason, quota, Math.round(ticket.price() * 100), fee,
                RailwayClock.now(), ticketShift);
        refunds.put(ticket.number(), refund);
        ticketEvent(EventKind.REFUND, ticket, operator, station, fee);
        return refund;
    }

    boolean undo(Refund refund) {
        return undo(refund, "", "郑州");
    }

    boolean undo(Refund refund, String operator, String station) {
        Issued ticket = refund.ticket();
        LinkedTicket link = links.get(ticket.number());
        if (link != null && (!tickets.containsKey(link.original()) || hasLinkedTicket(link.original(), link.relation()))) {
            return false;
        }
        if (!ticket.seat().equals("-") && seatTaken(ticket.date(), ticket.train(), ticket.from(), ticket.to(),
                ticket.coach(), ticket.seat(), ticket.seatClass())) return false;
        if (!refunds.remove(ticket.number(), refund)) return false;
        tickets.put(ticket.number(), ticket);
        if (refund.shift() == shift) {
            issuedThisShift.add(ticket);
            issuedThisShift.sort(java.util.Comparator.comparingInt((Issued issued) -> issued.number().length())
                    .thenComparing(Issued::number));
        }
        ticketEvent(EventKind.UNDO_REFUND, ticket, operator, station, refund.fee());
        return true;
    }

    List<Event> events() { return List.copyOf(events); }

    void recordAdministration(EventKind kind, String reference, String operator, String train, String action, int count) {
        events.add(new Event(RailwayClock.now(), kind, reference, "郑州", operator, train, action, count, 0, 0));
    }

    private void ticketEvent(EventKind kind, Issued ticket, String operator, String station, long fee) {
        events.add(new Event(RailwayClock.now(), kind, ticket.number(), station, operator, ticket.train(),
                (ticket.state().startsWith("应急") ? "应急 " : "") + ticket.kind(), 1, Math.round(ticket.price() * 100), fee));
    }

    private void reservationEvent(EventKind kind, Reservation order) {
        events.add(new Event(RailwayClock.now(), kind, order.number(), "郑州", order.operator(),
                order.legs().getFirst().train().number(), order.fareKind(), order.quantity(), Math.round(order.total() * 100), 0));
    }

    List<Seat> availableSeats(Train train, String date, String seatClass, int limit) {
        var fare = train.fares().stream().filter(candidate -> candidate.seatClass().equals(seatClass))
                .findFirst().orElse(null);
        if (fare == null) return List.of();
        return TicketOfficeModel.seats(train, seatClass, Integer.MAX_VALUE).stream()
                .filter(seat -> !seatTaken(date, train.number(), train.from(), train.to(),
                        seat.coach(), seat.number(), seat.seatClass()))
                .limit(Math.min(limit, remaining(train, date, fare))).toList();
    }

    int remaining(Train train, String date, TicketOfficeModel.Fare fare) {
        return Math.max(0, quota(train, date, fare) - occupiedCount(train, date, fare));
    }

    private int occupiedCount(Train train, String date, TicketOfficeModel.Fare fare) {
        long sold = tickets.values().stream().filter(ticket -> matchesRoute(ticket, date, train.number(), train.from(), train.to())
                && !hasLinkedTicket(ticket.number(), ORIGIN_VISA)
                && ticket.seatClass().equals(fare.seatClass())).count();
        long held = heldLegs(train.number(), date, train.from(), train.to(), fare.seatClass())
                .mapToLong(leg -> leg.seats().size()).sum();
        return (int) (sold + held);
    }

    private boolean matchesRoute(Issued ticket, String date, String train, String from, String to) {
        return ticket.date().equals(date) && ticket.train().equals(train)
                && ticket.from().equals(from) && ticket.to().equals(to);
    }

    private boolean seatTaken(String date, String train, String from, String to, String coach,
                              String seat, String seatClass) {
        return tickets.values().stream().anyMatch(ticket -> matchesRoute(ticket, date, train, from, to)
                && !hasLinkedTicket(ticket.number(), ORIGIN_VISA)
                && ticket.coach().equals(coach) && ticket.seat().equals(seat) && ticket.seatClass().equals(seatClass))
                || heldLegs(train, date, from, to, seatClass).flatMap(leg -> leg.seats().stream())
                .anyMatch(held -> held.coach().equals(coach) && held.number().equals(seat));
    }

    private java.util.stream.Stream<ReservedLeg> heldLegs(String train, String date, String from,
                                                         String to, String seatClass) {
        long now = nanoTime.getAsLong();
        var reserved = reservations.values().stream().filter(order -> !order.cancelled() && !order.appointment())
                .flatMap(order -> order.legs().stream());
        LocalDateTime railwayTime = railwayNow.get();
        var online = onlineOrders.values().stream().filter(order -> order.expiresAtNanos() - now > 0)
                .filter(order -> order.leg().train().canSell(order.leg().date(), railwayTime)).map(OnlineOrder::leg);
        return java.util.stream.Stream.concat(reserved, online)
                .filter(leg -> leg.matches(date, train, from, to, seatClass));
    }

    void nextShift() {
        nextShift("", "郑州");
    }

    void nextShift(String operator, String station) {
        events.add(new Event(RailwayClock.now(), EventKind.SHIFT, Integer.toString(shift + 1), station, operator,
                "", "", issuedThisShift.size(), issuedThisShift.stream().mapToLong(ticket -> Math.round(ticket.price() * 100)).sum(), 0));
        shift++;
        issuedThisShift.clear();
        nonCashTickets.clear();
    }
}
