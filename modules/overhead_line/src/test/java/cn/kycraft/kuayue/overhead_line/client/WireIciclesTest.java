package cn.kycraft.kuayue.overhead_line.client;

import cn.kycraft.kuayue.overhead_line.wire.ContactLines;
import cn.kycraft.lattice.content.line.Line;
import cn.kycraft.lattice.content.line.LineNetwork;
import cn.kycraft.lattice.content.line.Section;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WireIciclesTest {
    private static final Vec3 END = new Vec3(16, 0, 0);
    private static final List<Vec3> LINE = List.of(Vec3.ZERO, END);

    @Test void aHitImmediatelyClearsAFullLengthRootButLeavesItsNeighbours() {
        var net = new LineNetwork();
        var wire = Line.create(ContactLines.CARRIER, .025, List.of(new Section.Run(ContactLines.CARRIER, LINE)));
        net.install(wire);
        var grades = net.data(wire.id(), ContactLines.ICE);
        grades.visit(0, 16, (part, slot) -> part.set(slot, 3));
        var ice = new WireIcicles(grades);
        ice.follow(1, LINE);
        assertEquals(16, ice.drops().size());
        assertTrue(ice.drops().stream().allMatch(drop -> drop.length > .36 && drop.ice == 80));
        var debris = new ArrayList<Vec3>();
        assertFalse(ice.hasBreaks());
        grades.set(16, 0);
        grades.parts().getFirst().signal(1 << 15);
        assertTrue(ice.hasBreaks());
        ice.breakRoots(debris::add);
        ice.breakRoots(debris::add);
        var last = ice.drops().getLast();
        assertEquals(List.of(last.root), debris);
        assertEquals(0, last.ice);
        assertEquals(0, last.previous);
        assertEquals(80, ice.drops().getFirst().ice);
        ice.follow(11, LINE);
        assertEquals(0, last.ice);
    }

    @Test void growsOnlyOnExposedPartAndMeltsAfterSnowStops() {
        var ice = new WireIcicles(Vec3.ZERO, END, 17);
        assertFalse(ice.visible());
        for (int i = 0; i < 100; i++) ice.update(i * 10, LINE, pos -> pos.getX() < 8);
        assertTrue(ice.drops().stream().anyMatch(drop -> drop.ice > 0));
        assertTrue(ice.drops().stream().anyMatch(drop -> drop.ice == 0));
        for (var drop : ice.drops()) assertEquals(drop.root.x < 8 ? 80 : 0, drop.ice);
        ice.update(1000, LINE, pos -> false);
        assertTrue(ice.visible());
        assertTrue(ice.drops().stream().anyMatch(drop -> drop.ice == 79));
        for (int i = 1; i <= 80; i++) ice.update(1000 + i * 10, LINE, pos -> false);
        assertFalse(ice.visible());
    }

    @Test void sameStationsOnReseedFollowSagAndSkipVerticalCable() {
        var a = new WireIcicles(Vec3.ZERO, END, 32);
        var b = new WireIcicles(Vec3.ZERO, END, 32);
        a.update(0, LINE, pos -> true);
        b.update(0, List.of(Vec3.ZERO, new Vec3(8,-1,0), END), pos -> true);
        assertEquals(a.drops().size(), b.drops().size());
        for (int i = 0; i < a.drops().size(); i++) {
            var left = a.drops().get(i);
            var right = b.drops().get(i);
            assertEquals(left.root.x, right.root.x, 1e-8);
            assertTrue(right.root.y < 0);
            assertEquals(left.length, right.length);
            assertTrue(left.ice > 0 && left.ice < 80);
        }
        assertTrue(new WireIcicles(Vec3.ZERO, new Vec3(0,10,0), 1).drops().isEmpty());
    }
}
