package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OverheadSupportDemoScreenTest {
    @Test
    void switchingHangerUpdatesNormalizedWheelStepForTheNewArmRange() {
        // C left arm is A2 (messenger_y range 0.4) and right arm is A1 (range 0.6).
        int parameter = 1;
        var a2 = OverheadSupportType.A2;
        var a1 = OverheadSupportType.A1;
        float before = OverheadSupportDemoScreen.normalizedStep(a2.step(parameter),
                a2.min(parameter), a2.max(parameter));
        float after = OverheadSupportDemoScreen.normalizedStep(a1.step(parameter),
                a1.min(parameter), a1.max(parameter));
        assertEquals(.01f / .4f, before, 1e-6);
        assertEquals(.01f / .6f, after, 1e-6);
        assertNotEquals(before, after);

        var scroller = new OverheadSupportDemoScreen.SteppedScroller(a2.min(parameter), a2.max(parameter),
                a2.step(parameter));
        scroller.configure(a1.min(parameter), a1.max(parameter), a1.step(parameter), .25f);
        assertEquals(a1.step(parameter), scroller.step(), 0f);
        assertEquals(a1.min(parameter), scroller.getMinValue(), 1e-6);
        assertEquals(a1.max(parameter), scroller.getMaxValue(), 1e-6);
        assertEquals(.25f, scroller.getValue(), 1e-6);
    }
}
