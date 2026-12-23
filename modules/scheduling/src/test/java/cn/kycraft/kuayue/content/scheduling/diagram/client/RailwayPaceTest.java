package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RailwayPaceTest {
    @Test
    void fixedScaleContinuesAcrossMidnight() {
        assertEquals("1200", RailwayPace.seconds(86400));
        assertEquals("2450", RailwayPace.seconds(2 * 86400 + 3600));
        assertEquals("-0.83", RailwayPace.seconds(-60));
        assertEquals("还需 50 现实秒", RailwayPace.relative(3600));
        assertEquals("已过 0.83 现实秒", RailwayPace.relative(-60));
        assertEquals("现在", RailwayPace.relative(0));
    }

    @Test
    void minuteScaleUsesElapsedTimeEvenAcrossHours() {
        assertEquals("00:00", RailwayPace.elapsed(0));
        assertEquals("00:50", RailwayPace.elapsed(3600));
        assertEquals("-01:20", RailwayPace.elapsed(-80 * 72));
        assertEquals("20:00", RailwayPace.elapsed(86400));
        assertEquals("60:00", RailwayPace.elapsed(3 * 86400));
        assertEquals("620:00", RailwayPace.elapsed(31 * 86400));
    }
}
