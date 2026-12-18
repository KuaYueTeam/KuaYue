package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

class CompilerRowsTest {
    private static Route route(Direction direction, List<Signal> signals, List<Grade> grades,
            List<SpeedLimit> limits, List<Curve> curves, List<StationPoint> stations) {
        return new Route(UUID.randomUUID(), 7, "西河—东川", 500, direction, null, null,
                List.of(new Mileage(0, 500, 10.1, -1)), grades, limits, signals, stations,
                List.of(), List.of(), curves, List.of(), List.of(), List.of());
    }

    private static Signal signal(String name, SignalKind kind, double at, Direction direction, UUID station) {
        return new Signal(UUID.randomUUID(), name, kind, direction, at, station);
    }

    private static Project project(Route route, List<Station> stations) {
        return new Project(UUID.randomUUID(), "编制", "output", stations, List.of(route), Set.of(route.id()));
    }

    @Test
    void basicInformationRetainsMixedRecordsAndSortsByDistanceDespiteDecreasingKilometres() {
        var route = route(Direction.FORWARD, List.of(signal("A", SignalKind.BLOCK, 0, Direction.FORWARD, null)),
                List.of(new Grade(100, 110, 1), new Grade(40, 50, -2), new Grade(60, 70, 3)),
                List.of(new SpeedLimit(45, 90, 80)),
                List.of(new Curve(UUID.randomUUID(), 65, 85, 500, false)), List.of());
        var project = project(route, List.of());
        var rows = CompilerRows.ordered(project, route.id(), null);
        assertEquals(List.of(40.0, 60.0, 100.0), rows.stream().filter(row -> row.kind() == Kind.GRADE)
                .map(row -> CompilerRows.position(route, row)).toList());
        assertTrue(rows.stream().anyMatch(row -> row.kind() == Kind.LIMIT));
        assertTrue(rows.stream().anyMatch(row -> row.kind() == Kind.CURVE));
        assertEquals(List.of(0.0, 0.0, 40.0, 45.0, 60.0, 65.0, 100.0),
                rows.stream().map(row -> CompilerRows.position(route, row)).toList());
        assertTrue(route.kilometre(40) > route.kilometre(100));
    }

    @Test
    void differentSignalSectionsDoNotMixTheirRelativeDistances() {
        var route = route(Direction.FORWARD,
                List.of(signal("B", SignalKind.BLOCK, 100, Direction.FORWARD, null),
                        signal("A", SignalKind.BLOCK, 0, Direction.FORWARD, null)),
                List.of(new Grade(105, 120, 2), new Grade(10, 20, 1)), List.of(), List.of(), List.of());
        var rows = CompilerRows.ordered(project(route, List.of()), route.id(), null).stream()
                .filter(row -> row.kind() != Kind.MILEAGE).toList();
        assertEquals(List.of(Kind.SIGNAL, Kind.GRADE, Kind.SIGNAL, Kind.GRADE), rows.stream().map(row -> row.kind()).toList());
        assertEquals(List.of(0.0, 10.0, 100.0, 105.0), rows.stream().map(row -> CompilerRows.position(route, row)).toList());
    }

    @Test
    void stationInformationRemainsAttachedToItsEntrySignal() {
        UUID stationId = UUID.randomUUID();
        var route = route(Direction.FORWARD,
                List.of(signal("X", SignalKind.ENTRY, 0, Direction.FORWARD, stationId),
                        signal("S", SignalKind.EXIT, 200, Direction.FORWARD, stationId)),
                List.of(), List.of(), List.of(), List.of(new StationPoint(stationId, 300, 200)));
        var rows = CompilerRows.ordered(project(route, List.of(new Station(stationId, 8, "西河"))), route.id(), null)
                .stream().filter(row -> row.kind() != Kind.MILEAGE).toList();
        assertEquals(List.of(Kind.SIGNAL, Kind.STATION, Kind.SIGNAL), rows.stream().map(row -> row.kind()).toList());
    }

    @Test
    void reversePathUsesTheFirstEncounteredEndOfEachInterval() {
        var route = route(Direction.REVERSE,
                List.of(signal("A", SignalKind.BLOCK, 200, Direction.REVERSE, null),
                        signal("B", SignalKind.BLOCK, 100, Direction.REVERSE, null)),
                List.of(new Grade(110, 140, 2)),
                List.of(new SpeedLimit(50, 60, 80)), List.of(), List.of());
        var rows = CompilerRows.ordered(project(route, List.of()), route.id(), null).stream()
                .filter(row -> row.kind() != Kind.MILEAGE).toList();
        assertEquals(List.of(Kind.SIGNAL, Kind.GRADE, Kind.SIGNAL, Kind.LIMIT), rows.stream().map(row -> row.kind()).toList());
        assertEquals(List.of(-200.0, -140.0, -100.0, -60.0), rows.stream().map(row -> CompilerRows.position(route, row)).toList());
    }

    @Test
    void categoryViewAlsoUsesDistanceOrder() {
        var route = route(Direction.FORWARD, List.of(), List.of(),
                List.of(new SpeedLimit(100, 120, 100), new SpeedLimit(40, 50, 40), new SpeedLimit(60, 80, 60)),
                List.of(), List.of());
        assertEquals(List.of("40.0", "60.0", "100.0"), CompilerRows.ordered(project(route, List.of()), route.id(), Kind.LIMIT)
                .stream().map(row -> row.values().getFirst()).toList());
    }

    @Test
    void opposingSignalsDoNotSplitTheCurrentDirectionSection() {
        var route = route(Direction.FORWARD,
                List.of(signal("ENTRY", SignalKind.ENTRY, 0, Direction.FORWARD, null),
                        signal("SⅡ", SignalKind.EXIT, 64, Direction.REVERSE, null),
                        signal("XⅡ", SignalKind.EXIT, 116, Direction.FORWARD, null)),
                List.of(new Grade(80, 90, 2)), List.of(), List.of(), List.of());
        var project = project(route, List.of());
        var rows = CompilerRows.ordered(project, route.id(), null).stream()
                .filter(row -> row.kind() != Kind.MILEAGE).toList();
        assertEquals(List.of(Kind.SIGNAL, Kind.GRADE, Kind.SIGNAL), rows.stream().map(row -> row.kind()).toList());
        assertEquals(List.of(0.0, 80.0, 116.0), rows.stream().map(row -> CompilerRows.position(route, row)).toList());
        assertEquals(List.of(0, 2), CompilerRows.ordered(project, route.id(), Kind.SIGNAL).stream()
                .map(row -> row.index()).toList());
        assertEquals(3, route.signals().size());
    }

    @Test
    void reverseDirectionFiltersByPhysicalDirectionRatherThanLineName() {
        var route = route(Direction.REVERSE,
                List.of(signal("ENTRY", SignalKind.ENTRY, 200, Direction.REVERSE, null),
                        signal("OPPOSING", SignalKind.EXIT, 150, Direction.FORWARD, null),
                        signal("EXIT", SignalKind.EXIT, 100, Direction.REVERSE, null)),
                List.of(new Grade(120, 140, 2)), List.of(), List.of(), List.of());
        var rows = CompilerRows.ordered(project(route, List.of()), route.id(), null).stream()
                .filter(row -> row.kind() != Kind.MILEAGE).toList();
        assertEquals(List.of(Kind.SIGNAL, Kind.GRADE, Kind.SIGNAL), rows.stream().map(row -> row.kind()).toList());
        assertEquals(List.of(-200.0, -140.0, -100.0), rows.stream().map(row -> CompilerRows.position(route, row)).toList());
    }

    @Test
    void kilometreEditingPreservesDecreasingMileageAndRejectsUnknownCoordinates() {
        var route = route(Direction.FORWARD, List.of(), List.of(), List.of(), List.of(), List.of());
        assertEquals(60, CompilerRows.positionAtKilometre(route, 10.04), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> CompilerRows.positionAtKilometre(route, 20));
        assertThrows(IllegalArgumentException.class, () -> CompilerRows.positionAtKilometre(route, Double.NaN));
    }

    @Test
    void kilometreEditingDoesNotChooseFirstOfTwoPositionsWithTheSameKilometre() {
        var route = new Route(UUID.randomUUID(), 1, "重叠公里标", 400, Direction.FORWARD, null, null,
                List.of(new Mileage(0, 100, 10, 1), new Mileage(200, 300, 10, 1)),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> CompilerRows.positionAtKilometre(route, 10.05));
    }
}
