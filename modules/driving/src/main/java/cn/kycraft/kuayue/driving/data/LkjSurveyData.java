package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.EPS;

import cn.kycraft.kuayue.interlocking.survey.SurveyDocument;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.Leg;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.Point;

import java.util.*;

/** Latest project drawings and the independent drawings used to compile each journey pair. */
public record LkjSurveyData(List<Drawing> library, List<Snapshot> snapshots) {
    public static final LkjSurveyData EMPTY = new LkjSurveyData(List.of(), List.of());

    public LkjSurveyData {
        library = List.copyOf(library);
        snapshots = List.copyOf(snapshots);
    }

    /** A drawing can be shared until the library or an individual journey replaces its copy. */
    public record Drawing(SurveyDocument document) {
        public Drawing {
            if (document.id() == null || document.map() == null)
                throw new IllegalArgumentException("测绘图缺少图纸身份或轨道图");
            document = document.copy();
        }

        /** Give the caller its own editable paper. */
        @Override
        public SurveyDocument document() { return document.copy(); }

        /** Immutable surveyed rail geometry, shared by the editor and the vehicle data compiler. */
        public SurveyRails geometry() { return document.map(); }

        String dimension() { return document.dimension(); }

        /** The drawing title, with the surveyed line names as a fallback for untitled intervals. */
        public String name() {
            if (!document.name().isBlank()) return document.name();
            return document.lines().stream().map(SurveyDocument.Line::name)
                    .filter(n -> !n.isBlank()).distinct().collect(java.util.stream.Collectors.joining(" / "));
        }

        /** Whether the drawing belongs to a station. */
        public boolean station() { return document.stationId() != null; }

        /** Identity on the scanner, also for automatically inferred intervals. */
        public UUID id() { return document.id(); }
    }

    /** A point on a particular drawing, independent of mileage and mileage breaks. */
    public record Location(UUID sheetId, Point point) {}

    /** One visit to a station or interval, with the actual directed legs of this stock path. */
    public record Section(Drawing drawing, UUID visitId, List<Leg> legs) {
        public Section {
            legs = List.copyOf(legs);
            if (legs.isEmpty()) throw new IllegalArgumentException("测绘径路缺少轨段");
        }
    }

    /** The selected import option and its physical traversal in route distance order. */
    public record Path(UUID routeId, UUID optionId, List<Section> sections) {
        public Path {
            sections = List.copyOf(sections);
            if (sections.isEmpty()) throw new IllegalArgumentException("测绘径路缺少图纸");
        }

        /** Append only the target stock between the station centre and the shared exit. */
        Path append(Path target, double begin, double end) {
            var result = new ArrayList<>(sections);
            double cursor = 0;
            for (var section : target.sections()) {
                var legs = new ArrayList<Leg>();
                for (var leg : section.legs()) {
                    double from = Math.max(0, begin - cursor), to = Math.min(leg.length(), end - cursor);
                    if (to - from > EPS) {
                        double sign = Math.signum(leg.to() - leg.from());
                        legs.add(new Leg(leg.edge(), leg.from() + sign * from, leg.from() + sign * to));
                    }
                    cursor += leg.length();
                    if (cursor >= end) break;
                }
                if (!legs.isEmpty()) result.add(new Section(section.drawing(), section.visitId(), legs));
                if (cursor >= end) break;
            }
            return new Path(routeId, optionId, result);
        }

        /** Locate a table distance on the adopted drawings. A shared endpoint belongs to the incoming leg. */
        public Optional<Location> pointAt(double at) {
            if (!Double.isFinite(at) || at < 0) return Optional.empty();
            for (var section : sections) {
                double length = SurveyRails.length(section.legs());
                if (at <= length + EPS) {
                    var drawing = section.drawing();
                    var point = drawing.document.map().along(section.legs(), at);
                    if (point == null) throw new IllegalArgumentException("交路副本缺少对应的测绘轨段");
                    return Optional.of(new Location(drawing.id(), point));
                }
                at -= length;
            }
            return Optional.empty();
        }

        /** Keep every visit to the clicked point, counting a joint between adjacent legs only once. */
        public List<Double> positionsOf(Location location) {
            var result = new ArrayList<Double>();
            double prefix = 0;
            for (var section : sections) {
                if (section.drawing().id().equals(location.sheetId())) {
                    for (double offset : SurveyRails.offsets(section.legs(), location.point())) {
                        double at = prefix + offset;
                        if (result.isEmpty() || at - result.getLast() > EPS) result.add(at);
                    }
                }
                prefix += SurveyRails.length(section.legs());
            }
            return List.copyOf(result);
        }
    }

    /** A normal journey, its optional reverse and all their stock paths share one set of drawings. */
    public record Snapshot(UUID journeyId, List<Path> paths) {
        public Snapshot { paths = List.copyOf(paths); }

        /** Include only drawings traversed by the remaining paths, once per original sheet. */
        public List<Drawing> drawings() {
            var used = new LinkedHashMap<UUID, Drawing>();
            for (var path : paths)
                for (var section : path.sections())
                    used.putIfAbsent(section.drawing().id(), section.drawing());
            return List.copyOf(used.values());
        }
    }

    /** Editable copies for resolving journey candidates, even after the original scan is removed. */
    public List<SurveyDocument> documents() {
        return library.stream().map(Drawing::document).toList();
    }

    /** A hand-written route has no surveyed path. */
    public Optional<Path> path(UUID routeId) {
        return snapshots.stream().flatMap(s -> s.paths().stream())
                .filter(p -> p.routeId().equals(routeId)).findFirst();
    }

    /** Store a journey pair's selection independently of later changes to the library. */
    public LkjSurveyData adopt(Snapshot snapshot) {
        var updated = new LinkedHashMap<UUID, Snapshot>();
        for (var previous : snapshots) updated.put(previous.journeyId(), previous);
        updated.put(snapshot.journeyId(), snapshot);
        return new LkjSurveyData(library, List.copyOf(updated.values()));
    }

    /** Removing route records releases only their adopted paths. */
    LkjSurveyData withoutRoutes(Set<UUID> removed) {
        var retained = new ArrayList<Snapshot>();
        for (var snapshot : snapshots) {
            var paths = snapshot.paths().stream().filter(p -> !removed.contains(p.routeId())).toList();
            if (!paths.isEmpty()) retained.add(new Snapshot(snapshot.journeyId(), paths));
        }
        return new LkjSurveyData(library, retained);
    }
}
