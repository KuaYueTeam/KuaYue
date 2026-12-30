package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.BusTopology.Leg;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Way;

import net.minecraft.world.phys.Vec3;

import java.awt.geom.Line2D;
import java.util.*;

/** Derived from the survey at compilation time. No world, client model or vehicle lookup at runtime. */
public final class StationClearance {
    // Centre separation for two 3.2-block bodies. The longest end overhang in the
    // preset schematics (DF11, SS3) is 5.5 from bogey centre less half the 2.0 wheel spacing.
    static final double WIDTH = 3.2;
    static final double OVERHANG = 4.5;

    /** Fig. 7-18. Prove the adjacent track clear OR the isolating point positively set away. */
    public record Check(String track, String isolator, boolean isolateNormal) {
        public Check {
            if (track == null || track.isBlank()) throw new IllegalArgumentException("缺少超限绝缘邻段");
            Objects.requireNonNull(isolator);
        }
    }

    private record Arm(List<Vec3> line, int joint, String adjacent, String farPoint, String farSpan) {
        List<Vec3> toJoint() {
            return line.subList(0, joint);
        }
    }

    private final InterlockingProject project;
    private final Map<String, String> points = new HashMap<>();
    private final Map<String, Check> normal = new LinkedHashMap<>(), reverse = new LinkedHashMap<>();

    /** Compile both possible movements of each measured fork for this design. */
    public StationClearance(InterlockingProject project) {
        this.project = project;
        var forks = project.station.flanks.forks;
        for (String id : forks.keySet()) points.put(project.plan.sites.get(id), id);
        forks.forEach((id, fork) -> {
            var straight = follow(id, fork.normal());
            var diverging = follow(id, fork.reverse());
            check(id, straight, diverging, true).ifPresent(c -> normal.put(id, c));
            check(id, diverging, straight, false).ifPresent(c -> reverse.put(id, c));
        });
    }

    Check forArm(String point, boolean useNormal) {
        return (useNormal ? normal : reverse).get(point);
    }

    /** Collect only the checks in the arms actually traversed by this way. */
    public List<Check> forRoute(Way way) {
        var result = new LinkedHashSet<Check>();
        way.points().forEach((id, arm) -> {
            var condition = forArm(id, arm.equals(project.normal(id)));
            if (condition != null) result.add(condition);
        });
        return List.copyOf(result);
    }

    // Keep every bend in the measured rail. A signal or a survey sheet cut is
    // transparent. Only a change of physical track circuit identifies a joint.
    private Arm follow(String point, Leg leg) {
        var plan = project.plan;
        String site = plan.sites.get(point);
        var line = new ArrayList<Vec3>();
        int joint = 0;
        String adjacent = "";
        var seen = new HashSet<String>();
        while (seen.add(leg.span())) {
            var span = plan.spans.get(leg.span());
            var ends = plan.ends.get(leg.span());
            boolean forward = site.equals(ends.a());
            // The traversed arm continues beyond its own joint. Clipping both
            // arms there can miss a long taper on the opposite side.
            var shape = forward ? span.line() : span.line().reversed();
            if (line.isEmpty()) line.add(shape.getFirst());
            line.addAll(shape.subList(1, shape.size()));
            site = forward ? ends.b() : ends.a();
            if (points.containsKey(site))
                return new Arm(line, joint, adjacent, points.get(site), span.id());
            var legs = project.bus.topology.legs(site);
            if (legs.size() != 2) break;
            leg = legs.values().stream().filter(l -> !span.id().equals(l.span())).findFirst().orElse(null);
            if (leg == null) break;
            String track = plan.spans.get(leg.span()).track();
            if (!span.track().equals(track)) {
                if (!adjacent.isEmpty()) break;
                adjacent = track;
                joint = line.size();
            }
        }
        return new Arm(line, joint, adjacent, "", "");
    }

    private Optional<Check> check(String id, Arm used, Arm unused, boolean useNormal) {
        if (unused.adjacent.isEmpty() || !fouls(used.line, unused.toJoint())) return Optional.empty();
        var other = project.station.flanks.forks.get(unused.farPoint);
        if (other != null && !unused.farPoint.equals(id) && !other.toe().span().equals(unused.farSpan)) {
            boolean awayNormal = other.reverse().span().equals(unused.farSpan);
            // Fig. 2-18: both ends of an ordinary paired crossover are already
            // proved together. Only exempt the actual connecting reverse arm.
            if (useNormal && awayNormal && unused.farPoint.equals(project.edits.paired.get(id))
                    && id.equals(project.edits.paired.get(unused.farPoint))) return Optional.empty();
            return Optional.of(new Check(unused.adjacent, unused.farPoint, awayNormal));
        }
        return Optional.of(new Check(unused.adjacent, "", false));
    }

    // Sweep the part of the unused arm still reachable by the tail when its
    // last wheel just cleared the joint. Clipping by arc length also works on
    // curved track and sparse surveys with a long final segment.
    static boolean fouls(List<Vec3> used, List<Vec3> unused) {
        double left = OVERHANG;
        for (int i = unused.size() - 1; i > 0 && left > 0; i--) {
            var a = unused.get(i);
            var b = unused.get(i - 1);
            double length = a.distanceTo(b);
            if (length > left) b = a.lerp(b, left / length);
            for (int j = 1; j < used.size(); j++) {
                var c = used.get(j - 1);
                var d = used.get(j);
                if (Line2D.linesIntersect(a.x, a.z, b.x, b.z, c.x, c.z, d.x, d.z)
                        || within(a, b, c) || within(a, b, d)
                        || within(c, d, a) || within(c, d, b)) return true;
            }
            left -= length;
        }
        return false;
    }

    private static boolean within(Vec3 a, Vec3 b, Vec3 point) {
        return Line2D.ptSegDistSq(a.x, a.z, b.x, b.z, point.x, point.z) < WIDTH * WIDTH - 1e-9;
    }
}
