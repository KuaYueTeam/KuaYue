package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.interlocking.survey.RailwaySnapshot.Part;

import java.util.*;

/**
 * Resolve the same directed station/interval fragments as the LKJ editor. All distances are
 * travelled metres between surveyed centres, independent of mileage breaks.
 */
public final class SurveyLines {
    private SurveyLines() {}

    private record Path(List<Part> parts, List<Part> stations, List<Double> sections) {
        boolean up() {
            return stations.getFirst().source().sign() < 0;
        }

        UUID line() {
            return stations.getFirst().source().service().line();
        }

        PhysicalPath identity(Primary surveyed) {
            StringBuilder key = new StringBuilder(line().toString());
            for (var p : parts) key.append('/').append(p.document().id()).append('/').append(p.source().id());
            return new PhysicalPath(UUID.nameUUIDFromBytes(
                    key.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)), surveyed);
        }
    }

    /** Return one selectable entry per measured physical path, in increasing mileage order. */
    public static List<Line> read(byte[] scan) throws java.io.IOException {
        return resolve(SurveySnapshots.resolved(SurveyScan.read(scan)));
    }

    static List<Line> resolve(List<Part> parts) {
        var paths = new ArrayList<Path>();
        var errors = new LinkedHashSet<String>();
        var incoming = new HashSet<UUID>();
        var next = new HashMap<UUID, List<Part>>();
        for (var p : parts)
            for (var q : parts) {
                if (p == q || !SurveySnapshots.connects(p, q)) continue;
                next.computeIfAbsent(p.source().id(), k -> new ArrayList<>()).add(q);
                if (p.source().service().line().equals(q.source().service().line()))
                    incoming.add(q.source().id());
            }
        for (var p : parts)
            if (p.document().stationId() != null && !incoming.contains(p.source().id())) {
                if (p.source().sign() == 0) {
                    errors.add(p.document().name() + " 缺少公里标，无法确定行别");
                    continue;
                }
                walk(next, new ArrayList<>(List.of(p)), paths, errors);
            }
        var lines = new ArrayList<Line>();
        // Compare the complete path, including any interval-only sheets. Matching station lists,
        // track names and equal lengths alone do not identify the same stretch of rail.
        var paired = new HashSet<Path>();
        for (var down : paths) {
            if (down.up()) continue;
            boolean shared = false;
            for (var up : paths) {
                if (!up.up() || paired.contains(up) || !down.line().equals(up.parts().getLast().source().service().line())) continue;
                if (SurveySnapshots.sameLineReversed(down.parts(), up.parts())) {
                    paired.add(up);
                    shared = true;
                    break;
                }
            }
            lines.add(physical(down, shared ? Primary.BOTH : Primary.INCREASING));
        }
        for (var up : paths)
            if (up.up() && !paired.contains(up)) lines.add(physical(up, Primary.DECREASING));
        check(
                !lines.isEmpty(),
                errors.isEmpty() ? "未找到连通的两站，请核对图册内的站界、区间及已保存正线" : errors.iterator().next());
        return List.copyOf(lines);
    }

    private static void walk(
            Map<UUID, List<Part>> next, List<Part> chain, List<Path> paths, Set<String> errors) {
        check(chain.size() <= 512 && paths.size() < 128, "径路过长或分支过多，请缩小图册范围");
        var last = chain.getLast();
        var choices = next.getOrDefault(last.source().id(), List.of());
        if (chain.size() > 1 && last.document().stationId() != null
                && choices.stream().noneMatch(p -> p.source().service().line().equals(last.source().service().line()))) {
            try {
                paths.add(measure(chain));
            } catch (IllegalArgumentException e) {
                errors.add(e.getMessage());
            }
        }
        for (var n : choices) {
            if (chain.contains(n)) continue;
            chain.add(n);
            walk(next, chain, paths, errors);
            chain.removeLast();
        }
    }

    private static Path measure(List<Part> chain) {
        var stations = new ArrayList<Part>();
        var sections = new ArrayList<Double>();
        double metres = 0;
        Part previous = null;
        for (var p : chain) {
            var path = p.source().path();
            if (p.document().stationId() == null) {
                metres += SurveyRails.length(path);
                continue;
            }
            var centres =
                    p.source().centres().stream()
                            .filter(c -> !c.pending() && c.point() != null)
                            .flatMap(c -> SurveyRails.offsets(path, c.point()).stream())
                            .distinct()
                            .toList();
            check(centres.size() == 1, p.document().name() + " 请在该行别正线上标定唯一车站中心");
            double centre = centres.getFirst();
            // Two half routes at a common centre count as one station with no extra distance.
            if (previous == null || !previous.sheetId().equals(p.sheetId())) {
                if (!stations.isEmpty()) sections.add(metres + centre);
                stations.add(p);
            }
            previous = p;
            metres = SurveyRails.length(path) - centre;
        }
        check(stations.size() >= 2, "交接点两侧没有连通的车站");
        return new Path(List.copyOf(chain), stations, sections);
    }

    private static Line physical(Path path, Primary surveyed) {
        var ordered = path.up() ? path.stations.reversed() : path.stations;
        var stations = new ArrayList<Station>();
        for (var part : ordered) {
            var doc = part.document();
            var tracks = doc.stocks().stream()
                    .filter(RailwaySnapshot.Stock::hasUsablePath)
                    .map(s -> new Track(s.id(), s.name())).toList();
            int main = mainTrack(tracks, part);
            var mains = new LinkedHashSet<UUID>();
            for (var other : doc.routes()) {
                if (!other.service().line().equals(part.source().service().line())) continue;
                int index = findTrack(tracks, new Part(doc, other));
                if (index >= 0) mains.add(tracks.get(index).id());
            }
            stations.add(new Station(doc.stationId(), doc.name(), tracks, main, main, mains));
        }
        var sections = (path.up() ? path.sections.reversed() : path.sections).stream()
                .map(m -> new Section(m, m)).toList();
        String name = ordered.stream().flatMap(p -> p.document().lines().stream())
                .filter(l -> l.id().equals(path.line())).map(RailwaySnapshot.Line::name)
                .findFirst().orElse("线路");
        return new Line(path.line(), name, stations, sections, path.identity(surveyed));
    }

    private static int mainTrack(List<Track> tracks, Part station) {
        int index = findTrack(tracks, station);
        if (index < 0)
            throw new IllegalArgumentException(station.document().name() + " 请登记股道并确认正线经由股道");
        return index;
    }

    private static int findTrack(List<Track> tracks, Part station) {
        var matches = station.document().stocks().stream()
                .filter(s -> s.hasUsablePath() && SurveyRails.overlaps(station.source().path(), s.path()))
                .map(RailwaySnapshot.Stock::id)
                .toList();
        if (matches.size() == 1)
            for (int i = 0; i < tracks.size(); i++)
                if (tracks.get(i).id().equals(matches.getFirst())) return i;
        return -1;
    }
}
