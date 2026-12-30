package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import java.util.*;

/**
 * Captured railway facts. Drawing pages, selection, route drafts and panel objects are excluded.
 */
public record RailwaySnapshot(List<Area> areas) {
    public RailwaySnapshot {
        areas = List.copyOf(areas);
    }

    public record Line(UUID id, String name, UUID approvalId, String approvalName) {
        public Line {
            name = name == null ? "" : name;
            approvalName = approvalName == null ? "" : approvalName;
        }

        public UUID directionKey() {
            return approvalId != null ? approvalId : id;
        }

        public String directionName() {
            return approvalName.isBlank() ? name : approvalName;
        }
    }

    public record Location(UUID id, String name, Point point, boolean pending, UUID stockId) {}

    public record Stock(UUID id, String name, Point point, boolean pending, List<Leg> path) {
        public Stock {
            path = List.copyOf(path);
        }

        /** Only a located stock can supply a track or an alternative route to onboard and timetable data. */
        public boolean hasUsablePath() {
            return !pending && !path.isEmpty();
        }
    }

    public record Mark(Location location, long millimetres, Long after) {}

    public record Reference(Location location, UUID sourceRoute, Location source) {}

    public record Route(
            UUID id,
            RouteService service,
            Point startPoint,
            Point endPoint,
            List<Leg> path,
            List<Location> waypoints,
            List<Location> centres,
            Set<Double> mileageBreaks,
            PaperMileage mileage,
            List<Mark> marks,
            List<Reference> references) {
        public int sign() { return mileage.sign; }
        public String title() { return RouteMileage.title(sign()); }

        public Route {
            path = List.copyOf(path);
            waypoints = List.copyOf(waypoints);
            centres = List.copyOf(centres);
            mileageBreaks = Set.copyOf(mileageBreaks);
            marks = List.copyOf(marks);
            references = List.copyOf(references);
        }
    }

    public record Area(
            UUID id,
            UUID stationId,
            String name,
            String dimension,
            SurveyRails map,
            List<Line> lines,
            List<Stock> stocks,
            List<Location> centres,
            List<Route> routes) {
        public Area {
            lines = List.copyOf(lines);
            stocks = List.copyOf(stocks);
            centres = List.copyOf(centres);
            routes = List.copyOf(routes);
        }
    }

    /**
     * A resolved path and its verified successors. The original sheet ID survives materialising
     * an inferred interval as a separate area and reversing it for the return journey.
     */
    public record Part(Area document, Route source, UUID sheetId, Optional<Set<UUID>> successors) {
        /** A locally selected path on the original drawing. */
        public Part(Area document, Route source) { this(document, source, document.id(), Optional.empty()); }
        public Part { successors = successors.map(Set::copyOf); }
    }
}
