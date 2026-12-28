package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import java.util.*;
import java.util.function.Predicate;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;

/** Move authored data between the active document and a per-sheet draft. No field installation
 * or relay source contains parked sheets. The station diff remains keyed by (object, field). */
final class DesignScope {
    private DesignScope() {}

    private static <T> void move(Map<String,T> from, Map<String,T> to, Predicate<String> take) {
        from.entrySet().removeIf(entry -> {
            if (!take.test(entry.getKey())) return false;
            to.put(entry.getKey(), entry.getValue());
            return true;
        });
    }

    private static <T> void move(Set<T> from, Set<T> to, Predicate<T> take) {
        from.removeIf(id -> {
            if (!take.test(id)) return false;
            to.add(id);
            return true;
        });
    }

    private static void transfer(Edits from, Edits to, Predicate<String> member, boolean restore) {
        Predicate<String> page = key -> member.test(Page.parse(key).owner());
        var a = from.station;
        var b = to.station;
        move(a.routes, b.routes, member);
        move(a.profiles, b.profiles, member);
        move(a.lines, b.lines, member);
        move(a.singles, b.singles, member);
        move(a.safetyTracks, b.safetyTracks, member);
        move(a.baseline, b.baseline, key -> member.test(a.baseline.get(key).id()));
        for (String line : b.lines.values())
            if (a.names.containsKey(line)) b.names.putIfAbsent(line, a.names.get(line));
        if (!restore) a.names.keySet().removeIf(id -> b.lines.containsValue(id) && !a.lines.containsValue(id));
        move(from.generatedAreas, to.generatedAreas, member);
        var aDiagram = from.diagram;
        var bDiagram = to.diagram;
        move(aDiagram.vertical(), bDiagram.vertical(), member);
        move(aDiagram.anchors(), bDiagram.anchors(), member);
        move(aDiagram.positions(), bDiagram.positions(), member);
        move(aDiagram.groups(), bDiagram.groups(), member);
        move(aDiagram.origins(), bDiagram.origins(), member);
        move(aDiagram.graphOrigins(), bDiagram.graphOrigins(), page);
        move(aDiagram.externalOrigins(), bDiagram.externalOrigins(), page);
        move(aDiagram.panelParts(), bDiagram.panelParts(), member);
        move(aDiagram.basic(), bDiagram.basic(), member);
        move(aDiagram.explicit(), bDiagram.explicit(), member);
        Predicate<DiagramData.Cable> inScope = c -> member.test(c.a().owner()) || member.test(c.b().owner());
        move(aDiagram.cables(), bDiagram.cables(), inScope);
        move(aDiagram.generatedCables(), bDiagram.generatedCables(), inScope);
        move(aDiagram.panelTitles(), bDiagram.panelTitles(), member);
        move(aDiagram.desks(), bDiagram.desks(), member);
        move(from.panels, to.panels, member);
        move(from.cbiScreens, to.cbiScreens, k -> restore || from.cbiScreens.get(k).managedAreas().stream().anyMatch(member));
        move(from.buses, to.buses, member);
        move(from.boards, to.boards, member);
        move(from.paired, to.paired, member);
        move(from.detachedOutputs, to.detachedOutputs, member);
        move(from.instances, to.instances, member);
        move(from.inputs, to.inputs, page);
        move(from.externalBindings, to.externalBindings, page);
        move(from.names, to.names, member);
        move(from.normal, to.normal, member);
        move(from.frog, to.frog, member);
        move(from.groups, to.groups, member);
        move(from.definitions, to.definitions, page);
        move(from.directionOutlets, to.directionOutlets, page);
        move(from.departureOutlets, to.departureOutlets, page);
        move(from.removed, to.removed, page);
        move(from.placement, to.placement, member);
        move(from.ids, to.ids, member);
        move(from.basic, to.basic, k -> member.test(from.basic.get(k)));
        move(from.enemies, to.enemies, pair -> Arrays.stream(pair.split("/")).anyMatch(member));
        move(from.outputs, to.outputs, member);
        move(from.graphs, to.graphs, page);
    }

    static Set<String> referencedTemplates(Edits edits, Map<String, CombinationTemplate> library) {
        var ids = new LinkedHashSet<String>();
        for (var instance : edits.instances.values())
            if (!ids.contains(instance.template()))
                ids.addAll(CombinationTemplate.collect(instance.template(), library).templates().keySet());
        return ids;
    }

    // These four defaults use counters shared by all sheets in the compiler. Keep the
    // drawing's existing labels when the managed set changes, including suspended sheets.
    // The compiler's device identity, ordering and the player's own names stay untouched.
    private static final Set<Kind> NUMBERED = EnumSet.of(Kind.POINTS, Kind.TRACK, Kind.JOINT, Kind.AXLE_COUNTER);

    static void keepNumbers(InterlockingProject project, InterlockingPlan next) {
        var edits = project.edits;
        var used = new HashSet<>(edits.names.values());
        edits.parked.values().forEach(sheet -> used.addAll(sheet.names.values()));
        for (var d : project.plan.devices.values()) {
            if (!NUMBERED.contains(d.kind()) || edits.names.containsKey(d.id())) continue;
            used.add(d.title());
            var replacement = next.devices.get(d.id());
            if (replacement == null || !replacement.title().equals(d.title()))
                edits.names.put(d.id(), d.title());
        }
        var counters = new EnumMap<Kind, Integer>(Kind.class);
        for (var d : next.devices.values()) {
            if (!NUMBERED.contains(d.kind()) || project.plan.devices.containsKey(d.id())
                    || edits.names.containsKey(d.id()) || (edits.parked.containsKey(d.area()) && edits.parked.get(d.area()).names.containsKey(d.id()))
                    || used.add(d.title())) continue;
            String label;
            do {
                int n = counters.merge(d.kind(), 1, Integer::sum);
                label = switch (d.kind()) {
                    case POINTS -> n + "号岔";
                    case TRACK -> n + "G";
                    case JOINT -> "J" + n;
                    case AXLE_COUNTER -> "JZ" + n;
                    default -> throw new IllegalStateException();
                };
            } while (!used.add(label));
            edits.names.put(d.id(), label);
        }
    }

    static void park(InterlockingProject project, String area) {
        var source = project.edits;
        var draft = new Edits();
        draft.station.routes = new LinkedHashMap<>();
        var owned = new HashSet<String>();
        owned.add(area);
        source.panels.forEach((id, panel) -> { if (area.equals(panel.area())) owned.add(id); });
        source.generatedAreas.forEach((id, sheet) -> { if (area.equals(sheet)) owned.add(id); });
        project.objects.forEach((key,d) -> { if (area.equals(d.area())) owned.add(key); });
        project.plan.devices.forEach((key,d) -> { if (area.equals(d.area())) owned.add(key); });
        // Prefer an explicit host. A search link to another area does not convey ownership.
        int previous;
        do {
            previous = owned.size();
            source.instances.forEach((id,instance) -> {
                var t = source.templates.get(instance.template());
                var host = t == null ? null : instance.children().get(t.master);
                if (host != null && host.bound()) {
                    if (owned.contains(host.target())) owned.add(id);
                } else if (instance.children().values().stream()
                        .anyMatch(l -> !l.search() && owned.contains(l.target()))) owned.add(id);
            });
            source.buses.forEach((key,bus) -> {
                bus.children.forEach((child,m) -> { if (owned.contains(m.host)) owned.add(child); });
                if (!bus.children.isEmpty() && owned.containsAll(bus.children.keySet())) owned.add(key);
            });
            source.groups.forEach((key,g) -> {
                if (!g.members().isEmpty() && owned.containsAll(g.members())) owned.add(key);
            });
        } while (owned.size() != previous);
        transfer(source, draft, owned::contains, false);
        // Preserve only the detached members of mixed groups and mixed buses.
        source.groups.forEach((id,g) -> {
            var detached = new LinkedHashSet<String>();
            move(g.members(), detached, owned::contains);
            if (!detached.isEmpty()) draft.groups.put(id, new Group(g.kind(), g.name(), detached));
        });
        source.buses.forEach((id,b) -> {
            var part = new StationBus(b.name);
            move(b.children, part.children, owned::contains);
            if (!part.children.isEmpty()) draft.buses.put(id, part);
        });
        // Active template edits and deletions must not rewrite the suspended circuit.
        for (String id : referencedTemplates(draft, source.templates))
            draft.templates.put(id, source.templates.get(id).copy());
        source.parked.put(area, draft);
    }

    static boolean restore(Edits target, String area) {
        var draft = target.parked.remove(area);
        if (draft == null) return false;
        draft.groups.entrySet().removeIf(entry -> {
            var active = target.groups.get(entry.getKey());
            if (active == null) return false;
            active.members().addAll(entry.getValue().members());
            return true;
        });
        draft.buses.entrySet().removeIf(entry -> {
            var active = target.buses.get(entry.getKey());
            if (active == null) return false;
            active.children.putAll(entry.getValue().children);
            return true;
        });
        if (!draft.templates.isEmpty()) {
            CombinationTemplate.mergeLibrary(draft, target.templates);
            target.templates.putAll(draft.templates);
        }
        transfer(draft, target, ignored -> true, true);
        return true;
    }
}
