package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TwinStripContactTest {
    private static final double SPACING = .3;

    private static ContactQueryResult onSlope(double slope) {
        var axis = List.of(new Vec3(0, 1.025 - slope, -1), new Vec3(0, 1.025 + slope, 1));
        var surface = OverheadLineContactWireSource.underside(axis, .025);
        var source = new ContactWireSource() {
            public boolean isAvailable() { return true; }
            public WireSnapshot snapshot() {
                return new WireSnapshot(List.of(ContactWire.of("contact", OverheadLineWireKind.ELECTRONIC_WIRE,
                        surface, ElectricalState.ENERGIZED)), Set.of());
            }
        };
        var frame = PantographLocalFrame.of(Vec3.ZERO, new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));
        var config = ContactQuery.Parameters.of(1.5, 2, .05, .05, SPACING);
        return ContactQuery.of(source).query(source, new ContactQuery.Pose(frame, 1), config, 1);
    }

    @Test void fastSlideCoversIntermediateSpansButNeverSpansATeleport() {
        var source = new ContactWireSource() {
            public boolean isAvailable() { return true; }
            public WireSnapshot snapshot() {
                var wires = new java.util.ArrayList<ContactWire>();
                for (int i = 0; i < 3; i++) {
                    wires.add(ContactWire.of("wire" + i, OverheadLineWireKind.ELECTRONIC_WIRE,
                            List.of(new Vec3(0, 1, i * 8), new Vec3(0, 1, i * 8 + 8)), ElectricalState.UNAVAILABLE));
                }
                return new WireSnapshot(wires, Set.of());
            }
        };
        var query = ContactQuery.of(source);
        var frame = PantographLocalFrame.of(Vec3.ZERO, new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1));
        var cfg = ContactQuery.Parameters.of(1.5, 2, .05, .05, SPACING);
        query.query(source, new ContactQuery.Pose(frame, 1, 2), cfg, 1);
        assertTrue(query.slides().isEmpty());
        query.query(source, new ContactQuery.Pose(frame, 1, 23, new Vec3(0, 1, 2)), cfg, 2);
        assertEquals(List.of("wire0", "wire1", "wire2"), query.slides().stream().map(ContactQuery.Slide::wireRef).toList());
        assertTrue(query.slides().get(1).from().z <= 8 && query.slides().get(1).to().z >= 16);
        query.query(source, new ContactQuery.Pose(frame, 1, 23, new Vec3(0, 1, -60)), cfg, 3);
        assertTrue(query.slides().isEmpty());
    }

    @Test void contactIsOnLowerFaceOfWireAtOneOfTheTwoStrips() {
        assertEquals(1, onSlope(0).targetHeight(), 1e-8);
        for (double slope : List.of(.1, -.1)) {
            var result = onSlope(slope);
            assertTrue(result.currentCollecting());
            assertEquals(-Math.copySign(SPACING / 2, slope), result.contactPoint().z, 1e-8);
            assertEquals(1 - SPACING / 2 * Math.abs(slope), result.targetHeight(), 1e-8);
        }
    }
}
