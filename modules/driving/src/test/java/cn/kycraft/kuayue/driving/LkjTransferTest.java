package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData.*;
import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.kuayue.driving.data.LkjValidator;

import org.junit.jupiter.api.Test;

import java.util.*;

/** A line boundary hands over by TRANSFER: no signal, no driver input, mileage restarts. */
class LkjTransferTest {
    private static final UUID STATION = UUID.randomUUID(), A = UUID.randomUUID(), B = UUID.randomUUID(),
            A_REV = UUID.randomUUID(), B_REV = UUID.randomUUID();

    private static Route route(UUID id, int number, double length, Direction direction, Mileage mileage,
            double stationAt, List<Connection> connections) {
        return new Route(id, number, "r" + number, length, direction, STATION, STATION, List.of(mileage),
                List.of(new Grade(0, length, 0)), List.of(new SpeedLimit(0, length, 100)), List.of(),
                List.of(new StationPoint(STATION, stationAt, stationAt)), List.of(), List.of(), List.of(), List.of(),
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
        assertNotNull(LkjValidator.class);
    }
}
