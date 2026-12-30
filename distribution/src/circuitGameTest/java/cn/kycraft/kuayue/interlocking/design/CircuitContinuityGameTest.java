package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.cbi.CbiPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Device;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.JointEnd;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.signal.SignalModule;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulator;
import cn.kycraft.kuayue.interlocking.survey.CreateSurveyRails;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.signal.SignalPropagator;
import com.simibubi.create.content.trains.track.TrackMaterial;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.*;

/** Uses Create's live edge points, propagation and the shared 6502/CBI field resolver. */
@PrefixGameTestTemplate(false)
public final class CircuitContinuityGameTest {
    private static final JointEnd LEFT = new JointEnd("A", true);
    private static final JointEnd RIGHT = new JointEnd("B", false);

    private static TrackNodeLocation.DiscoveredLocation node(TrackGraph g, ServerLevel level, Vec3 pos) {
        var node = new TrackNodeLocation.DiscoveredLocation(level, pos)
                .materialA(TrackMaterial.ANDESITE).withNormal(new Vec3(0, 1, 0));
        g.createNodeIfAbsent(node);
        return node;
    }

    private static TrackInsulator install(TrackGraph graph, TrackNodeLocation from,
                                          TrackNodeLocation to, double distance) {
        var type = SignalModule.INSULATOR.getEdgePoint().getEntry();
        var joint = type.create();
        joint.setId(UUID.randomUUID());
        joint.setLocation(Couple.create(from, to), distance);
        joint.blockEntityDimension = from.dimension;
        joint.blockEntityPos = BlockPos.containing(from.getLocation());
        graph.addPoint(type, joint);
        return joint;
    }

    private static CbiPlan.Site site(String id, TrackGraph graph, TrackInsulator joint) {
        var edge = graph.getConnection(joint.edgeLocation.map(graph::locateNode));
        var point = CreateSurveyRails.point(edge, joint.getLocationOn(edge));
        return new CbiPlan.Site(new Device(id, Kind.JOINT, "A", id, point.xyz()),
                null, List.of(), point, 0, false, null);
    }

    private static TrackCircuitSegment resolve(ServerLevel level, Map<String, CbiPlan.Site> sites,
                                                JointEnd... ends) {
        var track = new CbiPlan.Site(new Device("3G", Kind.TRACK, "A", "3G", null),
                null, List.of(ends), null, 0, false, null);
        return (TrackCircuitSegment) FieldIndex.resolve("3G", track, sites::get,
                new FieldIndex(level.dimension().location().toString()));
    }

    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 160)
    public static void splitAndRejoinReverseMountedJoints(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(BlockPos.ZERO).above(30).getBottomCenter();
        var graph = new TrackGraph();
        Create.RAILWAYS.putGraphWithDefaultGroup(graph);
        try {
            var west = node(graph, level, pos);
            var east = node(graph, level, pos.add(20, 0, 0));
            graph.connectNodes(level, west, east, null);
            var a = install(graph, west, east, 4);
            var b = install(graph, east, west, 4);
            graph.tickPoints(true);
            var sites = Map.of("A", site("A", graph, a), "B", site("B", graph, b));
            h.assertTrue(resolve(level, sites) == null, "不能把无端点区段判空闲");
            var whole = resolve(level, sites, LEFT, RIGHT);
            h.assertTrue(whole != null && whole == resolve(level, sites, LEFT), "反装绝缘节应接入同一区段");
            whole.codes(Map.of("up", "L"));
            var type = SignalModule.INSULATOR.getEdgePoint().getEntry();
            var middle = install(graph, west, east, 10);
            graph.tickPoints(true);
            h.assertTrue(whole.isAbnormal() && whole.codes().isEmpty(), "旧区段退出必须立即停码");
            h.assertTrue(resolve(level, sites, LEFT, RIGHT) == null, "不能用半段代替原区段");
            var left = resolve(level, sites, LEFT);
            var right = resolve(level, sites, RIGHT);
            h.assertTrue(left != null && right != null && left != right, "单端区段跟随各自的设计侧");
            graph.removePoint(type, middle.id);
            graph.tickPoints(true);
            h.assertTrue(resolve(level, sites, LEFT, RIGHT) != null, "撤除中间绝缘后应恢复");
            graph.removePoint(type, b.id);
            graph.tickPoints(true);
            h.assertTrue(resolve(level, sites, LEFT, RIGHT) == null, "缺失原端点时不得接入");
            install(graph, west, east, 16);
            graph.tickPoints(true);
            h.assertTrue(resolve(level, sites, LEFT, RIGHT) != null, "原位重装后自动恢复");
        } finally {
            Create.RAILWAYS.removeGraphAndGroup(graph);
        }
        h.succeed();
    }

    @GameTest(templateNamespace = "kuayue", template = "circuit_probe", timeoutTicks = 160)
    public static void additionalBranchPreservesDesignedCircuit(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(BlockPos.ZERO).above(40).getBottomCenter();
        var graph = new TrackGraph();
        Create.RAILWAYS.putGraphWithDefaultGroup(graph);
        try {
            var west = node(graph, level, pos.add(-10, 0, 0));
            var fork = node(graph, level, pos);
            var bridge = node(graph, level, pos.add(10, 0, 0));
            var east = node(graph, level, pos.add(20, 0, 0));
            graph.connectNodes(level, west, fork, null);
            graph.connectNodes(level, fork, bridge, null);
            graph.connectNodes(level, bridge, east, null);
            var a = install(graph, west, fork, 4);
            var b = install(graph, east, bridge, 4);
            graph.tickPoints(true);
            var sites = Map.of("A", site("A", graph, a), "B", site("B", graph, b));
            h.assertTrue(resolve(level, sites, LEFT, RIGHT) != null, "原设计区段不可用");
            var branch = node(graph, level, pos.add(0, 0, 10));
            graph.connectNodes(level, fork, branch, null);
            var extra = install(graph, fork, branch, 6);
            graph.tickPoints(true);
            var live = resolve(level, sites, LEFT, RIGHT);
            h.assertTrue(live != null && live.id().equals(extra.getGroupId(false)),
                    "支线新端点应加入同一区段，不应使原区段失效");
            long generation = TrackInsulator.circuitGeneration();
            graph.disconnectNodes(graph.locateNode(fork), graph.locateNode(bridge));
            h.assertTrue(TrackInsulator.circuitGeneration() != generation, "断轨没有通知联锁重扫");
            h.assertTrue(resolve(level, sites, LEFT, RIGHT) == null, "重建中不得使用旧区段");
            graph.tickPoints(true);
            h.assertTrue(resolve(level, sites, LEFT, RIGHT) == null, "断轨后两端不能仍然连通");
            graph.connectNodes(level, fork, bridge, null);
            SignalPropagator.notifySignalsOfNewNode(graph, graph.locateNode(bridge));
            graph.tickPoints(true);
            h.assertTrue(resolve(level, sites, LEFT, RIGHT) != null, "补轨后应自动重新接入");
        } finally {
            Create.RAILWAYS.removeGraphAndGroup(graph);
        }
        h.succeed();
    }
}
