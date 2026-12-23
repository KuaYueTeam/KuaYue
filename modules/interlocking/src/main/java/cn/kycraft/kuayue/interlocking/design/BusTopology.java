package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.key;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Walk surveyed rail ends. A gap with two ends is transparent, an empty fork is open. */
public final class BusTopology {
    public record End(String owner, String leg) {}

    public record Leg(String id, String rail, Vec3 at, Vec3 toward, String span) {}

    private record Half(String site, String leg) {}

    public final Map<String, Map<String, Leg>> sites = new LinkedHashMap<>();
    private final Map<String, List<Leg>> approaches = new HashMap<>();
    private final Map<String, Leg> byLeg = new LinkedHashMap<>();
    private final Map<Half, Half> rail = new LinkedHashMap<>();
    private final InterlockingPlan plan;

    BusTopology(InterlockingPlan p) {
        plan = p;
        p.spans.forEach(
                (id, s) -> {
                    var edge = p.ends.get(id);
                    var line = s.line();
                    if (edge == null || line.size() < 2) return;
                    var a = line.getFirst();
                    var b = line.getLast();
                    var mid = line.size() > 2 ? line.get(line.size() / 2) : a.lerp(b, .5);
                    add(id, edge.a(), edge.rail(), "+", a, line.get(1), mid);
                    add(id, edge.b(), edge.rail(), "-", b, line.get(line.size() - 2), mid);
                });
        // A station bus stops at its entry. The adjoining interval still supplies
        // actual approach measurements, even when both sheets share one office.
        p.signals.forEach((id, gate) -> {
            if (!gate.entry()) return;
            var site = p.sites.get(id);
            var legs = sites.get(site);
            if (legs == null) return;
            var outside = legs.values().stream()
                    .filter(l -> p.areaKinds.get(p.spans.get(l.span()).area()) == InterlockingPlan.AreaKind.INTERVAL)
                    .toList();
            if (outside.isEmpty()) return;
            approaches.put(site, outside);
            if (p.areaKinds.get(p.devices.get(id).area()) == InterlockingPlan.AreaKind.STATION)
                for (var leg : outside) legs.remove(leg.id());
        });
        for (var legs : sites.values()) {
            var sorted = new ArrayList<>(legs.values());
            sorted.sort(
                    Comparator.comparingDouble((Leg l) -> l.toward.x - l.at.x)
                            .thenComparingDouble(l -> l.toward.z - l.at.z));
            legs.clear();
            for (var l : sorted) legs.put(l.id, l);
        }
    }

    private void add(
            String span, String v, String edge, String side, Vec3 point, Vec3 toward, Vec3 middle) {
        var leg = key(v + "/" + edge + side);
        var vertexLeg = new Leg(leg, edge, point, toward, span);
        sites.computeIfAbsent(v, k -> new LinkedHashMap<>()).put(leg, vertexLeg);
        byLeg.put(leg, vertexLeg);
        sites.computeIfAbsent(span, k -> new LinkedHashMap<>())
                .put(leg, new Leg(leg, edge, middle, point, span));
        rail.put(new Half(v, leg), new Half(span, leg));
    }

    public Leg leg(String id) {
        return byLeg.get(id);
    }

    public Map<String, Leg> legs(String site) {
        return sites.getOrDefault(site, Map.of());
    }

    List<Leg> approaches(String site) {
        return approaches.getOrDefault(site, List.of());
    }

    public String description(InterlockingProject p, String site, String leg) {
        if (leg.equals("inside")) return legs(site).size() == 1 ? "向站外" : "向岔心";
        var l = legs(site).get(leg);
        if (l == null) return "原端已移除";
        var to = l.toward.subtract(l.at);
        String compass =
                Math.abs(to.x) > Math.abs(to.z) ? (to.x > 0 ? "东" : "西") : (to.z > 0 ? "南" : "北");
        String suffix = compass + " · " + p.name(plan.spans.get(l.span).track());
        if (legs(site).size() == 1) return "向站内 · " + suffix;
        var fork = plan.measured.get(site);
        if (fork != null && !fork.exits().isEmpty()) {
            int exit = fork.exits().indexOf(l.rail());
            return fork.outlet(exit) + " · " + suffix;
        }
        var points = key("points/" + site);
        if (!plan.arms.containsKey(points) || legs(site).size() != 3) return suffix;
        var matches = new ArrayList<Leg>();
        for (var other : legs(site).values())
            if (other != l && plan.arms.get(points).contains(arm(l, other))) matches.add(other);
        if (matches.size() == 2) return "岔前 · " + suffix;
        if (matches.size() != 1) return suffix;
        var common = matches.getFirst();
        var vs = common.toward.subtract(common.at).normalize();
        double d = to.normalize().dot(vs);
        boolean straight =
                legs(site).values().stream()
                        .filter(a -> a != common)
                        .allMatch(a -> a.toward.subtract(a.at).normalize().dot(vs) >= d);
        return (straight ? "直股" : "曲股")
                + (p.normal(points).equals(arm(l, common)) ? " · 定位 · " : " · 反位 · ")
                + suffix;
    }

    static String arm(Leg l, Leg r) {
        return key(new TreeSet<>(List.of(l.rail, r.rail)).toString());
    }

    /** An end is a single branch. Two-terminal boxes go inline, the one-terminal cap goes last. */
    public String placement(String site, int pins, String requested) {
        var ends = legs(site);
        int degree = ends.size();
        if (degree == 0 || !requested.isEmpty() && !ends.containsKey(requested))
            throw new IllegalArgumentException("本端不存在");
        if (pins == 1) {
            if (degree != 1) throw new IllegalArgumentException("单端子组合只能放在末端");
            return "";
        }
        // A blank combination acquires its terminals from the chosen position.
        if (degree == 1 && (pins == 0 || pins == 2)) return ends.keySet().iterator().next();
        if (degree == 2 && !requested.isEmpty()) throw new IllegalArgumentException("普通轨道请直接放置组合");
        int expected = requested.isEmpty() ? degree : 2;
        if (pins != 0 && pins != expected)
            throw new IllegalArgumentException("此处需要 " + expected + " 个端子");
        return requested;
    }

    /** Display the electrical order, even when the station is to the right of the boundary. */
    void orderEnd(StationBus bus, String site, List<String> owners) {
        var ends = legs(site);
        if (ends.size() != 1) return;
        owners.sort(Comparator.comparing(id -> bus.children.get(id).leg.isEmpty()));
        if (reverseEnd(site)) Collections.reverse(owners);
    }

    boolean reverseEnd(String site) {
        var ends = legs(site);
        if (ends.size() != 1) return false;
        var leg = ends.values().iterator().next();
        var to = leg.toward.subtract(leg.at);
        return to.x > 0 || to.x == 0 && to.z > 0;
    }

    public List<String> directions(StationBus.Mount m) {
        if (m.leg.isEmpty()) return List.copyOf(legs(m.site).keySet());
        return legs(m.site).containsKey(m.leg) ? List.of(m.leg, "inside") : List.of();
    }

    /** The union is temporary. It only crosses empty space between installed boxes. */
    private static class Join {
        final Map<Object, Object> parent = new HashMap<>();

        Object root(Object a) {
            Object v = a;
            while (parent.containsKey(v)) v = parent.get(v);
            if (!a.equals(v)) parent.put(a, v);
            return v;
        }

        void link(Object a, Object b) {
            Object x = root(a), y = root(b);
            if (!x.equals(y)) parent.put(x, y);
        }
    }

    public Map<End, End> compile(StationBus bus) {
        var network = new Join();
        rail.forEach(network::link);
        Map<String, List<String>> bySite = new HashMap<>();
        bus.children.forEach(
                (id, m) -> bySite.computeIfAbsent(m.site, k -> new ArrayList<>()).add(id));
        Map<String, String> mappedOwners = new HashMap<>();
        bus.children.forEach(
                (owner, m) -> {
                    if (m.leg.isEmpty() && !m.mapping.isEmpty()) {
                        var siteLegs = legs(m.site);
                        for (String leg : m.mapping.values())
                            if (!siteLegs.containsKey(leg)) mappedOwners.put(leg, owner);
                    }
                });
        sites.forEach(
                (site, legs) -> {
                    var list = bySite.getOrDefault(site, List.of());
                    var branch = new LinkedHashMap<String, Object>();
                    for (String leg : legs.keySet()) {
                        Object prev = new Half(site, leg);
                        for (var owner : list)
                            if (bus.children.get(owner).leg.equals(leg)) {
                                network.link(prev, new End(owner, leg));
                                prev = new End(owner, "inside");
                            }
                        branch.put(leg, prev);
                    }
                    var direct =
                            list.stream().filter(id -> bus.children.get(id).leg.isEmpty()).toList();
                    if (legs.size() == 2) {
                        var ends = List.copyOf(legs.keySet());
                        Object prev = branch.get(ends.getFirst());
                        for (String id : direct) {
                            network.link(prev, new End(id, ends.getFirst()));
                            prev = new End(id, ends.getLast());
                        }
                        network.link(prev, branch.get(ends.getLast()));
                    } else if (direct.size() == 1)
                        branch.forEach(
                                (leg, v) ->
                                        network.link(
                                                v,
                                                new End(
                                                        mappedOwners.getOrDefault(
                                                                leg, direct.getFirst()),
                                                        leg)));
                });
        Map<Object, End> first = new HashMap<>();
        Map<End, End> result = new LinkedHashMap<>();
        bus.children.forEach(
                (owner, m) -> {
                    Collection<String> legs =
                            m.leg.isEmpty() && !m.mapping.isEmpty()
                                    ? m.mapping.values()
                                    : directions(m);
                    for (String leg : legs) {
                        var end = new End(owner, leg);
                        var other = first.putIfAbsent(network.root(end), end);
                        if (other != null) {
                            result.put(end, other);
                            result.put(other, end);
                        }
                    }
                });
        return result;
    }
}
