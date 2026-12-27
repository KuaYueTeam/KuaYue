package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.storage.WorkFiles;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;
import cn.kycraft.lattice.create.content.train.security.*;

import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.Test;

import java.util.*;

class LkjHostEventTest {
    private static WorkFiles files() throws Exception {
        return files(List.of(new LkjData.SpeedLimit(0, 1000, 100)));
    }

    static WorkFiles files(List<LkjData.SpeedLimit> limits) throws Exception {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), route = UUID.randomUUID();
        var r =
                new LkjData.Route(
                        route,
                        1,
                        "test",
                        1000,
                        LkjData.Direction.FORWARD,
                        a,
                        b,
                        List.of(new LkjData.Mileage(0, 1000, 1, 1)),
                        List.of(new LkjData.Grade(0, 1000, 0)),
                        limits,
                        List.of(),
                        List.of(
                                new LkjData.StationPoint(a, 100, 100),
                                new LkjData.StationPoint(b, 900, 900)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        return LkjDataCodec.compile(
                new LkjData.Project(
                        UUID.randomUUID(),
                        "test",
                        "output",
                        List.of(new LkjData.Station(a, 1, "A"), new LkjData.Station(b, 2, "B")),
                        List.of(r),
                        Set.of(route)));
    }

    static final class Rig {
        final TrainSecuritySystem security = new TrainSecuritySystem(null);
        final TrainCircuitSystem circuit = new TrainCircuitSystem(null);
        final TrainDeviceLocation location =
                new TrainDeviceLocation(UUID.randomUUID(), 0, UUID.randomUUID(), BlockPos.ZERO);
        final UUID source = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID();
        final LkjMonitorHost host = new LkjMonitorHost(UUID.randomUUID());
        final TrainSecuritySystem.DeviceConnection provider, displayA, displayB;
        final List<LkjHostEvents.Result> results = new ArrayList<>();
        final TrainInputEvents.MotionFrame frame = new TrainInputEvents.MotionFrame(
                UUID.randomUUID(), location.carriageId(), location.carriageId());
        TrainInputEvents.CabReference reference = new TrainInputEvents.CabReference(a, frame, 1);
        Map<UUID, String> deviceErrors = Map.of();
        long tick;
        cn.kycraft.lattice.create.content.train.drive.TrainGradeModel model =
                cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.create();

        Rig() throws Exception {
            this(files());
        }

        Rig(WorkFiles files) throws Exception { this(files, true); }

        Rig(WorkFiles files, boolean withModel) throws Exception {
            if (!withModel) model = null;
            host.connect(circuit, security, location);
            provider =
                    security.register(
                            location,
                            source,
                            new TrainSecuritySystem.Capability(
                                    "sensor", TrainSignalProvider.Input::unavailable));
            security.selectProvider(location, source);
            displayA = host.openDisplay(location, a);
            displayB = host.openDisplay(location, b);
            displayA.subscribe(LkjHostEvents.RESULT, host.id(), m -> results.add(m.payload()));
            for (var entry : files.list()) host.fileArea().put(entry);
            request(displayA, LkjHostEvents.Action.RESTART, List.of(), 0);
            cycle(0);
            var settings = new LkjSettings();
            settings.set(LkjSettings.Field.DRIVER, "123");
            settings.set(LkjSettings.Field.SECTION, "1");
            settings.set(LkjSettings.Field.STATION, "1");
            settings.set(LkjSettings.Field.TRAIN_NUMBER, "1");
            settings.set(LkjSettings.Field.WEIGHT, "400");
            settings.set(LkjSettings.Field.CARS, "10");
            settings.set(LkjSettings.Field.LENGTH, "80");
            request(displayA, LkjHostEvents.Action.SETTINGS, settings.values(), 0);
            cycle(0);
            assertTrue(results.getLast().accepted(), results.toString());
        }

        UUID request(
                TrainSecuritySystem.DeviceConnection display,
                LkjHostEvents.Action action,
                List<String> values,
                int value) {
            UUID id = UUID.randomUUID();
            display.emit(
                    LkjHostEvents.REQUEST,
                    new LkjHostEvents.Request(id, host.id(), action, values, value),
                    tick + 1);
            return id;
        }

        void cycle(double speed) {
            cycle(new TrainInputEvents.Speed(speed, frame, reference, deviceErrors));
        }

        void cycle(TrainInputEvents.Speed sample) {
            tick++;
            if (model != null) provider.emit(TrainInputEvents.MODEL, new TrainInputEvents.Model(model), tick);
            provider.emit(TrainInputEvents.SPEED, sample, tick);
            security.sample(tick);
            host.tick(tick);
            security.dispatch(location, tick);
            circuit.observeSpeed(location, sample.metersPerSecond() / 20);
            circuit.resolve();
        }
    }

    @Test
    void freshHostAcceptsOriginalSettingsWithoutHiddenInitializationButNeedsCollectorModelToStart() throws Exception {
        Rig rig = new Rig(files(), false);
        assertFalse(rig.host.save().contains("Initialization"));
        assertTrue(rig.results.getLast().accepted(), "Normal settings are independent of model arrival");
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertFalse(rig.results.getLast().accepted());
        assertEquals("采集器动力坡道模型不可用", rig.results.getLast().reason());
        assertFalse(rig.host.runtime().positioned());
        rig.model = cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.create();
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted());
        assertEquals(LkjMonitorHost.Status.MONITORING, rig.host.status());
        assertEquals(88, rig.host.runtime().trainLength());
        assertFalse(rig.host.save().contains("Initialization"));
    }

    @Test
    void hostAcceptsOneCombinedRequestAndRejectsInvalidWholeSelection() throws Exception {
        Rig rig = new Rig();
        rig.host.memory().runtime = LkjCombinedSelectionTest.runtime(false, true, 200);
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        var selections = Map.of(LkjCombinedSelectionTest.SC, 3, LkjCombinedSelectionTest.BC, 7);
        rig.displayA.emit(LkjHostEvents.REQUEST, new LkjHostEvents.Request(UUID.randomUUID(),
                rig.host.id(), LkjHostEvents.Action.ROUTE_SELECTION, List.of(), 0, selections), rig.tick + 1);
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted());
        assertEquals(LkjCombinedSelectionTest.BOTH, rig.host.runtime().pieces().get(1).routeId());
        var previous = rig.host.runtime().choices();
        rig.displayA.emit(LkjHostEvents.REQUEST, new LkjHostEvents.Request(UUID.randomUUID(),
                rig.host.id(), LkjHostEvents.Action.ROUTE_SELECTION, List.of(), 0,
                Map.of(LkjCombinedSelectionTest.SC, 1, LkjCombinedSelectionTest.BC, 99)), rig.tick + 1);
        rig.cycle(0);
        assertFalse(rig.results.getLast().accepted());
        assertEquals(previous, rig.host.runtime().choices());
        assertEquals(LkjCombinedSelectionTest.BOTH, rig.host.runtime().pieces().get(1).routeId());
    }

    @Test
    void oppositeCabPlacementIsFrozenUntilAnotherExplicitStart() throws Exception {
        Rig rig = new Rig();
        rig.reference = new TrainInputEvents.CabReference(rig.a, rig.frame, -1);
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(-20);
        double start = rig.host.runtime().position();
        rig.cycle(-20);
        assertEquals(start + 1, rig.host.runtime().position());
        // Switching the selected console cannot reverse the already positioned coordinate.
        rig.reference = new TrainInputEvents.CabReference(rig.b, rig.frame, 1);
        rig.cycle(-20);
        assertEquals(start + 2, rig.host.runtime().position());
        rig.cycle(20);
        rig.cycle(20);
        assertEquals(start + 1, rig.host.runtime().position(), "Actual backward motion retreats");
        var saved = rig.host.save();
        assertFalse(saved.getCompound("Initialization").contains("Direction"));
        assertFalse(saved.getCompound("Runtime").contains("Direction"));
        var restored = new LkjMonitorHost(rig.host.id(), saved);
        rig.host.detach();
        restored.connect(rig.circuit, rig.security, rig.location);
        long now = ++rig.tick;
        rig.provider.emit(TrainInputEvents.SPEED,
                new TrainInputEvents.Speed(20, rig.frame, rig.reference, Map.of()), now);
        rig.security.sample(now);
        restored.tick(now);
        assertEquals(start + 1, restored.runtime().position());
        now = ++rig.tick;
        rig.provider.emit(TrainInputEvents.SPEED,
                new TrainInputEvents.Speed(20, rig.frame, rig.reference, Map.of()), now);
        rig.security.sample(now);
        restored.tick(now);
        assertEquals(start, restored.runtime().position(), "Saved reference survives cab changes");
    }

    @Test
    void sidewaysCabFaultBelongsToItsPhysicalDisplayBeforePositioning() throws Exception {
        Rig rig = new Rig();
        var firstViewer = new ArrayList<LkjHostEvents.State>();
        var secondViewer = new ArrayList<LkjHostEvents.State>();
        rig.displayA.subscribe(LkjHostEvents.STATE, rig.host.id(), m -> firstViewer.add(m.payload()));
        rig.displayA.subscribe(LkjHostEvents.STATE, rig.host.id(), m -> secondViewer.add(m.payload()));
        rig.deviceErrors = Map.of(rig.a, "控制台方向错误");
        rig.reference = null;
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertFalse(rig.results.getLast().accepted());
        assertEquals("控制台方向错误", rig.results.getLast().reason());
        assertNotEquals(LkjMonitorHost.Status.FAULT, rig.host.status());
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
        assertFalse(rig.host.runtime().positioned());
        var a = LkjRouteProjection.of(firstViewer.getLast(), rig.a);
        var samePhysicalDevice = LkjRouteProjection.of(secondViewer.getLast(), rig.a);
        var normal = LkjRouteProjection.of(firstViewer.getLast(), rig.b);
        assertEquals(a, samePhysicalDevice, "Players observing one physical device share its fault");
        assertEquals("控制台方向错误", a.inputError());
        assertTrue(normal.inputError().isEmpty());
        assertEquals(LkjStatusIndicators.Palette.RED_YELLOW,
                LkjStatusIndicators.cells(a, rig.host.state().settings).getFirst().palette());
        assertEquals(LkjStatusIndicators.Palette.DARK,
                LkjStatusIndicators.cells(normal, rig.host.state().settings).getFirst().palette());
        // Selecting a valid console uses the existing control selection flow; the bad console
        // remains faulty and cannot prevent this different physical device from positioning.
        rig.reference = new TrainInputEvents.CabReference(rig.b, rig.frame, 1);
        rig.request(rig.displayB, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertEquals(rig.b, rig.host.authorizedDisplayId());
        assertTrue(rig.host.runtime().positioned());
        rig.deviceErrors = Map.of();
        rig.cycle(0);
        assertTrue(rig.host.deviceError(rig.a).isEmpty());
        assertEquals(rig.b, rig.host.authorizedDisplayId(), "Repair never steals authority");
    }

    @Test
    void changedPhysicalFrameAndMissingSavedReferenceCannotReusePosition() throws Exception {
        Rig rig = new Rig();
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(20);
        double start = rig.host.runtime().position();
        var saved = rig.host.save();
        saved.remove("PositionReference");
        assertFalse(new LkjMonitorHost(rig.host.id(), saved).runtime().positioned());
        var next = new TrainInputEvents.MotionFrame(UUID.randomUUID(), rig.location.carriageId(), rig.location.carriageId());
        rig.cycle(new TrainInputEvents.Speed(20, next,
                new TrainInputEvents.CabReference(rig.a, next, -1), Map.of()));
        assertFalse(rig.host.runtime().positioned());
        assertEquals("车辆参考已变化，请重新开车定位", rig.host.displayStatus());
        assertEquals(start, rig.host.runtime().position());
        rig.cycle(new TrainInputEvents.Speed(20, next,
                new TrainInputEvents.CabReference(rig.a, next, -1), Map.of()));
        assertFalse(rig.host.runtime().positioned());
        assertFalse(rig.host.memory().speedFault, "Speed pulses were continuous across the frame change");
    }

    @Test
    void nonLeadingCarriageCannotSubstituteItsOwnAxle() throws Exception {
        Rig rig = new Rig();
        var remote = new TrainInputEvents.MotionFrame(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(new TrainInputEvents.Speed(0, remote,
                new TrainInputEvents.CabReference(rig.a, remote, 1), Map.of()));
        assertFalse(rig.results.getLast().accepted());
        assertEquals("设备须与列头参考转向架位于同一车厢", rig.results.getLast().reason());
        assertFalse(rig.host.runtime().positioned());
    }

    @Test
    void independentHostsKeepOppositeReferencesOnOneAcquisitionStream() throws Exception {
        Rig rig = new Rig();
        var second = new LkjMonitorHost(UUID.randomUUID(), rig.host.save());
        second.bindDisplay(rig.b);
        second.connect(rig.circuit, rig.security, rig.location);
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        second.tick(rig.tick);
        double firstStart = rig.host.runtime().position();
        rig.reference = new TrainInputEvents.CabReference(rig.b, rig.frame, -1);
        rig.cycle(0);
        second.tick(rig.tick);
        assertTrue(second.start(rig.b).accepted());
        double secondStart = second.runtime().position();
        rig.cycle(20);
        second.tick(rig.tick);
        rig.cycle(20);
        second.tick(rig.tick);
        assertEquals(firstStart + 1.5, rig.host.runtime().position());
        assertEquals(secondStart - 1.5, second.runtime().position());
        assertTrue(rig.host.runtime().positioned());
        assertTrue(second.runtime().positioned());
    }

    @Test
    void faultySelectedConsoleCannotPolluteRunningHostOrIssueAnyLkjRequest() throws Exception {
        Rig rig = new Rig();
        var states = new ArrayList<LkjHostEvents.State>();
        rig.displayB.subscribe(LkjHostEvents.STATE, rig.host.id(), m -> states.add(m.payload()));
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(20);
        double start = rig.host.runtime().position();
        rig.deviceErrors = Map.of(rig.b, "控制台方向错误");
        rig.reference = null; // The newly selected physical console is sideways.
        for (var action : LkjHostEvents.Action.values()) {
            rig.request(rig.displayB, action, List.of(), 0);
            rig.cycle(20);
            assertEquals("控制台方向错误", rig.results.getLast().reason());
        }
        assertEquals(start + LkjHostEvents.Action.values().length, rig.host.runtime().position());
        assertTrue(rig.host.runtime().positioned());
        assertEquals(rig.a, rig.host.authorizedDisplayId());
        assertEquals(LkjMonitorHost.Status.MONITORING, rig.host.status());
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
        var state = states.getLast();
        var owner = LkjRouteProjection.of(state, rig.a);
        var faulty = LkjRouteProjection.of(state, rig.b);
        assertTrue(owner.inputError().isEmpty());
        assertEquals("控制台方向错误", faulty.inputError());
        assertEquals("控制台方向错误", faulty.withCorrection(1).inputError());
        var buffer = new net.minecraft.network.RegistryFriendlyByteBuf(
                io.netty.buffer.Unpooled.buffer(), net.minecraft.core.RegistryAccess.EMPTY);
        faulty.write(buffer);
        assertEquals(faulty, LkjRouteView.read(buffer));
        buffer.release();
        assertTrue(rig.host.applySettings(rig.a, new LkjSettings(rig.host.state().settings)).accepted());
        assertFalse(rig.host.applySettings(rig.b, new LkjSettings(rig.host.state().settings)).accepted());
        var invalidFiles = new LkjHostEvents.State(state.hostId(), state.authorizedDisplayId(),
                false, false, true, state.startupSequence(), state.signedSpeed(), state.status(),
                null, "", state.deviceErrors());
        assertEquals("控制台方向错误", LkjRouteProjection.of(invalidFiles, rig.b).inputError());
        assertTrue(LkjRouteProjection.of(invalidFiles, rig.a).inputError().isEmpty());
    }

    @Test
    void operationAuthorityIsPhysicalDisplayAndProcessedAtCurrentTick() throws Exception {
        Rig rig = new Rig();
        assertNull(rig.host.authorizedDisplayId());
        assertFalse(rig.host.runtime().positioned());
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.request(rig.displayB, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertEquals(rig.a, rig.host.authorizedDisplayId());
        assertFalse(rig.results.getLast().accepted());
        assertTrue(rig.host.runtime().positioned());
        rig.request(rig.displayB, LkjHostEvents.Action.ENTER_SHUNTING, List.of(), 0);
        rig.cycle(0);
        assertFalse(rig.results.getLast().accepted());
        rig.request(rig.displayA, LkjHostEvents.Action.ENTER_SHUNTING, List.of(), 0);
        rig.cycle(0);
        assertNull(rig.host.authorizedDisplayId());
        assertTrue(rig.host.shunting());
        rig.request(rig.displayB, LkjHostEvents.Action.EXIT_SHUNTING, List.of(), 0);
        rig.cycle(0);
        assertNull(rig.host.authorizedDisplayId());
        assertFalse(rig.host.shunting());
        rig.request(rig.displayB, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertEquals(rig.b, rig.host.authorizedDisplayId());
        var saved = new LkjMonitorHost(rig.host.id(), rig.host.save());
        assertEquals(rig.b, saved.authorizedDisplayId());
        assertFalse(saved.shunting());
        assertFalse(saved.save().contains("Initialization"));
        assertEquals(88, saved.runtimeSnapshot().trainLengthMeters());
    }

    @Test
    void settingsLengthControlsTailReleaseAndPersistsAcrossResume() throws Exception {
        Rig rig =
                new Rig(
                        files(
                                List.of(
                                        new LkjData.SpeedLimit(0, 100, 100),
                                        new LkjData.SpeedLimit(100, 150, 35),
                                        new LkjData.SpeedLimit(150, 1000, 100))));
        var settings = new LkjSettings(rig.host.state().settings);
        settings.set(LkjSettings.Field.LENGTH, "100"); // 10.0 units = 110 m
        rig.request(rig.displayA, LkjHostEvents.Action.SETTINGS, settings.values(), 0);
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted());
        assertEquals(110, rig.host.runtimeSnapshot().trainLengthMeters());
        assertFalse(rig.host.save().contains("Initialization"));
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(20);
        for (int i = 0; i < 160; i++) rig.cycle(20);
        // Whole-route compilation retains the station alignment at source coordinate 100.
        assertEquals(260, rig.host.runtime().position());
        assertEquals(35, rig.host.runtime().occupiedLimit());
        assertEquals(35, rig.host.curveInput().runtime().lineSpeedKph());
        rig.cycle(20);
        assertEquals(100, rig.host.runtime().occupiedLimit());
        assertEquals(100, rig.host.curveInput().runtime().lineSpeedKph());

        settings.set(LkjSettings.Field.LENGTH, "200"); // Longer tail covers the restriction again.
        rig.request(rig.displayA, LkjHostEvents.Action.SETTINGS, settings.values(), 0);
        rig.cycle(20);
        assertFalse(rig.results.getLast().accepted());
        assertEquals(262, rig.host.runtime().position());
        assertEquals(110, rig.host.runtime().trainLength());
        rig.request(rig.displayA, LkjHostEvents.Action.SETTINGS, settings.values(), 0);
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted());
        assertEquals(220, rig.host.runtime().trainLength());
        assertEquals(35, rig.host.curveInput().runtime().lineSpeedKph());

        var tag = rig.host.save();
        assertEquals("200", tag.getCompound("Settings").getString("LENGTH"));
        assertEquals(220, tag.getCompound("Runtime").getDouble("Length"));
        var restored = new LkjMonitorHost(rig.host.id(), tag);
        assertEquals(220, restored.runtimeSnapshot().trainLengthMeters());
        assertEquals(162.5, restored.runtime().distanceTravelled());
        assertEquals(35, restored.runtime().occupiedLimit());
        restored.runtime().speed(1000, 20); // First sample after restore has no catch-up distance.
        for (int tick = 1001; tick <= 1107; tick++) restored.runtime().speed(tick, 20);
        assertEquals(369.5, restored.runtime().position());
        assertEquals(35, restored.runtime().occupiedLimit());
        restored.runtime().speed(1108, 20);
        assertEquals(370.5, restored.runtime().position());
        assertEquals(100, restored.runtime().occupiedLimit());
    }

    @Test
    void collectorModelChangesCannotOverrideSettingsLengthAndDirectUpdatesAreSaved() throws Exception {
        Rig rig = new Rig();
        var settings = new LkjSettings(rig.host.state().settings);
        settings.set(LkjSettings.Field.LENGTH, "412");
        rig.host.consumePersistenceDirty();
        assertTrue(rig.host.applySettings(rig.a, settings).accepted());
        assertTrue(rig.host.consumePersistenceDirty());
        assertEquals(453.2, rig.host.runtime().trainLength(), 1e-9);
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        rig.model = cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.lattice();
        rig.cycle(0);
        assertTrue(rig.results.getLast().accepted());
        assertTrue(rig.host.runtime().positioned());
        assertEquals(453.2, rig.host.runtime().trainLength(), 1e-9);
        var restored = new LkjMonitorHost(rig.host.id(), rig.host.save());
        assertFalse(rig.host.save().contains("Initialization"));
        assertEquals("41.2", restored.state().settings.display(LkjSettings.Field.LENGTH));
        assertEquals(453.2, restored.runtime().trainLength(), 1e-9);

        settings.set(LkjSettings.Field.LENGTH, "0");
        assertFalse(rig.host.applySettings(rig.a, settings).accepted());
        assertEquals("412", rig.host.state().settings.get(LkjSettings.Field.LENGTH));
        assertEquals(453.2, rig.host.runtime().trainLength(), 1e-9);
    }

    @Test
    void missingInputRequiresRealignmentAndExplicitLatchReset() throws Exception {
        Rig rig = new Rig();
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        rig.cycle(20);
        double position = rig.host.runtime().position();
        rig.tick++;
        rig.security.sample(rig.tick);
        rig.host.tick(rig.tick);
        rig.circuit.resolve();
        assertEquals(LkjMonitorHost.Status.FAULT, rig.host.status());
        assertTrue(rig.circuit.resolution(rig.location).emergency());
        rig.cycle(0);
        assertEquals(position, rig.host.runtime().position());
        assertFalse(rig.host.runtime().positioned());
        assertEquals(LkjMonitorHost.FAULT, rig.host.output());
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertFalse(rig.results.getLast().accepted());
        rig.request(rig.displayA, LkjHostEvents.Action.SETTINGS, rig.host.state().settings.values(), 0);
        rig.cycle(0);
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
        assertTrue(rig.circuit.resolution(rig.location).emergency());
        rig.circuit.resetEmergency(rig.location);
        rig.circuit.resolve();
        assertFalse(rig.circuit.resolution(rig.location).emergency());
    }

    @Test
    void incompleteFileDownloadSurvivesSaveAndOnlyRestartInvalidatesRunningCopy() throws Exception {
        Rig rig = new Rig();
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        var batch = rig.host.runtime().data().batchId();
        rig.host.fileArea().put("2KDATA.DAT", new byte[] {1, 2, 3});
        rig.host.filesChanged();
        assertEquals(batch, rig.host.runtime().data().batchId());
        var restored = new LkjMonitorHost(rig.host.id(), rig.host.save());
        assertFalse(restored.filesValid());
        assertNull(restored.runtime());
        assertArrayEquals(
                new byte[] {1, 2, 3}, restored.fileArea().read("2KDATA.DAT").orElseThrow().bytes());
        rig.request(rig.displayA, LkjHostEvents.Action.RESTART, List.of(), 0);
        rig.cycle(0);
        assertFalse(rig.results.getLast().accepted());
        assertTrue(rig.results.getLast().reason().contains("线路装载失败"));
        assertFalse(rig.host.filesValid());
        assertNull(rig.host.runtime());
        assertEquals(LkjMonitorHost.FAULT, rig.host.output());
    }

    @Test
    void elapsedWorldTimeWithoutSpeedRequiresFreshAlignment() throws Exception {
        Rig rig = new Rig();
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        rig.cycle(10);
        var restored = new LkjMonitorHost(rig.host.id(), rig.host.save());
        rig.host.detach();
        double at = restored.runtime().position();
        assertTrue(restored.runtime().positioned());
        restored.connect(new TrainCircuitSystem(null), rig.security, rig.location);
        assertTrue(
                restored.runtime().positioned(),
                "Connecting a restored host is not loss of a running sample");
        long tick = rig.tick + 100;
        rig.provider.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(10, rig.frame, rig.reference, Map.of()), tick);
        rig.security.sample(tick);
        restored.tick(tick);
        assertFalse(restored.runtime().positioned());
        assertTrue(restored.displayStatus().contains("速度信号故障"));
        assertEquals(LkjMonitorHost.FAULT, restored.output());
        assertEquals(at, restored.runtime().position(), "Offline time must not be integrated");
    }

    @Test
    void restoredHostIgnoresHistoricalInvalidityWhenCurrentInputPhaseHasValidSpeed()
            throws Exception {
        Rig rig = new Rig();
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(0);
        rig.cycle(10);
        var saved = rig.host.save();
        assertTrue(saved.getCompound("Runtime").getBoolean("Positioned"));
        rig.host.detach();
        // The restored train's TSS runs before its physical contraption devices are available.
        rig.security.sample(rig.tick);
        var restored = new LkjMonitorHost(rig.host.id(), saved);
        restored.connect(new TrainCircuitSystem(null), rig.security, rig.location);
        double at = restored.runtime().position();
        long now = ++rig.tick;
        rig.provider.emit(TrainInputEvents.MODEL, new TrainInputEvents.Model(rig.model), now);
        rig.provider.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(10, rig.frame, rig.reference, Map.of()), now);
        rig.security.sample(now); // delivers retained invalid, then the valid current sample
        restored.tick(now);
        assertTrue(restored.runtime().positioned());
        assertEquals(at, restored.runtime().position());
        assertEquals(LkjMonitorHost.Status.MONITORING, restored.status());
        // A genuinely missing active tick still invalidates the position and faults immediately.
        rig.security.sample(++rig.tick);
        restored.tick(rig.tick);
        assertFalse(restored.runtime().positioned());
        assertEquals(LkjMonitorHost.FAULT, restored.output());
    }
}
