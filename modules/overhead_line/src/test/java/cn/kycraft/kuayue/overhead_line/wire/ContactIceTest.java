package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.lattice.content.line.Line;
import cn.kycraft.lattice.content.line.LineNetwork;
import cn.kycraft.lattice.content.line.LinePath;
import cn.kycraft.lattice.content.line.LinePreset;
import cn.kycraft.lattice.content.line.LineSamples;
import cn.kycraft.lattice.content.line.Section;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ContactIceTest {
    private static final long WEST = ChunkPos.asLong(-1, 0);
    private final LineNetwork net = new LineNetwork();
    private final Line span = span(.5);
    private final String ref = ContactLines.reference(span.id());
    private final LineSamples.Part west, east;

    ContactIceTest() {
        ContactIce.bind(net);
        net.setChunkLoaded(WEST, true);
        net.install(span, List.of(new LinePreset(0, LinePreset.Mode.FIXED,
                path -> Line.create(ContactLines.TRACTION, 0, path))));
        net.setChunkLoaded(0, true);
        var parts = net.data(span.id(), ContactLines.ICE).parts();
        west = parts.getFirst();
        east = parts.getLast();
    }

    private Line span(double z) {
        return Line.create(ContactLines.CARRIER, .025, List.of(new Section.Run(ContactLines.CARRIER,
                List.of(new Vec3(-16, 64, z), new Vec3(16, 64, z))))).withSlots(1);
    }

    private static Vec3 x(double x) { return new Vec3(x, 63.975, .5); }

    private static int word(LineSamples.Part part) {
        int bits = 0;
        for (int i = 0; i < part.size(); i++) bits |= part.get(i) << (2 * i);
        return bits;
    }

    private void freeze() {
        for (long t = 0; t < 544; t++) ContactIce.weather(net, t, true, p -> true);
    }

    private int sweep(double a, double b) {
        return ContactIce.sweep(net, ref, x(a), x(b));
    }

    @Test void fullWordsCoverBothSidesAndSweepOnlyClearsCrossedRoots() {
        var other = span(1.5);
        net.install(other);
        freeze();
        assertEquals(-1, word(west));
        assertEquals(-1, word(east));
        assertEquals(12, sweep(-2, 2));
        assertEquals(0x0fffffff, word(west));
        assertEquals(0xfffffff0, word(east));
        assertEquals(-1, word(net.data(other.id(), ContactLines.ICE).parts().getLast()));
        assertEquals(0, sweep(2, -2));
        assertEquals(84, sweep(16, -16));
        assertTrue(east.isEmpty());
    }

    @Test void twoPassesFlagEverySweptRootAndSnowCannotRegrowItThatTick() {
        freeze();
        long seed = IceRoot.at(east, 0).seed();
        long step = 17;
        while ((step + (seed >>> 8)) % (3 + Math.floorMod(seed, 3)) != 0) step++;
        assertEquals(24, sweep(0, 8));
        assertEquals(24, sweep(16, 8));
        ContactIce.weather(net, step * 32, true, p -> true);
        assertEquals(0xffff, east.flags());
        assertTrue(east.isEmpty());
    }

    @Test void fittingARunnerAcrossTheBoundaryClearsOnlyItsFootprint() {
        freeze();
        net.setChunkLoaded(WEST, false);
        PhaseInsulator.install(net, span, 16);
        assertEquals(0x3fffffff, word(west));
        assertEquals(0xfffffffc, word(east));
        assertEquals(0, east.flags());
    }

    @Test void randomRootNotCellEdgeTriggersBreak() {
        freeze();
        var root = IceRoot.at(east, 15);
        double pos = east.path().at(root.distance()).x;
        assertEquals(0, sweep(15, pos - .001));
        assertEquals(3, sweep(pos - .001, pos + .001));
        assertEquals(0x3fffffff, word(east));
        assertEquals(0, sweep(16, 15));
    }

    @Test void unloadedPartKeepsItsIceAndCannotBeSwept() {
        freeze();
        sweep(2, 5);
        net.setChunkLoaded(0, false);
        for (long t = 0; t < 1100; t++) ContactIce.weather(net, t, false, p -> false);
        assertEquals(0, word(west));
        assertEquals(0, sweep(0, 16));
        assertEquals(0xfffffc0f, word(east));
        net.setChunkLoaded(0, true);
        assertEquals(39, sweep(0, 16));
    }

    @Test void shelterAndInsulatorRemainClearAndThawIsGradual() {
        PhaseInsulator.install(net, span, 20);
        for (long t = 0; t < 544; t++) ContactIce.weather(net, t, true, p -> p.x >= 0);
        assertEquals(0, word(west));
        assertEquals(0xfffffc3f, word(east));
        for (long t = 544; t < 864; t++) ContactIce.weather(net, t, false, p -> false);
        assertNotEquals(0, word(east));
        assertNotEquals(0xfffffc3f, word(east));
        for (long t = 864; t < 1700; t++) ContactIce.weather(net, t, false, p -> false);
        assertTrue(east.isEmpty());
    }

    @Test void shortCornersDoNotConcentrateSixteenRootsAndClientUsesSameSeed() {
        var key = new UUID(12345, 67890);
        var path = new LinePath(List.of(x(15.99999), x(26)));
        var parts = ContactLines.ICE.client(key, path).parts();
        var client = ContactLines.ICE.client(span.id(), east.path()).parts().getLast();
        for (int slot = 0; slot < 16; slot++) {
            assertNull(IceRoot.at(parts.getFirst(), slot));
            assertEquals(IceRoot.at(east, slot), IceRoot.at(client, slot));
        }
    }

    @Test void fastSweepSeparatesRepeatedVisitsToTheSameChunk() {
        var folded = Line.create(ContactLines.CARRIER, .025, List.of(new Section.Run(ContactLines.CARRIER,
                List.of(x(0), x(20), x(20).add(0,0,2), x(0).add(0,0,2)))));
        net.install(folded);
        freeze();
        var parts = net.data(folded.id(), ContactLines.ICE).parts();
        assertEquals(48, ContactIce.sweep(net, ContactLines.reference(folded.id()), x(0), x(16)));
        assertTrue(parts.getFirst().isEmpty());
        assertEquals(-1, word(parts.getLast()));
    }
}
