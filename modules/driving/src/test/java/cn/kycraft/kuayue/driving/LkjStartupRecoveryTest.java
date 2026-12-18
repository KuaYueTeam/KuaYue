package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjStartupRecoveryTest {
    @Test
    void validRestartClearsOnlyTheOldStartupFailureThroughThePhysicalDisplayBus() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var physical = new LkjDisplayState();
        physical.observers = 1;
        UUID id = UUID.randomUUID();
        physical.display.connect(rig.host, rig.location, id);
        rig.cycle(0);
        var saved = rig.host.fileArea().list().getFirst();
        rig.host.fileArea().delete(saved.name());
        physical.display.request(LkjHostEvents.Action.RESTART, 0, List.of(), rig.tick + 1);
        rig.cycle(0);
        assertFalse(rig.host.filesValid());
        assertEquals(LkjPanels.Page.MESSAGE, physical.session.panels.view().page());
        assertEquals("未装载有效线路信息！", physical.session.panels.view().message());
        rig.host.fileArea().put(saved);
        physical.display.request(LkjHostEvents.Action.RESTART, 0, List.of(), rig.tick + 1);
        rig.cycle(0);
        assertTrue(rig.host.filesValid());
        assertEquals(LkjPanels.Page.NONE, physical.session.panels.view().page());
        physical.session.key("settings", new LkjState());
        assertEquals(LkjSession.Page.SETTINGS, physical.session.page);
    }

    @Test
    void successfulStartupPreservesAnUnrelatedNewerError() {
        var panels = new LkjPanels();
        panels.startup(false);
        panels.notice("控制台方向错误");
        assertFalse(panels.startup(true));
        assertEquals(LkjPanels.Page.MESSAGE, panels.view().page());
        assertEquals("控制台方向错误", panels.view().message());
        panels.open(LkjPanels.Page.STATUS);
        assertFalse(panels.startup(true));
        assertEquals(LkjPanels.Page.STATUS, panels.view().page());
    }
}
