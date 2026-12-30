package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.survey.*;

import cn.kycraft.kuayue.interlocking.design.BusTopology.Leg;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;

import java.util.*;

/** Walk real branches, never an intersection of two projected lines. */
public final class StationFlanks {
    public record Fork(Leg toe, Leg normal, Leg reverse) {}

    public record Candidate(
            String point, boolean reverse, List<String> approach, boolean certain) {}

    private final InterlockingProject p;
    private final InterlockingPlan plan;
    public final Map<String, Fork> forks = new LinkedHashMap<>();
    private final Map<String, String> bySite = new HashMap<>();
    private final Set<String> boundaries = new HashSet<>();
    private final Map<String, End> branchEnds;
    private final StationDesign.Data data;

    StationFlanks(InterlockingProject p) {
        this(p, false);
    }

    StationFlanks(InterlockingProject p, boolean initialize) {
        this.p = p;
        plan = p.plan;
        data = p.edits.station;
        for (String id : plan.signals.keySet()) boundaries.add(plan.sites.get(id));
        for (String id : plan.of(Kind.POINTS)) {
            var site = plan.sites.get(id);
            var all = List.copyOf(p.bus.topology.legs(site).values());
            if (all.size() != 3 || plan.arms.get(id).size() != 2) continue;
            boolean sharedRail = all.stream().map(Leg::rail).distinct().count() < all.size();
            var measured = plan.measured.get(site);
            var toes =
                    all.stream()
                            .filter(
                                    l ->
                                            measured != null
                                                    ? !measured.exits().contains(l.rail())
                                                    : all.stream()
                                                            .filter(a -> a != l)
                                                            .allMatch(
                                                                    a ->
                                                                            plan.arms
                                                                                    .get(id)
                                                                                    .contains(
                                                                                            arm(
                                                                                                    a,
                                                                                                    l,
                                                                                                    sharedRail))))
                            .toList();
            if (toes.size() != 1) continue;
            var toe = toes.getFirst();
            var exits = all.stream().filter(l -> l != toe).toList();
            // Without survey data the straight exit is the normal one (derived, never stored).
            if (measured == null) p.straightNormal.put(id, arm(toe, straight(toe, exits), sharedRail));
            var a = exits.getFirst();
            var b = exits.getLast();
            boolean n =
                    measured == null
                            ? p.normal(id).equals(arm(a, toe, sharedRail))
                            : !measured.reverse(0, toe.rail(), a.rail());
            forks.put(id, new Fork(toe, n ? a : b, n ? b : a));
            bySite.put(site, id);
        }
        // A design trial and graph previews can read the same station concurrently.
        // Resolve the physical endpoints once, before publishing this topology.
        var traced = new HashMap<String, End>();
        forks.forEach((id, fork) -> {
            for (Leg leg : List.of(fork.toe, fork.normal, fork.reverse)) {
                var end = trace(id, leg);
                if (end != null) traced.put(leg.id(), end);
            }
        });
        branchEnds = Map.copyOf(traced);
        if (initialize) {
            for (String id : forks.keySet()) {
                if (data.routes != null && data.baseline.containsKey(id + "/定位与双动")) continue;
                String other = mate(id);
                if (other != null
                        && id.equals(mate(other))
                        && !p.edits.paired.containsKey(id)
                        && !p.edits.paired.containsKey(other)) {
                    p.edits.paired.put(id, other);
                    p.edits.paired.put(other, id);
                }
            }
        }
    }

    // Only for old surveys which did not capture the physical outlet indexes.
    static Leg straight(Leg toe, List<Leg> exits) {
        var incoming = toe.at().subtract(toe.toward()).normalize();
        return exits.stream().max(Comparator.comparingDouble(l ->
                incoming.dot(l.toward().subtract(l.at()).normalize()))).orElseThrow();
    }

    static String arm(Leg a, Leg b, boolean sharedRail) {
        return InterlockingPlan.key(
                new TreeSet<>(
                                sharedRail
                                        ? List.of(a.span(), b.span())
                                        : List.of(a.rail(), b.rail()))
                        .toString());
    }

    private record End(String point, String reached, List<String> spans) {}

    private End trace(String point, Leg leg) {
        String site = plan.sites.get(point);
        var path = new ArrayList<String>();
        var seen = new HashSet<String>();
        while (seen.add(site)) {
            String prev = leg.span();
            path.add(prev);
            var ends = plan.ends.get(prev);
            site = site.equals(ends.a()) ? ends.b() : ends.a();
            if (boundaries.contains(site)) break;
            if (bySite.containsKey(site)) return new End(bySite.get(site), prev, List.copyOf(path));
            var out = p.bus.topology.legs(site);
            if (out.size() != 2) break;
            leg =
                    out.values().stream()
                            .filter(l -> !l.span().equals(prev))
                            .findFirst()
                            .orElseThrow();
        }
        return null;
    }

    public String mate(String id) {
        if (!forks.containsKey(id) || data.singles.contains(id)) return null;
        var e = branchEnds.get(forks.get(id).reverse.id());
        if (e == null
                || e.point.equals(id)
                || data.singles.contains(e.point)
                || !forks.get(e.point).reverse.span().equals(e.reached)) return null;
        if (!plan.devices.get(id).area().equals(plan.devices.get(e.point).area())) return null;
        boolean proven = false;
        for (var w : plan.ways.values()) {
            if (w.block() || !w.points().containsKey(id) || !w.points().containsKey(e.point))
                continue;
            boolean normal = w.points().get(id).equals(p.normal(id));
            if (normal != w.points().get(e.point).equals(p.normal(e.point))) return null;
            if (!normal && w.spans().containsAll(e.spans)) proven = true;
        }
        return proven ? e.point : null;
    }

    public List<String> link(String point, String other) {
        var f = forks.get(point);
        if (f == null) return List.of();
        for (var leg : List.of(f.normal(), f.reverse(), f.toe())) {
            var end = branchEnds.get(leg.id());
            if (end != null && end.point.equals(other)) return end.spans;
        }
        return List.of();
    }

    // 王秉文《6502 电气集中工程设计》图 6-7、6-8. Both diagonals must really
    // connect paired reverse arms, with two opposed normal arms on each side.
    // Only the side with a common Q is transposed. A joint across the other
    // straight does not change the connections on this side.
    private String crossingPartner(String id) {
        var a = forks.get(id);
        String across = p.edits.paired.get(id);
        if (a == null || !forks.containsKey(across) || !id.equals(p.edits.paired.get(across))) return null;
        var facing = branchEnds.get(a.normal.id());
        if (facing == null || facing.point.equals(id) || facing.point.equals(across)) return null;
        var b = forks.get(facing.point);
        String opposite = p.edits.paired.get(facing.point);
        if (!forks.containsKey(opposite) || !facing.point.equals(p.edits.paired.get(opposite))
                || !b.normal.span().equals(facing.reached))
            return null;
        if (!connects(a.reverse, across, forks.get(across).reverse)
                || !connects(b.reverse, opposite, forks.get(opposite).reverse)
                || !connects(forks.get(across).normal, opposite, forks.get(opposite).normal))
            return null;
        return facing.point;
    }

    String transposedWith(String id) {
        var facing = crossingPartner(id);
        if (facing == null) return null;
        var a = plan.spans.get(forks.get(id).toe.span());
        var b = plan.spans.get(forks.get(facing).toe.span());
        return a.track().equals(b.track()) ? facing : null;
    }

    private boolean connects(Leg out, String target, Leg in) {
        var end = branchEnds.get(out.id());
        return end != null && target.equals(end.point) && in.span().equals(end.reached);
    }

    /** Both ends of the opposite diagonal must be locked normal for a crossing movement. */
    public Set<String> crossingGuards(Way way) {
        var result = new LinkedHashSet<String>();
        way.points().forEach((id, arm) -> {
            if (arm.equals(p.normal(id))) return;
            // The protection requirement exists even if neither side shares a Q.
            var facing = crossingPartner(id);
            if (facing == null || !way.points().containsKey(p.edits.paired.get(id))) return;
            result.add(facing);
            result.add(p.edits.paired.get(facing));
        });
        return result;
    }

    public List<Candidate> candidates(Way w) {
        var candidates = new ArrayList<Candidate>();
        var crossing = crossingGuards(w);
        for (var point : w.points().keySet()) {
            var fork = forks.get(point);
            if (fork == null) continue;
            var unused = w.spans().contains(fork.normal.span()) ? fork.reverse : fork.normal;
            var end = branchEnds.get(unused.id());
            if (end == null || w.points().containsKey(end.point)) continue;
            var peer = p.edits.paired.get(end.point);
            if (peer != null && w.points().containsKey(peer)) continue;
            var other = forks.get(end.point);
            if (other.toe.span().equals(end.reached)) continue;
            if (crossing.contains(end.point)) {
                candidates.add(new Candidate(end.point, false, end.spans, true));
                continue;
            }
            boolean reverse = other.normal.span().equals(end.reached);
            var away = reverse ? other.reverse : other.normal;
            var escape = plan.spans.get(away.span()).track();
            boolean known =
                    data.safetyTracks.contains(escape)
                            || plan.ways.values().stream()
                                    .anyMatch(
                                            x ->
                                                    x.spans().contains(away.span())
                                                            && x.spans().contains(other.toe.span())
                                                            && Collections.disjoint(
                                                                    x.tracks(), w.tracks()));
            boolean isolated =
                    Collections.disjoint(w.spans(), end.spans) && !w.tracks().contains(escape);
            candidates.add(
                    new Candidate(
                            end.point, reverse, end.spans, isolated && known && peer == null));
        }
        return candidates;
    }

    public StationDesign.Route suggest(Way w) {
        var result = new StationDesign.Route();
        var all = candidates(w);
        for (var c : all)
            if (c.certain
                    && all.stream()
                            .noneMatch(o -> c.point.equals(o.point) && o.reverse != c.reverse))
                result.guards().put(c.point, c.reverse);
        return result;
    }
}
