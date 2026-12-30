package cn.kycraft.kuayue.driving.data;

import java.util.*;

/** Project-owned railway data. Distances are metres, speeds km/h, grades per mille. */
public final class LkjData {
    /** Business identifiers must fit intact in a route display. */
    public static final int MAX_SIGNAL_NUMBER = 32;
    private LkjData() {}

    public enum Direction {
        FORWARD,
        REVERSE;

        public int sign() {
            return this == FORWARD ? 1 : -1;
        }
    }

    public enum LineDirection {
        UP, DOWN;

        /** Travel in the other direction along this physical line. */
        public LineDirection opposite() { return this == UP ? DOWN : UP; }
    }

    /**
     * A reverse journey uses its own two entries and refers to the normal journey by UUID.
     * An unnumbered reverse is an editor draft. Its paths are omitted from the train files.
     */
    public record Journey(UUID id, int number, String name, UUID upRouteId, UUID downRouteId,
            UUID reverseOf) {
        /** Create a normal journey with either or both direction entries. */
        public Journey(UUID id, int number, String name, UUID upRouteId, UUID downRouteId) {
            this(id, number, name, upRouteId, downRouteId, null);
        }

        /** Whether this is the return entry of a pair. */
        public boolean reverse() { return reverseOf != null; }

        /** An empty reverse number keeps this journey on the work disk only. */
        public boolean inactive() { return reverse() && number == 0; }

        public UUID routeId(LineDirection direction) {
            return direction == LineDirection.UP ? upRouteId : downRouteId;
        }
    }

    /** Directional stock data. Unknown measurements remain null, never fabricated zeroes. */
    public record Track(
            UUID id, UUID stockId, UUID stationId, int number, String name, boolean mainLine,
            UUID entrySignalId, UUID exitSignalId, UUID mainExitSignalId,
            Double entryTurnoutAt, Double exitTurnoutAt, Double entryDistance,
            Double exitDistance, Double correctionDistance, Double from, Double to, UUID pathRouteId) {
        public Track(UUID id, UUID stockId, UUID stationId, int number, String name, boolean mainLine,
                UUID entrySignalId, UUID exitSignalId, UUID mainExitSignalId,
                Double entryTurnoutAt, Double exitTurnoutAt, Double entryDistance,
                Double exitDistance, Double correctionDistance, Double from, Double to) {
            this(id, stockId, stationId, number, name, mainLine, entrySignalId, exitSignalId,
                    mainExitSignalId, entryTurnoutAt, exitTurnoutAt, entryDistance, exitDistance,
                    correctionDistance, from, to, null);
        }
    }

    public enum SignalKind {
        ENTRY,
        EXIT,
        BLOCK,
        CHAIN
    }

    public enum FacilityKind {
        CROSSING,
        BRIDGE,
        TUNNEL
    }

    public enum ChoiceKind {
        BRANCH,
        SIDING,
        /** Unconditional hand-over at a route end (line boundary); needs no signal and no driver input. */
        TRANSFER
    }

    public record Station(UUID id, int number, String name) {}

    public record Mileage(double from, double to, double kilometreAtFrom, int sign) {}

    public record Grade(double from, double to, double perMille) {}

    public record SpeedLimit(double from, double to, double kmh) {}

    public record Curve(UUID id, double from, double to, double radius, boolean right) {}

    /** Applies to this occurrence on a journey, independently of joint correction. */
    public enum HuAdvance { DEFAULT, ALLOW, DENY }

    public record Signal(
            UUID id,
            String number,
            SignalKind kind,
            Direction direction,
            double at,
            UUID stationId,
            UUID sourceSignalId,
            HuAdvance huAdvance) {
        public Signal(UUID id, String number, SignalKind kind, Direction direction, double at,
                      UUID stationId, UUID sourceSignalId) {
            this(id, number, kind, direction, at, stationId, sourceSignalId, HuAdvance.DEFAULT);
        }

        /** Resolve the local override or apply the default for this journey's travel direction. */
        public boolean allowsHuAdvance(Direction travel) {
            return switch (huAdvance) {
                case ALLOW -> true;
                case DENY -> false;
                case DEFAULT -> kind == SignalKind.BLOCK || kind == SignalKind.ENTRY && direction == travel;
            };
        }

        /** A manually entered signal has no field device until matched by a survey. */
        public Signal(UUID id, String number, SignalKind kind, Direction direction, double at, UUID stationId) {
            this(id, number, kind, direction, at, stationId, null);
        }

        /** Equipment identity used for comparing drawings of the same field signal. */
        public UUID equipment() { return sourceSignalId == null ? id : sourceSignalId; }
    }

    public record StationPoint(UUID stationId, double at, double alignmentAt, UUID alignmentSignalId) {
        public StationPoint(UUID stationId, double at, double alignmentAt) {
            this(stationId, at, alignmentAt, null);
        }
    }

    public record Boundary(UUID id, UUID stationId, Direction direction, double at) {}

    /** Null endpoints mean that only the explicit markers have been surveyed. */
    public record NeutralSection(
            UUID id, Direction direction, Double from, Double to, List<Double> markers) {
        public NeutralSection {
            markers = List.copyOf(markers);
        }
    }

    public record Facility(UUID id, FacilityKind kind, String name, double from, double to) {}

    /** One correction per route signal. Position and facing on disk must equal the signal's. */
    public record Correction(
            UUID id, UUID signalId, double at, Direction direction, boolean automatic) {
        /** Capture this route's signal position and facing for manual or automatic correction. */
        public Correction(UUID id, Signal signal, boolean automatic) {
            this(id, signal.id(), signal.at(), signal.direction(), automatic);
        }
    }

    public record Choice(
            UUID id, int number, String name, UUID routeId, double entryAt, Direction direction,
            UUID targetSignalId) {
        /** A coordinate-only connection, for example an end-of-line splice. */
        public Choice(UUID id, int number, String name, UUID routeId, double entryAt, Direction direction) {
            this(id, number, name, routeId, entryAt, direction, null);
        }
    }

    /**
     * A leaving direction denotes a line end. When a switch signal is also present, it is the
     * outgoing station exit on the following drawing and the compiler includes the approach.
     */
    public record Connection(
            UUID id,
            UUID previousSignalId,
            UUID switchSignalId,
            ChoiceKind kind,
            UUID defaultChoiceId,
            List<Choice> choices,
            Direction leaving) {
        public Connection(UUID id, UUID previousSignalId, UUID switchSignalId, ChoiceKind kind,
                UUID defaultChoiceId, List<Choice> choices) {
            this(id, previousSignalId, switchSignalId, kind, defaultChoiceId, choices, null);
        }

        public Connection {
            choices = List.copyOf(choices);
        }

        /** A transfer can be attached to a signal or to a physical end with no signal. */
        public boolean signalled() {
            return switchSignalId != null;
        }

        /** Transfers never create driver input windows. */
        public boolean selectable() {
            return signalled() && kind != ChoiceKind.TRANSFER;
        }
    }

    public record CombinedChoice(UUID switchSignalId, UUID branchChoiceId, UUID sidingChoiceId,
            UUID routeId, double entryAt, Direction direction) {}

    public record Route(
            UUID id,
            int number,
            String name,
            double length,
            Direction direction,
            UUID startStationId,
            UUID endStationId,
            List<Mileage> mileage,
            List<Grade> grades,
            List<SpeedLimit> limits,
            List<Signal> signals,
            List<StationPoint> stations,
            List<Boundary> boundaries,
            List<NeutralSection> neutralSections,
            List<Curve> curves,
            List<Facility> facilities,
            List<Correction> corrections,
            List<Connection> connections,
            UUID journeyId,
            LineDirection lineDirection,
            UUID lineId,
            String lineName,
            List<Track> tracks,
            List<CombinedChoice> combinations) {
        public Route(UUID id, int number, String name, double length, Direction direction,
                UUID startStationId, UUID endStationId, List<Mileage> mileage, List<Grade> grades,
                List<SpeedLimit> limits, List<Signal> signals, List<StationPoint> stations,
                List<Boundary> boundaries, List<NeutralSection> neutralSections, List<Curve> curves,
                List<Facility> facilities, List<Correction> corrections, List<Connection> connections,
                UUID journeyId, LineDirection lineDirection, UUID lineId, String lineName, List<Track> tracks) {
            this(id, number, name, length, direction, startStationId, endStationId, mileage, grades,
                    limits, signals, stations, boundaries, neutralSections, curves, facilities,
                    corrections, connections, journeyId, lineDirection, lineId, lineName, tracks, List.of());
        }

        /** Convenience for independent Java fixtures; persisted data always has explicit metadata. */
        public Route(UUID id, int number, String name, double length, Direction direction,
                UUID startStationId, UUID endStationId, List<Mileage> mileage, List<Grade> grades,
                List<SpeedLimit> limits, List<Signal> signals, List<StationPoint> stations,
                List<Boundary> boundaries, List<NeutralSection> neutralSections, List<Curve> curves,
                List<Facility> facilities, List<Correction> corrections, List<Connection> connections) {
            this(id, number, name, length, direction, startStationId, endStationId, mileage, grades,
                    limits, signals, stations, boundaries, neutralSections, curves, facilities,
                    corrections, connections, id, LineDirection.DOWN, id, name, List.of());
        }

        public Route {
            mileage = ordered(mileage, v -> direction == Direction.FORWARD ? v.from() : -v.to());
            grades = ordered(LkjGrades.normalize(grades, length), v -> direction == Direction.FORWARD ? v.from() : -v.to());
            limits = ordered(limits, v -> direction == Direction.FORWARD ? v.from() : -v.to());
            signals = ordered(signals, v -> direction.sign() * v.at());
            stations = ordered(stations, v -> direction.sign() * v.at());
            boundaries = ordered(boundaries, v -> direction.sign() * v.at());
            neutralSections = ordered(neutralSections, v -> v.from() == null ? Double.POSITIVE_INFINITY : direction.sign() * v.from());
            curves = ordered(curves, v -> direction == Direction.FORWARD ? v.from() : -v.to());
            facilities = ordered(facilities, v -> direction == Direction.FORWARD ? v.from() : -v.to());
            corrections = ordered(corrections, v -> direction.sign() * v.at());
            connections = List.copyOf(connections);
            combinations = List.copyOf(combinations);
            tracks = ordered(tracks, v -> v.from() == null ? Double.POSITIVE_INFINITY : direction.sign() * v.from());
        }

        public Route withNumber(int value) {
            return new Route(
                    id,
                    value,
                    name,
                    length,
                    direction,
                    startStationId,
                    endStationId,
                    mileage,
                    grades,
                    limits,
                    signals,
                    stations,
                    boundaries,
                    neutralSections,
                    curves,
                    facilities,
                    corrections,
                    connections, journeyId, lineDirection, lineId, lineName, tracks, combinations);
        }

        /** Replace the distance mapping, leaving directional field measurements intact. */
        public Route withMileage(List<Mileage> values) {
            return new Route(id, number, name, length, direction, startStationId, endStationId,
                    values, grades, limits, signals, stations, boundaries, neutralSections, curves,
                    facilities, corrections, connections, journeyId, lineDirection, lineId, lineName,
                    tracks, combinations);
        }

        /** Replace decision points after resolving the adopted target signals. */
        public Route withConnections(List<Connection> values) {
            return new Route(id, number, name, length, direction, startStationId, endStationId,
                    mileage, grades, limits, signals, stations, boundaries, neutralSections, curves,
                    facilities, corrections, values, journeyId, lineDirection, lineId, lineName,
                    tracks, combinations);
        }

        public Route withCombinations(List<CombinedChoice> values) {
            return new Route(id, number, name, length, direction, startStationId, endStationId,
                    mileage, grades, limits, signals, stations, boundaries, neutralSections, curves,
                    facilities, corrections, connections, journeyId, lineDirection, lineId, lineName,
                    tracks, values);
        }

        /** Every occurrence in survey order. Only the new label owns a calibration seam. */
        public List<Double> positionsAt(double kilometre) {
            if (!Double.isFinite(kilometre)) return List.of();
            var hits = new TreeSet<Double>();
            for (var segment : mileage) {
                if (segment.sign() == 0) continue;
                double at = segment.from() + (kilometre - segment.kilometreAtFrom()) * 1000 / segment.sign();
                if (at < segment.from() - 1e-6 || at > segment.to() + 1e-6) continue;
                if (Math.abs(at - segment.to()) < 1e-6) at = segment.to();
                else if (Math.abs(at - segment.from()) < 1e-6) at = segment.from();
                if (Math.abs(kilometre(at) - kilometre) < 1e-8) hits.add(at);
            }
            return List.copyOf(hits);
        }

        public Optional<Mileage> mileageAt(double at) {
            return mileage.stream()
                    .filter(m -> at >= m.from() && at <= m.to())
                    // Shared calibration points belong to the segment starting there,
                    // regardless of input order; the final endpoint remains queryable.
                    .max(Comparator.comparingDouble(Mileage::from));
        }

        public double kilometre(double at) {
            return mileageAt(at)
                    .map(m -> m.kilometreAtFrom() + (at - m.from()) * m.sign() / 1000)
                    .orElse(Double.NaN);
        }
    }

    /** Project-only ownership of a manually amended survey record, including a deletion. */
    public record SurveyEdit(UUID route, SurveyField field, UUID recordId, Double from, Double to) {
        public SurveyEdit(UUID route, SurveyField field, UUID recordId) {
            this(route, field, recordId, null, null);
        }
    }

    /** Anonymous series use the changed interval on the adopted path, including cleared ranges. */
    public enum SurveyField {
        LENGTH, DIRECTION, MILEAGE, GRADE, CURVE, SIGNAL, SIGNAL_POSITION, STATION, TRACK, CONNECTION
    }

    /** Editable project. Survey overrides and unnumbered reverse paths are never published to the train. */
    public record Project(
            UUID id, String name, String outputDirectory, List<Station> stations,
            List<Route> routes, List<Journey> journeys, List<SurveyEdit> surveyEdits,
            LkjSurveyData survey) {
        /** Construct a project without manual survey overrides. */
        public Project(UUID id, String name, String outputDirectory, List<Station> stations,
                List<Route> routes, List<Journey> journeys) {
            this(id, name, outputDirectory, stations, routes, journeys, List.of(), LkjSurveyData.EMPTY);
        }

        /** Replace the reviewed library without touching any journey or its adopted paths. */
        public Project withLibrary(List<LkjSurveyData.Drawing> drawings) {
            if (survey.library().equals(drawings)) return this;
            return new Project(id, name, outputDirectory, stations, routes, journeys, surveyEdits,
                    new LkjSurveyData(drawings, survey.snapshots()));
        }

        /** Keep the same editor data when the output directory changes. */
        public Project withOutputDirectory(String directory) {
            return new Project(id, name, directory, stations, routes, journeys, surveyEdits, survey);
        }

        public Project {
            Objects.requireNonNull(survey);
            surveyEdits = List.copyOf(surveyEdits);
            stations = List.copyOf(stations);
            routes = List.copyOf(routes);
            journeys = List.copyOf(journeys);
        }

        /** Source compatibility only; the set no longer filters compilation. */
        public Project(UUID id, String name, String outputDirectory, List<Station> stations,
                List<Route> routes, Set<UUID> ignoredSelection) {
            this(id, name, outputDirectory, stations, routes, fixtureJourneys(routes));
        }

        public Set<UUID> includedRoutes() {
            return routes.stream().map(Route::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
        }

        public Optional<Route> route(UUID id) {
            return routes.stream().filter(r -> r.id().equals(id)).findFirst();
        }

        public Optional<Journey> journey(UUID id) {
            return journeys.stream().filter(j -> j.id().equals(id)).findFirst();
        }

        /** The paired editor entry, including a reverse draft with no number. */
        public Optional<Journey> reverseOf(UUID normal) {
            return journeys.stream().filter(j -> normal.equals(j.reverseOf())).findFirst();
        }

        public Optional<Journey> journeyFor(UUID routeId) {
            return route(routeId).flatMap(r -> journey(r.journeyId()));
        }

        public static Project empty(String name) {
            return new Project(UUID.randomUUID(), name, "output", List.of(), List.of(), List.of());
        }
    }

    public record LoadedData(UUID batchId, List<Station> stations, List<Route> routes, List<Journey> journeys) {
        public LoadedData {
            stations = List.copyOf(stations);
            routes = List.copyOf(routes);
            journeys = List.copyOf(journeys);
        }

        public LoadedData(UUID batchId, List<Station> stations, List<Route> routes) {
            this(batchId, stations, routes, fixtureJourneys(routes));
        }

        public Optional<Route> route(UUID id) {
            return routes.stream().filter(r -> r.id().equals(id)).findFirst();
        }

        /** Reverse running is independent of the coordinate ordering of the route file. */
        public boolean reverse(Route route) {
            return journeys.stream().anyMatch(j -> j.id().equals(route.journeyId()) && j.reverse());
        }

        /** A train can switch to the paired journey without changing its direction of travel. */
        public Optional<UUID> pairedEntry(Route route) {
            for (var j : journeys) {
                if (route.journeyId().equals(j.reverseOf()))
                    return Optional.ofNullable(j.routeId(route.lineDirection()));
                if (j.id().equals(route.journeyId()) && j.reverse())
                    return journeys.stream().filter(n -> n.id().equals(j.reverseOf()))
                            .findFirst().map(n -> n.routeId(route.lineDirection()));
            }
            return Optional.empty();
        }

        public Optional<Journey> journey(int number) {
            return journeys.stream().filter(j -> j.number() == number).findFirst();
        }

        public Optional<Route> route(int number, LineDirection direction) {
            return journey(number).map(j -> j.routeId(direction)).flatMap(this::route);
        }

        /** A bare number is usable only for a genuinely single-entry journey. */
        public Optional<Route> route(int number) {
            return journey(number).flatMap(j -> {
                if (j.upRouteId() != null && j.downRouteId() != null) return Optional.empty();
                return route(j.upRouteId() == null ? j.downRouteId() : j.upRouteId());
            });
        }
    }

    private static <T> List<T> ordered(List<T> values, java.util.function.ToDoubleFunction<T> position) {
        return values.stream().sorted(Comparator.comparingDouble(position)).toList();
    }

    private static List<Journey> fixtureJourneys(List<Route> routes) {
        return routes.stream().map(r -> new Journey(r.journeyId(), r.number(), r.name(),
                r.lineDirection() == LineDirection.UP ? r.id() : null,
                r.lineDirection() == LineDirection.DOWN ? r.id() : null)).toList();
    }

    public enum Severity {
        ERROR,
        WARNING
    }

    public record Issue(Severity severity, String location, String message) {}

    public record LoadResult(LoadedData data, List<Issue> issues) {
        public LoadResult {
            issues = List.copyOf(issues);
        }

        public boolean valid() {
            return data != null && issues.stream().noneMatch(i -> i.severity() == Severity.ERROR);
        }
    }
}
