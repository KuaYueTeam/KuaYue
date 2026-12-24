package cn.kycraft.kuayue.content.booking.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TicketTimeTest {
    @Test
    void arrivalUsesTheTravelDateRatherThanTodaysClock() {
        var overnight = TicketOfficeModel.byNumber("K180");
        assertEquals("12/31 21:47", overnight.departureOn("20261231"));
        assertEquals("01/01 06:40", overnight.arrivalOn("20261231"));
        assertEquals("02/29 06:40", overnight.arrivalOn("20280228"));
        assertEquals("--/-- 06:40", overnight.arrivalOn("20260229"));
        assertEquals("--/-- 21:47", overnight.departureOn("202"));
        var day = TicketOfficeModel.byNumber("T58");
        assertEquals("12/31 13:12", day.arrivalOn("20261231"));
    }
}
