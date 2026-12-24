package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static cn.kycraft.kuayue.interlocking.signal.SignalModule.*;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.signal.*;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounter;
import cn.kycraft.kuayue.interlocking.signal.circuit.*;
import cn.kycraft.kuayue.interlocking.signal.line.InterstationTerminal;
import cn.kycraft.kuayue.interlocking.signal.turnout.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Shared physical field layer reused by both 6502 ({@link RelayPlant} via {@link RelayField}) and
 * future pure CBI ({@code CbiPlant}). Deliberately carries no cross-interlocking ownership lock.
 */
final class InterlockingField {
    static final String LOST = "信号线有些松动，请检查设备是否存在或连接是否紧密";

    final Set<String> changing = new HashSet<>(), flashing = new HashSet<>();
    final Map<String, LampFeed> feeds = new HashMap<>();
    final Map<String, Object> bound = new HashMap<>();
    final Map<String, Map<String, Integer>> brightness = new HashMap<>();
    final Set<String> missing = new HashSet<>();
    boolean rescan = true, lightChanged;

    static boolean ok(int percent) {
        return percent >= 30;
    }

    static int level(int old, boolean lit) {
        return lit ? Math.min(100, old + 15) : Math.max(0, old - 15);
    }

    record Site(
            TrackEdgePoint point, SurveyRails.Point position, boolean forward, Vec3 a, Vec3 b) {}

    static class Index {
        final List<Site> sites = new ArrayList<>();
        final Map<UUID, TrackCircuitSegment> segments = new HashMap<>();
        final Map<UUID, Site> insulators = new HashMap<>();
        final Map<UUID, Set<UUID>> joints = new HashMap<>();

        Index(String dimension) {
            var data = Lattice.getBean(RailwayManager.class).getData();
            if (data != null)
                for (var segment : data.getSegments(INSULATOR_SEGMENT_ID))
                    if (segment instanceof TrackCircuitSegment s) segments.put(s.id(), s);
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
                        sites.add(
                                new Site(
                                        point,
                                        CreateSurveyRails.point(edge, point.getLocationOn(edge)),
                                        point.isPrimary(edge.node2)
                                                == CreateSurveyRails.positive(edge),
                                        edge.node1.getLocation().getLocation(),
                                        edge.node2.getLocation().getLocation()));
                        if (point instanceof TrackInsulator)
                            insulators.put(point.id, sites.getLast());
                        if (point instanceof TrackInsulator joint)
                            for (boolean side : List.of(true, false)) {
                                var id = joint.getGroupId(side);
                                if (id != null)
                                    joints.computeIfAbsent(id, x -> new HashSet<>()).add(point.id);
                            }
                    }
                }
            }
        }
    }

    static Object resolve(
            String key,
            RelayPlan.Site siteDefinition,
            Function<String, RelayPlan.Site> lookup,
            Index index) {
        if (siteDefinition == null) return null;
        var d = siteDefinition.device();
        if (d.kind() == InterlockingPlan.Kind.TRACK) {
            var ids = new HashSet<UUID>();
            UUID segment = null;
            for (var end : siteDefinition.ends()) {
                var joint = resolve(end.joint(), lookup.apply(end.joint()), lookup, index);
                if (!(joint instanceof TrackInsulator t)) return null;
                var site = index.insulators.get(t.id);
                UUID group = t.getGroupId(end.increasing() == site.forward());
                if (group == null || segment != null && !segment.equals(group)) return null;
                segment = group;
                ids.add(t.id);
            }
            if (segment == null || !ids.equals(index.joints.get(segment))) return null;
            return index.segments.get(segment);
        }
        var gate = siteDefinition.gate();
        var pos = d.point();
        if (pos == null) return null;
        Object found = null;
        for (var site : index.sites) {
            var tep = site.point();
            boolean exact = site.position.xyz().distanceToSqr(pos) < 1e-6;
            if (gate != null) {
                if (!(tep instanceof ConfiguredSignal signal)
                        || !exact
                        || gate.forward() != site.forward) continue;
                var expected =
                        switch (gate.kind()) {
                            case ENTRY -> STATION_ENTRY.getEdgePoint().getEntry();
                            case EXIT -> STATION_EXIT.getEdgePoint().getEntry();
                            case SHUNT -> SHUNT_SIGNAL.getEdgePoint().getEntry();
                            default -> PASSING_SIGNAL.getEdgePoint().getEntry();
                        };
                if (tep.getType() != expected
                        || !gate.point().address().isEmpty()
                                && !gate.point().address().equals(site.position.address()))
                    continue;
                if (gate.configuration() != null
                        && !gate.configuration().equals(signal.configuration())) continue;
            } else if (d.kind() == InterlockingPlan.Kind.POINTS) {
                if (!(tep instanceof LogicalTurnout t)
                        || !t.active()
                        || t.site.getLocation().distanceToSqr(pos) > 1e-6) continue;
                var drive = t.drive(siteDefinition.machineSlot());
                if (drive == null) continue;
                if (found != null) return null;
                found = drive;
                continue;
            } else if (d.kind() == InterlockingPlan.Kind.TERMINAL) {
                if (!exact
                        || !(tep instanceof InterstationTerminal)
                        || !tep.id.toString().equals(key)) continue;
            } else if (d.kind() == InterlockingPlan.Kind.AXLE_COUNTER) {
                if (!(tep instanceof AxleCounter) || !exact) continue;
                var mark = siteDefinition.joint();
                if (mark != null
                        && !mark.address().isEmpty()
                        && !mark.address().equals(site.position.address())) continue;
            } else {
                if (!(tep instanceof TrackInsulator) || !exact) continue;
                var mark = siteDefinition.joint();
                if (mark != null
                        && !mark.address().isEmpty()
                        && !mark.address().equals(site.position.address())) continue;
            }
            if (found != null) return null;
            found = tep;
        }
        return found;
    }

    @Nullable
    static UUID physicalId(Object obj) {
        if (obj instanceof TrackEdgePoint p) return p.id;
        if (obj instanceof LogicalTurnout.Drive d) return d.group().id;
        if (obj instanceof TrackCircuitSegment s) return s.id();
        return null;
    }

    Set<UUID> boundPhysicalIds() {
        var ids = new HashSet<UUID>();
        for (var obj : bound.values()) {
            UUID pid = physicalId(obj);
            if (pid != null) ids.add(pid);
        }
        return ids;
    }

    boolean rebindKey(String key, Object value) {
        if (value == null) missing.add(key);
        else missing.remove(key);
        if (bound.get(key) != value) {
            if (bound.containsKey(key)) brightness.remove(key);
            reset(key);
            if (value != null) {
                bound.put(key, value);
                changing.add(key);
            }
            return true;
        }
        return false;
    }

    void clear(String key) {
        reset(key);
        missing.remove(key);
        brightness.remove(key);
    }

    void reset(String key) {
        changing.remove(key);
        flashing.remove(key);
        feeds.remove(key);
        Object old = bound.remove(key);
        if (old instanceof ConfiguredSignal s) s.levels(Map.of());
        if (old instanceof LogicalTurnout.Drive t) t.motor.command(0);
        if (old instanceof TrackCircuitSegment t) t.codes(Map.of());
    }

    void restoreSignalSnapshot(
            String key, ObjectSchema schema, BiConsumer<String, Value> sink) {
        var feed = feeds.computeIfAbsent(key, k -> new LampFeed());
        var saved = brightness.getOrDefault(key, Map.of());
        var live = new HashSet<String>();
        saved.forEach(
                (lens, lv) -> {
                    if (feed.feedback(lens, lv)) live.add(lens);
                });
        var contacts = schema.signalFeedback(live);
        // A saved brightness snapshot has no flash phase or lamp command. Restore
        // the individual contacts, then wait for sampleSignals to prove the aspect.
        contacts.put("开放", false);
        for (var aspect : ObjectSchema.ASPECTS)
            if (!aspect.equals("显示 H")) contacts.put(aspect, false);
        contacts.forEach((k, v) -> sink.accept(k, Value.of(v)));
        writeIndicatorFeedback(saved, sink);
    }

    void sampleSignal(
            String key,
            ConfiguredSignal signal,
            ObjectSchema schema,
            long now,
            boolean wired,
            Map<String, String> command,
            int indicatorCount,
            int selected,
            BiConsumer<String, Value> sink) {
        var feed = feeds.computeIfAbsent(key, k -> new LampFeed());
        var faults = signal.filaments;
        if (!changing.remove(key) && !flashing.contains(key) && feed.revision == faults.revision())
            return;
        feed.revision = faults.revision();
        boolean broken = false, flashingYellow = false;
        flashing.remove(key);
        var levels = brightness.computeIfAbsent(key, x -> new LinkedHashMap<>());
        var activeCommand = wired ? command : Map.<String, String>of();
        var live = new HashSet<String>();
        for (var col : signal.configuration().columns())
            for (var lamp : col.lamps()) {
                String id = lamp.id();
                if (lamp.color() == SignalConfiguration.Color.K) continue;
                String mode = activeCommand.getOrDefault(id, "灭");
                var fault = faults.get(id);
                boolean requested = !mode.equals("灭");
                broken |= requested && fault.mainBroken();
                int old = levels.getOrDefault(id, 0);
                boolean pulse = lamp.flashing() || mode.equals("闪");
                if (pulse && requested && fault.available()) {
                    flashing.add(key);
                    if (id.startsWith("U")) flashingYellow = true;
                }
                int next = feed.step(id, now, old, requested, pulse, fault);
                if (next != old) {
                    levels.put(id, next);
                    lightChanged = true;
                }
                if (next > 0 && next < 100) changing.add(key);
                if (feed.feedback(id, next)) live.add(id);
            }
        int fixed = signal.configuration().indicator();
        int effectiveSelected =
                wired && (fixed == SignalConfiguration.AUTO || fixed == indicatorCount)
                        ? selected
                        : 0;
        // These white lenses never participate in the main head's B or opening feedback.
        int directions = RouteIndicator.directions(fixed, indicatorCount);
        int active = RouteIndicator.lit(directions, effectiveSelected);
        for (int i = 0; i < RouteIndicator.LENSES; i++)
            if ((active & 1 << i) != 0) broken |= faults.get(RouteIndicator.lens(i)).mainBroken();
        if (stepIndicator(levels, directions, effectiveSelected, faults)) {
            lightChanged = true;
            changing.add(key);
        }
        if (!levels.equals(signal.levels())) signal.levels(levels);
        if (wired) {
            var contacts = schema.provedAspect(live, flashingYellow, activeCommand);
            contacts.forEach((k, v) -> sink.accept(k, Value.of(v)));
            writeIndicatorFeedback(levels, sink);
            sink.accept("主灯丝断丝", Value.of(broken));
        }
    }

    static void writeIndicatorFeedback(Map<String, Integer> levels, BiConsumer<String, Value> sink) {
        for (int i = 0; i < RouteIndicator.LENSES; i++) {
            Integer level = levels.get(RouteIndicator.lens(i));
            if (level != null) sink.accept(RouteIndicator.feedback(i), Value.of(ok(level)));
        }
    }

    static boolean stepIndicator(Map<String, Integer> levels, int count, int selected) {
        return stepIndicator(levels, count, selected, new Filaments());
    }

    static boolean stepIndicator(
            Map<String, Integer> levels, int count, int selected, Filaments faults) {
        int mounted = RouteIndicator.mounted(count);
        int lit = RouteIndicator.lit(count, selected);
        boolean changed = false;
        for (int i = 0; i < RouteIndicator.LENSES; i++) {
            String id = RouteIndicator.lens(i);
            if ((mounted & (1 << i)) == 0) {
                changed |= levels.remove(id) != null;
                continue;
            }
            // A zero level identifies a fitted but extinguished lens, including at power-off.
            int old = levels.getOrDefault(id, 0);
            int next = level(old, (lit & (1 << i)) != 0 && faults.get(id).available());
            if (old != next || !levels.containsKey(id)) {
                levels.put(id, next);
                changed = true;
            }
        }
        return changed;
    }

    boolean proved(String key, String lens, int level) {
        var feed = feeds.get(key);
        return feed != null ? feed.feedback(lens, level) : ok(level);
    }

    Map<String, Integer> signalLevels(String key) {
        return bound.get(key) instanceof ConfiguredSignal signal ? signal.levels() : null;
    }

    static boolean readTrackOccupied(TrackCircuitSegment segment) {
        return segment.hasOccupied();
    }

    static void writeTrackCodes(TrackCircuitSegment segment, Map<String, String> codes) {
        segment.codes(codes);
    }

    static void readPointFeedback(
            LogicalTurnout.Drive drive, boolean inverted, BiConsumer<String, Boolean> sink) {
        drive.motor.feedback((pin, state) -> sink.accept(inverted ? swap(pin) : pin, state));
    }

    static void writePointCommand(LogicalTurnout.Drive drive, boolean inverted, int mask) {
        drive.motor.command(drive.active() ? command(inverted, mask) : 0);
    }

    static String swap(String pin) {
        return switch (pin) {
            case "定位表示" -> "反位表示";
            case "反位表示" -> "定位表示";
            case "定位请求" -> "反位请求";
            case "反位请求" -> "定位请求";
            default -> pin;
        };
    }

    static int command(boolean inverted, int mask) {
        return inverted ? (mask & 12) | ((mask & 1) << 1) | ((mask & 2) >> 1) : mask;
    }

    CompoundTag save() {
        var n = new CompoundTag();
        brightness.forEach(
                (key, levels) -> {
                    var t = new CompoundTag();
                    levels.forEach(t::putInt);
                    n.put(key, t);
                });
        return n;
    }

    void load(CompoundTag tag) {
        for (String key : tag.getAllKeys()) {
            var levels = new HashMap<String, Integer>();
            var t = tag.getCompound(key);
            for (String lamp : t.getAllKeys()) levels.put(lamp, t.getInt(lamp));
            brightness.put(key, levels);
        }
    }
}
