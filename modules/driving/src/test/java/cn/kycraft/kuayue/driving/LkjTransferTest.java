package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData.*;
import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.kuayue.driving.data.LkjBranches;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits;
import cn.kycraft.kuayue.driving.data.LkjValidator;

import org.junit.jupiter.api.Test;

import java.util.*;

/** A line boundary hands over by TRANSFER: no signal, no driver input, mileage restarts. */
class LkjTransferTest {
    private static final UUID STATION = UUID.randomUUID(), END = UUID.randomUUID(), A = UUID.randomUUID(), B = UUID.randomUUID(),
            A_REV = UUID.randomUUID(), B_REV = UUID.randomUUID();

    private static Route route(UUID id, int number, double length, Direction direction, Mileage mileage,
            double stationAt, List<Connection> connections) {
        return new Route(id, number, "r" + number, length, direction, STATION, END, List.of(mileage),
                List.of(new Grade(0, length, 0)), List.of(new SpeedLimit(0, length, 100)), List.of(),
                List.of(new StationPoint(STATION, stationAt, stationAt),
                        new StationPoint(END, direction == Direction.FORWARD ? length : 0, direction == Direction.FORWARD ? length : 0)), List.of(), List.of(), List.of(), List.of(),
                List.of(), connections);
    }

    private static Connection transfer(Direction leaving, UUID target, double entry, Direction into) {
        var choice = new Choice(UUID.randomUUID(), 0, "转线", target, entry, into);
        return new Connection(UUID.randomUUID(), null, null, ChoiceKind.TRANSFER, choice.id(), List.of(choice),
                leaving);
    }

    /** A ends at K1+123 (chain break), B starts at its own K0+000. */
    private static List<Route> routes() {
        return List.of(
                route(A, 1, 1000, Direction.FORWARD, new Mileage(0, 1000, 0.123, 1), 100,
                        List.of(transfer(Direction.FORWARD, B, 0, Direction.FORWARD))),
                route(B, 2, 500, Direction.FORWARD, new Mileage(0, 500, 0, 1), 100, List.of()),
                route(B_REV, 3, 500, Direction.REVERSE, new Mileage(0, 500, 0, 1), 400,
                        List.of(transfer(Direction.REVERSE, A_REV, 1000, Direction.REVERSE))),
                route(A_REV, 4, 1000, Direction.REVERSE, new Mileage(0, 1000, 0.123, 1), 100, List.of()));
    }

    private static LkjRuntime runtime(int routeNumber) {
        var runtime = new LkjRuntime(new LoadedData(UUID.randomUUID(),
                List.of(new Station(STATION, 1, "station")), routes()));
        assertTrue(runtime.configure(routeNumber, 1, 100).accepted());
        assertTrue(runtime.start(0, 0).accepted());
        return runtime;
    }

    @Test
    void forwardHandOverRestartsMileageWithoutAnyWindow() {
        var rt = runtime(1);
        assertEquals(List.of(A, B), rt.pieces().stream().map(p -> p.routeId()).toList());
        assertEquals(1.121, rt.kilometreAt(998), 1e-9);
        assertEquals(0.002, rt.kilometreAt(1002), 1e-9);
        assertTrue(rt.permissions().isEmpty(), "no driver input window");
    }

    @Test
    void reverseHandOverReadsDownIntoTheBreak() {
        var rt = runtime(3);
        assertEquals(List.of(B_REV, A_REV), rt.pieces().stream().map(p -> p.routeId()).toList());
        assertEquals(0.002, rt.kilometreAt(498), 1e-9);
        assertEquals(1.121, rt.kilometreAt(502), 1e-9);
        assertTrue(rt.permissions().isEmpty());
    }

    @Test
    void transferSurvivesTheCodecAndPassesValidationShape() {
        var connection = routes().getFirst().connections().getFirst();
        var back = LkjDataCodec.readConnection(LkjDataCodec.writeConnection(connection));
        assertEquals(connection, back);
        assertFalse(back.signalled());
        validate(routes());
    }

    private static Project validate(List<Route> routes) {
        var project = new Project(UUID.randomUUID(), "转移", "output",
                List.of(new Station(STATION, 1, "甲"), new Station(END, 2, "乙")), routes, Set.of());
        var issues = LkjValidator.check(project);
        assertTrue(issues.stream().noneMatch(i -> i.severity() == Severity.ERROR), issues::toString);
        return project;
    }

    private static Route blocks(UUID id, int number, double from, double at, Signal boundary) {
        return new Route(id, number, "区间" + number, 1000, Direction.FORWARD, STATION, END,
                List.of(new Mileage(0, 1000, from, 1)), List.of(), List.of(new SpeedLimit(0, 1000, 80)),
                List.of(new Signal(UUID.randomUUID(), "101", SignalKind.BLOCK, Direction.FORWARD, 10, null),
                        new Signal(boundary.id(), "103", SignalKind.BLOCK, Direction.FORWARD, at, null)),
                List.of(new StationPoint(STATION, 30, 30), new StationPoint(END, 900, 900)), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of());
    }

    @Test
    void branchAtABlockSkipsTheAutomaticTransferOnlyForAPositiveSelection() throws Exception {
        var boundary = new Signal(UUID.randomUUID(), "103", SignalKind.BLOCK, Direction.FORWARD, 100, null);
        var a = blocks(A, 1, 1.023, 100, boundary);
        var b = blocks(B, 2, -0.05, 50, boundary);
        var c = blocks(UUID.randomUUID(), 3, 4.94, 60, boundary);
        var previous = a.signals().getFirst().id();
        var intoB = new Choice(UUID.randomUUID(), 0, "103", b.id(), 50, Direction.FORWARD, boundary.id());
        var transfer = new Connection(UUID.randomUUID(), previous, boundary.id(), ChoiceKind.TRANSFER,
                intoB.id(), List.of(intoB));
        var intoC = new Choice(UUID.randomUUID(), 1, "103", c.id(), 60, Direction.FORWARD, boundary.id());
        var zero = LkjBranches.continuation(a, boundary);
        var branch = new Connection(UUID.randomUUID(), previous, boundary.id(), ChoiceKind.BRANCH,
                zero.id(), List.of(zero, intoC));
        for (var list : List.of(List.of(transfer), List.of(transfer, branch), List.of(branch, transfer))) {
            var edited = validate(List.of(a.withConnections(list), b, c));
            var data = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(edited));
            var rt = new LkjRuntime(new LoadedData(data.id(), data.stations(), data.routes(), data.journeys()));
            assertTrue(rt.configure(1, 1, 10, LineDirection.DOWN).accepted());
            assertTrue(rt.start(0, 0).accepted());
            assertEquals(1.121, rt.kilometreAt(98), 1e-9);
            assertEquals(0.002, rt.kilometreAt(102), 1e-9);
            assertFalse(rt.choose(ChoiceKind.TRANSFER, 0).accepted());
            assertEquals(list.size() - 1, rt.permissions().size());
            if (list.size() == 1) continue;
            assertTrue(rt.choose(ChoiceKind.BRANCH, 1).accepted());
            assertEquals(5.002, rt.kilometreAt(102), 1e-9);
            assertTrue(rt.choose(ChoiceKind.BRANCH, 0).accepted());
            assertEquals(0.002, rt.kilometreAt(102), 1e-9);
            int index = list.indexOf(branch);
            var swapped = LkjProjectEdits.edit(data, A, LkjProjectEdits.Kind.CHOICE, index * 10000 + 1, Map.of(
                    "connection", "" + (index + 1), "number", "00", "route", c.id().toString(),
                    "entryAt", "60", "direction", "FORWARD", "name", "103"));
            var read = LkjDataCodec.load(LkjDataCodec.compile(swapped));
            assertTrue(read.valid(), () -> read.issues().toString());
            var alternate = new LkjRuntime(read.data());
            assertTrue(alternate.configure(1, 1, 10, LineDirection.DOWN).accepted());
            assertTrue(alternate.start(0, 0).accepted());
            assertEquals(5.002, alternate.kilometreAt(102), 1e-9);
            assertTrue(alternate.choose(ChoiceKind.BRANCH, 1).accepted());
            assertEquals(0.002, alternate.kilometreAt(102), 1e-9);
        }
    }
}
