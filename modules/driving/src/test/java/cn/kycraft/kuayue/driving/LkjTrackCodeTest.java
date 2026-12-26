package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.interlocking.signal.circuit.TrackCircuitSegment;
import cn.kycraft.lattice.create.content.train.security.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjTrackCodeTest {
    static LkjHostEventTest.Rig station(double cap, double slope) throws Exception {
        var start = UUID.randomUUID();
        var end = UUID.randomUUID();
        var route = UUID.randomUUID();
        var signals = new ArrayList<LkjData.Signal>();
        for (int at : List.of(130, 160, 190))
            signals.add(
                    new LkjData.Signal(
                            UUID.randomUUID(),
                            String.valueOf(at),
                            LkjData.SignalKind.BLOCK,
                            LkjData.Direction.FORWARD,
                            at,
                            null));
        var data =
                new LkjData.Route(
                        route,
                        1,
                        "清河线",
                        5000,
                        LkjData.Direction.FORWARD,
                        start,
                        end,
                        List.of(new LkjData.Mileage(0, 5000, 1, 1)),
                        List.of(new LkjData.Grade(0, 130, 0), new LkjData.Grade(130, 5000, slope)),
                        List.of(new LkjData.SpeedLimit(0, 5000, cap)),
                        signals,
                        List.of(
                                new LkjData.StationPoint(start, 100, 100),
                                new LkjData.StationPoint(end, 4900, 4900)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        var rig =
                new LkjHostEventTest.Rig(
                        LkjDataCodec.compile(
                                new LkjData.Project(
                                        UUID.randomUUID(),
                                        "试验",
                                        "output",
                                        List.of(
                                                new LkjData.Station(start, 1, "甲"),
                                                new LkjData.Station(end, 2, "乙")),
                                        List.of(data),
                                        Set.of(route))));
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        return rig;
    }

    static void code(LkjHostEventTest.Rig rig, String code, double mps) {
        var segment = new TrackCircuitSegment(UUID.randomUUID());
        segment.codes(Map.of("下行", code, "上行", "H", "3", "L"));
        rig.provider.emit(
                TrainInputEvents.TRACK_CODES,
                new TrainInputEvents.TrackCodes(rig.frame, segment.codes(), Map.of("下行", "UUS")),
                rig.tick + 1);
        rig.cycle(mps);
    }

    static LkjCurve.Target target(LkjHostEventTest.Rig rig) {
        return rig.host.state().lkjCurve.route.targets().stream()
                .filter(t -> t.id().startsWith("cab/"))
                .findFirst()
                .orElse(null);
    }

    @Test
    void gradedEndpointsUseSuccessiveIntervalsAndDoNotCollapseFlashingAspects() throws Exception {
        var rig = station(160, 0);
        code(rig, "U", 0);
        assertEquals(130, target(rig).routePositionMeters());
        double first = target(rig).speedKph();
        assertTrue(first > 0 && first < 100);
        code(rig, "LU", 0);
        assertEquals(130, target(rig).routePositionMeters());
        assertTrue(target(rig).speedKph() > first);
        code(rig, "UU", 0);
        assertEquals(45, target(rig).speedKph());
        code(rig, "UUS", 0);
        assertEquals(80, target(rig).speedKph());
        code(rig, "U2", 0);
        double pre = target(rig).speedKph();
        assertTrue(pre > 45);
        code(rig, "U2S", 0);
        assertTrue(target(rig).speedKph() > Math.max(80, pre));
        code(rig, "L", 0);
        assertNull(target(rig));
        var slow = station(30, 0);
        code(slow, "UUS", 0);
        assertEquals(30, target(slow).speedKph());
        code(slow, "U2S", 0);
        assertEquals(30, target(slow).speedKph());
    }

    @Test
    void bothDisplaysSeeSameCarriersAndOnlyCurrentProviderCanChangeBraking() throws Exception {
        var rig = station(160, 0);
        var a = new ArrayList<LkjRouteView>();
        var b = new ArrayList<LkjRouteView>();
        rig.displayA.subscribe(
                LkjHostEvents.STATE,
                rig.host.id(),
                m -> a.add(LkjRouteProjection.of(m.payload(), rig.a)));
        rig.displayB.subscribe(
                LkjHostEvents.STATE,
                rig.host.id(),
                m -> b.add(LkjRouteProjection.of(m.payload(), rig.b)));
        var foreign =
                rig.security.register(
                        rig.location,
                        UUID.randomUUID(),
                        new TrainSecuritySystem.Capability(
                                "other", TrainSignalProvider.Input::unavailable));
        rig.provider.emit(
                TrainInputEvents.TRACK_CODES,
                new TrainInputEvents.TrackCodes(rig.frame, Map.of("下行", "HU"), Map.of()),
                rig.tick + 1);
        foreign.emit(
                TrainInputEvents.TRACK_CODES,
                new TrainInputEvents.TrackCodes(rig.frame, Map.of("下行", "L"), Map.of()),
                rig.tick + 1);
        rig.cycle(20);
        assertEquals(LkjCabSignal.HU, a.getLast().cabSignal());
        assertEquals(a.getLast().cabSignal(), b.getLast().cabSignal());
        assertEquals(0, target(rig).speedKph());
        assertEquals(LkjMonitorHost.Status.BRAKING, rig.host.status());
        assertNotEquals(LkjMonitorHost.CLEAR, rig.host.output());
        rig.cycle(20);
        assertEquals(LkjCabSignal.NONE, a.getLast().cabSignal());
        assertEquals(0, target(rig).speedKph());
        code(rig, "L", 20);
        assertNull(target(rig));
        assertTrue(rig.host.output().emergency(), "clearing the signal cannot release a moving train");
        code(rig, "L", 0);
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
        rig.cycle(20);
        assertEquals(LkjCabSignal.NONE, b.getLast().cabSignal());
        code(rig, "HB", 20);
        assertEquals(20, target(rig).speedKph());
        code(rig, "H", 20);
        assertTrue(rig.host.output().emergency());
        assertEquals(new LkjBrakeLights(true, false, true), a.getLast().brakes());
        assertEquals(a.getLast().brakes(), b.getLast().brakes());
        assertEquals(rig.host.runtime().position(), target(rig).routePositionMeters());
        assertEquals(LkjMonitorHost.Status.BRAKING, rig.host.status());
    }

    @Test
    void emergencyCommandAndItsCircuitLatchWithdrawTogetherAtStop() throws Exception {
        var rig = station(160, 0);
        code(rig, "H", 10);
        assertTrue(rig.host.output().emergency());
        assertTrue(rig.circuit.resolution().emergency());
        code(rig, "H", 0);
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
        assertFalse(rig.circuit.resolution().emergency());
    }

    @Test
    void onlyTheCurrentSignalIsLitAndAuthorityDoesNotChangeTheDisplayedCommand() throws Exception {
        var rig = station(160, 0);
        var views = new ArrayList<LkjRouteView>();
        rig.displayB.subscribe(
                LkjHostEvents.STATE,
                rig.host.id(),
                message -> {
                    var snapshot = rig.host.runtimeSnapshot();
                    views.add(
                            LkjRouteProjection.of(
                                    message.payload(),
                                    rig.b,
                                    new LkjHostEvents.Layers(
                                            rig.host.id(), snapshot.signals(), snapshot.marks())));
                });
        code(rig, "UU", 20);
        var first = views.getLast();
        assertEquals(
                "130",
                first.features().stream()
                        .filter(first::currentSignal)
                        .findFirst()
                        .orElseThrow()
                        .label());
        assertEquals(1, first.features().stream().filter(first::currentSignal).count());
        for (int i = 0; i < 35; i++) rig.cycle(20);
        code(rig, "H", 20);
        var next = views.getLast().withCorrection(1);
        assertEquals(
                "160",
                next.features().stream()
                        .filter(next::currentSignal)
                        .findFirst()
                        .orElseThrow()
                        .label());
        assertEquals(1, next.features().stream().filter(next::currentSignal).count());
        var buf = LkjCurveIntegrationTest.buffer();
        try {
            next.write(buf);
            var copy = LkjRouteView.read(buf);
            assertEquals(next, copy);
            assertTrue(copy.brakes().emergency());
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }

    @Test
    void backCalculationUsesCompiledGradeOnTheNextSectionAndRespectsTrainClass() throws Exception {
        var rig = station(160, -60);
        code(rig, "U", 0);
        double flat = target(rig).speedKph();
        rig.model = cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.lattice();
        code(rig, "U", 0);
        assertTrue(target(rig).speedKph() < flat);
        var settings = new LkjSettings(rig.host.state().settings);
        settings.set(LkjSettings.Field.SPEED_CLASS, "4");
        assertTrue(rig.host.applySettings(rig.a, settings).accepted());
        code(rig, "U2S", 0);
        assertEquals(80, target(rig).speedKph());
    }

    @Test
    void crossingARestrictionDoesNotTransferItToTheNextSignalOrImmediatelyReleaseTheTail()
            throws Exception {
        var rig = station(160, 0);
        code(rig, "UU", 20);
        for (int i = 0; i < 29; i++) rig.cycle(20);
        code(rig, "L", 20);
        assertTrue(rig.host.runtime().position() > 130);
        assertEquals(130, target(rig).routePositionMeters());
        assertEquals(45, rig.host.state().lkjCurve.pointZero(true).allowedSpeedKph());
        for (int i = 0; i < 110; i++) rig.cycle(20);
        assertNull(target(rig));
        var stop = station(160, 0);
        for (int i = 0; i < 35; i++) code(stop, "HU", 20);
        assertTrue(stop.host.runtime().position() > 130);
        assertEquals(130, target(stop).routePositionMeters());
        assertEquals(0, stop.host.state().lkjCurve.pointZero(true).allowedSpeedKph());
    }

    @Test
    void reloadKeepsTheOrderButDoesNotReplayTheOldLamp() throws Exception {
        for (var aspect : List.of("HU", "UU")) {
            var rig = station(160, 0);
            code(rig, aspect, 20);
            if (aspect.equals("UU")) {
                for (int i = 0; i < 34; i++) rig.cycle(20);
                code(rig, "L", 20);
                assertTrue(rig.host.runtime().position() > 130);
            }
            var restored = new LkjMonitorHost(rig.host.id(), rig.host.save());
            rig.host.detach();
            var seen = new ArrayList<LkjCabSignal>();
            rig.displayA.subscribe(
                    LkjHostEvents.STATE, restored.id(), m -> seen.add(m.payload().cabSignal()));
            restored.connect(
                    new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem(null),
                    rig.security,
                    rig.location);
            long tick = rig.tick + 1; // World paused with the train.
            rig.provider.emit(
                    TrainInputEvents.SPEED,
                    new TrainInputEvents.Speed(20, rig.frame, rig.reference, Map.of()),
                    tick);
            rig.security.sample(tick);
            restored.tick(tick);
            rig.security.dispatch(rig.location, tick);
            assertEquals(LkjCabSignal.NONE, seen.getLast());
            var order =
                    restored.state().lkjCurve.route.targets().stream()
                            .filter(t -> t.id().startsWith("cab/"))
                            .findFirst()
                            .orElseThrow();
            assertEquals(130, order.routePositionMeters());
            assertEquals(aspect.equals("UU") ? 45 : 0, order.speedKph());
        }
    }

    @Test
    void receiverUsesFrozenEndAndRejectsOtherCarriageOrFrame() throws Exception {
        var rig = station(160, 0);
        rig.reference = new TrainInputEvents.CabReference(rig.b, rig.frame, -1);
        code(rig, "UU", 0);
        assertEquals(45, target(rig).speedKph());
        var sample = new TrainInputEvents.TrackCodes(rig.frame, Map.of(), Map.of("下行", "UUS"));
        assertEquals("UUS", sample.at(rig.reference, rig.location.carriageId()).get("下行"));
        assertTrue(sample.at(rig.reference, UUID.randomUUID()).isEmpty());
        rig.cycle(0);
        assertEquals(45, target(rig).speedKph());
        code(rig, "L", 0);
        assertNull(target(rig));
        var changed =
                new TrainInputEvents.MotionFrame(
                        UUID.randomUUID(), rig.location.carriageId(), rig.location.carriageId());
        assertTrue(
                sample.at(
                                new TrainInputEvents.CabReference(rig.a, changed, -1),
                                rig.location.carriageId())
                        .isEmpty());
        rig.provider.emit(
                TrainInputEvents.TRACK_CODES,
                new TrainInputEvents.TrackCodes(changed, Map.of("下行", "HU"), Map.of()),
                rig.tick + 1);
        rig.cycle(0);
        assertNull(target(rig));
    }
}
