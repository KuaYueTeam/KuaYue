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

    private record Path(List<Part> stations, List<Double> sections) {
        boolean up() {
            return stations.getFirst().source().service().direction() == RouteService.Direction.UP;
        }

        UUID line() {
            return stations.getFirst().source().service().line();
        }

        List<UUID> ids() {
            return stations.stream().map(p -> p.document().stationId()).toList();
        }
    }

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
                incoming.add(q.source().id());
            }
        for (var p : parts)
            if (p.document().stationId() != null && !incoming.contains(p.source().id()))
                walk(next, new ArrayList<>(List.of(p)), paths, errors);
        var lines = new ArrayList<Line>();
        var paired = new HashSet<Path>();
        for (var down : paths) {
            if (down.up()) continue;
            int count = lines.size();
            for (var up : paths) {
                if (!up.up()
                        || !down.line().equals(up.line())
                        || !down.ids().equals(up.ids().reversed())) continue;
                lines.add(combine(down, up));
                paired.add(up);
            }
            if (lines.size() == count) lines.add(combine(down, null));
        }
        for (var up : paths) if (up.up() && !paired.contains(up)) lines.add(combine(null, up));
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
        if (choices.isEmpty() && chain.size() > 1 && last.document().stationId() != null) {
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
            if (!stations.isEmpty()) sections.add(metres + centre);
            stations.add(p);
            metres = SurveyRails.length(path) - centre;
        }
        return new Path(stations, sections);
    }

    private static Line combine(Path down, Path up) {
        var ref = down != null ? down : up;
        var ordered = down != null ? down.stations : up.stations.reversed();
        var stations = new ArrayList<Station>();
        var sections = new ArrayList<Section>();
        int n = ordered.size();
        for (int i = 0; i < n; i++) {
            var doc = ordered.get(i).document();
            var tracks =
                    doc.stocks().stream()
                            .filter(s -> !s.pending() && !s.path().isEmpty())
                            .map(s -> new Track(s.id(), s.name()))
                            .toList();
            int d = down == null ? -1 : mainTrack(tracks, down.stations.get(i));
            int u = up == null ? -1 : mainTrack(tracks, up.stations.get(n - 1 - i));
            stations.add(new Station(doc.stationId(), doc.name(), tracks, d, u));
            if (i == 0) continue;
            sections.add(
                    new Section(
                            down == null ? 0 : down.sections.get(i - 1),
                            up == null ? 0 : up.sections.get(n - 1 - i)));
        }
        String name =
                ordered.stream()
                        .flatMap(p -> p.document().lines().stream())
                        .filter(l -> l.id().equals(ref.line()))
                        .map(RailwaySnapshot.Line::name)
                        .findFirst()
                        .orElse("线路");
        return new Line(ref.line(), name, stations, sections);
    }

    private static int mainTrack(List<Track> tracks, Part station) {
        for (var wp : station.source().waypoints())
            for (int i = 0; i < tracks.size(); i++)
                if (tracks.get(i).id().equals(wp.stockId())) return i;
        var matches =
                station.document().stocks().stream()
                        .filter(
                                s ->
                                        !s.pending()
                                                && s.point() != null
                                                && !s.path().isEmpty()
                                                && !SurveyRails.offsets(
                                                                station.source().path(), s.point())
                                                        .isEmpty())
                        .map(RailwaySnapshot.Stock::id)
                        .toList();
        if (matches.size() == 1)
            for (int i = 0; i < tracks.size(); i++)
                if (tracks.get(i).id().equals(matches.getFirst())) return i;
        throw new IllegalArgumentException(station.document().name() + " 请登记股道并确认正线经由股道");
    }
}
