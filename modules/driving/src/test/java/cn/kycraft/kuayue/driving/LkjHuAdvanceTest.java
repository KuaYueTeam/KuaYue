package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind.SIGNAL;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.interlocking.survey.ThreeStationSurvey;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;
import java.util.*;
import org.junit.jupiter.api.Test;

class LkjHuAdvanceTest {
    private static LkjGpsPositionTest.Run approach(Project project, double atHu) throws Exception {
        var r = new LkjGpsPositionTest.Run(project);
        r.start(10);
        assertTrue(r.host.runtime().alignPosition(r.rig.tick, atHu - 1));
        return r;
    }

    private static void joint(LkjGpsPositionTest.Run r, int direction, long when) {
        r.rig.provider.emit(TrainInputEvents.JOINT,
                new TrainInputEvents.JointPassage(UUID.randomUUID(), direction, r.rig.frame, true, false), when);
    }

    private static void change(LkjGpsPositionTest.Run r, String from) {
        LkjTrackCodeTest.code(r.rig, from, 10);
        joint(r, 1, r.rig.tick);
        LkjTrackCodeTest.code(r.rig, "HU", 10);
    }

    private static double stop(LkjGpsPositionTest.Run r) {
        return r.host.state().lkjCurve.route.targets().stream()
                .filter(t -> t.id().startsWith("cab/step/") && t.speedKph() == 0)
                .findFirst().orElseThrow().routePositionMeters();
    }

    @Test
    void wheelCrossingDoesNotRequireAPulseOrConsumeAnotherSignal() throws Exception {
        var p = ThreeStationSurvey.project();
        for (boolean pulse : List.of(false, true)) {
            for (double position : List.of(1099.5, 1100d, 1100.25, 1100.5)) {
                var r = approach(p, position);
                LkjTrackCodeTest.code(r.rig, "U", 10);
                if (pulse) joint(r, 1, r.rig.tick);
                LkjTrackCodeTest.code(r.rig, "HU", 10);
                assertEquals(pulse && position < 1100 ? 1100 : position, r.host.runtime().position());
                assertEquals(position < 1100 && !pulse ? 1100 : 1450, stop(r));
                assertEquals(1, r.host.runtime().distanceTravelled());
            }
        }
    }

    @Test
    void jointCorrectionAtEntryHandsHuToTheChosenExitExactlyOnce() throws Exception {
        var p = ThreeStationSurvey.project();
        var down = p.journeys().getFirst().downRouteId();
        var route = p.route(down).orElseThrow();
        var side = route.tracks().stream().filter(t -> !t.mainLine()
                && signal(route, "X乙").id().equals(t.entrySignalId())).findFirst().orElseThrow().pathRouteId();
        for (boolean siding : List.of(false, true)) {
            var configured = LkjJointSettingsTest.toggle(p, siding ? side : down, "X乙", true);
            var r = approach(configured, 1090);
            if (siding) assertTrue(r.host.runtime().choose(ChoiceKind.SIDING, 3).accepted());
            change(r, siding ? "UU" : "U");
            // Half a metre travelled between the passage and delivery of the event.
            assertEquals(1100.5, r.host.runtime().position());
            assertEquals(1, r.host.runtime().distanceTravelled());
            assertEquals(siding ? 1470 : 1450, stop(r));
            LkjTrackCodeTest.code(r.rig, "HU", 10);
            assertEquals(siding ? 1470 : 1450, stop(r));
        }
    }

    @Test
    void uuToHuAtEntryTakesSelectedExitAndRetainsTheTurnoutLimit() throws Exception {
        var p = ThreeStationSurvey.project();
        var r = approach(p, 1090);
        assertTrue(r.host.runtime().choose(ChoiceKind.SIDING, 3).accepted());
        change(r, "UU");
        assertEquals(1100, r.host.runtime().position());
        assertEquals(1, r.host.runtime().distanceTravelled());
        assertEquals(1470, stop(r));
        assertTrue(r.host.state().lkjCurve.route.targets().stream().anyMatch(t ->
                t.id().startsWith("cab/side/") && t.speedKph() == 45 && t.routePositionMeters() == 1100));
        LkjTrackCodeTest.code(r.rig, "HU", 10);
        assertEquals(1470, stop(r));
    }

    @Test
    void selectedStockOwnsTheEntrySettingAndExitRequiresAnExplicitOverride() throws Exception {
        var p = ThreeStationSurvey.project();
        var down = p.journeys().getFirst().downRouteId();
        var side = p.route(down).orElseThrow().tracks().stream().filter(t -> !t.mainLine()
                && signal(p.route(down).orElseThrow(), "X乙").id().equals(t.entrySignalId()))
                .findFirst().orElseThrow().pathRouteId();
        var r = approach(set(p, side, "X乙", HuAdvance.DENY), 1090);
        assertTrue(r.host.runtime().choose(ChoiceKind.SIDING, 3).accepted());
        change(r, "UU");
        assertEquals(1090, r.host.runtime().position());
        assertEquals(1100, stop(r));
        for (var choice : List.of(HuAdvance.DEFAULT, HuAdvance.ALLOW)) {
            var run = approach(set(p, down, "X1乙", choice), 1440);
            change(run, "U");
            assertEquals(choice == HuAdvance.DEFAULT ? 1450 : 1700, stop(run));
        }
    }

    @Test
    void previousTickPulseCannotAdvanceTwiceAcrossShortSections() throws Exception {
        for (double start : List.of(129.75, 129.9)) {
            var rig = LkjTrackCodeTest.station(160, 0);
            assertTrue(rig.host.runtime().alignPosition(rig.tick, start));
            LkjTrackCodeTest.code(rig, "U", 10);
            assertEquals(start + 0.25, rig.host.runtime().position(), 1e-8);
            rig.provider.emit(TrainInputEvents.JOINT,
                    new TrainInputEvents.JointPassage(UUID.randomUUID(), 1, rig.frame, true, false), rig.tick);
            LkjTrackCodeTest.code(rig, "HU", 10);
            assertEquals(start + 0.75, rig.host.runtime().position(), 1e-8);
            assertEquals(160, LkjTrackCodeTest.target(rig).routePositionMeters());
        }
    }

    @Test
    void blockAdvancesOnlyWithinFiftyMetresAndNeverSkipsAnotherShortBlock() throws Exception {
        var p = ThreeStationSurvey.project();
        for (double at : List.of(650d, 650.5, 700d)) {
            var r = approach(p, at);
            change(r, "U");
            assertEquals(at == 650 ? 650 : 700, r.host.runtime().position());
            assertEquals(at == 650 ? 700 : 1050, stop(r));
        }
        var close = LkjTrackCodeTest.station(160, 0);
        assertTrue(close.host.runtime().alignPosition(close.tick, 129.25));
        LkjTrackCodeTest.code(close, "U", 10);
        close.provider.emit(TrainInputEvents.JOINT,
                new TrainInputEvents.JointPassage(UUID.randomUUID(), 1, close.frame, true, false), close.tick);
        LkjTrackCodeTest.code(close, "HU", 10);
        assertEquals(130, close.host.runtime().position());
        assertEquals(160, LkjTrackCodeTest.target(close).routePositionMeters());
    }

    @Test
    void lastSignalCannotHandHuToTheDistantRouteEnd() throws Exception {
        var rig = LkjTrackCodeTest.station(160, 0);
        assertTrue(rig.host.runtime().alignPosition(rig.tick, 179.25));
        LkjTrackCodeTest.code(rig, "U", 10);
        rig.provider.emit(TrainInputEvents.JOINT,
                new TrainInputEvents.JointPassage(UUID.randomUUID(), 1, rig.frame, true, false), rig.tick);
        LkjTrackCodeTest.code(rig, "HU", 10);
        assertEquals(180, rig.host.runtime().position());
        assertEquals(190, LkjTrackCodeTest.target(rig).routePositionMeters());
    }

    @Test
    void restrictiveChangesAndEstablishedStopsDoNotAdvance() throws Exception {
        var p = ThreeStationSurvey.project();
        for (var from : List.of("L", "LU", "HU", "UUS", "U2", "B")) {
            var r = approach(p, 1090);
            change(r, from);
            assertEquals(1100, stop(r), from);
        }
        var red = approach(p, 1090);
        assertTrue(red.host.runtime().signal(signal(p.route(red.main).orElseThrow(), "X乙").equipment(),
                true, true).accepted());
        change(red, "U");
        assertEquals(1100, stop(red));
        assertEquals(1090, red.host.runtime().position());
    }

    @Test
    void staleReverseMissingAndGpsContradictedPulsesDoNotProvePassage() throws Exception {
        var p = ThreeStationSurvey.project();
        for (int pulse : List.of(-1, 0, 1, 2)) {
            var r = approach(p, 1090);
            if (pulse == 2) r.send(r.fix(r.main, 1089.5), null);
            LkjTrackCodeTest.code(r.rig, "U", 10);
            if (pulse != 0) joint(r, Integer.signum(pulse), r.rig.tick - (pulse == 1 ? 1 : 0));
            if (pulse == 2) r.send(r.fix(r.main, 1090), null);
            LkjTrackCodeTest.code(r.rig, "HU", 10);
            assertEquals(1090, r.host.runtime().position());
            assertEquals(1100, stop(r));
        }
    }

    private static Signal signal(Route route, String name) {
        return route.signals().stream().filter(s -> name.equals(s.number())).findFirst().orElseThrow();
    }

    private static Project set(Project project, UUID id, String name, HuAdvance setting) {
        var route = project.route(id).orElseThrow();
        int index = route.signals().indexOf(signal(route, name));
        var row = LkjProjectEdits.rows(project, id).stream()
                .filter(r -> r.kind() == SIGNAL && r.index() == index).findFirst().orElseThrow();
        var fields = LkjRecordSchema.displayFields(SIGNAL, row.values());
        fields.put("huAdvance", setting.name());
        return LkjProjectEdits.edit(project, id, SIGNAL, index, fields);
    }

    @Test
    void facingIsRelativeToTravelAndOverridesSurviveCompilationWithoutCreatingJointPoints() throws Exception {
        var project = ThreeStationSurvey.project();
        var journey = project.journeys().getFirst();
        var down = journey.downRouteId();
        var main = project.route(down).orElseThrow();
        var entry = signal(main, "X乙");
        assertTrue(entry.allowsHuAdvance(main.direction()));
        assertFalse(entry.allowsHuAdvance(Direction.REVERSE));
        assertTrue(signal(main, "A乙").allowsHuAdvance(main.direction()));
        assertFalse(signal(main, "X1乙").allowsHuAdvance(main.direction()));
        var up = project.route(journey.upRouteId()).orElseThrow();
        var reverse = up.signals().stream().filter(s -> s.equipment().equals(entry.equipment()))
                .findFirst().orElseThrow();
        assertFalse(reverse.allowsHuAdvance(up.direction()));
        assertTrue(reverse.allowsHuAdvance(reverse.direction()));
        project = set(project, down, "X乙", HuAdvance.DENY);
        project = set(project, down, "X1乙", HuAdvance.ALLOW);
        var saved = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(project));
        var data = LkjDataCodec.load(LkjDataCodec.compile(saved)).data();
        var route = data.route(down).orElseThrow();
        assertFalse(signal(route, "X乙").allowsHuAdvance(route.direction()));
        assertTrue(signal(route, "X1乙").allowsHuAdvance(route.direction()));
        assertTrue(route.corrections().isEmpty());
        assertTrue(data.routes().stream().filter(r -> !down.equals(r.id()))
                .flatMap(r -> r.signals().stream()).allMatch(s -> s.huAdvance() == HuAdvance.DEFAULT));
        var restored = set(saved, down, "X乙", HuAdvance.DEFAULT).route(down).orElseThrow();
        assertTrue(signal(restored, "X乙").allowsHuAdvance(restored.direction()));
    }
}
