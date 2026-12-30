package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;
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
    void restoredGpsWarningClearsWhenOnlyThePositioningFileIsReplaced() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        var gps = rig.host.fileArea().read(LkjDataCodec.GPS_FILE).orElseThrow();
        rig.host.fileArea().put(gps.name(), new byte[] {1, 2});
        var restored = new LkjMonitorHost(rig.host.id(), rig.host.save());
        rig.host.detach();
        restored.connect(rig.circuit, rig.security, rig.location);
        var physical = new LkjDisplayState();
        physical.observers = 1;
        physical.display.connect(restored, rig.location, UUID.randomUUID());
        for (int i = 0; i < 2; i++) {
            long now = ++rig.tick;
            if (i == 1) {
                restored.fileArea().put(gps);
                physical.display.request(LkjHostEvents.Action.RESTART, 0, List.of(), now);
            }
            rig.provider.emit(TrainInputEvents.SPEED,
                    new TrainInputEvents.Speed(0, rig.frame, rig.reference, Map.of()), now);
            rig.security.sample(now);
            restored.tick(now);
            rig.security.dispatch(rig.location, now);
            assertTrue(restored.filesValid());
            var panel = physical.session.panels.view();
            if (i == 0) {
                assertEquals(LkjPanels.Page.MESSAGE, panel.page());
                assertTrue(panel.message().contains(gps.name()));
            } else {
                assertEquals(LkjPanels.Page.NONE, panel.page());
                assertTrue(restored.gpsData().isPresent());
            }
        }
    }

    @Test
    void successfulStartupPreservesAnUnrelatedNewerError() {
        var panels = new LkjPanels();
        panels.startup(false, "");
        panels.notice("控制台方向错误");
        assertFalse(panels.startup(true, ""));
        assertEquals(LkjPanels.Page.MESSAGE, panels.view().page());
        assertEquals("控制台方向错误", panels.view().message());
        panels.open(LkjPanels.Page.STATUS);
        assertFalse(panels.startup(true, ""));
        assertEquals(LkjPanels.Page.STATUS, panels.view().page());
    }
}
