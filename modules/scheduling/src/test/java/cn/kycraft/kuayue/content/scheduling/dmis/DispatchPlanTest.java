package cn.kycraft.kuayue.content.scheduling.dmis;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.storage.PathWorkVolume;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

class DispatchPlanTest {
    @Test
    void minutesStayOnTheirServiceDay() {
        assertEquals(1110, minute("18.30"));
        assertEquals("00:02", time(1442));
        assertEquals(1442, near(minute("00:02"), 1438));
        assertThrows(IllegalArgumentException.class, () -> minute("12:60"));
        assertThrows(IllegalArgumentException.class, () -> minute("-1"));
        assertThrows(IllegalArgumentException.class, () -> minute("12:08:20"));
    }

    @Test
    void routesHaveTwoDistinctOccurrencesOfXinzheng() {
        var d = Zhengnan.sample();
        assertEquals(ROWS.get(0), ROWS.get(10));
        var branch = d.generate("30121", 0, 1000, false, true, false);
        var main = d.generate("K151", 6, 1422, false, false, true);
        assertNull(branch.at(10));
        assertNull(main.at(0));
        assertEquals("新密", ROWS.get(branch.end().row));
        assertEquals("孟庙", ROWS.get(main.end().row));
        assertTrue(main.end().arr > 1440);
        assertThrows(IllegalArgumentException.class, () -> branch.add(6, 1200));
    }

    @Test
    void editingDwellDoesNotMoveReportsAndInvalidEditsAreAtomic() {
        var t = new Train("K151");
        t.add(6, 1080);
        t.add(7, 1090);
        t.add(7, 1094);
        t.add(8, 1108);
        t.add(9, 1120);
        t.end().locked = true;
        t.change(1, 1090, 1098, true);
        assertEquals(1112, t.at(8).arr);
        assertEquals(1120, t.end().arr);
        assertThrows(IllegalArgumentException.class, () -> t.change(1, 1090, 1115, true));
        assertEquals(1112, t.at(8).arr);
        assertEquals(1098, t.at(7).dep);
        t.actualThrough(1);
        assertTrue(t.at(7).actualDeparture);
        assertFalse(t.at(8).actualArrival);
        t.change(1, 1091, 1095, false);
        assertEquals(1112, t.at(8).arr);
    }

    @Test
    void automaticAdjustmentHonoursPriorityAndTimeWindow() {
        var d = new DispatchPlan();
        var fast = d.generate("K151", 6, 1120, false, true, true);
        var slow = d.generate("24031", 6, 1121, false, true, true);
        d.trains.addAll(List.of(slow, fast));
        fast.actualThrough(1);
        assertTrue(d.conflict(fast, fast.start()));
        assertEquals(0, d.adjust(null, 0, 99, 1900, 2200, true));
        assertEquals(1, d.adjust(null, 0, 99, 1100, 1500, true));
        assertEquals(1120, fast.start().arr);
        assertEquals(1125, slow.start().arr);
        assertFalse(d.conflict(fast, fast.start()));
        assertEquals(0, d.adjust(null, 0, 99, 1100, 1500, true));
    }

    @Test
    void aReopenedDiskKeepsAnEmptySheetAndOtherOperatorsCannotOverwrite(@TempDir Path root)
            throws IOException {
        UUID disk = UUID.randomUUID();
        try (var volume = new PathWorkVolume(disk, root)) {
            var a = new PlanFile(volume);
            var b = new PlanFile(volume);
            var plan = PlanFile.decode(a.load());
            b.load();
            assertTrue(plan.trains.size() > 10);
            assertEquals("kuayue", plan.operator);
            plan.operator = "王明";
            plan.trains.clear();
            plan.labels.put("6:0", "K151");
            plan.notes.put("列车编组/K151", "5辆");
            plan.orders.add(new Order(107, "试验", "测试内容", List.of("新郑"), "甲", "K151", "001", false));
            a.save(PlanFile.encode(plan));
            assertThrows(IOException.class, () -> b.save(PlanFile.encode(Zhengnan.sample())));
        }
        try (var volume = new PathWorkVolume(disk, root)) {
            var desk = PlanFile.decode(new PlanFile(volume).load());
            assertTrue(desk.trains.isEmpty());
            assertEquals("王明", desk.operator);
            assertEquals("K151", desk.labels.get("6:0"));
            assertEquals(List.of("新郑"), desk.orders.getFirst().receivers());
        }
    }

    @Test
    void invalidDiskDoesNotGetOverwrittenByTheDemo(@TempDir Path root) throws IOException {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), root)) {
            var d = Zhengnan.sample();
            d.trains.getFirst().start().row = -1;
            var bad = PlanFile.encode(d);
            volume.write(PlanFile.PATH, bad);
            assertThrows(IllegalArgumentException.class, () -> new PlanFile(volume).load());
            assertArrayEquals(bad, volume.read(PlanFile.PATH));
        }
    }

    @Test
    void pathsSurviveRenumberingAndRemainAvailableForF2() {
        var sheet = Zhengnan.sample();
        var catalog = sheet.routes;
        var up = catalog.byId(2);
        catalog.assigned.put("K802", new DeskRoutes.Assignment(2, true, false));
        catalog.replace(2, new DeskRoutes.Route(99, "孟庙开往郑州南", up.stops()));
        var copy = PlanFile.decode(PlanFile.encode(sheet));
        var a = copy.routes.assigned.get("K802");
        assertEquals(99, a.route());
        var train =
                DeskRoutes.draw(
                        copy, copy.routes.byId(a.route()), "K802", 1435, a.origin(), a.terminal());
        assertTrue(train.up());
        assertEquals(18, train.start().row);
        assertEquals(6, train.end().row);
        assertEquals(3, train.start().entrance);
        assertTrue(train.end().arr > 1440);
        copy.routes.delete(99);
        assertFalse(copy.routes.assigned.containsKey("K802"));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new DeskRoutes.Route(
                                1,
                                "跨区段",
                                List.of(
                                        new DeskRoutes.Via(0, 1, 3),
                                        new DeskRoutes.Via(10, 1, 3))));
    }

    @Test
    void extensionAndDirectionAffectAdjustment() {
        var d = new DispatchPlan();
        var t = d.generate("K711", 6, 1110, false, true, true);
        d.trains.add(t);
        var m = new Mark("站内封锁", 6, 1090, 1100, "检修");
        m.direction = "上行";
        m.extendedTo = 1116;
        d.marks.add(m);
        assertEquals(0, d.adjust(t, 0, 99, 0, LIMIT, true));
        m.direction = "下行";
        assertEquals(1, d.adjust(t, 0, 99, 0, LIMIT, true));
        assertEquals(1116, t.start().arr);
        var slow = new Mark("区间慢行", 6, 1100, 1140, "缓行");
        slow.extraMinutes = 4;
        d.marks.add(slow);
        d.adjust(t, 0, 99, 0, LIMIT, true);
        assertEquals(1116 + d.times[6] + 4, t.at(7).arr);
        assertEquals(0, d.adjust(t, 0, 99, 0, LIMIT, true));
    }

    @Test
    void workRecordsAndStagePlanAreScopedToTheMachine(@TempDir Path root) throws IOException {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        try (var diskA = new PathWorkVolume(a, root.resolve(a.toString()));
                var diskB = new PathWorkVolume(b, root.resolve(b.toString()))) {
            var store = new PlanFile(diskA);
            var one = PlanFile.decode(store.load());
            var t = one.generate("K711", 6, 1110, false, true, true);
            one.trains.add(t);
            one.extra.put(
                    t.number, new Extra(new Period("11/07/2004", "11/08/2004"), PlanFile.copy(t)));
            one.suspended.put("30122", new Period("11/06/2004", "11/07/2004"));
            t.change(0, 1110, 1112, true);
            t.engines.add(new Engine("6052", "牵引机车", "柴油机车", "郑州南", "孟庙"));
            one.work.add(new Work("K711", "新郑", "甩车", "-2", "3"));
            one.stock.add(new Stock("新郑", "3", "空车", "敞车", 2, "待装", "孟庙"));
            store.save(PlanFile.encode(one));
            var saved = PlanFile.decode(new PlanFile(diskA).load());
            assertEquals(1112, saved.trains.getLast().start().dep);
            assertEquals(1110, saved.extra.get("K711").train().start().dep);
            assertEquals("6052", saved.trains.getLast().engines.getFirst().number());
            assertTrue(saved.suspended("30122"));
            assertEquals(one.work, saved.work);
            assertEquals(one.stock, saved.stock);
            var other = PlanFile.decode(new PlanFile(diskB).load());
            assertFalse(other.suspended("30122"));
            assertTrue(other.stock.isEmpty());
            assertTrue(other.trains.stream().noneMatch(v -> v.number.equals("K711")));
        }
        assertThrows(IllegalArgumentException.class, () -> new Period("11/31/2004", "12/01/2004"));
        assertThrows(IllegalArgumentException.class, () -> new Period("11/08/2004", "11/07/2004"));
    }

    @Test
    void adjustmentRespectsManualRunAndRestrictedStops() {
        var d = new DispatchPlan();
        var t = d.generate("30125", 0, 1200, false, true, true);
        d.trains.add(t);
        t.start().fixedRun = true;
        t.start().runMinutes = 22;
        t.at(1).dwellMinimum = 5;
        t.exclude = true;
        assertEquals(0, d.adjust(null, 0, 99, 0, LIMIT, true));
        t.exclude = false;
        assertEquals(1, d.adjust(null, 0, 99, 0, LIMIT, true));
        assertEquals(1222, t.at(1).arr);
        assertEquals(1227, t.at(1).dep);
        t.at(2).locked = true;
        t.start().runMinutes = 100;
        assertEquals(0, d.adjust(null, 0, 99, 0, LIMIT, true));
        assertTrue(t.at(1).adjustFailed);
        assertEquals(1222, t.at(1).arr);
    }

    @Test
    void strippedTrainNumberClassifiesPassengerAndFreight() {
        var passenger = new Train("  K151  ");
        assertEquals("K151", passenger.number);
        assertTrue(passenger.passenger);
        assertEquals(1, passenger.priority);
        var shortNum = new Train(" 1462 ");
        assertEquals("1462", shortNum.number);
        assertTrue(shortNum.passenger);
        var freight = new Train(" 24031 ");
        assertEquals("24031", freight.number);
        assertFalse(freight.passenger);
        assertEquals(3, freight.priority);
    }

    @Test
    void carriedOverCallsCanBeEditedWithinMinusDayBound() {
        var t = new Train("G123");
        t.calls.add(new Call(0, -20));
        t.calls.get(0).dep = -15;
        t.calls.add(new Call(1, 5));
        t.calls.get(1).dep = 10;
        t.calls.add(new Call(2, 25));
        t.change(0, -18, -12, true);
        assertEquals(-18, t.calls.get(0).arr);
        assertEquals(-12, t.calls.get(0).dep);
        assertEquals(8, t.calls.get(1).arr);
        assertEquals(28, t.calls.get(2).arr);
        t.change(0, -1440, -1435, false);
        assertEquals(-1440, t.calls.get(0).arr);
        assertThrows(IllegalArgumentException.class, () -> t.change(0, -1441, -1435, false));

        var offline = new Train("K151");
        offline.add(6, 10);
        offline.add(7, 20);
        assertThrows(IllegalArgumentException.class, () -> offline.change(0, -5, 0, false));
        offline.change(0, -5, 0, false, true);
        assertEquals(-5, offline.start().arr);
    }

    @Test
    void decodeRejectsExplicitJsonNullsAndNegativeArrBounds() {
        var baseJson =
                new String(
                        PlanFile.encode(Zhengnan.sample()),
                        java.nio.charset.StandardCharsets.UTF_8);
        assertThrows(
                IllegalArgumentException.class,
                () -> PlanFile.decode("null".getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        for (String field : List.of("date", "section")) {
            var root = com.google.gson.JsonParser.parseString(baseJson).getAsJsonObject();
            root.add(field, com.google.gson.JsonNull.INSTANCE);
            byte[] bad = root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            assertThrows(IllegalArgumentException.class, () -> PlanFile.decode(bad), field);
        }
        for (String field : List.of("runKey", "initialNumber")) {
            var root = com.google.gson.JsonParser.parseString(baseJson).getAsJsonObject();
            root.getAsJsonArray("trains")
                    .get(0)
                    .getAsJsonObject()
                    .add(field, com.google.gson.JsonNull.INSTANCE);
            byte[] bad = root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            assertThrows(IllegalArgumentException.class, () -> PlanFile.decode(bad), field);
        }
        for (String field : List.of("key", "arrivalNumber", "departureNumber", "line")) {
            var root = com.google.gson.JsonParser.parseString(baseJson).getAsJsonObject();
            root.getAsJsonArray("trains")
                    .get(0)
                    .getAsJsonObject()
                    .getAsJsonArray("calls")
                    .get(0)
                    .getAsJsonObject()
                    .add(field, com.google.gson.JsonNull.INSTANCE);
            byte[] bad = root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            assertThrows(IllegalArgumentException.class, () -> PlanFile.decode(bad), field);
        }

        var offlineNeg = Zhengnan.sample();
        offlineNeg.trains.getFirst().start().arr = -1;
        assertThrows(
                IllegalArgumentException.class, () -> PlanFile.decode(PlanFile.encode(offlineNeg)));

        var online = new DispatchPlan();
        online.date = "2026-12-24";
        online.sites =
                List.of(
                        new Site(UUID.randomUUID(), "甲", List.of("Ⅰ"), List.of(UUID.randomUUID())),
                        new Site(UUID.randomUUID(), "乙", List.of("Ⅰ"), List.of(UUID.randomUUID())));
        online.routes = new DeskRoutes();
        online.times = new int[] {5, 0};
        var tr = new Train("G123");
        tr.calls.add(new Call(0, -1440));
        tr.calls.add(new Call(1, 5));
        online.trains.add(tr);
        assertEquals(-1440, PlanFile.decode(PlanFile.encode(online)).trains.getFirst().start().arr);
        tr.start().arr = -1441;
        assertThrows(
                IllegalArgumentException.class, () -> PlanFile.decode(PlanFile.encode(online)));
    }
}
