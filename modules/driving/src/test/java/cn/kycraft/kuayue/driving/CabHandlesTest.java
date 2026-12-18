package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.client.CabHandles;

import org.junit.jupiter.api.Test;

class CabHandlesTest {
    @Test
    void everyPaintedNotchMapsBackToTheSameControlValue() {
        for (var handle : CabHandles.HANDLES) {
            for (int value = 0; value <= handle.steps(); value++) {
                assertEquals(value, handle.value(handle.y(value)));
                assertTrue(
                        handle.contains(
                                handle.x() + handle.width() / 2,
                                handle.y(value) + handle.height() / 2));
            }
            assertEquals(handle.reversed() ? handle.steps() : 0, handle.value(-100));
            assertEquals(handle.reversed() ? 0 : handle.steps(), handle.value(1000));
            assertFalse(handle.contains(handle.x() - 1, handle.top()));
            assertTrue(handle.top() + handle.travel() + handle.height() <= 78);
        }
    }

    @Test
    void knobsAreCenteredOnTheirSeparateAtlasSlots() {
        float[] centers = {258.4576f, 306.8928f, 158.9248f, 216.2688f};
        for (int i = 0; i < 4; i++) {
            var handle = CabHandles.HANDLES.get(i);
            assertEquals(centers[i], handle.x() + handle.width() / 2, .7f);
        }
    }
}
