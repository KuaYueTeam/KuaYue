package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.card.LkjCardFile;
import cn.kycraft.kuayue.driving.data.LkjBranchEdits;
import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits;
import cn.kycraft.kuayue.driving.data.LkjRecordIdentity;
import cn.kycraft.kuayue.driving.data.LkjWorkspace;
import cn.kycraft.kuayue.driving.editor.LkjWorkspaceClient;
import cn.kycraft.kuayue.storage.WorkFiles;
import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;

import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

class Phase6DrivingRegressionTest {
    @TempDir Path tempDir;

    @Test
    void runningOwnerSurvivesUnbindUntilStoppedAndRestartRequiresSpeed() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(4);
        assertEquals(rig.a, rig.host.authorizedDisplayId());
        rig.host.unbindDisplay(rig.a);
        rig.host.bindDisplay(rig.a);
        assertTrue(rig.host.hasAuthority(rig.a));
        assertFalse(rig.host.hasAuthority(rig.b));
        rig.host.unbindDisplay(rig.a);
        rig.request(rig.displayB, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(4);
        assertFalse(rig.host.hasAuthority(rig.b));
        assertEquals(rig.a, rig.host.authorizedDisplayId());
        rig.cycle(0);
        assertTrue(rig.host.hasAuthority(rig.b));

        // Simulate missing input while armed -> FAULT -> restart at 0 speed clears FAULT & everArmed.
        rig.cycle(20);
        rig.tick++;
        rig.security.sample(rig.tick);
        rig.host.tick(rig.tick);
        assertEquals(LkjMonitorHost.FAULT, rig.host.output());
        assertEquals(LkjMonitorHost.Status.FAULT, rig.host.status());

        rig.cycle(0);
        assertTrue(rig.host.restart(rig.b).accepted());
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
        assertTrue(rig.host.stoppedForMaintenance());
    }

    @Test
    void signalCollectorPreservesSignedCreateSpeedAndRejectsNonFinite() {
        var collector =
                new SignalCollector(UUID.randomUUID(), MonitorEquipmentBlock.Kind.CREATE);
        collector.updateExistingSpeed(-0.5);
        assertEquals(-36.0, collector.sample().speedKph().orElseThrow(), 1e-6);
        collector.updateExistingSpeed(Double.NaN);
        assertTrue(collector.sample().speedKph().isEmpty());
    }

    @Test
    void applySettingsRejectsRouteChangeWhileMovingAndClearsFaultWhenUnpositionedAtStop()
            throws Exception {
        var rig = new LkjHostEventTest.Rig();
        rig.request(rig.displayA, LkjHostEvents.Action.START, List.of(), 0);
        rig.cycle(20);

        var badRouteChange = new LkjSettings(rig.host.state().settings);
        badRouteChange.set(LkjSettings.Field.SECTION, "99");
        assertFalse(rig.host.applySettings(rig.a, badRouteChange).accepted());

        // Trigger missing-input FAULT while unpositioned, then stop and re-apply settings.
        rig.tick++;
        rig.security.sample(rig.tick);
        rig.host.tick(rig.tick);
        assertEquals(LkjMonitorHost.FAULT, rig.host.output());

        rig.cycle(0);
        var valid = new LkjSettings(rig.host.state().settings);
        assertTrue(rig.host.applySettings(rig.a, valid).accepted());
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
    }

    @Test
    void shuntingSupervisesSpeedAndReleasesItsOwnEmergencyBeforeExit() throws Exception {
        var rig = new LkjHostEventTest.Rig();
        assertTrue(rig.host.enterShunting(rig.a).accepted());
        assertTrue(rig.host.shunting());
        rig.cycle(5); // 18 km/h <= 40 km/h
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
        assertFalse(rig.host.exitShunting(rig.a).accepted()); // moving cannot exit

        rig.cycle(12); // 43.2 km/h > 40 km/h -> service braking
        assertEquals(LkjMonitorHost.Status.BRAKING, rig.host.status());
        assertEquals(
                new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.MonitorOutput(
                        true, 1, false),
                rig.host.output());
        assertFalse(rig.host.output().emergency());
        rig.cycle(13); // 46.8 km/h > 45 km/h
        assertTrue(rig.host.output().emergency());
        assertTrue(rig.host.output().releaseAtStop());
        assertTrue(rig.circuit.resolution().emergency());

        rig.cycle(0);
        assertFalse(rig.circuit.resolution().emergency());
        assertTrue(rig.host.exitShunting(rig.a).accepted());
        assertFalse(rig.host.shunting());
        assertEquals(LkjMonitorHost.CLEAR, rig.host.output());
    }

    @Test
    void deviceRuntimeDirtyFlagIsFalseByDefaultAndCirTracksEdits() {
        var noopRuntime = new DeviceRuntime() {};
        assertFalse(noopRuntime.consumePersistenceDirty());

        var cir = new CirInstrument(UUID.randomUUID(), new CompoundTag());
        assertFalse(cir.consumePersistenceDirty());
        cir.action(null, "focus", 1); // No selectable list on the main screen.
        assertFalse(cir.consumePersistenceDirty());
        cir.action(null, "settings", 0);
        assertTrue(cir.consumePersistenceDirty());
        cir.action(null, "focus", 1);
        assertTrue(cir.consumePersistenceDirty());
        assertFalse(cir.consumePersistenceDirty());
    }

    private LkjRuntime longRoute(UUID sigA) throws Exception {
        UUID s1 = UUID.randomUUID(), s2 = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        var limits = new ArrayList<LkjData.SpeedLimit>();
        var grades = new ArrayList<LkjData.Grade>();
        for (int i = 0; i < 200; i++) {
            double from = i * 10.0;
            double to = (i + 1) * 10.0;
            limits.add(new LkjData.SpeedLimit(from, to, 120 - (i % 3) * 10));
            grades.add(new LkjData.Grade(from, to, (i % 2 == 0) ? 10 : -10));
        }
        var route =
                new LkjData.Route(
                        routeId,
                        1,
                        "long",
                        2000,
                        LkjData.Direction.FORWARD,
                        s1,
                        s2,
                        List.of(new LkjData.Mileage(0, 2000, 1, 1)),
                        grades,
                        limits,
                        List.of(
                                new LkjData.Signal(
                                        sigA,
                                        "S1",
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        150,
                                        null)),
                        List.of(
                                new LkjData.StationPoint(s1, 200, 200),
                                new LkjData.StationPoint(s2, 1800, 1800)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        var project =
                new LkjData.Project(
                        UUID.randomUUID(),
                        "long",
                        "out",
                        List.of(new LkjData.Station(s1, 1, "A"), new LkjData.Station(s2, 2, "B")),
                        List.of(route),
                        Set.of(routeId));
        var files = LkjDataCodec.compile(project);
        var loaded = LkjDataCodec.load(files);
        assertTrue(loaded.valid());

        var runtime = new LkjRuntime(loaded.data());
        runtime.configure(1, 1, 100);
        assertTrue(runtime.start(0, 0).accepted());
        assertEquals(200, runtime.position());
        return runtime;
    }

    @Test
    void routeEndSurvivesDenseRestrictionsAndOverrun() throws Exception {
        var sigA = UUID.randomUUID();
        var runtime = longRoute(sigA);
        // Mark sigA (at 150, already behind position 200) red -> must NOT emit 0 km/h target ahead!
        assertTrue(runtime.signal(sigA, true, true).accepted());
        var targets = runtime.targets();
        assertTrue(targets.size() > LkjCurve.MAX_TARGETS);
        assertTrue(targets.stream().noneMatch(t -> t.id().startsWith("red/")));
        assertTrue(
                targets.stream().anyMatch(t -> t.id().equals("route_end") && t.speedKph() == 0),
                "0 km/h route_end must survive behind 200 speed limits");
        assertTrue(Double.isFinite(runtime.occupiedLimit()));

        // Overshooting route_end must keep the 0 km/h route_end target active.
        for (int t = 1; t <= 200; t++) runtime.speed(t, 200.0);
        assertTrue(runtime.position() > 2000.0);
        assertTrue(
                runtime.targets().stream()
                        .anyMatch(t -> t.id().equals("route_end") && t.speedKph() == 0),
                "route_end target must remain emitted when overshot");

    }

    @Test
    void sameStationKeepsRedButChangingStationResetsIt() throws Exception {
        var sigA = UUID.randomUUID();
        var runtime = longRoute(sigA);
        assertTrue(runtime.signal(sigA, true, true).accepted());
        runtime.configure(1, 1, 100);
        assertTrue(runtime.redSignals().contains(sigA));
        assertTrue(runtime.configure(1, 2, 100).accepted());
        assertTrue(runtime.redSignals().isEmpty());
        runtime.configure(1, 1, 100);
        assertTrue(runtime.start(10, 0).accepted());
        assertTrue(runtime.targets().stream().noneMatch(t -> t.id().startsWith("red/")));

    }

    @Test
    void denseGradesKeepBoundedCurveAvailable() throws Exception {
        var runtime = longRoute(UUID.randomUUID());
        var targets = runtime.targets();
        // Direct ahead() throws over MAX_SEGMENTS, while aheadBounded() + LkjCurveState stay READY.
        var routeGrades = runtime.grades();
        assertThrows(
                IllegalArgumentException.class,
                () -> routeGrades.ahead(200, 1, 1800, TrainGradeModel.lattice()));
        var bounded = routeGrades.aheadBounded(200, 1, 1800, TrainGradeModel.lattice());
        assertTrue(bounded.segments().size() <= LkjGradeProfile.MAX_SEGMENTS);

        var curveState = new LkjCurveState();
        curveState.configure(
                LkjCurveTest.vehicle(1),
                new LkjCurve.Route(
                        200,
                        120,
                        targets,
                        LkjVehicleData.BrakeMode.SERVICE,
                        LkjCurveTest.CONTEXT,
                        1,
                        null),
                routeGrades,
                TrainGradeModel.lattice());
        assertEquals(LkjCurve.Status.READY, curveState.snapshot(true).status());
        assertNotNull(curveState.pointZero(true));
    }

    @Test
    void cardFileEnforcesEightMegabyteLimitOnWriteAndRead() throws Exception {
        var oversized = new WorkFiles();
        oversized.put("huge.bin", new byte[(int) LkjCardFile.MAX_CARD_BYTES + 1]);
        Path cardPath = tempDir.resolve("card.nbt");
        assertThrows(IOException.class, () -> LkjCardFile.write(cardPath, oversized));

        byte[] dummy = new byte[(int) LkjCardFile.MAX_CARD_BYTES + 16];
        Files.write(cardPath, dummy);
        assertThrows(IOException.class, () -> LkjCardFile.read(cardPath));
    }

    @Test
    void projectDeletesCleanJourneysAndConnectionsAndRecordIdentityHandlesDuplicates() {
        UUID s1 = UUID.randomUUID(), s2 = UUID.randomUUID();
        UUID r1 = UUID.randomUUID(), r2 = UUID.randomUUID();
        UUID sigPrev = UUID.randomUUID(), sigSw = UUID.randomUUID();
        UUID c1 = UUID.randomUUID(), c2 = UUID.randomUUID();
        var route1 =
                new LkjData.Route(
                        r1,
                        1,
                        "R1",
                        1000,
                        LkjData.Direction.FORWARD,
                        s1,
                        s2,
                        List.of(
                                new LkjData.Mileage(0, 500, 1, 1),
                                new LkjData.Mileage(0, 500, 1, 1)),
                        List.of(),
                        List.of(
                                new LkjData.SpeedLimit(0, 500, 80),
                                new LkjData.SpeedLimit(0, 500, 80),
                                new LkjData.SpeedLimit(500, 1000, 100)),
                        List.of(
                                new LkjData.Signal(
                                        sigPrev,
                                        "P",
                                        LkjData.SignalKind.BLOCK,
                                        LkjData.Direction.FORWARD,
                                        100,
                                        null),
                                new LkjData.Signal(
                                        sigSw,
                                        "E",
                                        LkjData.SignalKind.EXIT,
                                        LkjData.Direction.FORWARD,
                                        500,
                                        s1)),
                        List.of(new LkjData.StationPoint(s1, 300, 500, sigSw)),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(
                                new LkjData.Connection(
                                        UUID.randomUUID(),
                                        sigPrev,
                                        sigSw,
                                        LkjData.ChoiceKind.BRANCH,
                                        c1,
                                        List.of(
                                                new LkjData.Choice(
                                                        c1,
                                                        1,
                                                        "toR2",
                                                        r2,
                                                        0,
                                                        LkjData.Direction.FORWARD),
                                                new LkjData.Choice(
                                                        c2,
                                                        2,
                                                        "self",
                                                        r1,
                                                        500,
                                                        LkjData.Direction.FORWARD)))));
        var route2 =
                new LkjData.Route(
                        r2,
                        2,
                        "R2",
                        500,
                        LkjData.Direction.FORWARD,
                        s2,
                        s1,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new LkjData.StationPoint(UUID.randomUUID(), 100, 100)), // dangling station
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of());
        var project =
                new LkjData.Project(
                        UUID.randomUUID(),
                        "P",
                        "out",
                        List.of(new LkjData.Station(s1, 1, "A"), new LkjData.Station(s2, 2, "B")),
                        List.of(route1, route2),
                        List.of(
                                new LkjData.Journey(UUID.randomUUID(), 1, "J1", r1, null),
                                new LkjData.Journey(UUID.randomUUID(), 2, "J2", null, r2)));

        // Dangling station in route2 does not crash rows().
        assertDoesNotThrow(() -> LkjProjectEdits.rows(project, r2));

        // Duplicate limits on route1 resolve unambiguously.
        var r1Rows = LkjProjectEdits.rows(project, r1);
        var dupLimits = r1Rows.stream().filter(r -> r.kind() == LkjProjectEdits.Kind.LIMIT).toList();
        var id0 = LkjRecordIdentity.of(project, r1, dupLimits.get(0));
        var id1 = LkjRecordIdentity.of(project, r1, dupLimits.get(1));
        assertNotEquals(id0, id1);
        assertEquals(0, LkjRecordIdentity.resolve(project, r1, LkjProjectEdits.Kind.LIMIT, id0));
        assertEquals(1, LkjRecordIdentity.resolve(project, r1, LkjProjectEdits.Kind.LIMIT, id1));

        // Deleting route2 removes ghost Journey J2 and updates connection defaultChoiceId in route1.
        var afterDelete = LkjProjectEdits.delete(project, r1, LkjProjectEdits.Kind.ROUTE, 1);
        assertEquals(1, afterDelete.journeys().size());
        var conn = afterDelete.route(r1).orElseThrow().connections().getFirst();
        assertEquals(c2, conn.defaultChoiceId());
        assertEquals(1, conn.choices().size());
    }

    @Test
    void maintenanceResetsInactiveStateWhenObserversClose() {
        var maintenance = new LkjMaintenance();
        maintenance.observersClosed();
        assertFalse(maintenance.view().active());
        assertFalse(maintenance.view().reloadPending());
        assertEquals("未绑定卡片", maintenance.view().card());
    }

    @Test
    void workspaceTextLimitAndBranchUpdateTargetInvariantsAreEnforced() {
        String maxValid = "a".repeat(LkjWorkspace.MAX_TEXT_LENGTH);
        String overLimit = "a".repeat(LkjWorkspace.MAX_TEXT_LENGTH + 1);

        var sent = new ArrayList<LkjWorkspace.Request>();
        var client = new LkjWorkspaceClient(sent::add);
        client.accept(
                new LkjWorkspace.Snapshot(
                        0,
                        1,
                        false,
                        null,
                        false,
                        LkjData.Project.empty("P"),
                        "p.lkj",
                        "out",
                        List.of(),
                        List.of(),
                        net.minecraft.network.chat.Component.empty(),
                        0,
                        0,
                        "",
                        false,
                        0,
                        List.of()));

        assertThrows(
                IllegalArgumentException.class,
                () -> client.action(LkjWorkspace.Operation.NEW, null, overLimit, "p.lkj"));
        assertTrue(sent.isEmpty());
        // Rejected requests never leave the client. Only the server advances the device number.
        long create = client.action(LkjWorkspace.Operation.NEW, null, maxValid, "p.lkj");
        assertEquals(create, sent.getFirst().requestId());
        assertEquals(0, client.view.sequence());
        assertEquals(1, sent.size());

        var target = new LkjWorkspaceClient.Target(null, LkjProjectEdits.Kind.STATION, "id", 1L);
        assertThrows(
                IllegalArgumentException.class,
                () -> client.change(LkjWorkspace.Operation.EDIT, target, Map.of("name", overLimit)));
        long edit = client.change(LkjWorkspace.Operation.EDIT, target, Map.of("name", maxValid));
        assertEquals(2, sent.size());
        assertEquals(edit, sent.getLast().requestId());
        assertNotEquals(create, edit);

        UUID trackA = UUID.randomUUID();
        UUID trackB = UUID.randomUUID();
        UUID choiceId = UUID.randomUUID();
        var draft = new LkjBranchEdits.Draft("1", "1", "DOWN", null);
        assertDoesNotThrow(
                () ->
                        new LkjWorkspace.BranchChange(
                                LkjWorkspace.BranchAction.APPLY, List.of(trackA, trackB), null, draft));
        assertDoesNotThrow(
                () ->
                        new LkjWorkspace.BranchChange(
                                LkjWorkspace.BranchAction.UPDATE, List.of(trackA), choiceId, draft));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new LkjWorkspace.BranchChange(
                                LkjWorkspace.BranchAction.UPDATE,
                                List.of(trackA, trackB),
                                choiceId,
                                draft));
    }
}
