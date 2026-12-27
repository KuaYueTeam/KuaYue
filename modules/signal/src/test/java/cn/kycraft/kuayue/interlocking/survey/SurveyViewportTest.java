package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.client.ui.WorkspaceViewport;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class SurveyViewportTest {
    @Test
    void automaticScaleLeavesRoomForBothThroatsAndEightRows() {
        for (int[] size : new int[][] {{427, 240, 6}, {480, 270, 4}, {427, 240, 3}, {680, 405, 2}}) {
            var view = WorkspaceViewport.fit(size[0], size[1], size[2]);
            assertTrue(view.extent(size[0]) >= 630);
            assertTrue(view.extent(size[1]) >= 355);
            int height = view.extent(size[1]);
            int drawing = SurveyViewport.drawingPercent(height);
            assertTrue((height - 30) * (100 - drawing) / 100 >= 96);
            assertTrue(drawing >= 69);
            int width = view.extent(size[0]);
            int main = width * SurveyViewport.MAIN_PERCENT / 100;
            int tools = main * SurveyViewport.TOOLS_PERCENT / 100;
            assertTrue(tools >= 60);
            assertTrue(width - main >= 158);
            assertTrue(main - tools >= 400);
            for (int axis = 0; axis < 2; axis++) {
                float drawn = view.extent(size[axis]) * view.scale();
                assertTrue(drawn >= size[axis] && drawn < size[axis] + 1);
            }
        }
    }

    @Test
    void default1440pScaleUsesThreePhysicalPixelsPerDrawingPixel() {
        var view = WorkspaceViewport.fit(427, 240, 6);
        assertEquals(0.5f, view.scale());
        assertEquals(854, view.extent(427));
        assertEquals(480, view.extent(240));
    }

    @Test
    void preservesFineManualScale() {
        assertEquals(1f, WorkspaceViewport.fit(1280, 720, 2).scale());
    }
}
