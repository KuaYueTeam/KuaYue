package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.*;
import cn.kycraft.kuayue.interlocking.signal.Filaments.Fault;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import org.junit.jupiter.api.Test;

import java.util.*;

class LampFeedTest {
    @Test
    void doubleYellowIsNotAFilteredSingleYellowOrAStandaloneNumberTwo() {
        var schema = new ObjectSchema(cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.SIGNAL,
                Map.of(), List.of("U1","U2","H"));
        var command = Map.of("U1","闪","U2","亮");
        var live = List.of("U1","U2");
        var flashing = schema.provedAspect(live,true,command);
        assertTrue(flashing.get("显示 UUS"));
        assertFalse(flashing.get("显示 UU"));
        assertFalse(flashing.get("显示 U"));
        assertTrue(schema.signalFeedback(live).get("显示 UU"));
        assertFalse(schema.provedAspect(List.of("U1"),true,command).get("显示 U"));
        assertFalse(schema.provedAspect(List.of("U1"),true,Map.of("U1","闪")).get("显示 U"));
        assertTrue(schema.provedAspect(List.of("U1"),false,Map.of("U1","亮")).get("显示 U"));
        assertTrue(schema.signalFeedback(List.of("U2")).get("显示 U"));
    }

    @Test
    void testerOpeningHalfwayThroughAFlashUsesTheOriginalPanelClock() {
        long start = 27;
        assertTrue(ButtonFlash.lit(2, start - 1, start));
        assertTrue(ButtonFlash.lit(2, start + 9, start));
        assertFalse(ButtonFlash.lit(2, start + 10, start));
        assertFalse(ButtonFlash.lit(2, start + 19, start));
        assertTrue(ButtonFlash.lit(2, start + 20, start));
        assertFalse(ButtonFlash.lit(0, start, start));
        assertTrue(ButtonFlash.lit(1, start + 10, start));
        assertTrue(ButtonFlash.lit(3, start + 10, start));
    }

    @Test
    void aShortTerminalSelectionIsVisibleAtEveryStartPhase() {
        var elements = Map.of("LA", new Td5Layout.Element("LA", Td5Layout.Role.BUTTON, "X"));
        for (int phase = 0; phase < 20; phase++) {
            var flashes = new ButtonFlash();
            for (int t = phase; t < phase + 6; t++) {
                flashes.update(elements, Map.of("LA", 2), t);
                assertTrue(SignalFlash.lit(t - flashes.start("LA")));
            }
            flashes.update(elements, Map.of("LA", 2), phase + 10);
            assertFalse(SignalFlash.lit(phase + 10 - flashes.start("LA")));
            flashes.update(elements, Map.of("LA", 1), phase + 11);
            flashes.update(elements, Map.of("LA", 2), phase + 12);
            assertEquals(phase + 12, flashes.start("LA"));
        }
    }

    @Test
    void flashingMaintainsOnlyAnAlreadyProvedHealthyLamp() {
        for (var fault : List.of(Fault.NORMAL, Fault.MAIN, Fault.SPARE)) {
            var feed = new LampFeed();
            int level = 0;
            for (long tick = 11; tick <= 50; tick++) {
                level = feed.step("U2", tick, level, true, true, fault);
                if (tick == 11) assertEquals(15, level);
                assertEquals(tick >= 12, feed.feedback("U2"));
            }
            assertEquals(0, level);
            feed.step("U2", 51, level, true, true, Fault.BOTH);
            assertFalse(feed.feedback("U2"));
            feed.step("U2", 52, level, true, true, Fault.NORMAL);
            assertFalse(feed.feedback("U2"));
            feed.step("U2", 53, 15, true, true, Fault.NORMAL);
            feed.step("U2", 54, 30, false, true, Fault.NORMAL);
            assertFalse(feed.feedback("U2"));
        }
        assertFalse(LampFeed.matches(Map.of("U1", "亮", "U2", "闪"), List.of("U2")));
        assertTrue(LampFeed.matches(Map.of("U1", "亮", "U2", "闪"), List.of("U1", "U2")));
        assertFalse(LampFeed.matches(Map.of("U1", "亮", "H", "灭"), List.of("U1", "H")));
    }

    @Test
    void indicatorFilamentsAreIndependentOfTheMainHead() {
        var f = new Filaments();
        var levels = new HashMap<String, Integer>();
        String id = RouteIndicator.lens(1);
        f.set(id, Fault.MAIN);
        var contacts = new LampFeed();
        for (int i = 0; i < 2; i++) InterlockingField.stepIndicator(levels, 1, 1, f, contacts, 0);
        assertEquals(30, levels.get(id));
        f.set(id, Fault.BOTH);
        InterlockingField.stepIndicator(levels, 1, 1, f, contacts, 0);
        assertEquals(15, levels.get(id));
        assertFalse(levels.containsKey("B"));
    }

    @Test
    void rawBrightnessCannotPickUpAContactOrPreventRelease() {
        var feed = new LampFeed();
        assertFalse(feed.feedback("H"));
        feed.step("H", 0, 100, true, false, Fault.NORMAL);
        assertFalse(feed.feedback("H"));
        feed.step("H", 1, 0, true, false, Fault.NORMAL);
        assertTrue(feed.feedback("H"));
        for (int i = 2; i <= 5; i++) {
            feed.step("H", i, 0, true, false, Fault.BOTH);
            assertTrue(feed.feedback("H"));
        }
        feed.step("H", 6, 100, true, false, Fault.BOTH);
        assertFalse(feed.feedback("H"));
    }

    @Test
    void guideIsNotAStopAndTwoGreensAreNotOne() {
        var schema = new ObjectSchema(cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind.SIGNAL,
                Map.of(), List.of("H", "B", "L1", "L2"));
        var hb = schema.signalFeedback(List.of("H", "B"));
        assertTrue(hb.get("H") && hb.get("显示 HB"));
        assertFalse(hb.get("显示 H") || hb.get("关闭") || hb.get("开放"));
        var ll = schema.signalFeedback(List.of("L1", "L2"));
        assertTrue(ll.get("显示 LL"));
        assertFalse(ll.get("显示 L"));
        var field = new InterlockingField();
        field.brightness.put("X", Map.of("@IC", 100, "H", 100));
        var restored = new InterlockingField();
        restored.load(field.save());
        var result = new HashMap<String, LogicGraph.Value>();
        restored.restoreSignalSnapshot("X", schema, result::put);
        assertEquals(LogicGraph.Value.OFF, result.get("关闭"));
        assertEquals(LogicGraph.Value.OFF, result.get("H"));
    }
}
