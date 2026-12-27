package cn.kycraft.kuayue.content.scheduling.dmis;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentre.*;
import static cn.kycraft.kuayue.content.scheduling.dmis.DispatchCentreTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.content.scheduling.diagram.Timetable;
import cn.kycraft.kuayue.dispatch.StationFeed;
import cn.kycraft.kuayue.storage.ServerRacks;
import cn.kycraft.kuayue.time.RailwayClock;


import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

class DispatchDayLifecycleTest {
    private static DispatchCentre centre(int start, int dwell) {
        var db = new DispatchCentre();
        var version = db.publish(file(start, dwell), "编图", T);
        db.enable(version, DATE, "维护", T);
        return db;
    }

    private static Visit signVisit(DispatchCentre db, DispatchPlan day, UUID site, long time) {
        assertEquals(1, db.issue(day, Set.of(site), time, time + DAY_MILLIS, "调度", time));
        assertTrue(db.receive(site, time + 10));
        var batch = db.station(site).lastPlan();
        db.sign(site, batch.id, "车站", time + 20);
        return batch.entries.values().iterator().next();
    }

    @Test
    void withdrawnCrossMidnightRunStaysWithdrawnAfterRestart() {
        for (boolean delete : List.of(false, true)) {
            var db = centre(86341, 0);
            var day = db.day(DATE);
            var train = day.trains.getFirst();
            var site = day.sites.get(1).id();
            long from = T + DAY_MILLIS - 3600000;
            long until = T + DAY_MILLIS + 6 * 3600000;
            assertEquals(1, db.issue(day, Set.of(site), from, until, "调度", from));
            db.receive(site, from + 1);
            db.sign(site, db.station(site).lastPlan().id, "乙站", from + 2);
            var visitKey = train.calls.get(1).key;
            assertTrue(db.station(site).signed.containsKey(visitKey));

            var edited = PlanFile.decode(PlanFile.encode(day));
            if (delete) edited.trains.clear();
            else edited.suspended.put(
                    train.number, new DispatchPlan.Period("12/24/2026", "12/25/2026"));
            db.commit(edited, day.revision, "行调", from + 100);
            assertEquals(1, db.issue(edited, Set.of(site), from, until, "行调", from + 101));
            var withdrawal = db.station(site).lastPlan();
            assertTrue(withdrawal.removed.contains(visitKey));
            db.receive(site, from + 102);
            db.sign(site, withdrawal.id, "乙站", from + 103);
            assertFalse(db.station(site).signed.containsKey(visitKey));

            var restored = DispatchCentre.read(db.snapshot());
            var next = restored.day(DATE.plusDays(1));
            assertTrue(next.trains.stream().noneMatch(t -> t.runKey.equals(train.runKey)));
            restored.issue(next, Set.of(site), T + DAY_MILLIS, until, "行调", T + DAY_MILLIS + 10);
            var latest = restored.station(site).lastPlan();
            assertFalse(latest != null && latest.entries.containsKey(visitKey));
        }
    }

    // A disconnected desk can exercise view and report editing without a running game server.
    private static DeskConnection offlineDesk(DispatchCentre db, UUID site) throws Exception {
        var racks = new ServerRacks();
        var rack = racks.place(new BlockPos(0, 64, 0), UUID.randomUUID(), null);
        rack.install(SERVICE);
        rack.power(SERVICE, true);
        var pc = new DeskLoginTest.MutableComputer(
                new BlockPos(2, 64, 2), List.of(rack), rack.id());
        var stations = new WiredStations();
        var board = new StationFeed.Board(
                site, "乙", UUID.randomUUID(), BlockPos.ZERO, "A", new byte[0]);
        var terminal = stations.open(racks, rack, pc, List.of(board), T);
        terminal.sync(db);
        pc.racks = List.of();
        var handle = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        handle.setAccessible(true);
        var desk = (DeskConnection) ((sun.misc.Unsafe) handle.get(null))
                .allocateInstance(DeskConnection.class);
        set(desk, "app", SchedulingSoftware.STPC);
        set(desk, "station", terminal);
        set(desk, "stations", stations);
        set(desk, "rack", rack);
        set(desk, "pc", pc);
        set(desk, "pages", DeskConnection.Pages.on(pc));
        set(desk, "user", "值班员");
        assertFalse(desk.wired());
        return desk;
    }

    private static void set(Object instance, String field, Object value) throws Exception {
        Field member = instance.getClass().getDeclaredField(field);
        member.setAccessible(true);
        member.set(instance, value);
    }

    @Test
    void offlineArrivalCorrectionPreservesUneditedTelemetry() throws Exception {
        var db = centre(10, 60);
        var day = db.day(DATE);
        var site = day.sites.get(1).id();
        var visit = signVisit(db, day, site, T);
        var automatic = new Event();
        automatic.key = visit.key();
        automatic.in = automatic.out = "G123";
        automatic.track = visit.track();
        automatic.stock = visit.stock().toString();
        automatic.entered = visit.arr() - 15000;
        automatic.arrived = visit.arr();
        automatic.departed = visit.dep() + 400;
        automatic.left = visit.dep() + 20000;
        automatic.changed = automatic.left;
        db.report(site, automatic);
        assertNull(db.station(site).effective("G123", visit.dep() + 25000));

        var desk = offlineDesk(db, site);
        var method = DeskConnection.class.getDeclaredMethod("report", List.class, long.class);
        method.setAccessible(true);
        method.invoke(
                desk,
                List.of(
                        visit.key(), "G123", "G123", visit.track(),
                        RailwayClock.displaySecond(visit.arr() + 1000),
                        RailwayClock.displaySecond(visit.dep()), "修正到达", "true"),
                visit.dep() + 30000);
        assertTrue(desk.station.waiting.containsKey(visit.key()));
        var field = DeskConnection.class.getDeclaredField("stations");
        field.setAccessible(true);
        var stations = (WiredStations)field.get(desk);
        var disk = stations.save(new net.minecraft.nbt.CompoundTag(),null);
        var terminal = WiredStations.read(RailwayNbt.read(RailwayNbt.write(disk)),null).local(desk.pc);
        assertNotNull(terminal);
        assertEquals(visit,terminal.received.signed.get(visit.key()));
        assertTrue(terminal.flush(db,1,true));
        assertTrue(terminal.waiting.isEmpty());
        assertFalse(terminal.flush(db,1,true));
        var restored = DispatchCentre.read(db.snapshot());
        assertTrue(terminal.sync(restored));
        assertFalse(terminal.sync(restored));
        assertEquals(automatic.arrived + 1000, terminal.received.events.get(visit.key()).arrived);
        assertEquals(automatic.arrived + 1000,restored.day(DATE).trains.getFirst().calls.get(1).actualArrived);
        var corrected = restored.station(site).events.get(visit.key());
        assertAll(
                () -> assertEquals(automatic.entered, corrected.entered),
                () -> assertEquals(automatic.left, corrected.left),
                () -> assertEquals(automatic.stock, corrected.stock),
                () -> assertEquals(automatic.in, corrected.in),
                () -> assertEquals(automatic.out, corrected.out),
                () -> assertEquals(automatic.track, corrected.track),
                () -> assertEquals(automatic.departed, corrected.departed),
                () -> assertEquals(automatic.arrived + 1000, corrected.arrived),
                () -> assertNull(restored.station(site).effective("G123", visit.dep() + 31000)));
    }

    @Test
    void currentSignedVisitRemainsInJournalAfterHistoryLimit() throws Exception {
        var db = new DispatchCentre();
        var data = RailwayNbt.read(file(18000, 60));
        var first = RailwayClock.date().minusDays(256);
        long start = midnight(first.toString());
        data.getCompound("Data").getCompound("job").putString("date", first.toString());
        var request = data.getCompound("Data").getCompound("job").getList("trains",10).getCompound(0);
        request.put("fixed", RailwayNbt.fields(new Timetable.Fixed(1, 0, Map.of())));
        var version = db.publish(RailwayNbt.write(data), "编图", T);
        db.enable(version, first, "维护", start);
        var site = db.day(first).sites.get(1).id();
        String[] oldestKey = new String[1];

        for (int i = 0; i <= 256; i++) {
            var day = db.day(first.plusDays(i));
            var visit = signVisit(db, day, site, start + DAY_MILLIS * i);
            if (i == 0) oldestKey[0] = visit.key();
            if (i == 256) {
                var desk = offlineDesk(db, site);
                var view = desk.view(false);
                assertTrue(view.visits.stream().anyMatch(v -> v.key().equals(visit.key())));
                assertTrue(view.mail.stream().anyMatch(b -> b.entries.containsKey(visit.key())));
                assertTrue(view.visits.size() <= 256);
                assertEquals(2, view.journalPages);
                assertTrue(view.events.stream().noneMatch(e -> e.key.equals(oldestKey[0])));
                desk.command("journal_page", List.of("1"), -1);
                var history = desk.view(false);
                assertEquals(1, history.journalPage);
                assertTrue(history.events.stream().anyMatch(e -> e.key.equals(oldestKey[0])));
                assertTrue(history.events.size() <= 256);
            }
            var event = new Event();
            event.key = visit.key();
            event.in = "G123";
            event.track = visit.track();
            event.arrived = visit.arr();
            event.departed = visit.dep();
            event.left = visit.dep() + 5000;
            event.changed = event.left;
            db.report(site, event);
        }
    }
}
