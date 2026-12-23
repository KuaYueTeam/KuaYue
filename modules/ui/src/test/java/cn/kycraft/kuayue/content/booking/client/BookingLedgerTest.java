package cn.kycraft.kuayue.content.booking.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

class BookingLedgerTest {
    @Test
    void lastSeatExpiresAfter900ElapsedSeconds() {
        var time = new AtomicLong(Long.MAX_VALUE - 100);
        var ledger = new BookingLedger(time::get);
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
}
