package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;

import org.junit.jupiter.api.Test;

class DrawingLabelsTest {
    @Test
    void saturatedGroupsNeverCoverTrackAnotherLabelOrDevice() {
        var mask = new DrawingLabels();
        mask.start(128, 108);
        mask.rail(-20, 54, 160, 54);
        mask.reserve(53, 30, 74, 76);
        var placed = new ArrayList<DrawingLabels.Slot>();
        for (int i = 0; i < 100; i++) {
            var s = mask.place(60, 54, 21, 14, 6, 7);
            if (s == null) break;
            assertTrue(s.top() + 14 <= 53 || s.top() >= 56);
            assertTrue(s.top() + 14 <= 30 || s.top() >= 76 || s.left() >= 74 || s.left() + 21 <= 53);
            assertTrue(s.left() >= 2 && s.left() + 21 <= 126 && s.top() >= 2 && s.top() + 14 <= 106);
            for (var prior : placed)
                assertTrue(Math.abs(prior.top() - s.top()) >= 15 || Math.abs(prior.left() - s.left()) >= 23);
            placed.add(s);
        }
        assertTrue(placed.size() >= 4);
        assertNull(mask.place(60, 54, 21, 14, 6, 7));
        mask.start(128, 108);
        assertNotNull(mask.place(60, 54, 21, 14, 6, 7));
    }

    @Test
    void clippedOrNarrowViewDoesNotInventAHit() {
        var mask = new DrawingLabels();
        mask.start(40, 50);
        mask.rail(-5, 60, 44, -20);
        assertNull(mask.place(-10, 22, 10, 12, 2, 2));
        assertNull(mask.place(20, 22, 37, 12, 2, 2));
        mask.start(0, 0);
        assertNull(mask.place(0, 0, 10, 10, 2, 2));
    }
}
