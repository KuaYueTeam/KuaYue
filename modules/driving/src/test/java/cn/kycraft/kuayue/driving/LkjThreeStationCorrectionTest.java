package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjData.LineDirection.DOWN;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits;
import cn.kycraft.kuayue.interlocking.survey.ThreeStationSurvey;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.*;

/** Distances here are on the running axis from the start of the first sheet, in metres. */
class LkjThreeStationCorrectionTest {
    // Choose halfway between each advance signal and entry. Each sheet is 1000 m long.
    private static final int START_TO_CHOICE = 1075 - 450;
    private static final int BLOCK_TO_CHOICE = 1075 - 700;
    private static final int CHOICE_TO_BLOCK = 1700 - 1075;
    private static final int VIA_SIDING = CHOICE_TO_BLOCK + 20;

    private static Project imported;
    private static UUID main, bSide, cSide;
    private static int departure;

    @BeforeAll
    static void survey() {
        imported = ThreeStationSurvey.project();
        main = imported.journeys().getFirst().downRouteId();
        departure = station("甲").number();
        bSide = siding("乙");
        cSide = siding("丙");
    }

    private static Station station(String name) {
        return imported.stations().stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
    }

    private static UUID siding(String name) {
        var id = station(name).id();
        var track = imported.route(main).orElseThrow().tracks().stream()
                .filter(t -> t.stationId().equals(id) && t.number() == 3).findFirst().orElseThrow();
        assertEquals(20, track.correctionDistance());
        return track.pathRouteId();
    }

    private static Project point(Project project, UUID route, String number, boolean automatic) {
        var signal = project.route(route).orElseThrow().signals().stream()
                .filter(s -> s.number().equals(number)).findFirst().orElseThrow();
        return LkjProjectEdits.edit(project, route, LkjProjectEdits.Kind.CORRECTION, -1, Map.of(
                "signal", signal.id().toString(), "automatic", Boolean.toString(automatic)));
    }

    private static Project bothSidings() {
        return point(point(imported, bSide, "T乙", true), cSide, "T丙", true);
    }

    private static final class Run {
        final LkjRuntime runtime;
        long tick;

        Run(Project project) throws IOException {
            var load = LkjDataCodec.load(LkjDataCodec.compile(project));
            assertTrue(load.valid());
            runtime = new LkjRuntime(load.data());
            assertTrue(runtime.configure(1, departure, 20, DOWN).accepted());
            assertTrue(runtime.start(0, 20).accepted());
            assertEquals(450, runtime.position());
        }

        // One metre per tick. Wheel distance is independent of any previous position correction.
        void advance(int metres) {
            for (int i = 0; i < metres; i++) runtime.speed(++tick, 20);
        }

        void sideAtB() {
            advance(START_TO_CHOICE);
            assertTrue(runtime.choose(ChoiceKind.SIDING, 3).accepted());
            assertEquals(1470, at("X3乙"));
            assertEquals(1720, at("T乙"));
        }

        double at(String number) {
            return runtime.signals().stream().filter(s -> s.number().equals(number))
                    .findFirst().orElseThrow().at();
        }

        LkjRuntime.Result joint() {
            return runtime.joint(UUID.randomUUID(), tick, 1);
        }
    }

    @Test
    void surveyedInsulatorsAloneDoNotCreateAutomaticCorrections() throws IOException {
        assertTrue(imported.routes().stream().allMatch(r -> r.corrections().isEmpty()));
        var run = new Run(imported);
        run.sideAtB();
        run.advance(VIA_SIDING);
        assertEquals(1720, run.runtime.position());
        assertFalse(run.joint().accepted());
        run.advance(BLOCK_TO_CHOICE);
        assertTrue(run.runtime.choose(ChoiceKind.SIDING, 3).accepted());
        assertEquals(2740, run.at("T丙"));
        run.advance(VIA_SIDING);
        assertEquals(2740, run.runtime.position());
        assertFalse(run.joint().accepted());
    }

    @Test
    void consecutiveSidingsCorrectIndependentWheelErrorsAndKeepOdometer() throws IOException {
        var run = new Run(bothSidings());
        run.sideAtB();
        run.advance(VIA_SIDING + 20);
        assertEquals(1740, run.runtime.position());
        assertTrue(run.joint().accepted());
        assertEquals(1720, run.runtime.position());
        run.advance(BLOCK_TO_CHOICE);
        assertTrue(run.runtime.choose(ChoiceKind.SIDING, 3).accepted());
        assertEquals(2490, run.at("X3丙"));
        assertEquals(2740, run.at("T丙"));
        run.advance(VIA_SIDING - 15);
        assertEquals(2725, run.runtime.position());
        assertTrue(run.joint().accepted());
        assertEquals(2740, run.runtime.position());
        assertEquals(2740 - 450 + 20 - 15, run.runtime.distanceTravelled());
    }

    @Test
    void hostUsesTheLeadingReferenceAtBothStations() throws Exception {
        var rig = new LkjHostEventTest.Rig(LkjDataCodec.compile(bothSidings()));
        var reports = new ArrayList<LkjHostEvents.Correction>();
        rig.displayA.subscribe(LkjHostEvents.CORRECTION, rig.host.id(), m -> reports.add(m.payload()));
        var settings = new LkjSettings(rig.host.state().settings);
        settings.set(LkjSettings.Field.STATION, Integer.toString(departure));
        rig.request(rig.displayA, LkjHostEvents.Action.SETTINGS, settings.values(), 0);
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted(), rig.results.getLast().reason());
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(20);
        assertTrue(rig.results.getLast().accepted(), rig.results.getLast().reason());
        var runtime = rig.host.runtime();
        assertEquals(450, runtime.position());
        for (int target : List.of(1720, 2740)) {
            // Choose the siding 25 m before entry, then let the speed input overrun by 20 m.
            int approach = target == 1720 ? START_TO_CHOICE : BLOCK_TO_CHOICE;
            for (int i = 0; i < approach; i++) rig.cycle(20);
            var choice = runtime.permissions().getFirst();
            assertEquals(ChoiceKind.SIDING, choice.kind());
            assertTrue(rig.host.selectRoute(rig.a, Map.of(choice.connectionId(), 3)).accepted());
            for (int i = 0; i < VIA_SIDING + 20 - 2; i++) rig.cycle(20);
            reports.clear();
            rig.provider.emit(TrainInputEvents.JOINT,
                    new TrainInputEvents.JointPassage(UUID.randomUUID(), 1, rig.frame, false, true), rig.tick + 1);
            rig.cycle(20);
            assertEquals(target + 19, runtime.position());
            assertTrue(reports.isEmpty());
            rig.provider.emit(TrainInputEvents.JOINT,
                    new TrainInputEvents.JointPassage(UUID.randomUUID(), 1, rig.frame, true, false), rig.tick + 1);
            rig.cycle(20);
            assertEquals(1, reports.size());
            assertTrue(reports.getFirst().accepted(), reports.getFirst().reason());
            assertEquals(target, runtime.position());
        }
    }

    @Test
    void onlyCorrectionsOnTheChosenPathApply() throws IOException {
        var project = point(point(imported, main, "T乙", true), main, "T丙", true);
        var straight = new Run(project);
        straight.advance(1700 - 450 + 20);
        assertTrue(straight.joint().accepted());
        assertEquals(1700, straight.runtime.position());
        straight.advance(1000 - 20);
        assertTrue(straight.joint().accepted());
        assertEquals(2700, straight.runtime.position());

        var mixed = new Run(project);
        mixed.sideAtB();
        mixed.advance(VIA_SIDING + 20);
        assertFalse(mixed.joint().accepted());
        assertEquals(1740, mixed.runtime.position());
        // The C main-line point is locally at 2700, but the train detoured at B.
        mixed.advance(1000);
        assertEquals(2720, mixed.at("T丙"));
        assertTrue(mixed.joint().accepted());
        assertEquals(2720, mixed.runtime.position());
    }

    @Test
    void entrySwitchUsesTheSelectedStockSignalAndKeepsItsRecord() throws IOException {
        var project = point(imported, bSide, "X乙", false);
        var id = project.route(bSide).orElseThrow().corrections().getFirst().id();
        project = LkjJointSettingsTest.toggle(project, bSide, "X乙", true);
        var points = project.route(bSide).orElseThrow().corrections();
        assertEquals(1, points.size());
        assertEquals(id, points.getFirst().id());
        var straight = new Run(project);
        straight.advance(START_TO_CHOICE + 15);
        assertEquals(1090, straight.runtime.position());
        assertFalse(straight.joint().accepted());
        var side = new Run(project);
        side.sideAtB();
        side.advance(15);
        assertTrue(side.joint().accepted());
        assertEquals(1100, side.runtime.position());
    }

    @Test
    void automaticWindowIncludesPositiveAndNegativeLimits() throws IOException {
        var project = bothSidings();
        for (int error : List.of(-51, -50, 0, 50, 51)) {
            var run = new Run(project);
            run.sideAtB();
            run.advance(VIA_SIDING + error);
            boolean inside = Math.abs(error) <= 50;
            assertEquals(inside, run.joint().accepted(), "error " + error);
            assertEquals(inside ? 1720 : 1720 + error, run.runtime.position());
            if (!inside) {
                assertTrue(run.runtime.manual(run.tick, 0).accepted());
                assertEquals(1720, run.runtime.position());
            }
        }
    }

    @Test
    void manualOnlyPointAndReverseCrossingDoNotTriggerAutomaticCorrection() throws IOException {
        var manual = new Run(point(imported, bSide, "T乙", false));
        manual.sideAtB();
        manual.advance(VIA_SIDING + 20);
        assertFalse(manual.joint().accepted());
        assertEquals(1740, manual.runtime.position());
        assertTrue(manual.runtime.manual(manual.tick, 0).accepted());
        assertEquals(1720, manual.runtime.position());

        var reverse = new Run(bothSidings());
        reverse.sideAtB();
        reverse.advance(VIA_SIDING + 20);
        assertFalse(reverse.runtime.joint(UUID.randomUUID(), reverse.tick, -1).accepted());
        assertEquals(1740, reverse.runtime.position());
    }

    @Test
    void missingOnePassageCanCloseTheNextSelectionAndExceedTheNextWindow() throws IOException {
        var run = new Run(point(bothSidings(), main, "T丙", true));
        run.sideAtB();
        run.advance(VIA_SIDING + 30);
        // No joint pulse at B. At the physical midpoint of C's choice window the host is past X.
        assertEquals(1750, run.runtime.position());
        run.advance(BLOCK_TO_CHOICE);
        assertEquals(2125, run.runtime.position());
        assertEquals(2120, run.at("X丙"));
        assertFalse(run.runtime.choose(ChoiceKind.SIDING, 3).accepted());
        assertEquals(2720, run.at("T丙"));
        run.advance(CHOICE_TO_BLOCK + 30);
        assertEquals(2780, run.runtime.position());
        assertFalse(run.joint().accepted());
        assertEquals(2780, run.runtime.position());
    }

    @Test
    void ambiguousPointsAreRefusedEvenIfOneIsCloser() throws IOException {
        var run = new Run(point(bothSidings(), bSide, "X3乙", true));
        run.sideAtB();
        run.runtime.windows(200, 300);
        run.advance(VIA_SIDING - 100);
        var result = run.joint();
        assertFalse(result.accepted());
        assertEquals("校正目标不唯一", result.reason());
        assertEquals(1620, run.runtime.position());
    }

    @Test
    void delayedPassageUsesItsOriginalPositionAndDoesNotReplay() throws IOException {
        var run = new Run(bothSidings());
        run.sideAtB();
        run.advance(VIA_SIDING + 20);
        long passed = run.tick;
        run.advance(80);
        var event = UUID.randomUUID();
        assertTrue(run.runtime.joint(event, passed, 1).accepted());
        assertEquals(1800, run.runtime.position());
        assertFalse(run.runtime.joint(event, passed, 1).accepted());
        assertEquals(1800, run.runtime.position());
        run.advance(1120);
        var stale = run.runtime.joint(UUID.randomUUID(), passed, 1);
        assertFalse(stale.accepted());
        assertTrue(stale.reason().contains("历史"));
        assertEquals(2920, run.runtime.position());
    }

    @Test
    void nearbyUnrelatedJointCanMoveAnAccurateTrainTwice() throws IOException {
        var run = new Run(bothSidings());
        run.sideAtB();
        run.advance(VIA_SIDING - 45);
        assertEquals(1675, run.runtime.position());
        // Joint pulses identify an event, not the actual insulator bound to a record.
        assertTrue(run.joint().accepted());
        assertEquals(1720, run.runtime.position());
        run.advance(45);
        assertEquals(1765, run.runtime.position());
        assertTrue(run.joint().accepted());
        assertEquals(1720, run.runtime.position());
        assertEquals(1270, run.runtime.distanceTravelled());
    }

    @Test
    void widenedWindowCanPullTheTrainToADistantPoint() throws IOException {
        var run = new Run(bothSidings());
        run.sideAtB();
        run.advance(VIA_SIDING - 180);
        assertFalse(run.joint().accepted());
        assertEquals(1540, run.runtime.position());
        run.runtime.windows(200, 300);
        assertTrue(run.joint().accepted());
        assertEquals(1720, run.runtime.position());
        assertEquals(1090, run.runtime.distanceTravelled());
    }

    @Test
    void passingApproachSignalCannotConsumeEntryCorrectionFiftyMetresAhead() throws IOException {
        var run = new Run(point(imported, main, "X乙", true));
        run.advance(START_TO_CHOICE - 25);
        assertEquals(1050, run.runtime.position());
        assertEquals(1050, run.at("A乙"));
        assertFalse(run.joint().accepted());
        assertEquals(1050, run.runtime.position());
        run.advance(50);
        assertTrue(run.joint().accepted());
        assertEquals(1100, run.runtime.position());
    }

    @Test
    void approachingEntryCanSnapOutOfTheSidingInputWindow() throws IOException {
        var run = new Run(point(imported, main, "X乙", true));
        run.advance(START_TO_CHOICE);
        assertEquals(1075, run.runtime.position());
        assertEquals(1, run.runtime.permissions().size());
        // An extra insulation joint 25 m before the entry looks like its configured pulse.
        assertTrue(run.joint().accepted());
        assertEquals(1100, run.runtime.position());
        assertFalse(run.runtime.choose(ChoiceKind.SIDING, 3).accepted());
    }

    @Test
    void correctionRequiresOneSignalAndRejectsAnIndependentPosition() {
        var configured = bothSidings();
        var point = configured.route(bSide).orElseThrow().corrections().getFirst();
        assertThrows(IllegalArgumentException.class, () -> point(configured, bSide, "T乙", true));
        assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.edit(configured, bSide,
                LkjProjectEdits.Kind.CORRECTION, 0, Map.of(
                        "signal", point.signalId().toString(), "at", "1700", "automatic", "true")));
    }

    @Test
    void nonAdjacentSignalIsIgnoredEvenInAWideWindow() throws IOException {
        // X乙 is 1100. The train has passed X3乙 before it reaches T乙.
        var run = new Run(point(imported, bSide, "X乙", true));
        run.sideAtB();
        run.runtime.windows(700, 300);
        run.advance(VIA_SIDING - 10);
        assertEquals(1710, run.runtime.position());
        assertFalse(run.joint().accepted());
        assertEquals(1710, run.runtime.position());
    }
}
