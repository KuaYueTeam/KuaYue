package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.client.ui.WorkspaceViewport;
import cn.kycraft.kuayue.interlocking.client.DrawingToolbar;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.util.List;

class SurveyViewportTest {
    private static final List<String> TOOLS = List.of(
            "select", "siding", "mainline", "station_center", "mileage", "pair_section");

    @Test
    void surveySpritesAreAvailableWithoutTheInterlockingModule() throws IOException {
        for (String icon : TOOLS) {
            String path = "/assets/kuayue/textures/gui/interlocking/operations/" + icon + ".png";
            try (var stream = SurveyViewportTest.class.getResourceAsStream(path)) {
                assertNotNull(stream, path);
                var image = ImageIO.read(stream);
                assertNotNull(image, path);
                assertEquals(16, image.getWidth(), path);
                assertEquals(16, image.getHeight(), path);
            }
        }
    }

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
            int tools = DrawingToolbar.width(TOOLS.size(), (height - 30) * drawing / 100 - 28);
            assertEquals(32, tools);
            assertTrue(width - main >= 158);
            assertTrue(main - tools >= 440);
            for (int axis = 0; axis < 2; axis++) {
                float drawn = view.extent(size[axis]) * view.scale();
                assertTrue(drawn >= size[axis] && drawn < size[axis] + 1);
            }
        }
    }

    @Test
    void overlayHitsFollowTheDrawingSizeAndLeaveTheRestOfTheMapFree() {
        for (int i = 0; i < TOOLS.size(); i++) {
            assertEquals(TOOLS.get(i), DrawingToolbar.hit(TOOLS, 200, 5, 5 + 22 * i));
            assertEquals(TOOLS.get(i), DrawingToolbar.hit(TOOLS, 200, 26, 26 + 22 * i));
            assertEquals(TOOLS.get(i), DrawingToolbar.hit(TOOLS, 58, 16 + 22 * (i / 2), 16 + 22 * (i % 2)));
        }
        assertNull(DrawingToolbar.hit(TOOLS, 200, 27, 16));
        assertNull(DrawingToolbar.hit(TOOLS, 200, 16, 137));
        assertNull(DrawingToolbar.hit(TOOLS, 58, 16, 49));
        assertNull(DrawingToolbar.hit(TOOLS, 58, 71, 38));
        assertNull(DrawingToolbar.hit(List.of("select"), 200, 16, 38));
        assertNull(DrawingToolbar.hit(List.of(), 200, 16, 16));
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
