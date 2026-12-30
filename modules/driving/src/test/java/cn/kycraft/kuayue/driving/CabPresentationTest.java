package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class CabPresentationTest {
    @Test void relativeMovesSurviveLatencyButActionsCannotCrossMenuChanges() {
        var nav = new InstrumentNavigation();
        nav.advance("down", 3, 4, true);
        nav.advance("down", 4, 7, true);
        assertTrue(nav.permits("down", 3, 7));
        assertTrue(nav.permits("up", 4, 7));
        assertFalse(nav.permits("confirm", 3, 7));
        assertFalse(nav.permits("1", 4, 7));
        assertFalse(nav.permits("down", 5, 7));
        assertFalse(nav.permits("down", 3, 8));
        nav.advance("cancel", 7, 8, false);
        assertFalse(nav.permits("down", 3, 8));
    }

    @Test void cirSharesCursorButFencesConfirmationAndPageChange() {
        var radio = new CirInstrument(UUID.randomUUID(), new CompoundTag());
        radio.action(null, "settings", 0);
        long first = radio.epoch();
        radio.action(null, "down", 0);
        assertTrue(radio.acceptsEpoch("down", first));
        radio.action(null, "down", 0);
        assertEquals(2, CirInstrument.view(radio.snapshot(null)).focus());
        assertFalse(radio.acceptsEpoch("confirm", first));
        radio.action(null, "cancel", 0);
        assertFalse(radio.acceptsEpoch("down", first));
    }

    @Test void windowLayoutBelongsToTheCabAndSurvivesTheWire() {
        var desk = new CabPresentation.Desk();
        var id = UUID.randomUUID();
        var point = CabPresentation.pack(.37f, .62f);
        desk.apply(id, "window_move", point);
        desk.apply(null, "window_toggle", 0);
        desk.apply(null, "window_page", 1);
        desk.apply(null, "window_switches", point);
        var snapshot = desk.view(Set.of(id), 8);
        assertEquals(id, snapshot.front());
        assertEquals(1, snapshot.page());
        assertEquals(.37f, CabPresentation.x(snapshot.windows().get(id)), .0001f);
        assertEquals(.62f, CabPresentation.y(snapshot.switches()), .0001f);
        assertTrue(snapshot.expanded());
        assertTrue(new CabPresentation.Desk().view(Set.of(id), 6).windows().isEmpty());
        var removed = desk.view(Set.of(), 4);
        assertTrue(removed.windows().isEmpty());
        assertNull(removed.front());
        assertEquals(0, removed.page());
        var packet = new CabPackets.Snapshot(1, new CabPackets.View(CabPackets.Controls.empty(),
                CircuitPanelState.disconnected(), List.of(), snapshot));
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            CabPackets.write(buffer, packet);
            assertEquals(packet, CabPackets.read(buffer));
        } finally {
            buffer.release();
        }
    }
}
