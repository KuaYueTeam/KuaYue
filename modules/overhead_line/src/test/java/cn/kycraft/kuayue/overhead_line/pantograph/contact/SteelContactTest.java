package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SteelContactTest {
    @Test void partialSpanRemainsQueryableAndSkipsOffPathChunks() {
        var wire = ContactWireSource.ContactWire.of("diagonal", OverheadLineWireKind.OVERHEAD_LINE_WIRE,
                List.of(new Vec3(1, 0, 1), new Vec3(52, 0, 52)), ElectricalState.UNAVAILABLE);
        var index = new ContactSpatialIndex(new ContactWireSource() {
            public boolean isAvailable() { return true; }
            public boolean isChunkLoaded(int x, int z) { return x != 1; }
            public WireSnapshot snapshot() { return new WireSnapshot(List.of(wire), java.util.Set.of()); }
        });
        index.rebuild(this, net.minecraft.core.BlockPos.ZERO, 1);
        assertEquals(List.of(wire), index.lookup(0, 0).wires());
        assertEquals(List.of(wire), index.lookup(3, 3).wires());
        assertTrue(index.lookup(0, 3).wires().isEmpty());
        assertNotNull(index.lookup(1, 1).unavailableReason());
    }

    @Test void repeatedScansKeepTwoThousandSettledSpans() {
        var source = new OverheadLineContactWireSource(net.minecraft.world.level.Level.OVERWORLD);
        var installation = new cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation(10, 0, List.of());
        var material = cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial.CONTACT;
        var results = new java.util.ArrayList<Object>();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < 2000; i++) {
                var pins = new cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Endpoints(
                        new Vec3(0, 0, i), new Vec3(10, 0, i), null, null);
                var geometry = source.settledGeometry(pins, installation, material, true);
                if (pass == 0) results.add(geometry);
                else assertSame(results.get(i), geometry);
            }
        }
    }

    @Test
    void evenALiveSourceCannotEnergizeSteel() {
        for (var kind : OverheadLineWireKind.values()) {
            var wire = ContactWireSource.ContactWire.of(kind.id(), kind,
                    List.of(Vec3.ZERO, new Vec3(10, 0, 0)), ElectricalState.ENERGIZED);
            assertTrue(wire.validContactWire());
            var state = ContactQuery.supplyState(wire, Vec3.ZERO, EnergizedStateSource.WIRE_STATES);
            assertEquals(kind == OverheadLineWireKind.STEEL_STRING
                    ? ElectricalState.DEENERGIZED : ElectricalState.ENERGIZED, state);
        }
    }
}
