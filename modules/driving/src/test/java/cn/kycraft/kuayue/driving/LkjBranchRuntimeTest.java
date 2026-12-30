package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.card.DutyCard;
import cn.kycraft.kuayue.driving.data.LkjData.*;
import cn.kycraft.kuayue.driving.data.LkjGpsData;
import cn.kycraft.kuayue.driving.survey.LkjLineMap.Vertex;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

/**
 * A source stock with several branches is one BRANCH connection with several Choices. If the
 * compiler ever wrote several BRANCH connections at the same B, {@code LkjRuntime.build} would
 * read the same switch signal as several junctions and demand a CombinedChoice.
 */
class LkjBranchRuntimeTest {
    private static final UUID STATION = UUID.randomUUID(),
            A = UUID.randomUUID(),
            B = UUID.randomUUID(),
            MAIN = UUID.randomUUID(),
            EAST = UUID.randomUUID(),
            WEST = UUID.randomUUID(),
            CONNECTION = UUID.randomUUID(),
            DEFAULT = UUID.randomUUID(),
            EAST_CHOICE = UUID.randomUUID(),
            WEST_CHOICE = UUID.randomUUID();

    private static Signal signal(UUID id, String number, SignalKind kind, double at) {
        return new Signal(id, number, kind, Direction.FORWARD, at, STATION);
    }

    private static Route route(UUID id, int number, double length, List<Signal> signals,
            List<Connection> connections) {
        return new Route(id, number, "route" + number, length, Direction.FORWARD, STATION, STATION,
                List.of(new Mileage(0, length, 0, 1)),
                List.of(new Grade(0, length, 0)),
                List.of(new SpeedLimit(0, length, 100)),
                signals,
                // Start between A and B so the branch window is open, as a train approaching B.
                List.of(new StationPoint(STATION, 200, 200)),
                List.of(), List.of(), List.of(), List.of(), List.of(),
                connections);
    }

    /** Main line reaching B, with a hidden 00 continuation and two positive branches. */
    private static LkjRuntime runtime() {
        var connection = new Connection(CONNECTION, A, B, ChoiceKind.BRANCH, DEFAULT, List.of(
                new Choice(DEFAULT, 0, "本线", MAIN, 500, Direction.FORWARD),
                new Choice(EAST_CHOICE, 7, "X", EAST, 0, Direction.FORWARD),
                new Choice(WEST_CHOICE, 9, "X", WEST, 0, Direction.FORWARD)));
        var main = route(MAIN, 1, 900,
                List.of(signal(A, "A", SignalKind.BLOCK, 100), signal(B, "B", SignalKind.EXIT, 500)),
                List.of(connection));
        var east = route(EAST, 2, 900, List.of(signal(B, "B", SignalKind.EXIT, 0)), List.of());
        var west = route(WEST, 3, 900, List.of(signal(B, "B", SignalKind.EXIT, 0)), List.of());
        var runtime = new LkjRuntime(new LoadedData(UUID.randomUUID(),
                List.of(new Station(STATION, 1, "station")), List.of(main, east, west)));
        assertTrue(runtime.configure(1, 1, 100).accepted());
        assertTrue(runtime.start(0, 0).accepted());
        return runtime;
    }

    @Test
    void gpsRequiresSuccessivePositionsOnOneBranchAndNeverChoosesItsNumber() {
        var runtime = runtime();
        for (int i = 1; i <= 310; i++) runtime.speed(i, 20);
        var gps = new LkjGpsData(runtime.data().batchId(), Map.of(
                MAIN, straight(Vec3.ZERO, new Vec3(900, 0, 0)),
                EAST, straight(new Vec3(500, 0, 0), new Vec3(500, 0, 900)),
                WEST, straight(new Vec3(500, 0, 0), new Vec3(500, 0, -900))));
        var matcher = new LkjGpsPosition();
        var receiver = UUID.randomUUID();
        var frame = new TrainInputEvents.MotionFrame(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var ref = new TrainInputEvents.CabReference(UUID.randomUUID(), frame, 1);
        assertNull(matcher.sample(310, receiver, ref, branchFix(10), 20, runtime, gps));
        assertNull(matcher.sample(311, receiver, ref, branchFix(-11), 20, runtime, gps));
        assertEquals("请核对支线号", matcher.sample(312, receiver, ref, branchFix(-12), 20, runtime, gps).warning());
        assertNull(matcher.sample(313, receiver, ref, branchFix(-13), 20, runtime, gps));
        assertTrue(runtime.choices().isEmpty());
        assertEquals(MAIN, runtime.pieces().getLast().routeId());
    }

    private static LkjGpsData.Path straight(Vec3 start, Vec3 end) {
        return new LkjGpsData.Path("world", List.of(new Vertex(start, 0), new Vertex(end, 900)));
    }

    private static GpsReceiver.Fix branchFix(double z) {
        return new GpsReceiver.Fix("world", new Vec3(500, 0, z));
    }

    @Test
    void severalBranchesOnOneConnectionAreNeverTreatedAsACombinedJunction() {
        var runtime = runtime();
        // The hidden 00 continuation splits the path once at B and yields one window.
        assertEquals(MAIN, runtime.pieces().get(1).routeId(), "no input continues the same route");
        assertEquals(2, runtime.pieces().size(), "the default self route splits exactly at B");
        assertEquals(1, runtime.permissions().size(), "one window per B, not one per branch");
        assertEquals(ChoiceKind.BRANCH, runtime.permissions().getFirst().kind());
        // Each positive number selects its own target through the same connection.
        assertTrue(runtime.choose(ChoiceKind.BRANCH, 7).accepted());
        assertEquals(EAST, runtime.pieces().get(1).routeId());
        assertTrue(runtime.choose(ChoiceKind.BRANCH, 9).accepted());
        assertEquals(WEST, runtime.pieces().get(1).routeId());
        assertTrue(runtime.choose(ChoiceKind.BRANCH, 0).accepted(), "the hidden default is selectable");
        assertEquals(MAIN, runtime.pieces().get(1).routeId());
        // No combination was ever required because only one BRANCH connection exists at B.
        assertTrue(runtime.data().routes().stream()
                .allMatch(route -> route.combinations().isEmpty()));
    }

    @Test
    void theContinuationNeverRediscoversItsOwnJunction() {
        // A 00 record points back at the same route at B. It splits once, and the junction at the
        // new piece's entry coordinate is not re-collected, so build() terminates.
        var loop = new Connection(CONNECTION, A, B, ChoiceKind.BRANCH, DEFAULT, List.of(
                new Choice(DEFAULT, 0, "本线", MAIN, 500, Direction.FORWARD)));
        var main = route(MAIN, 1, 900,
                List.of(signal(A, "A", SignalKind.BLOCK, 100), signal(B, "B", SignalKind.EXIT, 500)),
                List.of(loop));
        var runtime = new LkjRuntime(new LoadedData(UUID.randomUUID(),
                List.of(new Station(STATION, 1, "station")), List.of(main)));
        assertTrue(runtime.configure(1, 1, 100).accepted());
        assertTrue(runtime.start(0, 0).accepted());
        assertEquals(2, runtime.pieces().size());
        assertEquals(500, runtime.pieces().getFirst().end());
        assertEquals(900, runtime.pieces().get(1).end());
        assertTrue(runtime.choose(ChoiceKind.BRANCH, 0).accepted());
        assertEquals(2, runtime.pieces().size(), "re-selecting the continuation does not grow the path");
    }

    @Test
    void duplicateNumbersInOneConnectionCannotBeResolvedByFirstMatch() {
        var duplicated = new Connection(CONNECTION, A, B, ChoiceKind.BRANCH, DEFAULT, List.of(
                new Choice(DEFAULT, 0, "本线", MAIN, 500, Direction.FORWARD),
                new Choice(EAST_CHOICE, 7, "X", EAST, 0, Direction.FORWARD),
                new Choice(WEST_CHOICE, 7, "X", WEST, 0, Direction.FORWARD)));
        var main = route(MAIN, 1, 900,
                List.of(signal(A, "A", SignalKind.BLOCK, 100), signal(B, "B", SignalKind.EXIT, 500)),
                List.of(duplicated));
        var east = route(EAST, 2, 900, List.of(signal(B, "B", SignalKind.EXIT, 0)), List.of());
        var west = route(WEST, 3, 900, List.of(signal(B, "B", SignalKind.EXIT, 0)), List.of());
        var project = new Project(UUID.randomUUID(), "p", "out",
                List.of(new Station(STATION, 1, "station")), List.of(main, east, west),
                List.of(new Journey(MAIN, 1, "j", null, MAIN)));
        // The runtime would silently take the first record, so validation must refuse the file.
        assertTrue(cn.kycraft.kuayue.driving.data.LkjValidator.check(project).stream()
                        .anyMatch(i -> i.severity() == Severity.ERROR && i.message().contains("重复")),
                "the compile step must refuse the ambiguity");
    }

    @Test
    void noticesOnBranchesOnlyApplyToChosenPieces() {
        var rt = runtime();
        var main = rt.data().route(MAIN).orElseThrow();
        var east = rt.data().route(EAST).orElseThrow();
        var card =
                new DutyCard(
                        UUID.randomUUID(),
                        new DutyCard.Duty(
                                "1234",
                                "001",
                                "",
                                1,
                                1,
                                LineDirection.DOWN,
                                true,
                                false,
                                "900",
                                "21",
                                "100"),
                        List.of(
                                new DutyCard.Entry(
                                        main.lineId(),
                                        "甲乙丙",
                                        LkjDutyTest.limit(1, "0.300", "0.700", 65)),
                                new DutyCard.Entry(
                                        east.lineId(),
                                        "乙丁",
                                        LkjDutyTest.limit(2, "0.100", "0.300", 40))));
        var orders = new LkjNotices(card);
        var now = java.time.LocalDateTime.of(2026, 1, 1, 0, 0);
        rt.notices(orders, true, now);
        assertEquals(1, orders.view().current().size());
        assertTrue(rt.choose(ChoiceKind.BRANCH, 7).accepted());
        rt.notices(orders, true, now);
        assertEquals(
                List.of(300.0, 600.0),
                orders.view().current().stream().map(LkjNotices.Row::from).toList());
        assertTrue(
                rt.targets().stream()
                        .anyMatch(t -> t.routePositionMeters() == 600 && t.speedKph() == 40));
        assertTrue(rt.choose(ChoiceKind.BRANCH, 9).accepted());
        rt.notices(orders, true, now);
        assertFalse(rt.targets().stream().anyMatch(t -> t.speedKph() == 40));
        assertEquals(1, orders.view().current().size());
    }
}
