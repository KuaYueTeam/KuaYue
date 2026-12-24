package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.Point2D;
import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.TrackEnd;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointPosition;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointSnapshot;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Span;

import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;

/** A band runs from a joint, switch or line end to the next. A bend alone never ends a band. */
final class CbiTrackDiagram {
    private static final Pattern NUMBER = Pattern.compile("^([0-9]+)\\s*(?:号道岔|号岔|道岔|号|#|＃)$");
    private final InterlockingPlan plan;
    private final Set<String> joints = new HashSet<>();
    private final Map<String, List<Span>> incident = new HashMap<>();
    private final Map<String, Map<String, Boolean>> legacy = new HashMap<>();
    private final Map<String, String> legacyNormal = new HashMap<>();

    record Line(List<Point2D> path, TrackEnd start, TrackEnd end) {}

    CbiTrackDiagram(InterlockingPlan plan, String area) {
        this.plan = plan;
        for (var id : plan.jointLocations.keySet()) joints.add(plan.sites.get(id));
        for (var span : plan.spans.values()) {
            if (!span.area().equals(area)) continue;
            var ends = plan.ends.get(span.id());
            incident.computeIfAbsent(ends.a(), k -> new ArrayList<>()).add(span);
            incident.computeIfAbsent(ends.b(), k -> new ArrayList<>()).add(span);
        }
        var topology = new BusTopology(plan);
        for (String id : plan.of(InterlockingPlan.Kind.POINTS)) {
            String site = plan.sites.get(id);
            if (!incident.containsKey(site) || plan.measured.containsKey(site)) continue;
            var legs = List.copyOf(topology.legs(site).values());
            var arms = plan.arms.get(id);
            if (legs.size() != 3 || arms.size() != 2) continue;
            boolean shared = legs.stream().map(BusTopology.Leg::rail).distinct().count() < 3;
            for (var toe : legs) {
                var exits = legs.stream().filter(l -> l != toe).toList();
                if (!exits.stream().allMatch(e -> arms.contains(StationFlanks.arm(toe, e, shared))))
                    continue;
                var straight = StationFlanks.straight(toe, exits);
                legacyNormal.put(id, StationFlanks.arm(toe, straight, shared));
                var requirements = new HashMap<String, Boolean>();
                for (var exit : exits) requirements.put(exit.span(), exit != straight);
                legacy.put(site, requirements);
                break;
            }
        }
    }

    boolean reverse(String drive, String arm) {
        return !legacyNormal.getOrDefault(drive, plan.arms.get(drive).getFirst()).equals(arm);
    }

    static String number(String name) {
        var match = NUMBER.matcher(name.strip());
        return match.matches() ? match.group(1) : name;
    }

    private boolean through(String node) {
        var edges = incident.get(node);
        return !joints.contains(node)
                && edges.size() == 2
                && edges.getFirst().track().equals(edges.getLast().track());
    }

    private TrackEnd end(String node, Span span) {
        boolean joint = joints.contains(node);
        var required = new LinkedHashMap<String, Boolean>();
        var fork = plan.measured.get(node);
        if (fork != null) {
            String rail = plan.ends.get(span.id()).rail();
            int exit = fork.exits().indexOf(rail);
            if (exit >= 0) {
                String primary = InterlockingPlan.key("points/" + node);
                // Missing drives must interrupt the proof just like lost contacts.
                for (int slot = 0; slot + 1 < fork.exits().size(); slot++)
                    required.put(
                            InterlockingPlan.driveId(primary, slot),
                            (exit <= slot) != (fork.normal() <= slot));
            }
        } else if (legacy.containsKey(node)) {
            var reverse = legacy.get(node).get(span.id());
            if (reverse != null) required.put(InterlockingPlan.key("points/" + node), reverse);
        }
        return new TrackEnd(joint, required);
    }

    List<Line> lines(List<Span> spans, Function<Vec3, Point2D> project) {
        var result = new ArrayList<Line>();
        var seen = new HashSet<String>();
        // Start at real ends before processing any remaining closed circuit.
        for (boolean cycles : new boolean[] {false, true}) {
            for (var seed : spans) {
                if (seen.contains(seed.id())) continue;
                var ends = plan.ends.get(seed.id());
                String node = through(ends.a()) ? ends.b() : ends.a();
                if (!cycles && through(node)) continue;
                var start = end(node, seed);
                var path = new ArrayList<Point2D>();
                var span = seed;
                while (true) {
                    seen.add(span.id());
                    var edge = plan.ends.get(span.id());
                    boolean forward = edge.a().equals(node);
                    for (var v : forward ? span.line() : span.line().reversed()) {
                        var pt = project.apply(v);
                        if (path.isEmpty() || !pt.equals(path.getLast())) path.add(pt);
                    }
                    node = forward ? edge.b() : edge.a();
                    if (!through(node)) break;
                    var pair = incident.get(node);
                    var next = pair.getFirst() == span ? pair.getLast() : pair.getFirst();
                    if (seen.contains(next.id())) break;
                    span = next;
                }
                if (path.size() > 1) result.add(new Line(path, start, end(node, span)));
            }
        }
        return result;
    }

    static boolean connected(TrackEnd end, String area, Map<String, PointSnapshot> points) {
        if (end == null) return true;
        for (var entry : end.reverse().entrySet()) {
            var point = points.get(entry.getKey());
            if (point == null
                    || !point.area().equals(area)
                    || !point.online()
                    || point.valid() != Value.ON) return false;
            boolean reverse = entry.getValue() != point.inverted();
            if (point.position() != (reverse ? PointPosition.REVERSE : PointPosition.NORMAL))
                return false;
        }
        return true;
    }
}
