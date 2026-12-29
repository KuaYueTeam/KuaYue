package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.driving.survey.LkjLineMap;
import cn.kycraft.kuayue.interlocking.survey.ThreeStationSurvey;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjGpsPositionTest {
    private static final class Run {
        final LkjHostEventTest.Rig rig;
        final TrainSecuritySystem.DeviceConnection receiver;
        final LkjMonitorHost host;
        final UUID main;
        final LkjGpsData gps;
        final List<LkjHostEvents.Correction> reports = new ArrayList<>();

        Run() throws Exception {
            this(ThreeStationSurvey.project());
        }

        Run(Project p) throws Exception {
            main = p.journeys().getFirst().downRouteId();
            rig = new LkjHostEventTest.Rig(LkjDataCodec.compile(p));
            host = rig.host;
            gps = host.gpsData().orElseThrow();
            receiver = rig.security.register(rig.location, UUID.randomUUID(),
                    TrainSecuritySystem.Capability.endpoint("GPS2000"));
            rig.displayA.subscribe(LkjHostEvents.CORRECTION, host.id(), m -> reports.add(m.payload()));
            var settings = new LkjSettings(host.state().settings);
            int station = p.stations().stream().filter(s -> s.name().equals("甲")).findFirst().orElseThrow().number();
            settings.set(LkjSettings.Field.STATION, Integer.toString(station));
            assertTrue(host.applySettings(rig.a, settings).accepted());
            assertEquals(450, host.runtime().departureAt());
        }

        GpsReceiver.Fix fix(UUID route, double metres) {
            var path = gps.paths().get(route);
            return new GpsReceiver.Fix(path.dimension(), LkjLineMap.point(path.points(), metres));
        }

        void send(GpsReceiver.Fix forward, GpsReceiver.Fix reverse) {
            receiver.emit(GpsReceiver.POSITION, new GpsReceiver.Reading(rig.frame, forward, reverse), rig.tick + 1);
        }

        void tick(double metres, double speed) {
            send(fix(main, metres), null);
            rig.cycle(speed);
        }

        void start(double speed) {
            rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
            rig.cycle(speed);
            assertTrue(host.runtime().positioned());
            assertEquals(450, host.runtime().position());
        }
    }

    @Test
    void automaticDepartureRequiresContinuousForwardPassageAndRetainsTheOverrun() throws Exception {
        var r = new Run();
        r.tick(449.75, 10);
        r.tick(450.25, 10);
        assertTrue(r.host.runtime().positioned());
        assertEquals(450.25, r.host.runtime().position(), 1e-6);
        assertEquals(r.rig.a, r.host.authorizedDisplayId());
        assertEquals(r.rig.tick, r.host.memory().gpsReferenceTick);
        assertEquals(0, r.host.runtime().distanceTravelled());
        assertTrue(r.reports.isEmpty());
    }

    @Test
    void lossWrongEndWrongDimensionWrongFrameAndReverseMotionCannotStart() throws Exception {
        var r = new Run();
        r.tick(449.5, 10);
        r.rig.cycle(10);
        r.tick(450.5, 10);
        assertFalse(r.host.runtime().positioned());
        r.tick(449.5, 10);
        r.send(null, r.fix(r.main, 450));
        r.rig.cycle(10);
        r.tick(449.5, 10);
        r.send(new GpsReceiver.Fix("other", r.fix(r.main, 450).point()), null);
        r.rig.cycle(10);
        var frame = new TrainInputEvents.MotionFrame(UUID.randomUUID(), r.rig.location.carriageId(),
                r.rig.location.carriageId());
        r.tick(449.5, 10);
        r.receiver.emit(GpsReceiver.POSITION, new GpsReceiver.Reading(frame, r.fix(r.main, 450), null), r.rig.tick + 1);
        r.rig.cycle(10);
        r.tick(450.5, -10);
        r.tick(450, -10);
        r.tick(449.5, -10);
        assertFalse(r.host.runtime().positioned());
        r.start(10);
    }

    @Test
    void gpsIsRateLimitedFromStartAndLastCorrectionAndNeverChangesWheelDistance() throws Exception {
        var r = new Run();
        r.start(2);
        long start = r.rig.tick;
        for (int i = 1; i < 2398; i++) r.rig.cycle(2);
        r.tick(679.8, 2);
        r.tick(679.9, 2);
        assertEquals(start + 2399, r.rig.tick);
        assertEquals(689.9, r.host.runtime().position(), 1e-6);
        assertTrue(r.reports.isEmpty());
        r.tick(680, 2);
        assertEquals(680, r.host.runtime().position(), 1e-6);
        assertEquals(240, r.host.runtime().distanceTravelled(), 1e-6);
        assertEquals(1, r.reports.size());
        var restored = new LkjMonitorHost(r.host.id(), r.host.save());
        assertEquals(start + 2400, restored.memory().gpsReferenceTick);
        for (int i = 1; i < 2398; i++) r.rig.cycle(2);
        r.tick(926.8, 2);
        r.tick(926.9, 2);
        assertEquals(919.9, r.host.runtime().position(), 1e-6);
        assertEquals(1, r.reports.size());
        r.tick(927, 2);
        assertEquals(927, r.host.runtime().position(), 1e-6);
        assertEquals(480, r.host.runtime().distanceTravelled(), 1e-6);
        assertEquals(2, r.reports.size());
        r.rig.cycle(2);
        assertEquals(927.1, r.host.runtime().position(), 1e-6);
    }

    @Test
    void staleAndDiscontinuousSamplesDoNotJumpOnReacquisition() throws Exception {
        var r = new Run();
        r.start(10);
        r.host.memory().gpsReferenceTick -= 2400;
        r.tick(467, 10);
        r.rig.cycle(10);
        r.tick(468, 10);
        r.tick(599, 10);
        assertEquals(452, r.host.runtime().position());
        r.tick(599.5, 10);
        assertEquals(599.5, r.host.runtime().position(), 1e-6);
        assertEquals(1, r.reports.size());
    }

    @Test
    void jointStillWorksDuringGpsCooldownAndWinsACoincidentCorrection() throws Exception {
        var p = ThreeStationSurvey.project();
        var r = new Run(LkjJointSettingsTest.toggle(p, p.journeys().getFirst().downRouteId(), "T甲", true));
        r.start(10);
        long started = r.rig.tick;
        for (int i = 0; i < 478; i++) r.rig.cycle(10);
        r.tick(694.5, 10);
        for (int i = 0; i < 2; i++) {
            if (i == 1) r.host.memory().gpsReferenceTick -= 2400;
            r.rig.provider.emit(TrainInputEvents.JOINT,
                    new TrainInputEvents.JointPassage(UUID.randomUUID(), 1, r.rig.frame, true, false), r.rig.tick + 1);
            r.tick(695 + i * .5, 10);
            assertEquals(700, r.host.runtime().position(), 1e-6);
            assertEquals(i + 1, r.reports.size());
            assertEquals(started - i * 2400L, r.host.memory().gpsReferenceTick);
        }
    }

    @Test
    void huAfterConfirmedEntryAppliesToSidingExitAndKeepsTheTurnoutLimit() throws Exception {
        var r = new Run();
        r.start(10);
        for (int i = 0; i < 1278; i++) r.rig.cycle(10);
        assertTrue(r.host.runtime().choose(ChoiceKind.SIDING, 3).accepted());
        r.host.memory().gpsReferenceTick -= 2400;
        r.send(r.fix(r.main, 1099.5), null);
        LkjTrackCodeTest.code(r.rig, "UU", 10);
        r.send(r.fix(r.main, 1100), null);
        LkjTrackCodeTest.code(r.rig, "HU", 10);
        assertEquals(1100, r.host.runtime().position(), 1e-6);
        assertEquals(640, r.host.runtime().distanceTravelled(), 1e-6);
        var targets = r.host.state().lkjCurve.route.targets();
        assertTrue(targets.stream().anyMatch(t -> t.id().startsWith("cab/step/")
                && t.speedKph() == 0 && t.routePositionMeters() == 1470), targets::toString);
        assertTrue(targets.stream().anyMatch(t -> t.id().startsWith("cab/side/")
                && t.speedKph() == 45 && t.routePositionMeters() == 1100), targets::toString);
    }

    @Test
    void gpsCrossingCannotMoveAnExistingHuStopToTheNextSignal() throws Exception {
        var r = new Run();
        r.start(10);
        for (int i = 0; i < 1278; i++) r.rig.cycle(10);
        r.host.memory().gpsReferenceTick -= 2400;
        r.send(r.fix(r.main, 1099.5), null);
        LkjTrackCodeTest.code(r.rig, "HU", 10);
        assertEquals(1100, LkjTrackCodeTest.target(r.rig).routePositionMeters());
        r.send(r.fix(r.main, 1100), null);
        LkjTrackCodeTest.code(r.rig, "HU", 10);
        assertEquals(1100, r.host.runtime().position(), 1e-6);
        assertEquals(1100, LkjTrackCodeTest.target(r.rig).routePositionMeters());
        assertEquals(0, LkjTrackCodeTest.target(r.rig).speedKph());
    }

    @Test
    void gpsDoesNotJumpAcrossAKnownRedOrSpendItsIntervalOnARejectedFix() throws Exception {
        var r = new Run();
        r.start(10);
        r.host.memory().gpsReferenceTick -= 2400;
        long reference = r.host.memory().gpsReferenceTick;
        var rt = r.host.runtime();
        var signal = rt.data().route(r.main).orElseThrow().signals().stream()
                .filter(s -> s.number().equals("T甲")).findFirst().orElseThrow();
        assertTrue(rt.signal(signal.equipment(), true, true).accepted());
        for (int i = 0; i < 478; i++) r.rig.cycle(10);
        r.tick(699.5, 10);
        r.tick(700, 10);
        assertEquals(690, rt.position(), 1e-6);
        assertEquals(reference, r.host.memory().gpsReferenceTick);
        assertTrue(r.reports.isEmpty());
        assertTrue(rt.signal(signal.equipment(), false, true).accepted());
        r.tick(700.5, 10);
        assertEquals(700.5, rt.position(), 1e-6);
        assertEquals(1, r.reports.size());
    }

    @Test
    void wrongStockGivesOneWarningAndCannotRewriteTheChosenJourney() throws Exception {
        var r = new Run();
        r.start(20);
        for (int i = 0; i < 870; i++) r.rig.cycle(20);
        var alternate = r.host.runtime().data().routes().stream()
                .filter(v -> v.lineDirection() == LineDirection.DOWN
                        && v.signals().stream().anyMatch(s -> s.number().equals("X3乙"))).findFirst().orElseThrow();
        List<String> warnings = new ArrayList<>();
        r.rig.displayA.subscribe(LkjHostEvents.ROUTE_WARNING, r.host.id(), m -> warnings.add(m.payload()));
        for (int i = 0; i < 4; i++) {
            r.send(r.fix(alternate.id(), 1321 + i), null);
            r.rig.cycle(20);
        }
        assertEquals(List.of("请核对接车股道"), warnings);
        assertTrue(r.host.runtime().choices().isEmpty());
        assertEquals(1324, r.host.runtime().position(), 1e-6);
        assertTrue(r.reports.isEmpty());
    }
}
