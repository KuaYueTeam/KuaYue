package cn.kycraft.kuayue.overhead_line.block.support;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.CONTACT_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.MESSENGER_BONE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.ELECTRONIC_WIRE;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.OVERHEAD_LINE_WIRE;
import static org.junit.jupiter.api.Assertions.*;

class EndWeightTopologyTest {
    private static final BlockPos A = new BlockPos(0, 64, 0);
    private static final BlockPos B = new BlockPos(10, 64, 0);
    private static final BlockPos C = new BlockPos(20, 64, 0);
    private static final String LEFT = OverheadSupportType.armBone(MESSENGER_BONE, 0);
    private static final String RIGHT = OverheadSupportType.armBone(MESSENGER_BONE, 1);
    private static final String CONTACT_LEFT = OverheadSupportType.armBone(CONTACT_BONE, 0);
    private static final String CONTACT_RIGHT = OverheadSupportType.armBone(CONTACT_BONE, 1);

    @Test void combinedSpanHasBothPhysicalSides() {
        var from = new OverheadLineEndpoint(Level.OVERWORLD, A, MESSENGER_BONE, CONTACT_BONE);
        var to = new OverheadLineEndpoint(Level.OVERWORLD, B, MESSENGER_BONE, CONTACT_BONE);
        var combined = new OverheadLineConnection(from, to, OVERHEAD_LINE_WIRE,
                OVERHEAD_LINE_WIRE.primaryMaterial(), false, new WireSpanSimulation.Installation(10, 10, List.of()));
        assertEquals(1, graph(0, List.of(combined)).get(node(0, A, CONTACT_BONE)).size());
        assertEquals(1, graph(1, List.of(combined)).get(node(1, A, MESSENGER_BONE)).size());
    }

    @Test
    void ropesFollowTraysAcrossConnectionAndLoadChanges() {
        for (int mask = 0; mask < 16; mask++) {
            EndWeight weight = new EndWeight();
            for (int i = 0; i < 2; i++) {
                weight.groups[i].connected = (mask & (1 << i)) != 0;
                weight.groups[i].count = (mask >> (2 + i)) & 1;
            }
            var parts = weight.layers(new org.joml.Matrix4f(), Double.NaN).stream()
                    .map(layer -> layer.model().getPath())
                    .map(path -> path.substring(path.lastIndexOf('/') + 1)).toList();
            boolean single = (mask & 3) == 1;
            assertEquals(parts.contains("left.bbmodel"), parts.contains(single ? "rope_s.geo.json" : "rope_c.geo.json"));
            assertEquals(parts.contains("right.bbmodel"), parts.contains("rope_m.geo.json"));
            assertEquals(parts.stream().filter(name -> name.equals("left.bbmodel") || name.equals("right.bbmodel")).count(),
                    parts.stream().filter(name -> name.startsWith("rope_")).count(), "mask=" + mask);
        }
    }

    private static OverheadLineEndpoint endpoint(BlockPos pos, String bone) {
        return new OverheadLineEndpoint(Level.OVERWORLD, pos, bone, null);
    }

    private static OverheadLineConnection link(OverheadLineEndpoint from, OverheadLineEndpoint to,
                                               OverheadLineWireKind kind) {
        return new OverheadLineConnection(from, to, kind, kind.primaryMaterial(), false, 0.016,
                new WireSpanSimulation.Installation(10, 0, List.of()));
    }

    private static OverheadLineAnchors.Resolved resolved(OverheadLineEndpoint endpoint) {
        double z = endpoint.blockPos().getZ() + .5
                + (endpoint.bone().endsWith("_left") ? -.4 : endpoint.bone().endsWith("_right") ? .4 : 0);
        return new OverheadLineAnchors.Resolved(
                new Vec3(endpoint.blockPos().getX() + .5, 66, z), null, 8, false);
    }

    private static final EndWeight.GeometryLookup LOADED =
            (endpoint, kind) -> resolved(endpoint);

    private static Map<EndWeight.AnchorKey, List<EndWeight.SideEdge>> graph(
            int group, List<OverheadLineConnection> links) {
        return EndWeight.buildGraph(links, group, LOADED, Set.of());
    }

    private static EndWeight.AnchorKey node(int group, BlockPos pos, String bone) {
        return new EndWeight.AnchorKey(group, pos, bone);
    }

    private static EndWeight.Walk walk(Map<EndWeight.AnchorKey, List<EndWeight.SideEdge>> graph,
                                       int group, EndWeight.AnchorKey start) {
        return EndWeight.walk(graph, start, group, ignored -> EndWeight.Stop.CONTINUE);
    }

    @Test
    void leftAndRightHangersOnOneSupportStayIndependent() {
        var leftLink = link(endpoint(A, LEFT), endpoint(B, LEFT), OVERHEAD_LINE_WIRE);
        var rightLink = link(endpoint(A, RIGHT), endpoint(C, RIGHT), OVERHEAD_LINE_WIRE);
        var graph = graph(1, List.of(leftLink, rightLink));
        assertTrue(graph.containsKey(node(1, A, LEFT)));
        assertTrue(graph.containsKey(node(1, A, RIGHT)));

        var left = walk(graph, 1, node(1, A, LEFT));
        assertNull(left.status());
        assertEquals(List.of(leftLink), left.path());
        var right = walk(graph, 1, node(1, A, RIGHT));
        assertNull(right.status());
        assertEquals(List.of(rightLink), right.path());
    }

    @Test
    void sameArmContinuationPassesThroughTheMatchingPhysicalAnchor() {
        var first = link(endpoint(A, LEFT), endpoint(B, LEFT), OVERHEAD_LINE_WIRE);
        var second = link(endpoint(B, LEFT), endpoint(C, LEFT), OVERHEAD_LINE_WIRE);
        var graph = graph(1, List.of(first, second));
        var result = walk(graph, 1, node(1, A, LEFT));
        assertNull(result.status());
        assertEquals(List.of(first, second), result.path());
        assertEquals(2, result.spans().size());
    }

    @Test
    void parallelArmsContinueWithoutCrossingOrFalseBranch() {
        var leftFirst = link(endpoint(A, LEFT), endpoint(B, LEFT), OVERHEAD_LINE_WIRE);
        var leftSecond = link(endpoint(B, LEFT), endpoint(C, LEFT), OVERHEAD_LINE_WIRE);
        var rightFirst = link(endpoint(A, RIGHT), endpoint(B, RIGHT), OVERHEAD_LINE_WIRE);
        var rightSecond = link(endpoint(B, RIGHT), endpoint(C, RIGHT), OVERHEAD_LINE_WIRE);
        var graph = graph(1, List.of(leftFirst, leftSecond, rightFirst, rightSecond));

        var left = walk(graph, 1, node(1, A, LEFT));
        assertNull(left.status());
        assertEquals(List.of(leftFirst, leftSecond), left.path());
        var right = walk(graph, 1, node(1, A, RIGHT));
        assertNull(right.status());
        assertEquals(List.of(rightFirst, rightSecond), right.path());
    }

    @Test
    void twoEdgesToTheSameNeighborBlockAreFilteredByEdgeIdentity() {
        // A-left -> B-left, plus B-left -> A-right. On leaving B-left the reverse edge returns to
        // block A, but the second edge also goes to block A on its other hanger and must be followed.
        var first = link(endpoint(A, LEFT), endpoint(B, LEFT), OVERHEAD_LINE_WIRE);
        var second = link(endpoint(A, RIGHT), endpoint(B, LEFT), OVERHEAD_LINE_WIRE);
        var graph = graph(1, List.of(first, second));
        var result = walk(graph, 1, node(1, A, LEFT));
        assertNull(result.status());
        assertEquals(List.of(first, second), result.path());
        assertEquals(2, result.spans().size());
    }

    @Test
    void twoWiresFromTheSamePhysicalAnchorStillReportBranch() {
        var first = link(endpoint(A, LEFT), endpoint(B, LEFT), OVERHEAD_LINE_WIRE);
        var second = link(endpoint(A, LEFT), endpoint(C, RIGHT), OVERHEAD_LINE_WIRE);
        var graph = graph(1, List.of(first, second));
        var result = walk(graph, 1, node(1, A, LEFT));
        assertEquals("BRANCH", result.status());
    }

    @Test
    void contactSideAlsoKeepsHangersIndependent() {
        var left = link(endpoint(A, CONTACT_LEFT), endpoint(B, CONTACT_LEFT), ELECTRONIC_WIRE);
        var right = link(endpoint(A, CONTACT_RIGHT), endpoint(C, CONTACT_RIGHT), ELECTRONIC_WIRE);
        var graph = graph(0, List.of(left, right));
        var leftWalk = walk(graph, 0, node(0, A, CONTACT_LEFT));
        assertNull(leftWalk.status());
        assertEquals(List.of(left), leftWalk.path());
        var rightWalk = walk(graph, 0, node(0, A, CONTACT_RIGHT));
        assertNull(rightWalk.status());
        assertEquals(List.of(right), rightWalk.path());
    }

    @Test
    void unloadedRemoteChunkKeepsConnectionAndReferenceThenReloads() {
        var wire = link(endpoint(A, LEFT), endpoint(B, LEFT), OVERHEAD_LINE_WIRE);
        BiFunction<OverheadLineEndpoint, OverheadLineWireKind, OverheadLineAnchors.Resolved> unloaded =
                (endpoint, kind) -> endpoint.blockPos().equals(B) ? null : resolved(endpoint);
        var offline = EndWeight.buildGraph(List.of(wire), 1, unloaded::apply, Set.of());
        var start = node(1, A, LEFT);
        var edges = offline.get(start);
        assertNotNull(edges);
        assertEquals(1, edges.size());
        assertFalse(edges.getFirst().loaded(), "wire exists while its far geometry is unavailable");
        var group = new EndWeight.Group();
        group.reference = 12.5;
        var wires = List.of(new EndWeight.Link(wire.kind(), false, true));
        assertTrue(EndWeight.begin(group, wires, 1), "unloaded wire still counts as connected");
        assertEquals(12.5, group.reference, 0.0, "reference must survive an unloaded neighbor");
        assertEquals("UNLOADED", walk(offline, 1, start).status());

        var reloaded = graph(1, List.of(wire));
        var result = walk(reloaded, 1, start);
        assertNull(result.status());
        assertEquals(List.of(wire), result.path());
        assertEquals(1, result.spans().size());
        assertTrue(edges.getFirst().loaded() == false && reloaded.get(start).getFirst().loaded());
    }
}
