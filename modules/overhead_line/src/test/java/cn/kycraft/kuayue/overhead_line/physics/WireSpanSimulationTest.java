package cn.kycraft.kuayue.overhead_line.physics;

import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Dropper;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Endpoints;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Geometry;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial.ELECTRONIC;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial.MESSENGER;
import static org.junit.jupiter.api.Assertions.*;

class WireSpanSimulationTest {
    @Test
    void fitsNoncoplanarRailwayAtSharedStationsAndUsesIndependentRestLengths() {
        Endpoints pins = new Endpoints(new Vec3(0, 23, 0), new Vec3(32, 24, 2),
                new Vec3(0, 20, 1), new Vec3(30, 22, 1));
        Installation installed = WireSpanSimulation.install(pins, MESSENGER);
        assertEquals(pins.from().distanceTo(pins.to()), installed.primaryLength());
        assertEquals(pins.contactFrom().distanceTo(pins.contactTo()), installed.contactLength());
        assertEquals(installed, WireSpanSimulation.install(pins, MESSENGER));

        List<Dropper> droppers = installed.droppers();
        assertEquals(4, droppers.size());
        assertEquals(4, droppers.getFirst().station() * 30, 1.0e-10);
        assertEquals(4, (1 - droppers.getLast().station()) * 30, 1.0e-10);
        for (int i = 1; i < droppers.size(); i++) {
            assertTrue((droppers.get(i).station() - droppers.get(i - 1).station()) * 30 <= 10);
        }

        WireSpanSimulation span = new WireSpanSimulation(pins, installed, MESSENGER, false);
        Geometry initial = span.current();
        assertPins(pins, initial);
        assertSharedStations(initial);
        assertEquals(droppers.size(), initial.droppers().size());
        assertTrue(initial.contact().size() > droppers.size() + 2);
        for (Vec3 node : initial.contact()) {
            assertTrue(Math.abs(node.z - 1) < 0.1);
            assertTrue(Math.abs(node.y - (20 + 2 * node.x / 30)) < 0.1);
        }

        Endpoints moved = new Endpoints(pins.from(), new Vec3(31, 25, -0.5),
                new Vec3(1, 21, 2), new Vec3(32, 21.5, 1.5));
        span.tick(moved);
        assertPins(moved, span.current());
        Geometry halfTick = span.interpolate(0.5);
        assertEquals(pins.contactFrom().lerp(moved.contactFrom(), 0.5), halfTick.contact().getFirst());
        assertSharedStations(halfTick);
        assertSame(halfTick, span.interpolate(0.5));
    }

    @Test
    void wideRailwaySettlesNearItsContactChord() {
        Endpoints pins = new Endpoints(new Vec3(0, 24, 0), new Vec3(120, 24, 0),
                new Vec3(0, 20, 0), new Vec3(120, 20, 0));
        Installation installed = WireSpanSimulation.install(pins, MESSENGER);
        WireSpanSimulation span = new WireSpanSimulation(pins, installed, MESSENGER, false);
        assertTrue(span.current().contact().stream().allMatch(node -> Math.abs(node.y - 20) < 0.15));
        for (int tick = 0; tick < 240 && !span.isSleeping(); tick++) span.tick(pins);
        assertTrue(span.isSleeping());
        Geometry resting = span.current();
        assertTrue(resting.contact().stream().allMatch(node -> Math.abs(node.y - 20) < 0.15));
        assertSharedStations(resting);
        span.tick(pins);
        assertSame(resting, span.current());
        assertSame(resting, span.interpolate(0.25));
    }

    @Test
    void shorteningPreservesMainWireSlackAcrossMovementAndReconstruction() {
        Endpoints original = new Endpoints(new Vec3(0, 10, 0), new Vec3(20, 10, 0), null, null);
        Installation installed = WireSpanSimulation.install(original, ELECTRONIC);
        Endpoints shortened = new Endpoints(original.from(), new Vec3(17, 10, 0), null, null);
        WireSpanSimulation live = new WireSpanSimulation(original, installed, ELECTRONIC, false);
        for (int tick = 0; tick < 240; tick++) live.tick(shortened);
        assertPins(shortened, live.current());
        assertTrue(polylineLength(live.current().primary()) > 19.8);

        WireSpanSimulation reopened = new WireSpanSimulation(shortened, installed, ELECTRONIC, false);
        assertTrue(polylineLength(reopened.current().primary()) > 19.8);
        assertEquals(20, installed.primaryLength());
        assertEquals(0, installed.contactLength());
        assertTrue(installed.droppers().isEmpty());
    }

    @Test
    void longSlackDropperRetainsItsRestLengthAndAttachmentPositions() {
        Endpoints pins = new Endpoints(new Vec3(0, 12, 0), new Vec3(8, 12, 0),
                new Vec3(0, 10, 0), new Vec3(8, 10, 0));
        Dropper loose = new Dropper(0.5, 9);
        Installation installed = new Installation(8, 8, List.of(loose));
        WireSpanSimulation span = new WireSpanSimulation(pins, installed, MESSENGER, false);
        for (int tick = 0; tick < 180; tick++) span.tick(pins);
        Geometry geometry = span.current();
        assertSharedStations(geometry);
        var dropper = geometry.droppers().getFirst();
        assertTrue(dropper.slackLength(loose) > 6);
        assertEquals(9, dropper.from().distanceTo(dropper.to()) + dropper.slackLength(loose), 1.0e-10);
        assertTrue(WireSpanSimulation.install(pins, MESSENGER).droppers().size() == 1);
    }

    @Test
    void sleepsDeterministicallyAndWakesForMovingPins() {
        Endpoints pins = new Endpoints(new Vec3(0, 10, 0), new Vec3(18, 11, 2), null, null);
        Installation installed = WireSpanSimulation.install(pins, ELECTRONIC);
        WireSpanSimulation first = new WireSpanSimulation(pins, installed, ELECTRONIC, false);
        WireSpanSimulation second = new WireSpanSimulation(pins, installed, ELECTRONIC, false);
        for (int tick = 0; tick < 240 && !first.isSleeping(); tick++) {
            first.tick(pins);
            second.tick(pins);
            assertEquals(first.current(), second.current());
            assertEquals(first.isSleeping(), second.isSleeping());
        }
        assertTrue(first.isSleeping());
        Geometry sleeping = first.current();
        first.tick(pins);
        assertSame(sleeping, first.current());
        assertSame(sleeping, first.interpolate(0.42));

        Endpoints shifted = new Endpoints(pins.from().add(1, 0, 0), pins.to().add(0, 1, 1), null, null);
        first.tick(shifted);
        assertFalse(first.isSleeping());
        assertSame(sleeping, first.interpolate(0));
        assertSame(first.current(), first.interpolate(1));
        assertPins(shifted, first.current());
    }

    @Test
    void supportsVerticalSpansStraightModeAndBoundedLargeMoves() {
        Endpoints vertical = new Endpoints(new Vec3(5, 10, 5), new Vec3(5, 25, 5), null, null);
        Installation installed = WireSpanSimulation.install(vertical, ELECTRONIC);
        assertEquals(15, installed.primaryLength());
        WireSpanSimulation span = new WireSpanSimulation(vertical, installed, ELECTRONIC, false);
        assertPins(vertical, span.current());
        for (Vec3 node : span.current().primary()) {
            assertEquals(5, node.x);
            assertEquals(5, node.z);
            assertTrue(Double.isFinite(node.y));
        }

        WireSpanSimulation straight = new WireSpanSimulation(vertical, installed, ELECTRONIC, true);
        assertEquals(List.of(vertical.from(), vertical.to()), straight.current().primary());
        assertTrue(straight.isSleeping());
        Endpoints moved = new Endpoints(new Vec3(6, 8, 4), new Vec3(3000, 25, 30), null, null);
        straight.tick(moved);
        assertEquals(List.of(moved.from(), moved.to()), straight.current().primary());
        span.tick(moved);
        assertPins(moved, span.current());
        assertTrue(span.current().primary().stream()
                .allMatch(v -> Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z)));
    }

    @Test
    void validatesInstallationAndCopiesInputCollections() {
        List<Dropper> mutable = new ArrayList<>(List.of(new Dropper(0.5, 1)));
        Installation installed = new Installation(10, 10, mutable);
        mutable.clear();
        assertEquals(1, installed.droppers().size());
        assertThrows(UnsupportedOperationException.class, installed.droppers()::clear);
        assertThrows(IllegalArgumentException.class, () -> new Dropper(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new Dropper(0.5, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new Installation(10, Double.NaN, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new Installation(10, 0, installed.droppers()));
        assertThrows(IllegalArgumentException.class,
                () -> new Installation(10, 10, List.of(new Dropper(0.5, 1), new Dropper(0.5, 2))));
        assertThrows(IllegalArgumentException.class, () -> new Endpoints(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, null));
        assertThrows(IllegalArgumentException.class,
                () -> new Endpoints(new Vec3(0, Double.NaN, 0), Vec3.ZERO, null, null));
        Endpoints single = new Endpoints(Vec3.ZERO, new Vec3(10, 0, 0), null, null);
        assertThrows(IllegalArgumentException.class,
                () -> new WireSpanSimulation(single, installed, ELECTRONIC, false));
    }

    private static void assertPins(Endpoints pins, Geometry geometry) {
        assertEquals(pins.from(), geometry.primary().getFirst());
        assertEquals(pins.to(), geometry.primary().getLast());
        if (pins.railway()) {
            assertEquals(pins.contactFrom(), geometry.contact().getFirst());
            assertEquals(pins.contactTo(), geometry.contact().getLast());
        } else {
            assertTrue(geometry.contact().isEmpty());
            assertTrue(geometry.droppers().isEmpty());
        }
    }

    private static void assertSharedStations(Geometry geometry) {
        int previousNode = 0;
        for (var dropper : geometry.droppers()) {
            int node = geometry.primary().indexOf(dropper.from());
            assertTrue(node > previousNode && node < geometry.primary().size() - 1);
            assertSame(geometry.primary().get(node), dropper.from());
            assertSame(geometry.contact().get(node), dropper.to());
            previousNode = node;
        }
    }

    private static double polylineLength(List<Vec3> points) {
        double length = 0;
        for (int i = 1; i < points.size(); i++) length += points.get(i - 1).distanceTo(points.get(i));
        return length;
    }
}
