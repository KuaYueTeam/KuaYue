package cn.kycraft.kuayue.client.ui;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ComputerSkinTest {
    @Test
    void frameFitsAroundEveryComputerCanvasIncludingAtNativeViewportSize() {
        for (int[] screen :
                new int[][] {{320, 240}, {480, 360}, {961, 721}, {1200, 900}, {1920, 1080}}) {
            for (int[] canvas :
                    new int[][] {{480, 360}, {652, 489}, {1132, 726}, {632, 434}, {1355, 703}}) {
                var frame =
                        ComputerSkin.Monitor.fit(
                                screen[0], screen[1], canvas[0], canvas[1], canvas[0] == 480);
                assertTrue(frame.rim() > 0 && frame.scale() > 0);
                assertTrue(frame.x() >= frame.rim() && frame.y() >= frame.rim());
                assertTrue(frame.x() + frame.width() + frame.rim() <= screen[0]);
                assertTrue(frame.y() + frame.height() + frame.rim() + frame.rim() / 2 <= screen[1]);
                assertEquals(Math.round(canvas[0] * frame.scale()), frame.width());
                assertEquals(Math.round(canvas[1] * frame.scale()), frame.height());
            }
        }
    }

    @Test
    void desktopRetainsIntegerScaleUnlessOnlyItsFrameWouldBeClipped() {
        assertEquals(2f, ComputerSkin.Monitor.fit(1200, 900, 480, 360, true).scale());
        float tight = ComputerSkin.Monitor.fit(960, 720, 480, 360, true).scale();
        assertTrue(tight > 1.85f && tight < 2f);
    }
}
