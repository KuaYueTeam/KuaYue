package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.lattice.create.content.train.security.TrainInputEvents;

import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjSignalBandTest {
    private static LkjHostEventTest.Rig dualDirectionRig() throws Exception {
        UUID a = UUID.randomUUID(),
                b = UUID.randomUUID(),
                downId = UUID.randomUUID(),
                upId = UUID.randomUUID(),
                journeyId = UUID.randomUUID(),
                lineId = UUID.randomUUID();
        var down =
                new LkjData.Route(
                        downId,
                        1,
                        "清河线",
                        1000,
                        LkjData.Direction.FORWARD,
                        a,
                        b,
                        List.of(new LkjData.Mileage(0, 1000, 1, 1)),
                        List.of(new LkjData.Grade(0, 1000, 0)),
                        List.of(new LkjData.SpeedLimit(0, 1000, 160)),
                        List.of(
                                new LkjData.Signal(
                                        UUID.randomUUID(),
                                        "130",
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        130,
                                        null)),
                        List.of(
                                new LkjData.StationPoint(a, 100, 100),
                                new LkjData.StationPoint(b, 900, 900)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        journeyId,
                        LkjData.LineDirection.DOWN,
                        lineId,
                        "清河线",
                        List.of());
        var up =
                new LkjData.Route(
                        upId,
                        1,
                        "清河线",
                        1000,
                        LkjData.Direction.FORWARD,
                        b,
                        a,
                        List.of(new LkjData.Mileage(0, 1000, 2, -1)),
                        List.of(new LkjData.Grade(0, 1000, 0)),
                        List.of(new LkjData.SpeedLimit(0, 1000, 160)),
                        List.of(
                                new LkjData.Signal(
                                        UUID.randomUUID(),
                                        "132",
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        130,
                                        null)),
                        List.of(
                                new LkjData.StationPoint(b, 100, 100),
                                new LkjData.StationPoint(a, 900, 900)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        journeyId,
                        LkjData.LineDirection.UP,
                        lineId,
                        "清河线",
                        List.of());
        var files =
                LkjDataCodec.compile(
                        new LkjData.Project(
                                UUID.randomUUID(),
                                "载频",
                                "output",
                                List.of(new LkjData.Station(a, 1, "甲"), new LkjData.Station(b, 2, "乙")),
                                List.of(down, up),
                                List.of(new LkjData.Journey(journeyId, 1, "清河线", upId, downId))));
        return new LkjHostEventTest.Rig(files);
    }

    private static LkjSettings settings(LkjData.LineDirection direction, String station) {
        var s = new LkjSettings();
        s.set(LkjSettings.Field.DRIVER, "123");
        s.set(LkjSettings.Field.SECTION, "1");
        s.set(LkjSettings.Field.STATION, station);
        s.set(LkjSettings.Field.TRAIN_NUMBER, "1");
        s.set(LkjSettings.Field.WEIGHT, "400");
        s.set(LkjSettings.Field.CARS, "10");
        s.set(LkjSettings.Field.LENGTH, "80");
        s.direction(direction);
        return s;
    }

    private static LkjCabSignal emitAndStep(
            LkjHostEventTest.Rig rig, Map<String, String> codes, double mps) throws Exception {
        var observed = new ArrayList<LkjCabSignal>();
        var sub =
                rig.displayA.subscribe(
                        LkjHostEvents.STATE,
                        rig.host.id(),
                        m -> observed.add(LkjRouteProjection.of(m.payload(), rig.a).cabSignal()));
        rig.provider.emit(
                TrainInputEvents.TRACK_CODES,
                new TrainInputEvents.TrackCodes(rig.frame, codes, Map.of()),
                rig.tick + 1);
        rig.cycle(mps);
        sub.close();
        return observed.getLast();
    }

    @Test
    void confirmingSettingsSyncsSignalBandAndReverseRunningWorksInMotion() throws Exception {
        var rig = dualDirectionRig();
        assertEquals(LkjData.LineDirection.DOWN, rig.host.signalBand());

        // Confirm UP while stopped -> signalBand defaults to UP.
        rig.request(rig.displayA, LkjHostEvents.Action.SETTINGS, settings(LkjData.LineDirection.UP, "2").values(), 0);
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted(), rig.results::toString);
        assertEquals(LkjData.LineDirection.UP, rig.host.state().settings.direction());
        assertEquals(LkjData.LineDirection.UP, rig.host.signalBand());

        // Start running in UP direction, switch cab signal carrier to DOWN for double-track reverse running.
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        rig.cycle(10);
        double posBefore = rig.host.runtime().position();
        var routeBefore = rig.host.runtime().initialRoute();

        rig.host.signalBand(LkjData.LineDirection.DOWN);
        var signal = emitAndStep(rig, Map.of("下行", "UUS", "上行", "H"), 10);
        assertEquals(LkjCabSignal.UUS, signal);
        assertEquals(LkjData.LineDirection.UP, rig.host.state().settings.direction());
        assertEquals(routeBefore, rig.host.runtime().initialRoute());
        assertTrue(rig.host.runtime().position() >= posBefore);

        // Switching back to UP while moving takes effect without resetting direction/route.
        rig.host.signalBand(LkjData.LineDirection.UP);
        var switched = emitAndStep(rig, Map.of("下行", "UUS", "上行", "LU"), 10);
        assertEquals(LkjCabSignal.LU, switched);
        assertEquals(LkjData.LineDirection.UP, rig.host.state().settings.direction());
        assertEquals(routeBefore, rig.host.runtime().initialRoute());
    }

    @Test
    void signalBandPersistsAndDefaultsToSettingsDirectionWhenMissing() {
        var host = new LkjMonitorHost(UUID.randomUUID());
        host.state().settings.direction(LkjData.LineDirection.UP);
        host.signalBand(LkjData.LineDirection.DOWN);
        CompoundTag saved = host.save();
        assertEquals("DOWN", saved.getString("SignalBand"));

        var restored = new LkjMonitorHost(host.id(), saved);
        assertEquals(LkjData.LineDirection.UP, restored.state().settings.direction());
        assertEquals(LkjData.LineDirection.DOWN, restored.signalBand());

        saved.remove("SignalBand");
        var defaulted = new LkjMonitorHost(host.id(), saved);
        assertEquals(LkjData.LineDirection.UP, defaulted.signalBand());
    }

    @Test
    void circuitPanelStateRoundTripsSignalBandFields() {
        var state =
                new CircuitPanelState(
                        true,
                        true,
                        true,
                        false,
                        true,
                        true,
                        "正常",
                        List.of(
                                new CircuitPanelState.Device(
                                        UUID.randomUUID(), "LKJ", false, false, false, true, true)));
        var buf = LkjCurveIntegrationTest.buffer();
        try {
            state.write(buf);
            var read = CircuitPanelState.read(buf);
            assertEquals(state, read);
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }
}
