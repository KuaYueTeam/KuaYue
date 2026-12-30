package cn.kycraft.kuayue.overhead_line.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WireMeshGeneratorTest {
    private static final double EPSILON = 1.0e-8;
    private static final int COLOR = 0x7F2345AB;

    @Test
    void fittingCutsOnlyTheIntervalBetweenItsSocketsInEitherOrientation() {
        Vec3 axis = new Vec3(3, .5, -4).normalize();
        var curve = WireMeshGenerator.generate(List.of(Vec3.ZERO, axis.scale(10)), COLOR);
        for (Vec3 direction : List.of(axis, axis.reverse())) {
            var cut = WireMeshGenerator.cut(curve, axis.scale(3), direction, .75);
            var runs = WireMeshGenerator.cut(cut, axis.scale(7), direction, .5).wireRuns();
            assertEquals(3, runs.size());
            assertPoint(Vec3.ZERO, runs.getFirst().from());
            assertPoint(axis.scale(2.25), runs.getFirst().to());
            assertPoint(axis.scale(3.75), runs.get(1).from());
            assertPoint(axis.scale(6.5), runs.get(1).to());
            assertPoint(axis.scale(7.5), runs.getLast().from());
            assertPoint(axis.scale(10), runs.getLast().to());
        }
    }

    @Test
    void arcLengthGridCarriesThroughAnUnevenBendAndKeepsTheShortTail() {
        var input = List.of(Vec3.ZERO, new Vec3(0.008, 0, 0), new Vec3(0.008, 0.020, 0));
        var curve = WireMeshGenerator.generate(input, COLOR);
        assertEquals(curve.wireRuns(), WireMeshGenerator.generate(input, COLOR).wireRuns());
        assertEquals(2, curve.wireRuns().size());
        var first = curve.wireRuns().getFirst();
        var second = curve.wireRuns().getLast();
        assertPoint(Vec3.ZERO, first.from());
        assertPoint(new Vec3(0.010, 0, 0), first.to());
        assertPoint(new Vec3(0.008, 0.002, 0), second.from());
        assertPoint(input.getLast(), second.to());
        assertEquals(-0.005, curve.bounds().minY, EPSILON);
        assertEquals(0.020, curve.bounds().maxY, EPSILON);
        assertEquals(-0.005, curve.bounds().minZ, EPSILON);
        assertEquals(0.005, curve.bounds().maxZ, EPSILON);
    }

    @Test
    void collinearCubesWithAnUnevenTailHaveOneShellAndABoundedVertexCount() {
        Vec3 start = new Vec3(30_000_000, 45, -30_000_000);
        Vec3 mid = start.add(180, 0, 240);
        // Keep the 3:4 direction exact even at world-border coordinates.
        Vec3 end = start.add(300.00146484375, 0, 400.001953125);
        var curve = WireMeshGenerator.generate(List.of(start, start, mid, end), COLOR);
        assertEquals(1, curve.wireRuns().size());
        var run = curve.wireRuns().getFirst();
        assertPoint(start, run.from());
        assertPoint(end, run.to());
        assertTrue(curve.lightStrips(run) > 1);
        assertTrue(curve.lightStrips(run) <= 64);
        var vertices = render(curve, start, 712);
        assertEquals(curve.lightStrips(run) * 16 + 8, vertices.size());
    }

    @Test
    void tinyWorldBorderSpanEmitsAFullColoredCubeWithOutwardWinding() {
        Vec3 center = new Vec3(29_999_999, 90, -29_999_999);
        var curve = WireMeshGenerator.generate(List.of(center.add(0, -0.0001, 0), center, center.add(0, 0.0001, 0)), COLOR);
        var vertices = render(curve, center, 457);
        assertEquals(24, vertices.size());
        for (int i = 0; i < vertices.size(); i += 4) {
            var a = vertices.get(i);
            var b = vertices.get(i + 1);
            var d = vertices.get(i + 3);
            Vec3 ab = b.position.subtract(a.position);
            Vec3 ad = d.position.subtract(a.position);
            assertEquals(0.010, ab.length(), EPSILON);
            assertEquals(0.010, ad.length(), EPSILON);
            assertEquals(1.0, a.normal.length(), EPSILON);
            assertTrue(ab.cross(ad).dot(a.normal) > 0);
            assertTrue(a.position.dot(a.normal) > 0);
        }
        for (var vertex : vertices) {
            assertEquals(COLOR, vertex.color);
            assertEquals(457, vertex.light);
            assertEquals(0.005, Math.abs(vertex.position.x), EPSILON);
            assertEquals(0.005, Math.abs(vertex.position.y), EPSILON);
            assertEquals(0.005, Math.abs(vertex.position.z), EPSILON);
        }
    }

    @Test
    void twoMeshesKeepTheirOwnWireDiametersInBoundsAndVertices() {
        var input = List.of(new Vec3(-0.001, 0, 0), new Vec3(0.001, 0, 0));
        var thin = WireMeshGenerator.generate(input, COLOR, 0.005);
        var thick = WireMeshGenerator.generate(input, COLOR, 0.02);

        assertWireDiameter(thin, 0.005);
        assertWireDiameter(thick, 0.02);
    }

    @Test
    void degenerateAndNonFiniteInputsHaveFiniteEmptyGeometry() {
        var point = new Vec3(2, 3, 4);
        for (List<Vec3> input : List.of(List.<Vec3>of(), List.of(point), List.of(point, point),
                List.of(point, new Vec3(Double.NaN, 0, 0)))) {
            var curve = WireMeshGenerator.generate(input, COLOR);
            assertTrue(curve.wireRuns().isEmpty());
            assertFalse(curve.bounds().hasNaN());
        }
    }

    private static void assertWireDiameter(RenderCurve curve, double size) {
        var bounds = curve.bounds();
        assertEquals(size, bounds.maxX - bounds.minX, EPSILON);
        assertEquals(size, bounds.maxY - bounds.minY, EPSILON);
        assertEquals(size, bounds.maxZ - bounds.minZ, EPSILON);
        var vertices = render(curve, Vec3.ZERO, 457);
        assertEquals(24, vertices.size());
        for (var vertex : vertices) {
            assertEquals(size / 2, Math.abs(vertex.position.x), EPSILON);
            assertEquals(size / 2, Math.abs(vertex.position.y), EPSILON);
            assertEquals(size / 2, Math.abs(vertex.position.z), EPSILON);
        }
    }

    private static List<Vertex> render(RenderCurve curve, Vec3 camera, int light) {
        var consumer = new RecordingConsumer();
        CachedCurveRenderer.renderWire(curve, new PoseStack().last(), consumer, camera, pos -> light);
        return consumer.vertices;
    }

    private static void assertPoint(Vec3 expected, Vec3 actual) {
        assertEquals(expected.x, actual.x, EPSILON);
        assertEquals(expected.y, actual.y, EPSILON);
        assertEquals(expected.z, actual.z, EPSILON);
    }

    private record Vertex(Vec3 position, int color, int light, Vec3 normal) {}

    private static final class RecordingConsumer implements VertexConsumer {
        final List<Vertex> vertices = new ArrayList<>();

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light,
                              float nx, float ny, float nz) {
            vertices.add(new Vertex(new Vec3(x, y, z), color, light, new Vec3(nx, ny, nz)));
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) { throw new AssertionError(); }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) { throw new AssertionError(); }

        @Override
        public VertexConsumer setUv(float u, float v) { throw new AssertionError(); }

        @Override
        public VertexConsumer setUv1(int u, int v) { throw new AssertionError(); }

        @Override
        public VertexConsumer setUv2(int u, int v) { throw new AssertionError(); }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) { throw new AssertionError(); }
    }
}
