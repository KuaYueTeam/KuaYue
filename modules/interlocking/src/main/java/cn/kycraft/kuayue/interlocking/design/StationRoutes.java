package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.*;
import java.util.*;

/** The drawing and matrix share a cell, including all alternate paths and unbuilt paths. */
final class StationRoutes {
    record Cell(String from, String to) {}
    record Branch(String point, String arm, String span) {}
    final Map<Cell,List<Way>> paths = new LinkedHashMap<>();
    final Set<String> starts = new LinkedHashSet<>(), ends = new LinkedHashSet<>();
    final List<Branch> branches = new ArrayList<>();
    private final InterlockingProject project;
    private final Map<String,String> stockByExit = new HashMap<>();

    StationRoutes(InterlockingProject p, String area) {
        project = p;
        for (var d : p.plan.devices.values()) {
            if (!d.area().equals(area)) continue;
            if (d.kind() == Kind.STOCK) for (String s : p.station.stockSignals(d.id()))
                stockByExit.merge(s, d.id(), (a,b) -> a.equals(b) ? a : "");
            if (d.kind() == Kind.POINTS) indexBranches(d.id());
        }
        for (var w : p.plan.ways.values()) {
            if (w.block() || !w.area().equals(area) || !(p.enabledRoutes.contains(w.id()) || p.station.allowed(w))) continue;
            var pair = cell(w);
            starts.add(pair.from());
            ends.add(pair.to());
            paths.computeIfAbsent(pair, k -> new ArrayList<>()).add(w);
        }
    }

    Cell cell(Way w) {
        var end = project.plan.terminal(w);
        if (project.plan.signals.get(w.from()).entry()) {
            var stock = stockByExit.getOrDefault(end, stockByExit.getOrDefault(w.to(), ""));
            if (!stock.isEmpty()) end = stock;
        }
        return new Cell(w.from(), end);
    }

    Cell resolve(String start, String clicked) {
        var direct = new Cell(start, clicked);
        if (paths.containsKey(direct)) return direct;
        var bySignal = new Cell(start, stockByExit.get(clicked));
        return paths.containsKey(bySignal) ? bySignal : null;
    }

    int count(Cell cell) {
        var ways = paths.get(cell);
        return ways == null ? -1 : (int) ways.stream().filter(w -> project.enabledRoutes.contains(w.id())).count();
    }

    Way first(Cell cell) {
        var ways = paths.get(cell);
        if (ways == null) return null;
        return ways.stream().filter(w -> project.enabledRoutes.contains(w.id())).findFirst().orElse(ways.getFirst());
    }

    private void indexBranches(String point) {
        var plan = project.plan;
        var site = plan.sites.get(point);
        var arms = plan.arms.get(point);
        var legs = project.bus.topology.legs(site).values();
        var fork = plan.measured.get(site);
        if (fork != null && plan.machineSlots.containsKey(point)) {
            int slot = plan.machineSlots.get(point);
            for (var leg : legs) {
                int exit = fork.exits().indexOf(leg.rail());
                if (exit == slot || exit == slot + 1) {
                    int index = (exit == slot + 1) == (slot < fork.normal()) ? 0 : 1;
                    branches.add(new Branch(point, arms.get(index), leg.span()));
                }
            }
            return;
        }
        for (var leg : legs) {
            var matches = new LinkedHashSet<String>();
            for (var other : legs) if (other != leg) {
                var arm = BusTopology.arm(other, leg);
                if (arms.contains(arm)) matches.add(arm);
            }
            if (matches.size() == 1) branches.add(new Branch(point, matches.iterator().next(), leg.span()));
        }
    }
}
