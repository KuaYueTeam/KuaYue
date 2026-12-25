package cn.kycraft.kuayue.content.booking.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

class BookingLedgerTest {
    @Test
    void lastSeatExpiresAfter900ElapsedSeconds() {
        var time = new AtomicLong(Long.MAX_VALUE - 100);
        var ledger = new BookingLedger(time::get, () -> LocalDateTime.of(2026, 12, 31, 12, 0));
        var seat = new TicketOfficeModel.Fare("软座", 10, 1);
        var train = new TicketOfficeModel.Train("K711", "甲", "乙", "23:30", "00:30", "1:00", List.of(seat));
        var date = "2026-12-31";
        var order = ledger.holdOnline("A", train, date, "软座");
        assertEquals(900, ledger.remainingSeconds(order));
        time.addAndGet(899_999_999_999L);
        assertEquals(1, ledger.remainingSeconds(order));
        assertNull(ledger.holdOnline("B", train, date, "软座"));
        assertEquals(1, ledger.remaining(train, "2027-01-01", seat));
        time.incrementAndGet();
        assertEquals(0, ledger.remainingSeconds(order));
        assertEquals(1, ledger.remaining(train, date, seat));
        assertNull(ledger.payOnline("A", order, UUID.randomUUID()));
        var next = ledger.holdOnline("B", train, date, "软座");
        assertNotNull(ledger.payOnline("B", next, UUID.randomUUID()));
        assertEquals(0, ledger.remaining(train, date, seat));
    }

    @Test
    void salesCloseAtPassengerBoardingDepartureNotOriginDay() {
        var train = new TicketOfficeModel.Train("K711", "B", "C", "00:05", "01:20", "1:15", List.of());
        var before = LocalDateTime.of(2026, 12, 22, 0, 4, 59);
        assertTrue(train.canSell("20261222", before));
        assertTrue(train.canSell("2026-12-22", before));
        assertFalse(train.canSell("20261221", before));
        assertFalse(train.canSell("20261220", before));
        assertFalse(train.canSell("20261222", before.plusSeconds(1)));
        assertFalse(train.canSell("20261222", before.plusMinutes(1)));
        assertTrue(train.canSell("20261223", before));
        assertFalse(train.canSell("20260230", before));
        assertFalse(train.canSell(null, before));
    }

    @Test
    void datePickerStartsTodayAndRollsOverAtNewYear() {
        var dates = TicketOfficeModel.sellingDays(LocalDate.of(2026, 12, 31));
        assertEquals(16, dates.size());
        assertEquals("20261231", dates.getFirst());
        assertEquals("20270101", dates.get(1));
        assertEquals("20270115", dates.getLast());
        assertEquals("20270101", TicketOfficeModel.sellingDays(LocalDate.of(2027, 1, 1)).getFirst());
    }

    @Test
    void pendingOnlineOrderStopsBeingPayableAtDepartureEvenWithRealTimeRemaining() {
        var now = new AtomicReference<>(LocalDateTime.of(2026, 12, 22, 0, 4, 59));
        var nanos = new AtomicLong(10);
        var ledger = new BookingLedger(nanos::get, now::get);
        var fare = new TicketOfficeModel.Fare("硬座", 10, 1);
        var train = new TicketOfficeModel.Train("K711", "B", "C", "00:05", "01:20", "1:15", List.of(fare));
        assertNull(ledger.holdOnline("A", train, "20261221", "硬座"));
        var order = ledger.holdOnline("A", train, "20261222", "硬座");
        assertNotNull(order);
        assertEquals(900, ledger.remainingSeconds(order));
        assertEquals(0, ledger.remaining(train, "20261222", fare));
        now.set(now.get().plusSeconds(1));
        assertNull(ledger.payOnline("A", order, UUID.randomUUID()));
        assertNull(ledger.onlineOrder("A"));
        assertTrue(ledger.tickets().isEmpty());
        assertEquals(1, ledger.remaining(train, "20261222", fare));
        assertNull(ledger.holdOnline("B", train, "20261222", "硬座"));
        assertNotNull(ledger.holdOnline("B", train, "20261223", "硬座"));
    }

    @Test
    void reservationsRejectPastAndRecheckAtFulfillment() {
        var now = new AtomicReference<>(LocalDateTime.of(2026, 12, 22, 0, 4, 59));
        var ledger = new BookingLedger(() -> 0L, now::get);
        var fare = new TicketOfficeModel.Fare("硬座", 10, 1);
        var train = new TicketOfficeModel.Train("K711", "B", "C", "00:05", "01:20", "1:15", List.of(fare));
        var past = new BookingLedger.ReservedLeg(train, "20261220", "硬座", List.of());
        var today = new BookingLedger.ReservedLeg(train, "20261222", "硬座", List.of());
        assertNull(ledger.reserve("9000", "AA", "A", "101", List.of(past), "全", 1, 10, true));
        var reservation = ledger.reserve("9000", "AA", "A", "101", List.of(today), "全", 1, 10, true);
        assertNotNull(reservation);
        now.set(now.get().plusSeconds(1));
        assertFalse(ledger.fulfillReservation(reservation, List.of(today)));
        assertNull(ledger.reserve("9000", "AA", "A", "101", List.of(today), "全", 1, 10, false));
        assertTrue(ledger.reservations().getFirst().appointment());
        assertEquals(1, ledger.reservations().size());
    }
}
