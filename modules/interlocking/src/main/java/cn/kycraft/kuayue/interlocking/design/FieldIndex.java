package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.signal.SignalModule.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounter;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackInsulator;
import cn.kycraft.kuayue.interlocking.signal.line.InterstationTerminal;
import cn.kycraft.kuayue.interlocking.signal.turnout.LogicalTurnout;
import cn.kycraft.kuayue.interlocking.survey.CreateSurveyRails;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Function;

/** Shared physical survey index and resolver for relay and CBI field adapters in one dimension. */
public final class FieldIndex {
    /** The site data needed to resolve a surveyed device without depending on either plan format. */
    public interface Site {
        InterlockingPlan.Device device();
        SurveyRails.Gate gate();
        List<InterlockingPlan.JointEnd> ends();
        SurveyRails.Point joint();
        int machineSlot();
    }

    /** A live track edge point and its surveyed position and orientation. */
    public record SiteRecord(TrackEdgePoint point, SurveyRails.Point position, boolean forward) {}

    private static final double EPSILON = 0.001;
    private final Map<BlockPos, List<SiteRecord>> sites = new HashMap<>();
    final Map<UUID, TrackCircuitSegment> segments = new HashMap<>();
    private final Map<UUID, SiteRecord> insulators = new HashMap<>();
    private final Map<UUID, Set<UUID>> joints = new HashMap<>();

    // Use the same reference point as exact matching, including turnout stems. Register both
    // sides of a cell boundary to preserve the survey tolerance, even at negative coordinates.
    private void add(SiteRecord site) {
        Vec3 pos = site.position().xyz();
        if (site.point() instanceof LogicalTurnout t) {
            if (t.site == null) return;
            pos = t.site.getLocation();
        }
        for (int x = Mth.floor(pos.x - EPSILON); x <= Mth.floor(pos.x + EPSILON); x++)
            for (int y = Mth.floor(pos.y - EPSILON); y <= Mth.floor(pos.y + EPSILON); y++)
                for (int z = Mth.floor(pos.z - EPSILON); z <= Mth.floor(pos.z + EPSILON); z++)
                    sites.computeIfAbsent(new BlockPos(x, y, z), k -> new ArrayList<>()).add(site);
    }

    /** Scan live field devices in one dimension. The index is a snapshot for one rebind pass. */
    public FieldIndex(String dimension) {
        var data = Lattice.getBean(RailwayManager.class).getData();
        if (data != null) {
            for (var segment : data.getSegments(INSULATOR_SEGMENT_ID)) {
                if (segment instanceof TrackCircuitSegment s) segments.put(s.id(), s);
            }
        }
        for (var graph : Create.RAILWAYS.trackNetworks.values()) {
            for (EdgePointType<? extends TrackEdgePoint> type :
                    List.of(
                            STATION_ENTRY.getEdgePoint().getEntry(),
                            STATION_EXIT.getEdgePoint().getEntry(),
                            SHUNT_SIGNAL.getEdgePoint().getEntry(),
                            PASSING_SIGNAL.getEdgePoint().getEntry(),
                            INSULATOR.getEdgePoint().getEntry(),
                            AXLE_COUNTER.getEdgePoint().getEntry(),
                            TERMINAL.getEntry(),
                            LOGICAL_TURNOUT.getEdgePoint().getEntry())) {
                for (var point : graph.getPoints(type)) {
                    if (point instanceof LogicalTurnout t && !t.linked(graph)) continue;
                    var nodes = point.edgeLocation.map(graph::locateNode);
                    if (nodes.getFirst() == null || nodes.getSecond() == null) continue;
                    var edge = graph.getConnection(nodes);
                    if (edge == null || edge.isInterDimensional()
                            || !edge.node1.getLocation().dimension.location().toString()
                                    .equals(dimension)) continue;
                    var record = new SiteRecord(
                            point,
                            CreateSurveyRails.point(edge, point.getLocationOn(edge)),
                            point.isPrimary(edge.node2) == CreateSurveyRails.positive(edge));
                    add(record);
                    if (point instanceof TrackInsulator joint) {
                        insulators.put(joint.id, record);
                        for (boolean side : List.of(true, false)) {
                            var group = joint.getGroupId(side);
                            if (group != null)
                                joints.computeIfAbsent(group, ignored -> new HashSet<>()).add(joint.id);
                        }
                    }
                }
            }
        }
    }

    /** Build a controlled index for tests without scanning the live railway. */
    public FieldIndex(Collection<? extends SiteRecord> sites,
                      Map<UUID, TrackCircuitSegment> segments,
                      Map<UUID, ? extends SiteRecord> insulators,
                      Map<UUID, Set<UUID>> joints) {
        if (sites != null) sites.forEach(this::add);
        if (segments != null) this.segments.putAll(segments);
        if (insulators != null) this.insulators.putAll(insulators);
        if (joints != null) this.joints.putAll(joints);
    }

    /** Resolve one plan site to a unique live field object; ambiguity or missing proof returns null. */
    public static Object resolve(String key, Site definition,
                                 Function<String, ? extends Site> lookup, FieldIndex index) {
        return resolve(key, definition, lookup, index, FieldIndex::expectedSignalType);
    }

    /** Test seam for signal type registries; production callers use the four-argument overload. */
    public static Object resolve(String key, Site definition,
                                 Function<String, ? extends Site> lookup, FieldIndex index,
                                 Function<SurveyRails.SignalKind, EdgePointType<?>> signalTypes) {
        if (definition == null || index == null) return null;
        var device = definition.device();
        if (device.kind() == InterlockingPlan.Kind.TRACK) {
            var ids = new HashSet<UUID>();
            UUID segment = null;
            for (var end : definition.ends()) {
                var joint = resolve(end.joint(), lookup.apply(end.joint()), lookup, index, signalTypes);
                if (!(joint instanceof TrackInsulator insulator)) return null;
                var record = index.insulators.get(insulator.id);
                if (record == null) return null;
                UUID group = insulator.getGroupId(end.increasing() == record.forward());
                if (group == null || segment != null && !segment.equals(group)) return null;
                segment = group;
                ids.add(insulator.id);
            }
            if (segment == null || !ids.equals(index.joints.get(segment))) return null;
            return index.segments.get(segment);
        }
        var position = device.point();
        if (position == null) return null;
        var gate = definition.gate();
        Object found = null;
        for (var record : index.sites.getOrDefault(BlockPos.containing(position), List.of())) {
            var point = record.point();
            boolean exact = record.position().xyz().distanceToSqr(position) < EPSILON * EPSILON;
            if (gate != null) {
                if (!(point instanceof ConfiguredSignal signal) || !exact
                        || gate.forward() != record.forward()) continue;
                if (point.getType() != signalTypes.apply(gate.kind())
                        || !matchesAddress(gate.point(), record.position())) continue;
                if (gate.configuration() != null
                        && !gate.configuration().equals(signal.configuration())) continue;
            } else if (device.kind() == InterlockingPlan.Kind.POINTS) {
                if (!(point instanceof LogicalTurnout turnout) || !turnout.active()
                        || turnout.site.getLocation().distanceToSqr(position) > EPSILON * EPSILON) continue;
                var drive = turnout.drive(definition.machineSlot());
                if (drive == null) continue;
                if (found != null) return null;
                found = drive;
                continue;
            } else if (device.kind() == InterlockingPlan.Kind.TERMINAL) {
                if (!exact || !(point instanceof InterstationTerminal)
                        || !point.id.toString().equals(key)) continue;
            } else if (device.kind() == InterlockingPlan.Kind.AXLE_COUNTER) {
                if (!(point instanceof AxleCounter) || !exact
                        || !matchesAddress(definition.joint(), record.position())) continue;
            } else {
                if (!(point instanceof TrackInsulator) || !exact
                        || !matchesAddress(definition.joint(), record.position())) continue;
            }
            if (found != null) return null;
            found = point;
        }
        return found;
    }

    private static EdgePointType<?> expectedSignalType(SurveyRails.SignalKind kind) {
        return switch (kind) {
            case ENTRY -> STATION_ENTRY.getEdgePoint().getEntry();
            case EXIT -> STATION_EXIT.getEdgePoint().getEntry();
            case SHUNT -> SHUNT_SIGNAL.getEdgePoint().getEntry();
            default -> PASSING_SIGNAL.getEdgePoint().getEntry();
        };
    }

    private static boolean matchesAddress(SurveyRails.Point expected, SurveyRails.Point actual) {
        return expected == null || expected.address() == null || expected.address().isEmpty()
                || expected.address().equals(actual.address());
    }
}
