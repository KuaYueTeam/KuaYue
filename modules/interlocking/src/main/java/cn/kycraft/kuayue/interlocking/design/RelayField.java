package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import static cn.kycraft.kuayue.interlocking.signal.SignalModule.*;

import cn.kycraft.kuayue.interlocking.signal.*;
import cn.kycraft.kuayue.interlocking.signal.axle.AxleCounter;
import cn.kycraft.kuayue.interlocking.signal.circuit.*;
import cn.kycraft.kuayue.interlocking.signal.turnout.*;
import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

import java.util.*;

final class RelayField {
    static final String LOST = "线束有些松动，请检查设备是否存在或连接是否紧密";
    private final RelayPlant plant;
    private final RelayRuntime sim;
    private final RelayPlan p;
    private final Set<String> changing = new HashSet<>(), flashing = new HashSet<>();
    private final Map<String, LampFeed> feeds = new HashMap<>();
    final Map<String, Object> bound = new HashMap<>();
    private final Map<String, Map<String, Integer>> brightness = new HashMap<>();
    final Map<String, Integer> axleResetGens = new HashMap<>();
    private final Map<String, Boolean> prevResetCmd = new HashMap<>();
    boolean rescan = true, lightChanged;
    final Set<String> missing = new HashSet<>();

    RelayField(RelayPlant plant) {
        this.plant = plant;
        sim = plant.sim;
        p = plant.plan;
    }

    static boolean ok(int percent) {
        return percent >= 30;
    }

    static int level(int old, boolean lit) {
        return lit ? Math.min(100, old + 15) : Math.max(0, old - 15);
    }

    record Site(
            TrackEdgePoint point, SurveyRails.Point position, boolean forward, Vec3 a, Vec3 b) {}

    static final class Index {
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
                                AXLE_COUNTER.getEdgePoint().getEntry(),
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

    private Object resolve(String key, Index index) {
        var siteDefinition = p.sites.get(key);
        var d = siteDefinition.device();
        if (d.kind() == InterlockingPlan.Kind.TRACK) {
            var ids = new HashSet<UUID>();
            UUID segment = null;
            for (var end : siteDefinition.ends()) {
                var joint = resolve(end.joint(), index);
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

    @org.jetbrains.annotations.Nullable
    UUID resolvePhysicalId(String key, Index index) {
        return physicalId(resolve(key, index));
    }

    @org.jetbrains.annotations.Nullable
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

    void rebind(Index index) {
        rescan = false;
        for (String key : plant.bindings.keySet()) {
            Object value = resolve(key, index);
            if (value == null) missing.add(key);
            else missing.remove(key);
            if (bound.get(key) != value) {
                if (bound.containsKey(key)) brightness.remove(key);
                reset(key);
                if (value != null) {
                    bound.put(key, value);
                    changing.add(key);
                }
                sim.inputs.keySet().removeIf(k -> k.owner().equals(key));
                sim.wake();
            }
        }
    }

    void clear(String key) {
        reset(key);
        missing.remove(key);
        brightness.remove(key);
    }

    private void reset(String key) {
        changing.remove(key);
        flashing.remove(key);
        feeds.remove(key);
        Object old = bound.remove(key);
        if (old instanceof ConfiguredSignal s) s.levels(Map.of());
        if (old instanceof LogicalTurnout.Drive t) t.motor.command(0);
        if (old instanceof TrackCircuitSegment t) t.codes(Map.of());
    }

    private void sampleSignal(
            String key, ConfiguredSignal signal, long now, boolean wired, boolean updateLamps) {
        var feed = feeds.computeIfAbsent(key, k -> new LampFeed());
        var faults = signal.filaments;
        if (!updateLamps) {
            if (wired) {
                var saved = brightness.getOrDefault(key, Map.of());
                var live = new HashSet<String>();
                saved.forEach(
                        (lens, lv) -> {
                            if (feed.feedback(lens, lv)) live.add(lens);
                        });
                var contacts = p.schemas.get(key).signalFeedback(live);
                // A saved brightness snapshot has no flash phase or lamp command. Restore
                // the individual contacts, then wait for sampleSignals to prove the aspect.
                contacts.put("开放", false);
                for (var aspect : ObjectSchema.ASPECTS)
                    if (!aspect.equals("显示 H")) contacts.put(aspect, false);
                contacts.forEach((k, v) -> sim.input(key, k, Value.of(v)));
                feedbackIndicator(sim, key, saved);
            }
            return;
        }
        if (!changing.remove(key) && !flashing.contains(key) && feed.revision == faults.revision())
            return;
        feed.revision = faults.revision();
        boolean broken = false, flashingYellow = false;
        flashing.remove(key);
        var levels = brightness.computeIfAbsent(key, x -> new LinkedHashMap<>());
        var command = wired ? sim.lamps.getOrDefault(key, Map.of()) : Map.<String, String>of();
        var live = new HashSet<String>();
        for (var col : signal.configuration().columns())
            for (var lamp : col.lamps()) {
                String id = lamp.id();
                if (lamp.color() == SignalConfiguration.Color.K) continue;
                String mode = command.getOrDefault(id, "灭");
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
        int count = sim.plan.indicators.getOrDefault(key, List.of()).size();
        int fixed = signal.configuration().indicator();
        int selected =
                wired && (fixed == SignalConfiguration.AUTO || fixed == count)
                        ? sim.selections.getOrDefault(key, 0)
                        : 0;
        // These white lenses never participate in the main head's B or opening feedback.
        int directions = RouteIndicator.directions(fixed, count);
        int active = RouteIndicator.lit(directions, selected);
        for (int i = 0; i < RouteIndicator.LENSES; i++)
            if ((active & 1 << i) != 0) broken |= faults.get(RouteIndicator.lens(i)).mainBroken();
        if (stepIndicator(levels, directions, selected, faults)) {
            lightChanged = true;
            changing.add(key);
        }
        if (!levels.equals(signal.levels())) signal.levels(levels);
        if (wired) {
            var contacts = p.schemas.get(key).provedAspect(live, flashingYellow, command);
            contacts.forEach((k, v) -> sim.input(key, k, Value.of(v)));
            feedbackIndicator(sim, key, levels);
            sim.input(key, "主灯丝断丝", Value.of(broken));
        }
    }

    boolean proved(String key, String lens, int level) {
        var feed = feeds.get(key);
        return feed != null ? feed.feedback(lens, level) : ok(level);
    }

    Map<String, Integer> signalLevels(String key) {
        return bound.get(key) instanceof ConfiguredSignal signal ? signal.levels() : null;
    }

    static void feedbackIndicator(RelayRuntime sim, String key, Map<String, Integer> levels) {
        for (int i = 0; i < RouteIndicator.LENSES; i++) {
            Integer level = levels.get(RouteIndicator.lens(i));
            if (level != null) sim.input(key, RouteIndicator.feedback(i), Value.of(ok(level)));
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

    void sample(long now) {
        sample(now, true);
    }

    void sampleSignals(long now) {
        bound.forEach(
                (key, endpoint) -> {
                    if (endpoint instanceof ConfiguredSignal s) {
                        changing.add(key);
                        sampleSignal(key, s, now, sim.endpoints.containsKey(key), true);
                    }
                });
    }

    private boolean configurationMatches(String key, ConfiguredSignal signal) {
        var site = p.sites.get(key);
        var gate = site == null ? null : site.gate();
        return gate == null
                || gate.configuration() == null
                || gate.configuration().equals(signal.configuration());
    }

    void sample(long now, boolean updateLamps) {
        lightChanged = false;
        List<String> mismatchedSignals = null;
        for (var entry : bound.entrySet()) {
            String key = entry.getKey();
            Object endpoint = entry.getValue();
            boolean wired = sim.endpoints.containsKey(key);
            if (endpoint instanceof LogicalTurnout.Drive t && !t.active()) {
                t.motor.command(0);
                sim.inputs.keySet().removeIf(pin -> pin.owner().equals(key));
                sim.wake();
                missing.add(key);
                rescan = true;
                continue;
            }
            if (endpoint instanceof ConfiguredSignal s) {
                if (!configurationMatches(key, s)) {
                    if (mismatchedSignals == null) mismatchedSignals = new ArrayList<>();
                    mismatchedSignals.add(key);
                    continue;
                }
                sampleSignal(key, s, now, wired, updateLamps);
            }
            if (!wired) {
                if (endpoint instanceof LogicalTurnout.Drive t) t.motor.command(0);
                continue;
            }
            if (endpoint instanceof TrackCircuitSegment t) {
                sim.input(key, "占用", Value.of(t.hasOccupied()));
                sim.input(key, "空闲", Value.of(!t.hasOccupied()));
                sim.input(key, "接收有效", Value.ON);
                sim.input(key, "有效", Value.ON);
            }
            if (endpoint instanceof LogicalTurnout.Drive t) {
                boolean flip = p.sites.get(key).inverted();
                t.motor.feedback(
                        (pin, state) -> sim.input(key, flip ? swap(pin) : pin, Value.of(state)));
            }
        }
        for (var ab : p.axleBindings) {
            if (!sim.endpoints.containsKey(ab.deviceId())
                    || missing.contains(ab.deviceId())
                    || !(bound.get(ab.deviceId()) instanceof AxleCounter)) {
                sim.input(ab.healthyPage().owner(), ab.healthyPage().member(), Value.OFF);
                sim.input(ab.clearPage().owner(), ab.clearPage().member(), Value.OFF);
                sim.input(ab.deviceId(), "计轴正常", Value.OFF);
                sim.input(ab.deviceId(), "计轴空闲", Value.OFF);
                sim.input(ab.deviceId(), "计轴占用", Value.ON);
            }
        }
        if (mismatchedSignals != null) {
            for (String key : mismatchedSignals) {
                reset(key);
                brightness.remove(key);
                sim.inputs.keySet().removeIf(pin -> pin.owner().equals(key));
                sim.wake();
                missing.add(key);
                rescan = true;
                lightChanged = true;
            }
        }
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

    static int command(InterlockingProject p, String key, int mask) {
        return command(p.inverted(key), mask);
    }

    private static int command(boolean inverted, int mask) {
        return inverted ? (mask & 12) | ((mask & 1) << 1) | ((mask & 2) >> 1) : mask;
    }

    void publish() {
        bound.forEach(
                (key, endpoint) -> {
                    if (endpoint instanceof ConfiguredSignal) changing.add(key);
                    if (endpoint instanceof TrackCircuitSegment t)
                        t.codes(sim.endpoints.containsKey(key) ? sim.codes.getOrDefault(key, Map.of()) : Map.of());
                    if (endpoint instanceof LogicalTurnout.Drive t) {
                        t.motor.command(
                                t.active() && sim.endpoints.containsKey(key)
                                        ? command(
                                                p.sites.get(key).inverted(),
                                                sim.points.getOrDefault(key, 0))
                                        : 0);
                    }
                });
        for (var ab : p.axleBindings) {
            boolean cmd = sim.memory.get(ab.resetCmdPage().id()) == Value.ON;
            boolean prev = prevResetCmd.getOrDefault(ab.resetCmdPage().id(), false);
            prevResetCmd.put(ab.resetCmdPage().id(), cmd);
            if (cmd && !prev) {
                axleResetGens.merge(ab.deviceId(), 1, Integer::sum);
                if (bound.get(ab.deviceId()) instanceof AxleCounter ac) ac.reset();
                lightChanged = true;
            }
        }
    }

    List<ChannelKey> axleChannels() {
        if (p.axleBindings.isEmpty()) return List.of();
        var list = new ArrayList<ChannelKey>(p.axleBindings.size());
        for (var ab : p.axleBindings) list.add(ab.channel());
        return list;
    }

    List<RelayExchange.AxleReading> axleReadings() {
        if (p.axleBindings.isEmpty()) return List.of();
        var out = new ArrayList<RelayExchange.AxleReading>(p.axleBindings.size());
        for (var ab : p.axleBindings) {
            if (!sim.endpoints.containsKey(ab.deviceId())
                    || missing.contains(ab.deviceId())
                    || !(bound.get(ab.deviceId()) instanceof AxleCounter ac)) continue;
            long inAxles = ab.intoIntervalPositive() ? ac.forward() : ac.reverse();
            long outAxles = ab.intoIntervalPositive() ? ac.reverse() : ac.forward();
            int gen = axleResetGens.getOrDefault(ab.deviceId(), 0);
            out.add(new RelayExchange.AxleReading(ab.channel(), inAxles, outAxles, gen, true));
        }
        return out;
    }

    void deliverAxle(ChannelKey channel, RelayExchange.AxleState state) {
        for (var ab : p.axleBindings) {
            if (!ab.channel().equals(channel)) continue;
            sim.input(ab.healthyPage().owner(), ab.healthyPage().member(), Value.of(state.healthy()));
            sim.input(ab.clearPage().owner(), ab.clearPage().member(), Value.of(state.clear()));
            if (sim.endpoints.containsKey(ab.deviceId())) {
                sim.input(ab.deviceId(), "计轴正常", Value.of(state.healthy()));
                sim.input(ab.deviceId(), "计轴空闲", Value.of(state.clear()));
                sim.input(ab.deviceId(), "计轴占用", Value.of(!state.clear()));
            }
        }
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
