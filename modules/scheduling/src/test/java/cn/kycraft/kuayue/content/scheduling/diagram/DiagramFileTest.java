package cn.kycraft.kuayue.content.scheduling.diagram;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.DiagramAtlas;
import cn.kycraft.kuayue.storage.*;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;

class DiagramFileTest {
    private record Computer(WorkVolume volume, byte[] scan) implements Workstation {
        public boolean connected() {
            return true;
        }

        public boolean valid(ServerPlayer player) {
            return true;
        }

        public String selectedScan() {
            return "清平线.nbt";
        }

        public List<String> scans() {
            return List.of(selectedScan());
        }

        public void selectScan(String path) {}

        public Reader reader() {
            return null;
        }

        public void printSheets(int count, Supplier<List<ItemStack>> job) {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void serverRebuildsBeforeWritingAndProtectsTheFirstUsersResult(@TempDir Path folder)
            throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var a = new DiagramFile(pc);
            var b = new DiagramFile(pc);
            var initial = DiagramFile.decode(a.load());
            assertNull(initial.saved());
            b.load();
            var request =
                    TrainPlannerTest.train("K711", 86300, TrainPlannerTest.THROUGH)
                            .withDays(List.of(0, 2, 4));
            var job = new Job("2026-12-31", TrainPlannerTest.RULES, List.of(request));
            byte[] body = DiagramFile.encode(new DiagramFile.Submission(0, job));
            var written = DiagramFile.decode(a.save(body)).saved();
            assertEquals(72, written.secondsPerSimSecond());
            assertEquals(3, written.runs().size());
            // 13 km at 20 m/s plus 20 s for acceleration and braking.
            assertEquals(86300 + 670 * 72, written.runs().getFirst().calls().getLast().arrival());
            assertThrows(IOException.class, () -> b.save(body));
            var reopened =
                    DiagramFile.decode(new DiagramFile(new Computer(volume, new byte[0])).load());
            assertEquals(written, reopened.saved());
            assertTrue(reopened.lines().isEmpty());
        }
    }

    @Test
    void editingIsVisibleToOtherOperatorsBeforeDiskSave(@TempDir Path folder) throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var file = new DiagramFile(pc);
            file.join();
            var job = new Job("2026-12-31", TrainPlannerTest.RULES, List.of());
            byte[] body = DiagramFile.encode(new DiagramFile.Submission(0, job));
            file.submit(0, body, true);
            assertTrue(file.modified());
            assertEquals(job, DiagramFile.decode(file.join()).saved().job());
            assertFalse(volume.paths().contains(DiagramFile.PATH));
            assertThrows(IOException.class, () -> file.submit(0, body, false));
            file.submit(1, new byte[0], true);
            assertFalse(file.modified());
            assertNull(DiagramFile.decode(file.join()).saved());
            file.submit(2, body, true);
            file.submit(3, body, false);
            assertFalse(file.modified());
            assertEquals(job, DiagramFile.decode(new DiagramFile(pc).load()).saved().job());
        }
    }

    @Test
    void removingLastServicePersistsAnEmptyDiagram(@TempDir Path folder) throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var file = new DiagramFile(pc);
            file.load();
            var job = new Job("2026-12-31", TrainPlannerTest.RULES, List.of());
            file.save(DiagramFile.encode(new DiagramFile.Submission(0, job)));
            var reopened = DiagramFile.decode(new DiagramFile(pc).load()).saved();
            assertEquals(job, reopened.job());
            assertTrue(reopened.runs().isEmpty());
        }
    }

    @Test
    void recurringRuleIsSavedAndRecomputedAfterTheSnapshotEnds(@TempDir Path folder)
            throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var file = new DiagramFile(pc);
            file.load();
            var request =
                    TrainPlannerTest.train("K711", 86300, TrainPlannerTest.THROUGH)
                            .withFixed(new Fixed(1, 0, Map.of(32, false)));
            var job = new Job("2026-12-31", TrainPlannerTest.RULES, List.of(request));
            file.save(DiagramFile.encode(new DiagramFile.Submission(0, job)));
            var r =
                    DiagramFile.decode(new DiagramFile(new Computer(volume, new byte[0])).load())
                            .saved();
            assertEquals(job, r.job());
            assertEquals(31, r.runs().size());
            var base = java.time.LocalDate.parse(job.date());
            assertTrue(r.departures(0, base.plusDays(32)).isEmpty());
            assertEquals(1, r.departures(0, base.plusDays(33)).size());
        }
    }

    @Test
    void conflictingTrainsAndOvernightWorkCanBeSavedWithoutMovingAnyone(@TempDir Path folder)
            throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var file = new DiagramFile(pc);
            file.load();
            var train = TrainPlannerTest.train("K711", DAY_SECONDS - 720, TrainPlannerTest.THROUGH);
            var freight = TrainPlannerTest.train("41001", DAY_SECONDS - 660, TrainPlannerTest.THROUGH);
            var work =
                    new WorkWindow(
                            0,
                            1,
                            WorkWindow.Side.DOWN,
                            DAY_SECONDS - 300,
                            new Interval(7500),
                            0,
                            List.of(0),
                            null);
            var initial = new Job("2026-12-21", TrainPlannerTest.RULES, List.of(train, freight));
            var job = initial.withWorks(List.of(work));
            var saved =
                    DiagramFile.decode(
                                    file.save(
                                            DiagramFile.encode(new DiagramFile.Submission(0, job))))
                            .saved();
            var r = DiagramFile.decode(new DiagramFile(pc).load()).saved();
            assertEquals(job, r.job());
            assertEquals(saved, r);
            assertEquals(
                    2, r.conflicts().stream().filter(c -> c.kind() == Conflict.Kind.WORK).count());
            assertTrue(r.conflicts().stream().anyMatch(c -> c.kind() == Conflict.Kind.DEPARTURE));
            assertEquals(DAY_SECONDS - 720, r.runs().getFirst().calls().getFirst().departure());
            assertEquals(DAY_SECONDS - 660, r.runs().getLast().calls().getFirst().departure());
            assertEquals(r.runs(), TrainPlanner.plan(r.routes(), initial).runs());
            var moved = TrainPlannerTest.train("K711", 16 * 3600, TrainPlannerTest.THROUGH);
            var amended =
                    TrainPlanner.plan(r.routes(), r.job().withTrains(List.of(moved, freight)));
            assertEquals(r.runs().getLast(), amended.runs().getLast());
            assertEquals(
                    1,
                    amended.conflicts().stream()
                            .filter(c -> c.kind() == Conflict.Kind.WORK)
                            .count());
        }
    }

    @Test
    void changingPrimaryKeepsTrainsLimitsAndWorksThroughSharedEditAndOfflineReload(
            @TempDir Path folder) throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var file = new DiagramFile(pc);
            var routes = DiagramFile.decode(file.load()).catalog();
            var train = TrainPlannerTest.train("K1", 0, TrainPlannerTest.THROUGH).onRoute(1);
            var window = new WorkWindow(0, 1, WorkWindow.Side.DOWN, 0, new Interval(3600), 0,
                    List.of(0), null, 0);
            var rules = new Rules(120, new Interval(60), new Interval(50), new Interval(10), Map.of(1, 85.0));
            var job = new Job("2026-12-21", rules, List.of(train), List.of(window));
            var selected = List.of(new Route("清平线.nbt", routes.getFirst().line(), Primary.DECREASING),
                    new Route("清平线.nbt", routes.getLast().line(), Primary.BOTH));
            assertEquals(job, job.reindex(routes, selected));
            var request = DiagramFile.encode(DiagramFile.Submission.from(routes, selected, job));
            var view = DiagramFile.decode(file.submit(0, request, true));
            assertEquals(selected, view.catalog());
            assertEquals(selected, DiagramFile.decode(file.join()).saved().routes());
            assertThrows(IOException.class, () -> file.submit(0, request, true));
            var wrong = new DiagramFile.Submission(List.of(0, 1), job, null, List.of(Primary.BOTH));
            assertThrows(IOException.class, () -> file.submit(1, DiagramFile.encode(wrong), true));
            var saved = DiagramFile.decode(file.submit(1, request, false)).saved();
            var reopened = DiagramFile.decode(new DiagramFile(new Computer(volume, new byte[0])).load());
            assertEquals(selected, reopened.catalog());
            assertEquals(saved, reopened.saved());
            assertEquals(job, saved.job());
            assertEquals(7350, train.legs().getFirst().metres(saved.routes().getLast().line()));
            assertTrue(saved.routes().getFirst().reverse(false));
            assertFalse(saved.routes().getLast().reverse(false));
        }
    }

    @Test
    void mixedBookReopensOfflineAndDoesNotDependOnScanOrder(@TempDir Path folder) throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.twoLineCards());
            var file = new DiagramFile(pc);
            var opened = DiagramFile.decode(file.load());
            var train = TrainPlannerTest.train("K1", 0, TrainPlannerTest.THROUGH).onRoute(1);
            var window =
                    new WorkWindow(
                            0,
                            1,
                            WorkWindow.Side.DOWN,
                            0,
                            new Interval(3600),
                            0,
                            List.of(0),
                            null,
                            0);
            var job =
                    new Job("2026-12-21", TrainPlannerTest.RULES, List.of(train), List.of(window));
            var saved =
                    DiagramFile.decode(
                                    file.save(
                                            DiagramFile.encode(
                                                    new DiagramFile.Submission(
                                                            List.of(1, 0), job))))
                            .saved();
            assertEquals(opened.catalog().reversed(), saved.routes());
            assertEquals(opened.lines().getFirst(), saved.line(saved.runs().getFirst()));
            assertTrue(saved.conflicts().isEmpty());
            var offline = new DiagramFile(new Computer(volume, new byte[0]));
            var reopened = DiagramFile.decode(offline.load());
            assertEquals(saved, reopened.saved());
            assertEquals(saved.routes(), reopened.catalog());
            var edited = job.withWorks(List.of(window.onRoute(1)));
            var updated =
                    DiagramFile.decode(
                                    offline.save(
                                            DiagramFile.encode(
                                                    new DiagramFile.Submission(
                                                            List.of(0, 1), edited))))
                            .saved();
            assertEquals(1, updated.conflicts().size());
            assertEquals(saved.runs(), updated.runs());
            for (var bad : List.of(List.of(0, 0), List.of(-1, 1), List.of(0, 2))) {
                assertThrows(
                        IOException.class,
                        () ->
                                offline.save(
                                        DiagramFile.encode(new DiagramFile.Submission(bad, job))));
            }
            assertEquals(updated, DiagramFile.decode(new DiagramFile(pc).load()).saved());
        }
    }

    @Test
    void existingSingleLineFileCanGainAnotherRouteWithoutReplacingItsTrains(@TempDir Path folder)
            throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.twoLineCards());
            var file = new DiagramFile(pc);
            var line = SurveyLines.read(pc.scan()).getFirst();
            var train = TrainPlannerTest.train("K1", 0, TrainPlannerTest.THROUGH);
            var job = new Job("2026-12-21", TrainPlannerTest.RULES, List.of(train));
            volume.write(DiagramFile.PATH, DiagramFile.drawing(List.of(new Route(pc.selectedScan(),line)),job));
            var opened = DiagramFile.decode(file.load());
            assertEquals(1, opened.saved().routes().size());
            assertEquals(job, opened.saved().job());
            assertEquals(2, opened.catalog().size());
            var saved =
                    DiagramFile.decode(
                                    file.save(
                                            DiagramFile.encode(
                                                    new DiagramFile.Submission(
                                                            List.of(0, 1), job))))
                            .saved();
            assertEquals(opened.saved().runs(), saved.runs());
            assertEquals(2, saved.routes().size());
        }
    }

    @Test
    void meanSpeedRoundTripAndRejectedSubmissionsLeaveSavedFileIntact(@TempDir Path folder)
            throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var file = new DiagramFile(pc);
            var workspace = DiagramFile.decode(file.load());
            var request = TrainPlannerTest.train("K711", 7200, TrainPlannerTest.THROUGH);
            var job = new Job("2026-12-31", TrainPlannerTest.RULES, List.of(request));
            var r = TrainPlanner.plan(workspace.source(), workspace.lines().getFirst(), job);
            var e = new SectionEdit(r, r.runs().getFirst(), 0, true);
            var written = e.speed(60, false);
            var expected =
                    DiagramFile.decode(
                                    file.save(
                                            DiagramFile.encode(
                                                    new DiagramFile.Submission(
                                                            0, written.apply(job)))))
                            .saved();
            assertEquals(written.run(), expected.runs().getFirst());
            for (var invalid :
                    List.of(
                            new Stop(1, 0, 0, new Standard(300, 100, 100)),
                            new Stop(1, 0, 0, new Standard(5, 0, 0)))) {
                var bad =
                        TrainPlannerTest.train(
                                "K711",
                                7200,
                                List.of(
                                        request.stops().getFirst(),
                                        invalid,
                                        request.stops().getLast()));
                var packet =
                        DiagramFile.encode(
                                new DiagramFile.Submission(0, job.withTrains(List.of(bad))));
                assertThrows(IllegalArgumentException.class, () -> file.save(packet));
            }
            var reopened = DiagramFile.decode(new DiagramFile(pc).load()).saved();
            assertEquals(expected, reopened);
            assertEquals(
                    new Standard(420, 0, 0),
                    reopened.job().trains().getFirst().stops().get(1).standard());
            var data = RailwayNbt.read(volume.read(DiagramFile.PATH));
            var stops = data.getCompound("Data").getCompound("job")
                    .getList("trains",10).getCompound(0).getList("stops",10);
            assertFalse(stops.getCompound(1).contains("averageKmh"));
            assertTrue(stops.getCompound(1).contains("standard"));
            data.putInt("SchemaVersion", -1);
            volume.write(DiagramFile.PATH, RailwayNbt.write(data));
            assertThrows(IOException.class, () -> new DiagramFile(pc).load());
        }
    }

    private static byte[] library(Stock... stocks) {
        return DiagramFile.encode(new DiagramFile.Submission(new StockLibrary(List.of(stocks))));
    }

    @Test
    void librarySavesWithoutDrawingAndSurvivesAnEmptyList(@TempDir Path folder) throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, new byte[0]);
            var app = new DiagramFile(pc);
            var first = DiagramFile.decode(app.load());
            assertTrue(first.catalog().isEmpty());
            assertEquals(2, first.stocks().entries().size());
            var model = new Stock("慢货", 60, .2, .45);
            var saved = DiagramFile.decode(app.save(library(model)));
            assertEquals(List.of(model), saved.stocks().entries());
            assertFalse(volume.paths().contains(DiagramFile.PATH));
            var second = new DiagramFile(pc);
            assertEquals(saved.stocks(), DiagramFile.decode(second.load()).stocks());
            second.save(library());
            assertTrue(DiagramFile.decode(new DiagramFile(pc).load()).stocks().entries().isEmpty());
        }
    }

    @Test
    void libraryAndTimetableHaveIndependentWritesAndConcurrencyChecks(@TempDir Path folder)
            throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var a = new DiagramFile(pc);
            var b = new DiagramFile(pc);
            a.load();
            b.load();
            var train = TrainPlannerTest.train("K711", 7200, TrainPlannerTest.THROUGH);
            var job = new Job("2026-12-31", TrainPlannerTest.RULES, List.of(train));
            byte[] packet = DiagramFile.encode(new DiagramFile.Submission(0, job));
            a.save(packet);
            byte[] before = volume.read(DiagramFile.PATH);
            var old = DiagramFile.decode(new DiagramFile(pc).load());
            assertTrue(old.stocks().entries().contains(train.stock()));
            var alternative = new Stock(train.stock().name(), 60, .5, .7);
            b.save(library(alternative));
            assertArrayEquals(before, volume.read(DiagramFile.PATH));
            assertThrows(IOException.class, () -> a.save(library(train.stock())));
            assertThrows(IOException.class, () -> b.save(packet));
            a.save(packet);
            var after = DiagramFile.decode(new DiagramFile(pc).load());
            assertEquals(List.of(alternative), after.stocks().entries());
            assertEquals(old.saved(), after.saved());
            assertEquals(train.stock(), after.saved().job().trains().getFirst().stock());
            assertEquals(alternative, after.stocks().forNewTrain(job.trains()));
        }
    }

    @Test
    void invalidEntriesCannotReplaceAnExistingLibrary(@TempDir Path folder) throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, new byte[0]);
            var app = new DiagramFile(pc);
            app.load();
            app.save(library(StockLibrary.PASSENGER));
            var before = volume.read(DiagramFile.STOCK_PATH);
            var bad = RailwayNbt.read(library(StockLibrary.PASSENGER));
            bad.getCompound("Data").getCompound("stocks").getList("entries",10).getCompound(0).putDouble("speed",-1);
            assertThrows(IllegalArgumentException.class, () -> app.save(RailwayNbt.write(bad)));
            assertArrayEquals(before, volume.read(DiagramFile.STOCK_PATH));
        }
    }

    @Test
    void stoppingOnlyRunKeepsEditablePlanOnDisk(@TempDir Path folder) throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var file = new DiagramFile(pc);
            file.load();
            var request = TrainPlannerTest.train("K711", 86300, TrainPlannerTest.THROUGH);
            var job = new Job("2026-12-31", TrainPlannerTest.RULES, List.of(request));
            var suspended = job.suspend(job.entries().getFirst());
            file.save(DiagramFile.encode(new DiagramFile.Submission(0, suspended)));
            var reloaded = DiagramFile.decode(new DiagramFile(pc).load()).saved();
            assertEquals(suspended, reloaded.job());
            assertTrue(reloaded.runs().isEmpty());
            var plan = reloaded.job().trains().getFirst();
            assertEquals(Set.of(0), plan.suspendedDays());
            assertEquals(request, plan.withDays(plan.days()));
        }
    }

    @Test
    void twoEditorsCannotSpliceUploadsOrReplaceTheWinnersDisk(@TempDir Path folder) throws Exception {
        try (var volume = new PathWorkVolume(UUID.randomUUID(), folder)) {
            var pc = new Computer(volume, DiagramAtlas.scan());
            var file = new DiagramFile(pc);
            file.join();
            var job = new Job("2026-12-31", TrainPlannerTest.RULES, List.of());
            byte[] body = DiagramFile.encode(new DiagramFile.Submission(0, job));
            var a = new DiagramMenu.Upload();
            var b = new DiagramMenu.Upload();
            var head = new DiagramMenu.Write(1,0,false,true,false,java.util.Arrays.copyOf(body,10));
            var tail = new DiagramMenu.Write(1,0,false,false,true,java.util.Arrays.copyOfRange(body,10,body.length));
            assertNull(a.accept(file,head,false));
            assertThrows(IOException.class, () -> b.accept(file,tail,false));
            assertThrows(IOException.class, () -> a.accept(file,
                    new DiagramMenu.Write(1,0,true,false,true,tail.data()),false));
            assertThrows(IOException.class, () -> a.accept(file,tail,false));
            assertThrows(IllegalArgumentException.class, () -> b.accept(file,tail,true));
            assertNull(a.accept(file,head,false));
            assertThrows(IOException.class, () -> a.accept(file,
                    new DiagramMenu.Write(1,0,false,false,true,new byte[DiagramFile.MAX]),false));
            assertEquals(0,file.revision());
            assertFalse(volume.paths().contains(DiagramFile.PATH));
            assertNull(a.accept(file,head,false));
            assertNull(b.accept(file,head,false));
            var winner = a.accept(file,tail,false);
            assertEquals(job,DiagramFile.decode(winner).saved().job());
            assertThrows(IOException.class, () -> b.accept(file,tail,false));
            assertEquals(1,file.revision());
            assertArrayEquals(winner,file.view());
            assertEquals(job,DiagramFile.decode(new DiagramFile(pc).load()).saved().job());
        }
    }
}
