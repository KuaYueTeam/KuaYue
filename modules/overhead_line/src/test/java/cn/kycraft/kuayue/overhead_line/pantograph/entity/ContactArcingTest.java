package cn.kycraft.kuayue.overhead_line.pantograph.entity;

import cn.kycraft.kuayue.overhead_line.pantograph.contact.ContactQueryResult;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.ElectricalState;
import cn.kycraft.kuayue.overhead_line.pantograph.contact.TransientEvent;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ContactArcingTest {
    private final ContactArcing arc = new ContactArcing();
    private static final ContactQueryResult CONTACT = wire(ElectricalState.UNAVAILABLE);
    private static final ContactQueryResult OFF = wire(ElectricalState.DEENERGIZED);

    private static ContactQueryResult wire(ElectricalState state, TransientEvent.Kind... passed) {
        var events = java.util.Arrays.stream(passed).map(kind -> new TransientEvent(kind, "wire", Vec3.ZERO)).toList();
        return ContactQueryResult.found(1, "wire", Vec3.ZERO, true, state, events);
    }

    private boolean move(int tick, double x, ContactQueryResult result, boolean edge, boolean ice) {
        return arc.tick(tick, new Vec3(x, 0, 0), true, result.isFound(), result, () -> edge, () -> ice ? 3 : 0, () -> .05);
    }

    @Test void dryContactIsQuietExceptForBriefInterruptions() {
        assertFalse(move(1, 0, CONTACT, false, false));
        assertFalse(move(2, 1, CONTACT, false, false));
        assertFalse(move(3, 2, ContactQueryResult.absent(List.of()), false, false));
        assertTrue(move(4, 3, CONTACT, false, false));
        assertFalse(move(5, 4, CONTACT, false, true));
    }

    @Test void iceArcingRequiresAnEffectiveRaisedContact() {
        assertFalse(move(1, 0, CONTACT, false, true));
        assertFalse(move(2, 0, CONTACT, false, true));
        assertFalse(move(3, 132, CONTACT, false, true));
        assertFalse(move(4, 133, OFF, false, true));
        assertFalse(arc.tick(5, new Vec3(134,0,0), false, true, CONTACT, () -> true, () -> 3, () -> 0));
        assertFalse(arc.tick(6, new Vec3(135,0,0), true, false, CONTACT, () -> true, () -> 3, () -> 0));
        assertTrue(move(7, 136, CONTACT, false, true));
        assertFalse(CONTACT.isEnergized());
    }

    @Test void iceIsConsumedDuringCooldownAndOnDeadWireButNotWhileParked() {
        var count = new java.util.concurrent.atomic.AtomicInteger();
        var pass = (java.util.function.IntSupplier) () -> { count.incrementAndGet(); return 3; };
        move(1, 0, CONTACT, false, false);
        assertTrue(arc.tick(2, new Vec3(1,0,0), true, true, CONTACT, () -> false, pass, () -> .15));
        assertFalse(arc.tick(3, new Vec3(2,0,0), true, true, CONTACT, () -> false, pass, () -> 0));
        assertFalse(arc.tick(4, new Vec3(3,0,0), true, true, OFF, () -> false, pass, () -> 0));
        assertFalse(arc.tick(5, new Vec3(3,0,0), true, true, CONTACT, () -> false, pass, () -> 0));
        assertEquals(3, count.get());
        move(6, 3, CONTACT, false, false);
        move(7, 3, CONTACT, false, false);
        assertFalse(arc.tick(8, new Vec3(4,0,0), true, true, CONTACT, () -> false, () -> 1, () -> .15));
    }

    @Test void approachAndExitCanArcButRunnerCannot() {
        assertFalse(move(1, 0, CONTACT, false, false));
        assertTrue(move(2, 1, CONTACT, true, false));
        assertFalse(move(8, 1.1, CONTACT, true, false));
        assertFalse(move(9, 1.9, OFF, true, true));
        assertTrue(move(10, 3.2, CONTACT, true, false));
    }

    @Test void crossingWholeRunnerInOneTickGetsOneChance() {
        assertFalse(move(1, 0, CONTACT, false, false));
        assertTrue(move(2, 4, wire(ElectricalState.ENERGIZED, TransientEvent.Kind.INSULATOR_PASSED), false, false));
        assertEquals(new Vec3(1,0,0), arc.travelDirection());
    }
}
