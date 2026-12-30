package cn.kycraft.kuayue.interlocking.signal.turnout;

import static cn.kycraft.kuayue.interlocking.signal.turnout.PointMachine.END;

import com.simibubi.create.content.trains.graph.*;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Slots are the gaps between adjacent exits, numbered left to right looking from the stem. */
public record SwitchGeometry(
        TrackNodeLocation site, TrackNodeLocation stem, List<TrackNodeLocation> exits, int normal) {
    // SurveyRails.MeasuredFork stores one installation bit per drive.
    static final int MAX_DRIVES = Integer.SIZE;
    private static final double ANGLE_EPSILON = 1e-6;

    public SwitchGeometry withNormal(int exit) {
        return new SwitchGeometry(site, stem, exits, exit);
    }

    public int count() {
        return exits.size() - 1;
    }

    public int branch(int slot) {
        return slot < normal ? slot : slot + 1;
    }

    public boolean needsReverse(int slot, int exit) {
        return (exit <= slot) != (normal <= slot);
    }

    public String label(int slot) {
        return driveLabel(slot, count(), normal);
    }

    static String driveLabel(int slot, int count, int normal) {
        return branchLabel(slot < normal ? slot : slot + 1, count + 1, normal);
    }

    public static String branchLabel(int exit, int exits, int normal) {
        if (exit == normal) return "直股";
        boolean left = exit < normal;
        String side = left ? "左" : "右";
        int depth = Math.abs(exit - normal);
        int total = left ? normal : exits - normal - 1;
        if (total == 1) return side + "股";
        if (total == 2) return side + (depth == 1 ? "内" : "外");
        return side + depth + "股";
    }

    public Vec3 axis() {
        return site.getLocation().subtract(stem.getLocation()).multiply(1, 0, 1).normalize();
    }

    public static SwitchGeometry find(TrackGraph graph, TrackNodeLocation site) {
        var node = graph.locateNode(site);
        if (node == null) return null;
        var links = graph.getConnectionsFrom(node);
        if (links.size() < 3 || links.size() - 2 > MAX_DRIVES) return null;
        for (var candidate : links.entrySet()) {
            var in = graph.getConnectionsFrom(candidate.getKey()).get(node);
            if (in == null || in.isTurn() || in.isInterDimensional()) continue;
            var arms = new ArrayList<TrackNodeLocation>();
            var skew = new HashMap<TrackNodeLocation, Double>();
            Vec3 heading = in.getDirection(false).multiply(1, 0, 1).normalize();
            for (var other : links.values()) {
                if (other == candidate.getValue()
                        || other.isInterDimensional()
                        || !in.canTravelTo(other)) continue;
                var loc = other.node2.getLocation();
                arms.add(loc);
                // Create curves share the tangent at the toe. Compare the heading to
                // each midpoint in the track plane, looking from stem to exits.
                var delta =
                        other.getPosition(graph, .5).subtract(site.getLocation()).multiply(1, 0, 1);
                skew.put(loc, Math.atan2(delta.cross(heading).y, delta.dot(heading)));
            }
            if (arms.size() != links.size() - 1) continue;
            arms.sort(Comparator.comparingDouble(skew::get));
            // Sorted left-to-right. A symmetric fan keeps the left of the two
            // equally straight exits, independent of insertion order and rotation.
            int normal = 0;
            for (int i = 1; i < arms.size(); i++) {
                if (Math.abs(skew.get(arms.get(i)) - skew.get(arms.get(i - 1))) < ANGLE_EPSILON)
                    return null;
                if (Math.abs(skew.get(arms.get(i))) + ANGLE_EPSILON
                        < Math.abs(skew.get(arms.get(normal)))) normal = i;
            }
            var found = new SwitchGeometry(
                    site, candidate.getKey().getLocation(), List.copyOf(arms), normal);
            // The normal exit is a field property once a turnout is installed.
            var installed = LogicalTurnout.at(graph, site);
            int logical = installed == null ? -1 : installed.normalExit();
            return logical >= 0 && logical < arms.size() ? found.withNormal(logical) : found;
        }
        return null;
    }

    public static int open(PointMachine[] drives, int normal) {
        for (int k = 0; k <= drives.length; k++) {
            boolean ok = true;
            for (int i = 0; i < drives.length; i++) {
                if (drives[i] == null
                        || drives[i].stroke() != (((k <= i) != (normal <= i)) ? END : 0)) {
                    ok = false;
                    break;
                }
            }
            if (ok) return k;
        }
        return -1;
    }

    public static void move(PointMachine[] drives, int normal) {
        if (drives.length == 1) {
            if (drives[0] != null) drives[0].tick();
            return;
        }
        int[] next = new int[drives.length];
        for (int i = 0; i < drives.length; i++)
            if (drives[i] != null) next[i] = drives[i].propose();
        int left = normal - 1, right = normal;
        if (left >= 0 && right < drives.length && next[left] > 0 && next[right] > 0) {
            for (int i = left; i <= right; i++)
                if (drives[i] != null) next[i] = Math.min(next[i], drives[i].stroke());
        }
        // Each side is its own chain. A blocked inner drive limits all outer
        // strokes. On return, a blocked outer drive holds the inner ones back.
        limitSide(drives, next, left, -1);
        limitSide(drives, next, right, 1);
        for (int i = 0; i < drives.length; i++) if (drives[i] != null) drives[i].commit(next[i]);
    }

    private static void limitSide(PointMachine[] drives, int[] next, int inner, int step) {
        int count = step < 0 ? inner + 1 : drives.length - inner;
        for (int n = 1; n < count; n++) {
            int outer = inner + n * step;
            limit(drives, next, outer, outer - step);
        }
        for (int n = count - 2; n >= 1; n--) {
            int outer = inner + n * step;
            limit(drives, next, outer, outer - step);
        }
    }

    private static void limit(PointMachine[] drives, int[] next, int outer, int inner) {
        if (drives[outer] == null) return;
        int a = drives[outer].stroke(), b = drives[inner] == null ? 0 : drives[inner].stroke();
        int x = next[outer], y = next[inner];
        if (x < y || x == y && (x == 0 || x == END)) return;
        // Limit only a movement that was requested, never push the neighbour.
        if (x > a) next[outer] = Math.max(a, Math.min(x, y - 1));
        if (y < b) next[inner] = Math.min(b, Math.max(y, next[outer] + 1));
    }
}
