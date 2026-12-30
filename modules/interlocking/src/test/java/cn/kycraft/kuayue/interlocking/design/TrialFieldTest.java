package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import org.junit.jupiter.api.*;

import java.util.*;

class TrialFieldTest {
    private static InterlockingProject p;
    private static String x, six, eight, track;
    private DesignTrial trial;

    @BeforeAll
    static void generate() throws Exception {
        var source =
                new InterlockingProject(
                        RelayPlantTest.station("清河列车进路").sheets, new InterlockingProject.Edits());
        var packs = Station6502Test.standardPacks();
        var issue =
                assertThrows(Station6502.Problem.class, () -> Station6502.generate(source, packs));
        assertTrue(source.station.ends.containsKey(issue.device), issue.getMessage());
        for (String gate : source.station.ends.keySet()) {
            String number = source.plan.signals.get(gate).number();

            source.station.configure(
                    gate,
                    new StationDesign.Profile(
                            StationDesign.LineLayout.DOUBLE,
                            number.endsWith("F") ? StationDesign.Use.OUT : StationDesign.Use.IN,
                            StationDesign.BlockEquipment.AUTO_FOUR,
                            StationDesign.Detection.TRACK_CIRCUIT,
                            StationDesign.BlockMode.AUTOMATIC,
                            false,
                            false));
        }
        x = signal(source, "X");
        var way =
                source.plan.ways.values().stream()
                        .filter(w -> w.from().equals(x) && w.to().equals(signal(source, "X3")))
                        .findFirst()
                        .orElseThrow();
        track = way.tracks().getLast();
        var stock =
                source.plan.of(InterlockingPlan.Kind.STOCK).stream()
                        .filter(s -> source.plan.members.get(s).contains(track))
                        .findFirst()
                        .orElseThrow();
        assertEquals(
                Set.of(signal(source, "X3"), signal(source, "S3")),
                Set.copyOf(source.station.stockSignals(stock)));
        var routes = source.station.stockRoutes(stock);
        assertTrue(routes.contains(way));
        assertTrue(
                routes.stream()
                        .anyMatch(
                                w ->
                                        w.from().equals(signal(source, "S3"))
                                                && !w.tracks().contains(track)));
        assertFalse(routes.stream().anyMatch(w -> w.from().equals(signal(source, "SI"))));
        six = point(source, "6号岔");
        eight = point(source, "8号岔");
        source.station.data.routes.get(way.id()).guards().put(eight, true);
        // Rejecting incompatible routes is an explicit design operation. Never mutate on
        // generation.
        assertThrows(Station6502.Problem.class, () -> Station6502.generate(source, packs));
        int count = source.enabledRoutes.size();
        var diff = new StationDiff(source);
        assertTrue(diff.changes.size() > 0);
        assertEquals(count, source.enabledRoutes.size());
        diff.apply();
        assertTrue(source.station.data.routes.get(way.id()).guards().get(eight));
        p = Station6502.generate(source, packs).project();
    }

    private static String point(InterlockingProject project, String name) {
        return project.plan.arms.keySet().stream()
                .filter(k -> project.name(k).equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static String signal(InterlockingProject project, String name) {
        return project.plan.signals.keySet().stream()
                .filter(k -> project.plan.signals.get(k).number().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private void step(int n) {
        while (n-- > 0) {
            var result = trial.advance(p, "", null);
            assertTrue(result.conflicts().isEmpty(), () -> result.conflicts().toString());
        }
    }

    private void click(String name) {
        String button =
                p.panelElements.entrySet().stream()
                        .filter(e -> e.getValue().name().equals(name + " LA"))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        trial.button(button, true);
        trial.button(button, false);
    }

    @BeforeEach
    void start() {
        trial = new DesignTrial(p);
        click("X");
        click("S3");
    }

    @Test
    void maintainedButtonChangesOncePerClickAndHoldsBetweenBeats() {
        trial = new DesignTrial(p);
        String key = p.panelElements.entrySet().stream()
                .filter(e -> e.getValue().maintained()).findFirst().orElseThrow().getKey();
        trial.toggleButton(key);
        step(3);
        assertEquals(ON,trial.get(key,"按下"));
        trial.toggleButton(key);
        step(3);
        assertEquals(OFF,trial.get(key,"按下"));
    }

    @Test
    void pausedClicksDriveMotorsAndLightsWithoutManualFeedback() {
        assertTrue(trial.queued().contains("X"));
        step(1);
        assertTrue(trial.keyLog().contains("已采到"), trial.keyLog());
        step(2);
        assertTrue(trial.keyLog().contains("S3"), trial.keyLog());
        step(22);
        assertEquals(ON, trial.get(six, "转换中"));
        assertEquals(OFF, trial.get(six, "反位表示"));
        assertNotNull(trial.waiting());
        assertEquals(OFF, trial.get(x, "开放"));
        step(125);
        for (String id : List.of(six, eight)) {
            assertEquals(ON, trial.get(id, "反位表示"));
            assertEquals(ON, trial.get(id, "锁闭表示"));
        }
        assertEquals(ON, trial.get(x, "U1"));
        assertEquals(ON, trial.get(x, "U2"));
        assertEquals(OFF, trial.get(x, "H"));
        assertEquals(ON, trial.get(x, "开放"));
        var panel = p.edits.panels.values().iterator().next();
        var lights = trial.lights(p, panel);
        var stock = panel.strips().stream().filter(s -> track.equals(s.track())).toList();
        assertFalse(stock.isEmpty());
        for (var strip : stock)
            assertEquals(1, lights.getOrDefault(strip.element(), 0), p.name(strip.element()));
        trial.signal(p, x, List.of());
        step(6);
        assertTrue(trial.manual(x));
        assertEquals(OFF, trial.get(x, "有效"));
        trial.follow(x);
        step(16);
        assertEquals(ON, trial.get(x, "有效"));
    }

    @Test
    void lossOfProtectionClosesTheSignalAndRestoringFeedbackDoesNotReopenIt() {
        step(145);
        assertEquals(ON, trial.get(x, "开放"));
        trial.position(eight, DesignTrial.Position.LOST);
        step(35);
        assertEquals(ON, trial.get(x, "H"));
        assertEquals(ON, trial.get(six, "反位表示"));
        assertEquals(ON, trial.get(six, "锁闭表示"));
        trial.follow(eight);
        step(40);
        assertEquals(ON, trial.get(eight, "反位表示"));
        assertEquals(ON, trial.get(x, "H"));
        assertEquals(OFF, trial.get(x, "开放"));
    }

    @Test
    void oneFailedMotorCanReturnToServiceWithoutResettingTheRest() {
        trial.position(eight, DesignTrial.Position.LOST);
        step(95);
        assertEquals(ON, trial.get(eight, "失表示"));
        assertEquals(OFF, trial.get(x, "开放"));
        assertFalse(trial.manual(six));
        assertTrue(trial.manual(eight));
        trial.follow(eight);
        step(140);
        assertEquals(ON, trial.get(eight, "反位表示"));
        assertEquals(ON, trial.get(x, "开放"));
        trial.reset();
        assertTrue(trial.queued().isEmpty());
        assertEquals(ON, trial.get(eight, "定位表示"));
        assertEquals(ON, trial.get(x, "H"));
        trial.occupation(track, ON);
        step(10);
        assertEquals(ON, trial.get(track, "占用"));
    }

    @Test
    void workerOwnsTheWholeStationUntilAnEditCommits() {
        var source = new InterlockingProject(p.available, p.edits.copy());
        var session = new DesignEditSession();
        session.open(source, false);
        var test = new DesignTrial(source);
        var worker = new DesignTrialWorker();
        var page = new InterlockingProject.Page(x, "output");
        var draft = source.graph(page).copy();
        var expected = draft.nodes.size();
        assertTrue(worker.submit(test, source, session.revision(), page.id(), draft));
        draft.nodes.clear();
        worker.awaitIdle();
        var first = worker.poll();
        assertNull(first.error());
        var compiled = first.snapshot().station();
        assertNotSame(source, compiled);
        assertEquals(expected, compiled.graph(page).nodes.size());
        assertNotSame(source.graph(page), compiled.graph(page));
        assertFalse(compiled.edits.templates.isEmpty());
        compiled.edits.templates.forEach((id, template) -> {
            var original = source.edits.templates.get(id);
            assertNotSame(original, template);
            template.graphs.forEach((key, graph) -> assertNotSame(original.graphs.get(key), graph));
        });
        assertTrue(worker.submit(test, source, session.revision(), "", null));
        worker.awaitIdle();
        assertSame(compiled, worker.poll().snapshot().station());
        session.editGraph(project -> project.edits.names.put(x, "编辑后"));
        assertTrue(worker.submit(test, source, session.revision(), "", null));
        worker.awaitIdle();
        var next = worker.poll();
        assertNull(next.error());
        assertNotSame(compiled, next.snapshot().station());
        assertEquals("编辑后", next.snapshot().station().edits.names.get(x));
        assertNotEquals("编辑后", compiled.edits.names.get(x));
        assertEquals(3, next.snapshot().step());
    }

    @Test
    void lateStepCannotOverwriteAnotherDocumentOrPage() {
        var page = new InterlockingProject.Page(x, "output");
        var worker = new DesignTrialWorker();
        assertTrue(worker.submit(trial, p, page.id(), p.graph(page).copy()));
        worker.awaitIdle();
        var done = worker.poll();
        assertNull(done.error());
        assertTrue(done.belongsTo(trial, p));
        assertFalse(done.belongsTo(new DesignTrial(), p));
        assertFalse(done.belongsTo(trial, new InterlockingProject(p.sheets, p.edits.copy())));
        assertNotNull(done.preview());
        assertSame(done.preview(), done.previewFor(page));
        assertNull(done.previewFor(null));
        assertNull(done.previewFor(new InterlockingProject.Page(six, "output")));
    }

    @Test
    void concurrentAdvanceAndProjectCacheOrSnapshotReadsStayConsistent() throws Exception {
        // Fresh project copy so lazy caches (schemas, departures, defaults) start completely cold.
        var fresh = new InterlockingProject(p.sheets, p.edits.copy());
        var concurrentTrial = new DesignTrial(fresh);
        var worker = new DesignTrialWorker();
        var pages = fresh.pages();
        assertFalse(pages.isEmpty());
        var signalPage = new InterlockingProject.Page(x, "output");
        var signalGraph = fresh.graph(signalPage);
        assertNotNull(signalGraph);

        var errors = new java.util.concurrent.CopyOnWriteArrayList<Throwable>();
        var stop = new java.util.concurrent.atomic.AtomicBoolean();
        var readerPool = java.util.concurrent.Executors.newFixedThreadPool(4);
        var futures = new ArrayList<java.util.concurrent.Future<?>>();
        for (int t = 0; t < 4; t++) {
            final int seed = t;
            futures.add(
                    readerPool.submit(
                            () -> {
                                try {
                                    int idx = seed;
                                    while (!stop.get()) {
                                        var page = pages.get(idx % pages.size());
                                        var g = fresh.graph(page);
                                        assertNotNull(g);
                                        assertNotNull(fresh.schema(page.owner()));
                                        assertNotNull(fresh.departure(x));
                                        var snap = concurrentTrial.snapshot();
                                        assertNotNull(snap);
                                        var preview =
                                                snap.preview(fresh, signalPage.id(), signalGraph);
                                        assertNotNull(preview);
                                        var state = snap.current(fresh, page);
                                        assertNotNull(state);
                                        assertEquals(state,snap.current(fresh, page));
                                        assertEquals(preview.values(),snap.preview(fresh, signalPage.id(), signalGraph).values());
                                        idx += 7;
                                    }
                                } catch (Throwable ex) {
                                    errors.add(ex);
                                }
                            }));
        }

        try {
            long lastStep = 0;
            for (int tick = 0; tick < 40; tick++) {
                assertTrue(
                        worker.submit(concurrentTrial, fresh, signalPage.id(), signalGraph.copy()));
                worker.awaitIdle();
                var done = worker.poll();
                assertNotNull(done);
                assertNull(done.error(), () -> String.valueOf(done.error()));
                assertNotNull(done.step());
                assertNotNull(done.snapshot());
                assertNotNull(done.preview());
                assertSame(done.snapshot(),concurrentTrial.snapshot());
                assertEquals(done.preview().values(),done.snapshot().preview(fresh,signalPage.id(),signalGraph).values());
                assertEquals(lastStep + 1,done.snapshot().step());
                lastStep = done.snapshot().step();
            }
        } finally {
            stop.set(true);
            for (var f : futures) f.get(10, java.util.concurrent.TimeUnit.SECONDS);
            readerPool.shutdownNow();
        }
        assertTrue(errors.isEmpty(), () -> "Concurrent errors: " + errors);
        for (var page : pages) {
            assertNotNull(fresh.graph(page));
            assertNotNull(fresh.schema(page.owner()));
        }
    }

    @Test
    void aCompletedStepOwnsItsSlotUntilTheConsumerHasSeenTheResult() {
        var worker = new DesignTrialWorker();
        assertTrue(worker.submit(trial, p, "", null));
        worker.awaitIdle();
        assertFalse(worker.isRunning());
        assertTrue(worker.occupied());
        assertFalse(worker.submit(trial, p, "", null));
        var done = worker.poll();
        assertNull(done.error());
        assertEquals(1, done.snapshot().step());
        assertFalse(worker.occupied());
        assertNull(worker.poll());
    }

    @Test
    void failedStepCannotPublishPartialInputsOrBeOverwrittenByContinuousRun() {
        var page = p.pages().stream().filter(k -> p.definition(k).state()).findFirst().orElseThrow();
        var worker = new DesignTrialWorker();
        var before = trial.snapshot();
        assertTrue(worker.submit(trial, p, page.id(), new LogicGraph()));
        worker.awaitIdle();
        assertSame(before, trial.snapshot());
        assertFalse(worker.submit(trial, p, "", null));
        assertNotNull(worker.poll().error());
        assertTrue(trial.failed());
        assertFalse(worker.submit(trial, p, "", null));
        trial.reset(p);
        assertTrue(worker.submit(trial, p, "", null));
        worker.awaitIdle();
        assertNull(worker.poll().error());
    }

    @Test
    void equivalentRollbackRebindsTrialWithoutDroppingButtons() {
        var restored = new InterlockingProject(p.available, p.edits.copy());
        var keys = trial.queued();
        trial.rebind(restored);
        assertSame(restored, trial.snapshot().station());
        assertEquals(keys, trial.queued());
        trial.advance(restored, "", null);
        assertTrue(trial.keyLog().contains("已采到"), trial.keyLog());
    }
}
