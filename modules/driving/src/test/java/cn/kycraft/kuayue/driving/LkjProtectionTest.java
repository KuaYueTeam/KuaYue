package cn.kycraft.kuayue.driving;

import static cn.kycraft.kuayue.driving.LkjHostEvents.Action.*;
import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.LkjHostEventTest.Rig;
import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.storage.WorkFiles;
import cn.kycraft.lattice.create.content.train.drive.TrainDynamicsSystem;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;

class LkjProtectionTest {
    private static void start(Rig rig, double speed) {
        rig.request(rig.displayA, START, List.of(), 0);
        rig.cycle(speed);
        assertTrue(rig.results.getLast().accepted());
    }

    @Test
    void denseRestrictionsMatchTheUncutReferenceAtAllDisplaySamples() throws Exception {
        var data = new ArrayList<SpeedLimit>();
        data.add(new SpeedLimit(0, 101, 100));
        for (int i = 0; i < 66; i++) data.add(new SpeedLimit(101+i, 102+i, 100));
        data.add(new SpeedLimit(167, 265, 15));
        data.add(new SpeedLimit(265, 1000, 100));
        var rig = new Rig(LkjHostEventTest.files(data));
        var reference = new Rig(LkjHostEventTest.files(List.of(new SpeedLimit(0, 167, 100),
                new SpeedLimit(167, 265, 15), new SpeedLimit(265, 1000, 100))));
        start(rig, 22);
        start(reference, 22);
        assertEquals(reference.host.output(), rig.host.output());
        assertTrue(rig.host.output().emergency());
        var input = rig.host.curveInput();
        assertEquals(LkjCurve.POINT_COUNT, input.runtime().samples().size());
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            LkjCurveSync.write(buffer, new LkjCurveSync.Sender().update(input));
            var received = new LkjCurveSync.Receiver().accept(LkjCurveSync.read(buffer));
            var display = new LkjCurveCalculators.Cache();
            var points = display.view(received).points();
            assertEquals(rig.host.state().lkjCurve.pointZero(true).allowedSpeedKph(),
                    points.getFirst().allowedSpeedKph());
            assertEquals(display.view(reference.host.curveInput()).points().stream()
                            .map(LkjCurve.Point::allowedSpeedKph).toList(),
                    points.stream().map(LkjCurve.Point::allowedSpeedKph).toList());
        } finally {
            buffer.release();
        }
    }

    @Test
    void losingTheBandDoesNotMoveOrCancelAPreviouslyReceivedOrder() throws Exception {
        for (var aspect : List.of("HB", "U", "LU", "U2", "U2S", "UU", "HU")) {
            var rig = LkjTrackCodeTest.station(160, 0);
            LkjTrackCodeTest.code(rig, aspect, 1);
            var order = LkjTrackCodeTest.target(rig);
            assertNotNull(order, aspect);
            rig.cycle(1);
            assertEquals(order, LkjTrackCodeTest.target(rig), aspect);
            LkjTrackCodeTest.code(rig, "B", 1);
            assertEquals(order, LkjTrackCodeTest.target(rig), aspect);
            rig.host.signalBand(LineDirection.UP);
            rig.provider.emit(cn.kycraft.lattice.create.content.train.security.TrainInputEvents.TRACK_CODES,
                    new cn.kycraft.lattice.create.content.train.security.TrainInputEvents.TrackCodes(
                            rig.frame, Map.of("下行", "L"), Map.of()), rig.tick + 1);
            rig.cycle(1);
            assertEquals(order, LkjTrackCodeTest.target(rig), aspect);
            rig.host.signalBand(LineDirection.DOWN);
            LkjTrackCodeTest.code(rig, "L", 1);
            assertNull(LkjTrackCodeTest.target(rig), aspect);
        }
    }

    @Test
    void noticeAtTheVehicleCeilingKeepsTheTighterThreshold() throws Exception {
        var rig = new Rig();
        start(rig, 0);
        var rt = rig.host.runtime();
        var orders = new LkjNotices(LkjDutyTest.issue(rt, LkjDutyTest.limit(47, "1.050", "1.300", 80)));
        rt.notices(orders, true, java.time.LocalDateTime.of(2000, 1, 1, 0, 0));
        var head = new LkjCurve.Point(0, 80, LkjCurve.Source.VEHICLE, "vehicle", 0);
        assertTrue(LkjSpeedRestriction.special(head, rt, orders));
        var limits = LkjBrakeControl.Limits.curve(rig.host.state().lkjCurve, head, true);
        for (double speed : List.of(81.9, 82.0, 82.5, 83.0)) {
            var control = new LkjBrakeControl();
            control.update(speed, limits, false);
            assertEquals(speed >= 82, control.output().emergency());
        }
        var future = new LkjNotices(LkjDutyTest.issue(rt, LkjDutyTest.limit(48, "1.200", "1.300", 80)));
        rt.notices(future, true, java.time.LocalDateTime.of(2000, 1, 1, 0, 0));
        assertFalse(LkjSpeedRestriction.special(head, rt, future));
    }

    @Test
    void loadAndManualMaintenanceChangeTheBrakeCurveWithoutChangingThePhysics() throws Exception {
        var axle = new TrainDynamicsSystem.Axle(80_000, 120_000);
        var light = new TrainDynamicsSystem.CarEquipment(40_000, List.of(axle), 0, 0);
        var trailer = new TrainDynamicsSystem.CarEquipment(40_000, List.of(), 0, 0);
        var rates = LkjPerformance.ratings(List.of(light, trailer), false);
        assertEquals(1, rates.acceleration());
        assertEquals(1.5, rates.braking());
        var rig = new Rig();
        var fields = new ArrayList<>(LkjPerformance.defaults());
        fields.set(12, "1");
        fields.set(13, "100");
        fields.set(14, "150");
        rig.request(rig.displayA, MAINTENANCE, fields, 0);
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted());
        assertEquals(1.5, rig.host.memory().manual.braking());
        assertEquals(1, rig.host.memory().manual.acceleration());
        var stored = new LkjMonitorHost(rig.host.id(), rig.host.save());
        assertEquals(rig.host.maintenanceFields(), stored.maintenanceFields());
        assertEquals(400.0 / 3, LkjCurve.requiredDistanceMeters(stored.state().lkjCurve.vehicleData,
                LkjVehicleData.BrakeMode.SERVICE, LkjCurveTest.CONTEXT, 72, 0), 1e-6);
        start(rig, 5);
        assertFalse(rig.host.maintain(rig.a, LkjPerformance.defaults()).accepted());
        rig.cycle(0);
        assertTrue(rig.host.maintain(rig.a, LkjPerformance.defaults()).accepted());
        assertEquals(200.0 / 3, LkjCurve.requiredDistanceMeters(rig.host.state().lkjCurve.vehicleData,
                LkjVehicleData.BrakeMode.SERVICE, LkjCurveTest.CONTEXT, 72, 0), 1e-6);
    }

    @Test
    void twoBoundHostsNeverDependOnRosterOrder() throws Exception {
        var a = new Rig().host;
        var b = new Rig().host;
        assertNull(CabMenu.resolveSignalHost(List.of(a, b), List.of(a.id(), b.id())));
        assertNull(CabMenu.resolveSignalHost(List.of(b, a), List.of(b.id(), a.id())));
        assertSame(a, CabMenu.resolveSignalHost(List.of(a, b), List.of(a.id(), a.id())));
    }

    @Test
    void noSpeedIsNotStandstillAndTheVoiceRequestIsEmittedOnce() throws Exception {
        var rig = new Rig();
        rig.security.sample(++rig.tick);
        rig.host.tick(rig.tick);
        assertFalse(rig.host.stoppedForMaintenance());
        var phrases = new ArrayList<String>();
        rig.displayA.subscribe(LkjHostEvents.VOICE, rig.host.id(), m -> phrases.add(m.payload().phrase()));
        start(rig, 1);
        for (int i = 0; i < 3; i++) {
            rig.security.sample(++rig.tick);
            rig.host.tick(rig.tick);
            rig.security.dispatch(rig.location, rig.tick);
        }
        assertEquals(List.of("速度信号故障"), phrases);
        assertEquals(LkjMonitorHost.FAULT, rig.host.output());
    }

    @Test
    void invalidPositionIsIsolatedAndFutureDiskFormatsSurviveSaving() throws Exception {
        var rig = new Rig();
        start(rig, 2);
        var tag = rig.host.save();
        tag.getList("Displays", Tag.TAG_STRING).add(StringTag.valueOf("invalid"));
        assertTrue(new LkjMonitorHost(rig.host.id(), tag).runtime().positioned());
        tag.getCompound("Runtime").putDouble("Position", 50_000);
        var invalid = new LkjMonitorHost(rig.host.id(), tag);
        assertTrue(invalid.filesValid());
        assertFalse(invalid.runtime().positioned());
        tag.putInt("SchemaVersion", 999);
        assertEquals(tag, new LkjMonitorHost(rig.host.id(), tag).save());
        tag.remove("SchemaVersion");
        tag.putInt("HostVersion", 1);
        var unsupported = new LkjMonitorHost(rig.host.id(), tag);
        assertFalse(unsupported.filesValid());
        assertEquals(tag, unsupported.save());
        assertEquals(tag, LkjHostStorage.disconnected(tag));
    }

    @Test
    void maintenanceConfirmationTracksOriginalAreaAndFileRevision() {
        var a = new WorkFiles();
        var b = new WorkFiles();
        a.put("A", new byte[] {1});
        b.put("A", new byte[] {2});
        for (var target : List.of(b, a)) {
            var menu = new LkjMaintenance();
            menu.open(null, a);
            menu.source(false, a.list());
            menu.navigate("4", 0);
            menu.ask("delete");
            if (target == a) a.put("A", new byte[] {3});
            menu.action("confirm_choice", 1, null, target, () -> fail("wrong file"), () -> fail("wrong target"));
            assertTrue(target.read("A").isPresent());
        }
    }

    @Test
    void maintenanceShowsAndDeletesTheCorrectLastRowPastTheWireLimit() {
        var files = new WorkFiles();
        for (int i = 0; i < 257; i++) files.put("f" + i, new byte[] {1});
        var menu = new LkjMaintenance();
        menu.open(null, files);
        menu.source(false, files.list());
        menu.navigate("3", 0);
        for (int i = 0; i < 256; i++) menu.navigate("down", 0);
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            menu.view().write(buffer);
            var view = LkjMaintenance.View.read(buffer);
            assertEquals(23, view.rows().size());
            assertEquals("f256", view.rows().get(view.cursor()).name());
            menu.navigate("row", view.cursor());
            menu.ask("delete");
            menu.action("confirm_choice", 1, null, files, () -> {}, () -> {});
            assertEquals("f255", menu.view().rows().getLast().name());
            assertFalse(files.read("f256").isPresent());
            assertTrue(files.read("f22").isPresent());
        } finally {
            buffer.release();
        }
    }

    private static Project project(int length, int bridges, boolean loop) {
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var id = UUID.randomUUID();
        var entry = new Signal(UUID.randomUUID(), "信".repeat(length), SignalKind.BLOCK, Direction.FORWARD, 130, null);
        var exit = new Signal(UUID.randomUUID(), "S2", SignalKind.BLOCK, Direction.FORWARD, 160, null);
        var connections = new ArrayList<Connection>();
        if (loop) {
            var option = new Choice(UUID.randomUUID(), 1, "1", id, 0, Direction.FORWARD);
            connections.add(new Connection(UUID.randomUUID(), entry.id(), exit.id(),
                    ChoiceKind.SIDING, option.id(), List.of(option)));
        }
        var features = new ArrayList<Facility>();
        for (int i = 0; i < bridges; i++) features.add(new Facility(UUID.randomUUID(),
                FacilityKind.BRIDGE, "桥".repeat(150) + i, 130+i*.5, 130.4+i*.5));
        var route = new Route(id, 1, "线路", 30000, Direction.FORWARD, a, b,
                List.of(new Mileage(0, 30000, 1, 1)), List.of(), List.of(new SpeedLimit(0, 30000, 60)),
                List.of(entry, exit), List.of(new StationPoint(a, 100, 100), new StationPoint(b, 900, 900)),
                List.of(), List.of(), List.of(), features, List.of(), connections);
        return new Project(UUID.randomUUID(), "工程", "output",
                List.of(new Station(a, 1, "甲"), new Station(b, 2, "乙")), List.of(route), Set.of(id));
    }

    @Test
    void twoAttemptsToLoadACycleCannotPublishAPartialPath() {
        var p = project(1, 0, true);
        assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.compile(p));
        var runtime = new LkjRuntime(new LoadedData(p.id(), p.stations(), p.routes(), p.journeys()));
        for (int i = 0; i < 2; i++) {
            assertFalse(runtime.configure(1, 1, 88).accepted());
            assertFalse(runtime.start(1, 1).accepted());
            assertTrue(runtime.pieces().isEmpty());
        }
    }

    @Test
    void compilerAndWireAgreeOnBusinessIdentifiersAndOnlyBoundPresentation() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.compile(project(33, 0, false)));
        var rig = new Rig(LkjDataCodec.compile(project(32, 2050, false)));
        start(rig, 1);
        var snapshot = rig.host.runtime().snapshot();
        var view = LkjRouteProjection.of(new LkjHostEvents.State(rig.host.id(), rig.a, false, true,
                true, 0, 1, rig.host.status(), snapshot), rig.a);
        var buffer = LkjCurveIntegrationTest.buffer();
        try {
            view.write(buffer);
            var decoded = LkjRouteView.read(buffer);
            assertEquals(2048, decoded.features().size());
            assertEquals(32, decoded.signalNumber().length());
            assertTrue(decoded.features().stream().anyMatch(decoded::currentSignal));
            assertTrue(snapshot.marks().size() > decoded.features().size());
            assertTrue(decoded.features().stream().allMatch(f -> f.label().length() <= 128));
        } finally {
            buffer.release();
        }
    }

    @Test
    void badFirstCurveDoesNotGrantTheScreenOrClaimAnEmergency() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> LkjTrackCodeTest.station(1001, 0));
        assertTrue(LkjTrackCodeTest.station(1000, 0).host.runtime().positioned());
        var rig = new Rig();
        rig.host.state().lkjCurve.vehicleData = null;
        rig.request(rig.displayA, START, List.of(), 0);
        rig.cycle(0);
        assertFalse(rig.results.getLast().accepted());
        assertFalse(rig.host.runtime().positioned());
        assertNull(rig.host.authorizedDisplayId());
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
        assertFalse(rig.host.displayStatus().contains("紧急保持"));
    }

    @Test
    void maintenanceThresholdIsSharedAndMissingAgreementLightsTheFault() throws Exception {
        var rig = new Rig();
        var fields = new ArrayList<>(rig.host.maintenanceFields().subList(0, LkjPerformance.SIZE));
        assertEquals("1", fields.get(LkjPerformance.MIN_SOURCES));
        fields.set(LkjPerformance.MIN_SOURCES, "0");
        assertFalse(rig.host.maintain(rig.a, fields).accepted());
        fields.set(LkjPerformance.MIN_SOURCES, "2");
        rig.request(rig.displayA, MAINTENANCE, fields, 0);
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted());
        assertEquals(2, rig.security.minimumSources(rig.location));
        for (var mode : List.of(LkjPanels.Page.MAINTENANCE, LkjPanels.Page.MAINTENANCE_QUERY)) {
            var panels = new LkjPanels();
            panels.loadMaintenance(rig.host.maintenanceFields());
            panels.open(mode);
            panels.focus(LkjPerformance.MIN_SOURCES);
            var original = LkjDisplayData.View.empty();
            var dashboard = new LkjDisplayData.Dashboard(true, 0, LkjSession.Page.MAIN, 0, false,
                    false, original.settings(), original.draft(), panels.view());
            var view = new LkjDisplayData.View(dashboard, original.curve());
            var buffer = LkjCurveIntegrationTest.buffer();
            try {
                LkjDisplayData.write(buffer, new LkjDisplayData.Snapshot(0, view, new LkjCurveSync.Sender()));
                var received = LkjDisplayData.read(buffer).dashboard().panels();
                assertEquals(rig.host.maintenanceFields(), received.values());
                assertEquals(LkjPerformance.MIN_SOURCES, received.focus());
                assertEquals(0, buffer.readableBytes());
            } finally {
                buffer.release();
            }
        }
        rig.cycle(0);
        assertEquals(LkjMonitorHost.Status.FAULT, rig.host.status());
        assertTrue(rig.host.displayStatus().contains("速度信号故障"));
        assertFalse(rig.host.stoppedForMaintenance());
        rig.security.minimumSources(rig.location, 1);
        rig.cycle(0);
        assertNotEquals(LkjMonitorHost.Status.FAULT, rig.host.status());
        assertEquals("1", rig.host.maintenanceFields().get(LkjPerformance.MIN_SOURCES));
    }
}
