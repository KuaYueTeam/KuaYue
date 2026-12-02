package cn.kycraft.kuayue.overhead_line.render;

import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OverheadLineCurveGeneratorTest {
    @Test
    void overheadWireHasStraightContactAndMidspanDropper() {
        var curve = OverheadLineCurveGenerator.generate(new Vec3(0, 20, 0), new Vec3(10, 20, 0),
                OverheadLineWireKind.OVERHEAD_LINE_WIRE);
        var segments = curve.segments();
        assertEquals(4, segments.size());
        var dropper = segments.get(1);
        assertPoint(new Vec3(5, 20, 0), center(dropper, 0));
        assertPoint(new Vec3(5, 21.1, 0), center(dropper, 4));
        assertPoint(new Vec3(0, 20, 0), center(segments.getLast(), 0));
        assertPoint(new Vec3(10, 20, 0), center(segments.getLast(), 4));
    }

    @Test
    void electronicWireMatchesLegacySymmetricCoshAndBothEndpoints() {
        var from = new Vec3(0, 20, 0);
        var to = new Vec3(12, 20, 16);
        var segments = OverheadLineCurveGenerator.generate(from, to, OverheadLineWireKind.ELECTRONIC_WIRE).segments();
        assertEquals(100, segments.size());
        double lowPoint = 20 + 300 * (1 - Math.cosh(10.0 / 300));
        assertPoint(new Vec3(6, lowPoint, 8), center(segments.get(49), 4));
        assertPoint(from, center(segments.getFirst(), 0));
        assertPoint(to, center(segments.getLast(), 4));
    }

    private static Vec3 center(RenderCurve.Segment segment, int index) {
        return segment.corner(index).lerp(segment.corner(index + 2), 0.5);
    }

    private static void assertPoint(Vec3 expected, Vec3 actual) {
        assertEquals(expected.x, actual.x, 1e-9);
        assertEquals(expected.y, actual.y, 1e-9);
        assertEquals(expected.z, actual.z, 1e-9);
    }
}
