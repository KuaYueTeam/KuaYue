package cn.kycraft.kuayue.content.scheduling;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.dispatch.InterlockingDispatch.*;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import org.junit.jupiter.api.Test;

import java.util.*;

class SchedulingSystemTest {
    private static Station station(String name, String drawing, Status status, int lit) {
        var exit = new Outlet("entry", "X", 2, "地狱站");
        var s =
                new Signal(
                        "exit",
                        "S3",
                        SignalKind.EXIT,
                        status,
                        List.of("U"),
                        List.of(exit),
                        Optional.of(exit),
                        2,
                        lit);
        return new Station(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), name, drawing, List.of(s));
    }

    @Test
    void readsTheFeedbackRatherThanTheRequestedLamp() {
        var station = station("清河 站", "清河", Status.PENDING, 0);
        var row = DispatchReadout.describe(List.of(station), "清河 站 S3").getFirst();
        assertTrue(row.contains("等待表示"));
        assertTrue(row.contains("→ X · 地狱站"));
        assertEquals("X", station.signals().getFirst().selected().orElseThrow().number());
        assertTrue(row.contains("进路表示 灭"));
        assertFalse(row.contains("中白"));
        var live = station("清河", "清河", Status.OPEN, 2);
        assertTrue(DispatchReadout.describe(List.of(live), "清河 s3").getFirst().contains("中白"));
    }

    @Test
    void repeatedNamesAreAddressableByPrintAndSheet() {
        var a = station("清河", "甲", Status.OPEN, 2);
        var b = station("清河", "乙", Status.PENDING, 0);
        var stations = List.of(a, b);
        var entries = DispatchReadout.describe(stations, "清河 S3");
        assertEquals(2, entries.size());
        var key = b.installation() + "/" + b.sheet();
        assertTrue(entries.getLast().contains(key));
        assertTrue(DispatchReadout.describe(stations, key + " S3").getFirst().contains("等待表示"));
        assertTrue(DispatchReadout.describe(stations, "甲 X2").getFirst().contains("未找到信号机"));
    }
}
