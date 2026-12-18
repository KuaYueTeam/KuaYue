package cn.kycraft.kuayue.driving.data;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.LkjRuntime;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjMileageTest {
    private static final UUID STATION = UUID.randomUUID();

    private static LkjData.Route route(List<LkjData.Mileage> mileage) {
        return new LkjData.Route(
                UUID.randomUUID(),
                1,
                "mileage",
                1000,
                LkjData.Direction.FORWARD,
                STATION,
                STATION,
                mileage,
                List.of(),
                List.of(),
                List.of(),
                List.of(new LkjData.StationPoint(STATION, 499, 499)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of());
    }

    @Test
    void sharedCalibrationPointUsesNewSegmentRegardlessOfRecordOrder() {
        var before = new LkjData.Mileage(0, 500, 10, 1);
        var after = new LkjData.Mileage(500, 1000, 10.8, 1);
        for (var mileage : List.of(List.of(before, after), List.of(after, before))) {
            var route = route(mileage);
            assertEquals(10, route.kilometre(0), 1e-9);
            assertEquals(10.499, route.kilometre(499), 1e-9);
            assertEquals(10.8, route.kilometre(500), 1e-9);
            assertEquals(10.801, route.kilometre(501), 1e-9);
            assertEquals(11.3, route.kilometre(1000), 1e-9);
            assertTrue(Double.isNaN(route.kilometre(-1)));
            assertTrue(Double.isNaN(route.kilometre(1001)));
            assertTrue(Double.isNaN(route.kilometre(Double.NaN)));
        }
    }

    @Test
    void decreasingMileageUsesTheNewCalibrationWithoutReversingTheDistanceAxis() {
        var route =
                route(
                        List.of(
                                new LkjData.Mileage(500, 1000, 8.8, -1),
                                new LkjData.Mileage(0, 500, 10, -1)));
        assertEquals(9.501, route.kilometre(499), 1e-9);
        assertEquals(8.8, route.kilometre(500), 1e-9);
        assertEquals(8.799, route.kilometre(501), 1e-9);
        assertEquals(8.3, route.kilometre(1000), 1e-9);
        var runtime =
                new LkjRuntime(
                        new LkjData.LoadedData(
                                UUID.randomUUID(),
                                List.of(new LkjData.Station(STATION, 1, "station")),
                                List.of(route)));
        assertTrue(runtime.configure(1, 1, 100).accepted());
        assertTrue(runtime.start(0, 20).accepted());
        runtime.speed(1, 20);
        assertEquals(500, runtime.position());
        assertEquals(1, runtime.distanceTravelled());
        assertEquals(8.8, runtime.snapshot().kilometre(), 1e-9);
        runtime.speed(2, 20);
        assertEquals(501, runtime.position());
        assertEquals(2, runtime.distanceTravelled());
        assertEquals(8.799, runtime.snapshot().kilometre(), 1e-9);
    }

    @Test
    void missingMileageNeverExtrapolatesAcrossGaps() {
        assertTrue(Double.isNaN(route(List.of()).kilometre(500)));
        var route =
                route(
                        List.of(
                                new LkjData.Mileage(0, 400, 10, 1),
                                new LkjData.Mileage(600, 1000, 20, 1)));
        assertEquals(10.4, route.kilometre(400), 1e-9);
        assertTrue(Double.isNaN(route.kilometre(500)));
        assertEquals(20, route.kilometre(600), 1e-9);
    }
}
