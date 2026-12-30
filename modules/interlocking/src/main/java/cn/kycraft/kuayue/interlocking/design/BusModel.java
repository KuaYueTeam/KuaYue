package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.BusTopology.End;
import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import java.util.*;

/** Assemblies in the project, also used on a combination template test bench. */
public final class BusModel {
    final InterlockingProject p;
    public BusTopology topology;
    public final Map<String, String> parents = new LinkedHashMap<>();
    public final Map<End, End> neighbors = new LinkedHashMap<>();
    public final Set<String> issues = new LinkedHashSet<>();
    final Map<String, CircuitBoard> boards = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> ports = new LinkedHashMap<>();
    CircuitNetwork network;

    BusModel(InterlockingProject project) {
        p = project;
        topology = new BusTopology(p.plan);
    }

    public void pair(String first, String second) {
        var pairs = p.edits.paired;
        if (!second.isEmpty()
                && (first.equals(second)
                        || !p.plan.devices.containsKey(second)
                        || p.plan.devices.get(first).kind() != p.plan.devices.get(second).kind()
                        || pairs.containsKey(second) && !first.equals(pairs.get(second))))
            throw new IllegalArgumentException("对端已配对或类型不符");
        var old = pairs.remove(first);
        if (old != null) pairs.remove(old);
        if (p.plan.arms.containsKey(first)) {
            if (old != null) p.edits.station.singles.add(old);
            if (second.isEmpty()) p.edits.station.singles.add(first);
            else {
                p.edits.station.singles.remove(first);
                p.edits.station.singles.remove(second);
            }
        }
        if (!second.isEmpty()) {
            pairs.put(first, second);
            pairs.put(second, first);
        }
        p.normalize();
    }

    public String create(String title) {
        return create(key(), title);
    }

    String create(String id, String title) {
        if (p.edits.draft != null) throw new IllegalArgumentException("请在站场中新建总线");
        var bus = new StationBus(title);
        bus.bundle("十五线", fields(FIFTEEN));
        p.edits.buses.put(id, bus);
        p.normalize();
        return id;
    }

    public CircuitBoard board(String id) {
        return boards.get(id);
    }

    public CircuitBoard edit(String id) {
        if (p.edits.draft != null) {
            if (!id.equals(SELF)) throw new IllegalArgumentException("请在子模板中编辑");
            return p.edits.draft.board;
        }
        if (!p.objects.containsKey(id) || p.objects.get(id).kind() != Kind.COMBINATION)
            throw new IllegalArgumentException("请选择组合");
        return p.edits.boards.computeIfAbsent(
                id,
                k -> {
                    var src = boards.get(k);
                    return src == null
                            ? new CircuitBoard()
                            : JSON.fromJson(JSON.toJson(src), CircuitBoard.class);
                });
    }

    public Map<String, String> taps(String owner) {
        return ports.getOrDefault(owner, Map.of());
    }

    String target(String owner, String target) {
        var instance = p.combinations.instances.get(owner);
        if (target.equals(SELF)) return owner;
        if (instance != null && instance.children().containsKey(target))
            return CombinationModel.address(owner, instance, target);
        return target;
    }

    public StationBus.Mount mount(String id) {
        var bus = p.edits.buses.get(parents.get(id));
        return bus == null ? null : bus.children.get(id);
    }

    public String site(String host, String span) {
        var v = p.plan.sites.get(host);
        if (v != null) return v;
        var s = p.plan.spans.get(span);
        if (s != null && (host.equals(s.track()) || p.members(host).contains(s.track())))
            return span;
        throw new IllegalArgumentException("请将组合放在信号机、道岔、绝缘节或轨道上");
    }

    public void place(String busId, String owner, String host, String span, String leg) {
        var bus = p.edits.buses.get(busId);
        if (bus == null
                || !p.objects.containsKey(owner)
                || p.objects.get(owner).kind() != Kind.COMBINATION)
            throw new IllegalArgumentException("请选择总线和组合");
        if (parents.containsKey(owner) && !busId.equals(parents.get(owner))
                || p.combinations.controllers.containsKey(owner))
            throw new IllegalArgumentException("组合已有直接 Parent");
        var site = site(host, span);
        var ends = topology.legs(site);
        var b = board(owner);
        leg = topology.placement(site, b == null ? 0 : b.terminals.size(), leg);
        if (ends.size() != 2
                && leg.isEmpty()
                && bus.children.entrySet().stream()
                        .anyMatch(
                                e ->
                                        !e.getKey().equals(owner)
                                                && e.getValue().site.equals(site)
                                                && e.getValue().leg.isEmpty()))
            throw new IllegalArgumentException(ends.size() == 1 ? "末端已有单端子组合" : "分叉处已有组合，请选一条支路串入");
        var i = p.edits.instances.get(owner);
        var t = i == null ? null : p.edits.templates.get(i.template());
        if (t != null && !t.parentRole.isEmpty())
            throw new IllegalArgumentException("此组合要求组合 Parent");
        if (t != null
                && !t.master.isEmpty()
                && !p.combinations.accepts(t.roles.get(t.master), host))
            throw new IllegalArgumentException("宿主需要" + t.roles.get(t.master).kind().title);
        if (b != null)
            for (var e : b.circuits.entrySet()) {
                var f = bus.bundles.get(e.getKey());
                if (e.getValue().bundle
                        ? (f == null
                                || !GraphType.Bundle.bits(f)
                                        .equals(GraphType.Bundle.bits(e.getValue().fields)))
                        : f != null) throw new IllegalArgumentException("请先核对线束 " + e.getKey());
            }
        var m = bus.children.get(owner);
        if (m == null || !m.site.equals(site) || !m.leg.equals(leg)) {
            m = new StationBus.Mount(host, site);
            m.leg = leg;
        }
        if (t != null && !t.master.isEmpty()) {
            var old = new LinkedHashMap<>(bus.children);
            bus.children.remove(owner);
            try {
                p.combinations.rebind(owner, t.master, new Link(host, false));
            } finally {
                bus.children.clear();
                bus.children.putAll(old);
            }
        }
        m.host = host;
        bus.children.put(owner, m);
        if (b == null || b.terminals.isEmpty()) {
            var local = edit(owner);
            int n = 0;
            for (String direction : topology.directions(m)) {
                String term = local.terminal(String.valueOf((char) ('A' + n)), n > 0);
                m.bind(term, direction);
                n++;
            }
        }
        p.normalize();
    }

    public void removeTerminal(String owner, String id) {
        var b = board(owner);
        var m = mount(owner);
        if (m != null && b.terminals.size() == 2 && b.terminals.containsKey(id)) {
            if (topology.legs(m.site).size() != 1)
                throw new IllegalArgumentException("单端子组合只能放在末端");
            var parent = p.edits.buses.get(parents.get(owner));
            if (parent.children.values().stream()
                    .anyMatch(
                            other ->
                                    other != m && other.site.equals(m.site) && other.leg.isEmpty()))
                throw new IllegalArgumentException("末端已有单端子组合");
            m.leg = "";
            m.mapping.values().removeIf("inside"::equals);
        }
        if (m != null) m.mapping.remove(id);
        edit(owner).removeTerminal(id);
    }

    public void unmount(String owner) {
        String parent = parents.get(owner);
        if (parent != null) {
            p.edits.buses.get(parent).children.remove(owner);
            var i = p.edits.instances.get(owner);
            if (i != null) {
                var t = p.combinations.template(i.template());
                if (!t.master.isEmpty()) i.children().put(t.master, Link.pending());
            }
        }
        p.normalize();
    }

    void rebuild(boolean normalize) {
        boards.clear();
        ports.clear();
        neighbors.clear();
        parents.clear();
        issues.clear();
        p.combinations.instances.forEach(
                (id, i) -> boards.put(id, p.combinations.template(i.template()).board));
        p.edits.boards.forEach(
                (id, b) -> {
                    if (p.objects.containsKey(id)) boards.put(id, b);
                });
        p.edits.buses.forEach(
                (busId, source) -> {
                    var bus = source;
                    if (!normalize) {
                        bus = new StationBus(source.name);
                        bus.bundles.putAll(source.bundles);
                        for (var entry : source.children.entrySet()) {
                            var original = entry.getValue();
                            var copy = new StationBus.Mount(original.host, original.site);
                            copy.leg = original.leg;
                            copy.mapping.putAll(original.mapping);
                            bus.children.put(entry.getKey(), copy);
                        }
                    }
                    for (var e : bus.children.entrySet()) {
                        String owner = e.getKey();
                        var m = e.getValue();
                        if (parents.putIfAbsent(owner, busId) != null
                                || p.combinations.controllers.containsKey(owner))
                            throw new IllegalArgumentException("重复的直接 Parent " + p.name(owner));
                        if (!p.objects.containsKey(owner)
                                || !p.objects.containsKey(m.host)
                                || !topology.sites.containsKey(m.site))
                            issues.add(p.name(owner) + " · 安装位置失效");
                        var board = boards.get(owner);
                        if (board == null) {
                            issues.add(p.name(owner) + " · 缺少组合电路");
                            continue;
                        }
                        for (var spec : bus.bundles.entrySet()) {
                            var c = board.circuits.get(spec.getKey());
                            if (c == null) {
                                board =
                                        normalize
                                                ? edit(owner)
                                                : JSON.fromJson(
                                                        JSON.toJson(board), CircuitBoard.class);
                                board.add(spec.getKey(), spec.getValue());
                                boards.put(owner, board);
                            } else if (!c.bundle
                                    || !GraphType.Bundle.bits(c.fields)
                                            .equals(GraphType.Bundle.bits(spec.getValue())))
                                issues.add(p.name(owner) + " · 线束不符 " + spec.getKey());
                        }
                        // A board can change after mounting (instance edit, template replacement).
                        // Keep the selected rail end on resurvey, never guess a replacement.
                        var ends = topology.legs(m.site);
                        int pins = board.terminals.size();
                        if (ends.size() == 1 && pins == 2 && m.leg.isEmpty())
                            m.leg = ends.keySet().iterator().next();
                        if (pins == 1 && (ends.size() != 1 || !m.leg.isEmpty()))
                            issues.add(p.name(owner) + " · 单端子组合只能放在末端");
                        var directions = topology.directions(m);
                        boolean crossMapped =
                                m.leg.isEmpty()
                                        && m.mapping.size() == directions.size()
                                        && m.mapping.keySet().equals(board.terminals.keySet())
                                        && new HashSet<>(m.mapping.values()).size()
                                                == directions.size()
                                        && m.mapping.values().stream()
                                                .allMatch(leg -> topology.leg(leg) != null);
                        if (!crossMapped
                                && (!new HashSet<>(m.mapping.values())
                                                .equals(new HashSet<>(directions))
                                        || !m.mapping.keySet().equals(board.terminals.keySet())
                                        || directions.size() != m.mapping.size()))
                            issues.add(p.name(owner) + " · 接点待对应");
                    }
                    neighbors.putAll(topology.compile(bus));
                });
        boards.forEach(
                (owner, b) -> {
                    b.validate(null);
                    if (p.edits.draft == null && b.needsBus() && !parents.containsKey(owner) && !p.edits.diagram.explicit().contains(owner))
                        issues.add(p.name(owner) + " · 尚未安装到总线");
                    var names = new LinkedHashMap<String, String>();
                    ports.put(owner, names);
                    b.circuits.forEach(
                            (id, c) -> {
                                if (parents.containsKey(owner)
                                        && c.bundle
                                        && !p.edits
                                                .buses
                                                .get(parents.get(owner))
                                                .bundles
                                                .containsKey(id))
                                    issues.add(p.name(owner) + " · 总线缺少 " + id);
                                for (var e : b.terminals.entrySet())
                                    for (String f : c.fields)
                                        names.put(
                                                tap(id, pin(e.getKey(), f)),
                                                id + " · " + e.getValue().name() + "." + f);
                                c.points.forEach(
                                        (k, pt) ->
                                                names.put(
                                                        tap(id, k),
                                                        id + " · " + pt.x() + "," + pt.y()));
                            });
                });
        network = CircuitNetworkBuilder.build(this);
    }
}
