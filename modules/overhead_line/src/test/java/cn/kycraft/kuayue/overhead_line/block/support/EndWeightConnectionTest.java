package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EndWeightConnectionTest {
    private static final EndWeight.Link CONTACT =
            new EndWeight.Link(OverheadLineWireKind.ELECTRONIC_WIRE, true, false);
    private static final EndWeight.Link MESSENGER =
            new EndWeight.Link(OverheadLineWireKind.OVERHEAD_LINE_WIRE, false, true);

    @Test
    void contactOnlyLeavesMessengerEmptyAndSingleMode() {
        assertSides(List.of(CONTACT), true, false);
    }

    @Test
    void messengerOnlyLeavesContactEmptyAndSingleMode() {
        assertSides(List.of(MESSENGER), false, true);
    }

    @Test
    void bothWiresMakeDualMode() {
        assertSides(List.of(CONTACT, MESSENGER), true, true);
    }

    @Test
    void kindMustMatchTheRequestedSide() {
        var combinedRailway = new EndWeight.Link(OverheadLineWireKind.OVERHEAD_LINE_WIRE, true, true);
        assertFalse(EndWeight.connects(combinedRailway, 0));
        assertTrue(EndWeight.connects(combinedRailway, 1));
        var wrongBone = new EndWeight.Link(OverheadLineWireKind.ELECTRONIC_WIRE, false, true);
        assertFalse(EndWeight.connects(wrongBone, 0));
        assertFalse(EndWeight.connects(wrongBone, 1));
    }

    private static void assertSides(List<EndWeight.Link> links, boolean contact, boolean messenger) {
        EndWeight weight = new EndWeight();
        // Simulate stale synced state from before a wire was removed.
        weight.groups[0].status = "OPEN";
        weight.groups[1].status = "OPEN";

        assertEquals(contact, EndWeight.begin(weight.groups[0], links, 0));
        assertEquals(messenger, EndWeight.begin(weight.groups[1], links, 1));
        assertEquals(contact, weight.groups[0].connected);
        assertEquals(messenger, weight.groups[1].connected);
        if (contact) assertEquals("OPEN", weight.groups[0].status);
        else assertEquals("EMPTY", weight.groups[0].status);
        if (messenger) assertEquals("OPEN", weight.groups[1].status);
        else assertEquals("EMPTY", weight.groups[1].status);
        assertEquals(EndWeight.mode(contact, messenger), weight.mode());
        assertEquals(EndWeight.Mode.values()[(contact ? 1 : 0) + (messenger ? 1 : 0)], weight.mode());
    }
}
