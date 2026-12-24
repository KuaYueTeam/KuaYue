package cn.kycraft.kuayue.interlocking.cbi;

import static cn.kycraft.kuayue.interlocking.signal.SignalModule.*;

import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointPosition;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.signal.ConfiguredSignal;
import cn.kycraft.kuayue.interlocking.signal.Filaments;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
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

import java.util.*;

/**
 * Plan B direct field I/O adapter for pure CBI: resolves physical tracks, turnouts, signals,
 * insulators, and terminals directly using public Create/signal APIs with no separate acquisition
 * cabinet.
 *
 * <p>Fail-safe contract: when no {@code distribution_frame} is connected or a device is missing,
 * tracks report {@link Value#UNKNOWN} (red band), points report {@link PointPosition#UNKNOWN}, and
 * signals report no lamp proof.
 */
public final class CbiField {
    private static final int LAMP_PROVED_PERCENT = 30;

    private final Map<String, Object> bound = new HashMap<>();
    private final Set<String> missing = new HashSet<>();
    private final Map<String, Map<String, Integer>> brightness = new HashMap<>();
    boolean rescan = true;

    public record SiteRecord(TrackEdgePoint point, SurveyRails.Point position, boolean forward) {}

    public static final class Index {
        final List<SiteRecord> sites = new ArrayList<>();
        final Map<UUID, TrackCircuitSegment> segments = new HashMap<>();
        final Map<UUID, SiteRecord> insulators = new HashMap<>();
        final Map<UUID, Set<UUID>> joints = new HashMap<>();

        Index(
                List<SiteRecord> sites,
                Map<UUID, TrackCircuitSegment> segments,
                Map<UUID, SiteRecord> insulators,
                Map<UUID, Set<UUID>> joints) {
            if (sites != null) this.sites.addAll(sites);
            if (segments != null) this.segments.putAll(segments);
            if (insulators != null) this.insulators.putAll(insulators);
            if (joints != null) this.joints.putAll(joints);
        }

        public Index(String dimension) {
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
                                TERMINAL.getEntry(),
                                LOGICAL_TURNOUT.getEdgePoint().getEntry())) {
                    for (var point : graph.getPoints(type)) {
                        if (point instanceof LogicalTurnout t && !t.linked(graph)) continue;
                        var nodes = point.edgeLocation.map(graph::locateNode);
                        if (nodes.getFirst() == null || nodes.getSecond() == null) continue;
                        var edge = graph.getConnection(nodes);
                        if (edge == null
                                || edge.isInterDimensional()
                                || !edge.node1
                                        .getLocation()
                                        .dimension
                                        .location()
                                        .toString()
                                        .equals(dimension)) continue;
                        var rec =
                                new SiteRecord(
                                        point,
                                        CreateSurveyRails.point(edge, point.getLocationOn(edge)),
                                        point.isPrimary(edge.node2)
                                                == CreateSurveyRails.positive(edge));
                        sites.add(rec);
                        if (point instanceof TrackInsulator ti) {
                            insulators.put(ti.id, rec);
                            for (boolean side : List.of(true, false)) {
                                var gid = ti.getGroupId(side);
                                if (gid != null) {
                                    joints.computeIfAbsent(gid, x -> new HashSet<>()).add(ti.id);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    public Set<String> missing() {
        return Collections.unmodifiableSet(missing);
    }

    public void rebind(Map<String, CbiPlan.Site> siteDefs, Index index) {
        rescan = false;
        missing.clear();
        var stale = new ArrayList<String>();
        for (var entry : bound.entrySet()) {
            if (!siteDefs.containsKey(entry.getKey())) {
                resetDevice(entry.getValue());
                brightness.remove(entry.getKey());
                stale.add(entry.getKey());
            }
        }
        stale.forEach(bound::remove);
        for (var entry : siteDefs.entrySet()) {
            String key = entry.getKey();
            Object resolved = resolve(key, entry.getValue(), siteDefs, index);
            Object previous = bound.get(key);
            if (resolved == null) {
                missing.add(key);
                if (previous != null) {
                    resetDevice(previous);
                    brightness.remove(key);
                }
                bound.remove(key);
            } else {
                if (previous != null && previous != resolved) {
                    resetDevice(previous);
                    brightness.remove(key);
                }
                bound.put(key, resolved);
            }
        }
    }

    /** Reset all bound field outputs to safe idle and clear engine field inputs on removal/replacement. */
    public void shutdown(CbiRuntimeEngine engine) {
        for (Object obj : bound.values()) {
            resetDevice(obj);
        }
        brightness.clear();
        bound.clear();
        if (engine != null) {
            engine.clearFieldInputs();
        }
    }

    private static void resetDevice(Object obj) {
        if (obj instanceof ConfiguredSignal signal) {
            signal.levels(Map.of());
        } else if (obj instanceof LogicalTurnout.Drive drive) {
            drive.motor.command(0);
        } else if (obj instanceof TrackCircuitSegment seg) {
            seg.codes(Map.of());
        }
    }

    private static EdgePointType<?> expectedSignalType(SurveyRails.SignalKind kind) {
        return switch (kind) {
            case ENTRY -> STATION_ENTRY.getEdgePoint().getEntry();
            case EXIT -> STATION_EXIT.getEdgePoint().getEntry();
            case SHUNT -> SHUNT_SIGNAL.getEdgePoint().getEntry();
            default -> PASSING_SIGNAL.getEdgePoint().getEntry();
        };
    }

    private static boolean matchesSurveyAddress(
            SurveyRails.Point expected, SurveyRails.Point actual) {
        return expected == null
                || expected.address() == null
                || expected.address().isEmpty()
                || expected.address().equals(actual.address());
    }

    static Object resolve(
            String key,
            CbiPlan.Site siteDef,
            Map<String, CbiPlan.Site> all,
            Index index) {
        return resolve(key, siteDef, all, index, CbiField::expectedSignalType);
    }

    static Object resolve(
            String key,
            CbiPlan.Site siteDef,
            Map<String, CbiPlan.Site> all,
            Index index,
            java.util.function.Function<SurveyRails.SignalKind, EdgePointType<?>> signalTypes) {
        if (siteDef == null) return null;
        var d = siteDef.device();
        if (d.kind() == InterlockingPlan.Kind.TRACK) {
            var ids = new HashSet<UUID>();
            UUID segment = null;
            for (var end : siteDef.ends()) {
                var joint = resolve(end.joint(), all.get(end.joint()), all, index, signalTypes);
                if (!(joint instanceof TrackInsulator ti)) return null;
                var rec = index.insulators.get(ti.id);
                UUID group = ti.getGroupId(end.increasing() == rec.forward());
                if (group == null || (segment != null && !segment.equals(group))) return null;
                segment = group;
                ids.add(ti.id);
            }
            if (segment == null || !ids.equals(index.joints.get(segment))) return null;
            return index.segments.get(segment);
        }
        var pos = d.point();
        if (pos == null) return null;
        var gate = siteDef.gate();
        Object found = null;
        for (var rec : index.sites) {
            var tep = rec.point();
            boolean exact = rec.position().xyz().distanceToSqr(pos) < 1e-6;
            if (gate != null) {
                if (!(tep instanceof ConfiguredSignal signal)
                        || !exact
                        || gate.forward() != rec.forward()) continue;
                var expected = signalTypes.apply(gate.kind());
                if (tep.getType() != expected
                        || !matchesSurveyAddress(gate.point(), rec.position())) continue;
                if (gate.configuration() != null
                        && !gate.configuration().equals(signal.configuration())) continue;
            } else if (d.kind() == InterlockingPlan.Kind.POINTS) {
                if (!(tep instanceof LogicalTurnout t)
                        || !t.active()
                        || t.site.getLocation().distanceToSqr(pos) > 1e-6) continue;
                var drive = t.drive(siteDef.machineSlot());
                if (drive == null) continue;
                if (found != null) return null;
                found = drive;
                continue;
            } else if (d.kind() == InterlockingPlan.Kind.TERMINAL) {
                if (!exact || !(tep instanceof InterstationTerminal) || !tep.id.toString().equals(key))
                    continue;
            } else if (d.kind() == InterlockingPlan.Kind.AXLE_COUNTER) {
                if (!(tep instanceof AxleCounter)
                        || !exact
                        || !matchesSurveyAddress(siteDef.joint(), rec.position())) continue;
            } else {
                if (!(tep instanceof TrackInsulator)
                        || !exact
                        || !matchesSurveyAddress(siteDef.joint(), rec.position())) continue;
            }
            if (found != null) return null;
            found = tep;
        }
        return found;
    }

    /** Sample all bound devices into {@code engine}; fail-safe UNKNOWN when frame is disconnected. */
    public void sampleInto(CbiRuntimeEngine engine, boolean frameConnected) {
        if (!frameConnected) {
            engine.clearFieldInputs();
            for (String id : engine.table().signals().keySet()) {
                if (bound.get(id) instanceof ConfiguredSignal signal && !signal.levels().isEmpty())
                    signal.levels(Map.of());
            }
            brightness.clear();
            return;
        }
        var table = engine.table();
        var sites = engine.plan().fieldSites();

        for (String secId : table.sections().keySet()) {
            Object obj = bound.get(secId);
            if (obj instanceof TrackCircuitSegment seg) {
                engine.setSectionOccupied(secId, seg.hasOccupied());
            } else {
                engine.setSectionOccupied(secId, Value.UNKNOWN);
            }
        }

        for (String forkId : table.points().keySet()) {
            Object obj = bound.get(forkId);
            if (obj instanceof LogicalTurnout.Drive drive && drive.active()) {
                var site = sites.get(forkId);
                boolean inverted = site != null && site.inverted();
                boolean[] states = new boolean[3]; // 0=normal, 1=reverse, 2=valid
                drive.motor.feedback(
                        (pin, on) -> {
                            String effective = inverted ? swap(pin) : pin;
                            switch (effective) {
                                case "定位表示" -> states[0] = on;
                                case "反位表示" -> states[1] = on;
                                case "反馈有效" -> states[2] = on;
                                default -> {}
                            }
                        });
                if (!states[2] || states[0] == states[1]) {
                    engine.setPointFeedback(forkId, PointPosition.LOST, Value.of(states[2]));
                } else {
                    engine.setPointFeedback(
                            forkId,
                            states[0] ? PointPosition.NORMAL : PointPosition.REVERSE,
                            Value.ON);
                }
            } else {
                engine.setPointFeedback(forkId, PointPosition.UNKNOWN, Value.UNKNOWN);
            }
        }

        for (String sigId : table.signals().keySet()) {
            Object obj = bound.get(sigId);
            if (obj instanceof ConfiguredSignal signal) {
                var levels = brightness.computeIfAbsent(sigId, k -> new LinkedHashMap<>());
                String aspect = engine.signalAspectCommand(sigId);
                var lit = new TreeSet<String>();
                var entry = table.signals().get(sigId);
                var desired = lampTargets(entry.lamps(), aspect);
                if (engine.isSignalCommandedOpen(sigId)
                        && !canLightAll(signal.configuration(), signal.filaments, desired)) {
                    engine.failSignalDrive(sigId);
                    desired = lampTargets(entry.lamps(), CbiRuntimeEngine.stopAspectFor(entry.kind()));
                }
                for (var col : signal.configuration().columns()) {
                    for (var lamp : col.lamps()) {
                        if (lamp.color() == SignalConfiguration.Color.K) continue;
                        String id = lamp.id();
                        int old = levels.getOrDefault(id, 0);
                        int next = desired.contains(id) ? Math.min(100, old + 15) : Math.max(0, old - 15);
                        if (!signal.filaments.get(id).available()) next = 0;
                        levels.put(id, next);
                        if (next >= LAMP_PROVED_PERCENT) lit.add(id);
                    }
                }
                if (!levels.equals(signal.levels())) signal.levels(levels);
                engine.setSignalFeedback(sigId, lit, Value.ON);
            } else {
                engine.setSignalFeedback(sigId, Set.of(), Value.UNKNOWN);
            }
        }
    }

    /** Push engine drive/code commands back to field devices (safe idle when frame is disconnected). */
    public void publishFrom(CbiRuntimeEngine engine, boolean frameConnected) {
        var sites = engine.plan().fieldSites();
        for (String forkId : engine.table().points().keySet()) {
            Object obj = bound.get(forkId);
            if (!(obj instanceof LogicalTurnout.Drive drive)) continue;
            if (!frameConnected || !drive.active()) {
                drive.motor.command(0);
                continue;
            }
            var site = sites.get(forkId);
            boolean inverted = site != null && site.inverted();
            int mask =
                    switch (engine.pointCommand(forkId)) {
                        case NORMAL -> 1;
                        case REVERSE -> 2;
                        case HOLD -> 0;
                    };
            if (inverted) mask = (mask & 12) | ((mask & 1) << 1) | ((mask & 2) >> 1);
            drive.motor.command(mask);
        }

        for (String secId : engine.table().sections().keySet()) {
            Object obj = bound.get(secId);
            if (!(obj instanceof TrackCircuitSegment seg)) continue;
            String code = frameConnected ? engine.trackCode(secId) : "";
            seg.codes(code.isEmpty() ? Map.of() : Map.of("CBI", code));
        }
    }

    static boolean canLightAll(SignalConfiguration layout, Filaments filaments, Set<String> desired) {
        if (desired.isEmpty()) return false;
        for (String id : desired) {
            if (!filaments.get(id).available()) return false;
            boolean present = false;
            for (var col : layout.columns()) {
                for (var lamp : col.lamps()) {
                    if (lamp.id().equals(id)) present = true;
                }
            }
            if (!present) return false;
        }
        return true;
    }

    /** Resolve a complete aspect against the installed, possibly numbered, lenses. */
    static Set<String> lampTargets(List<String> installed, String aspect) {
        if (aspect == null) return Set.of();
        String colors = switch (aspect) {
            case "H", "A", "B", "L", "U", "UU", "LU", "LL", "HB" -> aspect;
            default -> "";
        };
        var targets = new LinkedHashSet<String>();
        for (int i = 0; i < colors.length(); i++) {
            String color = colors.substring(i, i + 1);
            String lens = installed.stream()
                    .filter(id -> id.startsWith(color) && !targets.contains(id))
                    .findFirst().orElse(null);
            if (lens == null) return Set.of();
            targets.add(lens);
        }
        return targets;
    }

    private static String swap(String pin) {
        return switch (pin) {
            case "定位表示" -> "反位表示";
            case "反位表示" -> "定位表示";
            default -> pin;
        };
    }
}
