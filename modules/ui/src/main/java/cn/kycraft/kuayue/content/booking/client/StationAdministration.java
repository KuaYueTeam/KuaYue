package cn.kycraft.kuayue.content.booking.client;

import cn.kycraft.kuayue.time.RailwayClock;

import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Fare;
import cn.kycraft.kuayue.content.booking.client.TicketOfficeModel.Train;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Local plans, ticket stock and shift settlement records for the station workstation. */
final class StationAdministration {
    record Plan(String number, String date, Train train, Fare fare, int quota, String usage,
                String operator, PlanStatus status, Integer previousQuota) { }
    enum PlanStatus {
        DRAFT("草稿"), ACTIVE("已执行"), WITHDRAWN("已撤回");
        final String label;
        PlanStatus(String label) { this.label = label; }
    }
    record Roll(String first, String last, String window, String operator, int consumed, boolean returned) {
        int capacity() { return serial(last) - serial(first) + 1; }
        int remaining() { return capacity() - consumed; }
        String next() { return first.substring(0, 1) + String.format(Locale.ROOT, "%06d", serial(first) + consumed); }
        String state() { return returned ? "已收回" : remaining() == 0 ? "已用完" : "在用"; }
    }
    record Settlement(LocalDateTime time, String operator, String window, String shift,
                      String firstTicket, String lastTicket, int tickets,
                      long expected, long cash, long nonCash, long received, boolean emergency) {
        long difference() { return received - expected; }
    }
    record Remittance(String number, Settlement settlement, LocalDateTime time, String clerk, long amount, String note) { }

    private final BookingLedger ledger;
    private final List<Plan> plans = new ArrayList<>();
    private final List<Roll> rolls = new ArrayList<>();
    private final List<Settlement> settlements = new ArrayList<>();
    private final List<Remittance> remittances = new ArrayList<>();
    private int sequence = 1;

    StationAdministration(BookingLedger ledger) { this.ledger = ledger; }

    List<Plan> plans() { return List.copyOf(plans); }
    List<Roll> rolls() { return List.copyOf(rolls); }
    List<Settlement> settlements() { return List.copyOf(settlements); }
    List<Remittance> remittances() { return List.copyOf(remittances); }

    void savePlan(Plan previous, String date, Train train, Fare fare, int quota, String usage, String operator) {
        if (WorkstationData.parseDate(date).isBefore(RailwayClock.date())) throw new IllegalArgumentException("不能修改已经过去的发车日期。");
        if (quota < 0 || quota > fare.remaining() || usage.isBlank()) throw new IllegalArgumentException("用途或计划票额无效。");
        if (previous == null) {
            plans.add(new Plan("P%06d".formatted(sequence++), date, train, fare, quota, usage, operator, PlanStatus.DRAFT, null));
        } else {
            int index = plans.indexOf(previous);
            if (index < 0 || previous.status() != PlanStatus.DRAFT) throw new IllegalArgumentException("只能修改草稿计划。");
            plans.set(index, new Plan(previous.number(), date, train, fare, quota, usage, operator, PlanStatus.DRAFT, null));
        }
    }

    void apply(Plan plan) {
        int index = plans.indexOf(plan);
        if (index < 0 || plan.status() != PlanStatus.DRAFT) throw new IllegalArgumentException("请选择草稿计划。");
        if (WorkstationData.parseDate(plan.date()).isBefore(RailwayClock.date())) throw new IllegalArgumentException("计划发车日期已过。");
        if (plans.stream().anyMatch(other -> other.status() == PlanStatus.ACTIVE && other.date().equals(plan.date())
                && other.train().equals(plan.train()) && other.fare().equals(plan.fare()))) {
            throw new IllegalArgumentException("该区间席别已有生效计划。");
        }
        var previous = ledger.quotaOverride(plan.train(), plan.date(), plan.fare());
        ledger.setQuota(plan.train(), plan.date(), plan.fare(), plan.quota());
        plans.set(index, changeStatus(plan, PlanStatus.ACTIVE, previous));
        ledger.recordAdministration(BookingLedger.EventKind.PLAN, plan.number(), plan.operator(), plan.train().number(),
                "执行", plan.quota());
    }

    void withdraw(Plan plan) {
        int index = plans.indexOf(plan);
        if (index < 0 || plan.status() == PlanStatus.WITHDRAWN) throw new IllegalArgumentException("计划已撤回或不存在。");
        if (plan.status() == PlanStatus.ACTIVE) {
            if (!java.util.Objects.equals(ledger.quotaOverride(plan.train(), plan.date(), plan.fare()), plan.quota())) {
                throw new IllegalArgumentException("票额已另行变更，请先核对后再撤回。");
            }
            if (plan.previousQuota() == null) ledger.clearQuota(plan.train(), plan.date(), plan.fare());
            else ledger.setQuota(plan.train(), plan.date(), plan.fare(), plan.previousQuota());
        }
        plans.set(index, changeStatus(plan, PlanStatus.WITHDRAWN, null));
        ledger.recordAdministration(BookingLedger.EventKind.PLAN, plan.number(), plan.operator(), plan.train().number(),
                "撤回", plan.quota());
    }

    private static Plan changeStatus(Plan plan, PlanStatus status, Integer previous) {
        return new Plan(plan.number(), plan.date(), plan.train(), plan.fare(), plan.quota(), plan.usage(),
                plan.operator(), status, previous);
    }

    void distribute(String first, String last, String window, String operator) {
        first = first.toUpperCase(Locale.ROOT);
        last = last.toUpperCase(Locale.ROOT);
        if (!first.matches("[A-HJ-NP-Z][0-9]{6}") || !last.matches("[A-HJ-NP-Z][0-9]{6}")
                || first.charAt(0) != last.charAt(0) || serial(first) < 1 || serial(last) > 100000
                || serial(first) > serial(last) || !window.equals("101")) {
            throw new IllegalArgumentException("本机仅有101号窗口，请输入同字头且有效的起止票号。");
        }
        var roll = new Roll(first, last, window, operator, 0, false);
        if (rolls.stream().anyMatch(existing -> overlaps(existing.first(), existing.last(), roll.first(), roll.last()))
                || ledger.events().stream().anyMatch(event -> event.kind() == BookingLedger.EventKind.ISSUE
                && overlaps(event.reference(), event.reference(), roll.first(), roll.last()))) {
            throw new IllegalArgumentException("票卷与已发放或已出票号重叠。");
        }
        boolean available = activeRoll() != null;
        rolls.add(roll);
        if (!available) ledger.nextTicketNo = roll.first();
        ledger.recordAdministration(BookingLedger.EventKind.STOCK, roll.first(), operator, "", "发放", roll.capacity());
    }

    void collect(Roll roll) {
        int index = rolls.indexOf(roll);
        if (index < 0 || roll.returned()) throw new IllegalArgumentException("票卷已收回或不存在。");
        boolean active = roll.equals(activeRoll());
        rolls.set(index, new Roll(roll.first(), roll.last(), roll.window(), roll.operator(), roll.consumed(), true));
        if (active && activeRoll() != null) ledger.nextTicketNo = activeRoll().next();
        ledger.recordAdministration(BookingLedger.EventKind.STOCK, roll.first(), roll.operator(), "", "收回", roll.remaining());
    }

    boolean canPrint(int count) {
        return rolls.isEmpty() || rolls.stream().filter(roll -> !roll.returned()).mapToInt(Roll::remaining).sum() >= count;
    }

    void printed(String ticketNumber) {
        Roll roll = activeRoll();
        if (roll == null) return;
        int index = rolls.indexOf(roll);
        if (!roll.next().equals(ticketNumber)) throw new IllegalStateException("票卷票号与出票号不一致。");
        rolls.set(index, new Roll(roll.first(), roll.last(), roll.window(), roll.operator(), roll.consumed() + 1, false));
        if (activeRoll() != null) ledger.nextTicketNo = activeRoll().next();
    }

    private Roll activeRoll() {
        return rolls.stream().filter(roll -> !roll.returned() && roll.remaining() > 0).findFirst().orElse(null);
    }

    private static int serial(String number) { return Integer.parseInt(number.substring(1)); }

    private static boolean overlaps(String first, String last, String otherFirst, String otherLast) {
        return first.matches("[A-Z][0-9]{6}") && first.charAt(0) == otherFirst.charAt(0)
                && serial(first) <= serial(otherLast) && serial(otherFirst) <= serial(last);
    }

    void settle(String operator, String shift, int tickets, long expected, long cash, long nonCash,
                long received, boolean emergency) {
        var issued = ledger.issuedThisShift;
        settlements.add(new Settlement(RailwayClock.now(), operator, "101", shift,
                issued.isEmpty() ? "" : issued.getFirst().number(), issued.isEmpty() ? "" : issued.getLast().number(),
                tickets, expected, cash, nonCash, received, emergency));
    }

    void postRemittance(Settlement settlement, String clerk, long amount, String note) {
        if (!settlements.contains(settlement) || amount < 0) throw new IllegalArgumentException("结账记录或解款金额无效。");
        if (remittances.stream().anyMatch(record -> record.settlement().equals(settlement))) {
            throw new IllegalArgumentException("该班次已登记解款。");
        }
        if (amount != settlement.cash() && note.isBlank()) throw new IllegalArgumentException("解款与现金数不同，请录入差额说明。");
        remittances.add(new Remittance("JK%06d".formatted(remittances.size() + 1), settlement,
                RailwayClock.now(), clerk, amount, note));
    }
}
