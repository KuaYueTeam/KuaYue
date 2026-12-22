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
                assertEquals(tick >= 12, feed.feedback("U2", level));
            }
            assertEquals(0, level);
            assertFalse(feed.feedback("U2", feed.step("U2", 51, level, true, true, Fault.BOTH)));
            assertFalse(feed.feedback("U2", feed.step("U2", 52, level, true, true, Fault.NORMAL)));
            feed.step("U2", 53, 15, true, true, Fault.NORMAL);
            assertFalse(feed.feedback("U2", feed.step("U2", 54, 30, false, true, Fault.NORMAL)));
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
        for (int i = 0; i < 2; i++) RelayField.stepIndicator(levels, 1, 1, f);
        assertEquals(30, levels.get(id));
        f.set(id, Fault.BOTH);
        RelayField.stepIndicator(levels, 1, 1, f);
        assertEquals(15, levels.get(id));
        assertFalse(levels.containsKey("B"));
    }
}
