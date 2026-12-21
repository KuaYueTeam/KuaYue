package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class WorkTimesTest {
    @Test
    void clockAndElapsedEditsUseDifferentUnits() {
        var w = new WorkTimes(0, 0);
        w.start.enter();
        w.start.paste("23:55:00");
        w.changed(w.start);
        w.end.enter();
        w.end.paste("02:00:00");
        w.changed(w.end);
        assertEquals(7500, w.duration.seconds());
        w.duration.enter();
        w.duration.paste("01:00");
        w.changed(w.duration);
        assertEquals(4020, w.end.seconds());
        w.start.paste("05:00:00");
        w.changed(w.start);
        assertEquals(6 * 3600 + 720, w.end.seconds());
    }
}
