package cn.kycraft.kuayue.dispatch;

import java.util.*;

/** Local train describer windows and possible movements, derived entirely from one survey. */
public record DmisDiagram(String area, List<Window> windows, List<Path> paths, UUID stationId) {
    public DmisDiagram(String area, List<Window> windows, List<Path> paths) {
        this(area, windows, paths, null);
    }

    /** Associate this page with the surveyed station identity. */
    public DmisDiagram forStation(UUID id) {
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

    /** Return the matching window, or null when it is absent from this page. */
    public Window window(String id) {
        for (var w : windows) if (w.id().equals(id)) return w;
        return null;
    }
}
