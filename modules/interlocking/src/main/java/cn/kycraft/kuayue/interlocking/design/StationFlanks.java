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
            if (initialize && measured == null && !p.edits.normal.containsKey(id)) {
                var incoming = toe.at().subtract(toe.toward()).normalize();
                var straight =
                        exits.stream()
                                .max(
                                        Comparator.comparingDouble(
                                                l ->
                                                        incoming.dot(
                                                                l.toward()
                                                                        .subtract(l.at())
                                                                        .normalize())))
                                .orElseThrow();
                p.edits.normal.put(id, arm(toe, straight, sharedRail));
            }
            var a = exits.getFirst();
            var b = exits.getLast();
            boolean n =
                    measured == null
                            ? p.normal(id).equals(arm(a, toe, sharedRail))
                            : measured.reverse(0, toe.rail(), a.rail()) == p.inverted(id);
            forks.put(id, new Fork(toe, n ? a : b, n ? b : a));
            bySite.put(site, id);
        }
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

    private static String arm(Leg a, Leg b, boolean sharedRail) {
        return InterlockingPlan.key(
                new TreeSet<>(
                                sharedRail
                                        ? List.of(a.span(), b.span())
                                        : List.of(a.rail(), b.rail()))
                        .toString());
    }

    private record End(String point, String reached, List<String> spans) {}

    private End walk(String point, Leg leg) {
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
        var e = walk(id, forks.get(id).reverse);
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
            var end = walk(point, leg);
            if (end != null && end.point.equals(other)) return end.spans;
        }
        return List.of();
    }

    public List<Candidate> candidates(Way w) {
        var candidates = new ArrayList<Candidate>();
        for (var point : w.points().keySet()) {
            var fork = forks.get(point);
            if (fork == null) continue;
            var unused = w.spans().contains(fork.normal.span()) ? fork.reverse : fork.normal;
            var end = walk(point, unused);
            if (end == null || w.points().containsKey(end.point)) continue;
            var peer = p.edits.paired.get(end.point);
            if (peer != null && w.points().containsKey(peer)) continue;
            var other = forks.get(end.point);
            if (other.toe.span().equals(end.reached)) continue;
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
