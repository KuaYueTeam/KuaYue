package cn.kycraft.kuayue.overhead_line.pantograph.contact;

import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SteelContactTest {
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
