package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.interlocking.design.CbiScreenLayout.Point2D;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Function;

/** Local train describer windows and possible movements, derived entirely from one survey. */
public record DmisDiagram(String area, List<Window> windows, List<Path> paths, UUID stationId) {
    public DmisDiagram(String area, List<Window> windows, List<Path> paths) {
        this(area, windows, paths, null);
    }

    DmisDiagram forStation(UUID id) {
        return new DmisDiagram(area, windows, paths, id);
    }

    /** An entry signal or a registered station track. A station track may span several circuits. */
    public record Window(
            String id, String name, double x, double y, List<String> tracks, String direction) {
        public Window(String id, String name, double x, double y, List<String> tracks) {
            this(id, name, x, y, tracks, "");
        }

        public Window {
            direction = Objects.requireNonNullElse(direction, "");
            tracks = List.copyOf(tracks);
        }

        public boolean gate() {
            return tracks.isEmpty();
        }
    }

    /** Ordered throat circuits between a gate and a station track, excluding the latter. */
    public record Path(
            String from,
            String to,
            String signal,
            List<String> throat,
            Map<String, Boolean> reverse) {
        public Path {
            throat = List.copyOf(throat);
            reverse = Map.copyOf(reverse);
        }
    }

    public DmisDiagram {
        windows = List.copyOf(windows);
        paths = List.copyOf(paths);
    }

    Window window(String id) {
        for (var w : windows) if (w.id().equals(id)) return w;
        return null;
    }

    static DmisDiagram survey(
            InterlockingPlan plan,
            String area,
            Function<Vec3, Point2D> project,
            CbiTrackDiagram diagram) {
        var windows = new ArrayList<Window>();
        var gates = new HashSet<String>();
        for (var d : plan.devices.values()) {
            if (!area.equals(d.area()) || d.point() == null || plan.external.contains(d.id()))
                continue;
            var pt = project.apply(d.point());
            if (d.kind() == Kind.STOCK) {
                var tracks = plan.members.getOrDefault(d.id(), List.of());
                if (!tracks.isEmpty())
                    windows.add(
                            new Window(
                                    d.id(),
                                    d.title().replaceFirst(" 股$", ""),
                                    pt.x(),
                                    pt.y(),
                                    tracks));
            } else if (d.kind() == Kind.SIGNAL
                    && plan.signals.get(d.id()) != null
                    && plan.signals.get(d.id()).entry()) {
                var name = plan.signals.get(d.id()).number();
                windows.add(
                        new Window(
                                d.id(),
                                name.isBlank() ? d.title() : name,
                                pt.x(),
                                pt.y(),
                                List.of(),
                                plan.signals.get(d.id()).directionName()));
                gates.add(d.id());
            }
        }
        var paths = new LinkedHashSet<Path>();
        for (var way : plan.ways.values()) {
            if (!area.equals(way.area()) || way.block() || plan.incompleteWays.contains(way.id()))
                continue;
            boolean in = gates.contains(way.from());
            String exit = in ? way.to() : way.from();
            var exitSig = plan.signals.get(exit);
            if ((!in && !gates.contains(way.to()))
                    || exitSig == null
                    || exitSig.kind() != SignalKind.EXIT
                    || way.tracks().isEmpty()) continue;
            var node = plan.sites.get(exit);
            var adjacent = new HashSet<String>();
            plan.ends.forEach(
                    (id, e) -> {
                        if (e.a().equals(node) || e.b().equals(node)) {
                            var span = plan.spans.get(id);
                            if (span != null && span.track() != null) adjacent.add(span.track());
                        }
                    });
            var candidates =
                    windows.stream()
                            .filter(
                                    w ->
                                            !w.gate()
                                                    && !Collections.disjoint(w.tracks(), adjacent)
                                                    && (!in
                                                            || w.tracks()
                                                                    .contains(
                                                                            way.tracks().getLast()))
                                                    && (in
                                                            || !w.tracks()
                                                                    .contains(
                                                                            way.tracks()
                                                                                    .getFirst())))
                            .toList();
            if (candidates.size() != 1) continue;
            var stock = candidates.getFirst();
            var throat = way.tracks().stream().filter(t -> !stock.tracks().contains(t)).toList();
            if (throat.isEmpty()) continue;
            var reverse = new TreeMap<String, Boolean>();
            way.points().forEach((id, arm) -> reverse.put(id, diagram.reverse(id, arm)));
            paths.add(
                    new Path(
                            in ? way.from() : stock.id(),
                            in ? stock.id() : way.to(),
                            way.from(),
                            throat,
                            reverse));
        }
        return new DmisDiagram(area, windows, List.copyOf(paths));
    }
}
