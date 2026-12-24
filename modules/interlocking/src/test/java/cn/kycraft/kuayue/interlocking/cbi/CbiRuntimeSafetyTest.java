package cn.kycraft.kuayue.interlocking.cbi;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiConditionHooks.HookSlot;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.*;
import cn.kycraft.kuayue.interlocking.cbi.CbiRuntimeEngine.PointDrive;
import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.*;
import cn.kycraft.kuayue.interlocking.design.StationDesign;
import cn.kycraft.kuayue.interlocking.design.StationTelemetry.PointPosition;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.SignalKind;

import org.junit.jupiter.api.Test;

import java.util.*;

class CbiRuntimeSafetyTest {
    private static final String AREA = "safety";

    private static RouteEntry route(String id, String start, String end, List<String> sections,
                                    Map<String, Boolean> points, String aspect, String gate,
                                    String direction) {
        return new RouteEntry(id, AREA, id, true,
                new SignalPort(AREA, start, Role.LA), new SignalPort(AREA, end, Role.LA), end,
                List.of(), sections, points, Map.of(), Map.of(), Set.of(), List.of(), aspect,
                gate, aspect, direction);
    }

    private static CbiInterlockingTable table() {
        var t = CbiInterlockingTable.empty(List.of(), Set.of(AREA));
        for (String sig : List.of("A", "B", "C", "G")) {
            t.addSignal(new SignalEntry(AREA, sig, sig, SignalKind.EXIT,
                    List.of("H", "L", "U1", "U2", "B"), false, null, ""));
        }
        for (String sec : List.of("S1", "S2", "S3", "SIDE")) {
            t.addSection(new SectionEntry(AREA, sec, sec, List.of(sec)));
        }
        t.addPoint(new PointEntry(AREA, "P", "P", Set.of("P"), false, Set.of("S1")));
        t.addZone(new ZoneEntry(AREA, Set.of("P"), "咽喉"));
        return t;
    }

    private static CbiRuntimeEngine engine(CbiInterlockingTable table, CbiConditionHooks hooks) {
        var e = new CbiRuntimeEngine(CbiPlan.compile("安全契约", "minecraft:overworld",
                Set.of(AREA), table, hooks));
        e.setAllSectionsClear();
        e.setAllPointsNormal();
        e.setAllSignalsRedProved();
        return e;
    }

    private static void open(CbiRuntimeEngine e, String id) {
        assertTrue(e.requestRoute(id).accepted());
        e.tick();
        e.applyIdealFieldEcho();
        e.tick();
    }

    @Test
    void departureRequiresTheConfiguredBlockAuthority() {
        for (var equipment : List.of(StationDesign.BlockEquipment.D64,
                StationDesign.BlockEquipment.F64, StationDesign.BlockEquipment.UNKNOWN)) {
            var t = table();
            var profile = new StationDesign.Profile(StationDesign.LineLayout.DOUBLE,
                    StationDesign.Use.OUT, equipment, StationDesign.Detection.NONE,
                    StationDesign.BlockMode.SEMI_AUTOMATIC, false, false);
            t.addBlockGate(new BlockGateEntry(AREA, "G", "G", UUID.randomUUID(), profile,
                    List.of(), "S2"));
            t.addRoute(route("DEP", "A", "G", List.of("S1"), Map.of(), "L", "G", "上行"));
            var e = engine(t, CbiConditionHooks.EMPTY);
            open(e, "DEP");
            assertFalse(e.isSignalCommandedOpen("A"), equipment.toString());
            assertTrue(e.isSectionLocked("S1"), equipment.toString());
            assertTrue(e.trackCodes("S1").isEmpty());
        }
        var t = table();
        var profile = new StationDesign.Profile(StationDesign.LineLayout.DOUBLE,
                StationDesign.Use.OUT, StationDesign.BlockEquipment.AUTO_FOUR,
                StationDesign.Detection.TRACK_CIRCUIT, StationDesign.BlockMode.AUTOMATIC,
                false, false);
        t.addBlockGate(new BlockGateEntry(AREA, "G", "G", UUID.randomUUID(), profile,
                List.of(), "S2"));
        t.addRoute(route("DEP", "A", "G", List.of("S1"), Map.of(), "L", "G", "上行"));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "DEP");
        assertTrue(e.isSignalCommandedOpen("A"));
        e.applyIdealFieldEcho();
        e.tick();
        assertEquals(Map.of("上行", "L"), e.trackCodes("S1"));

        var prohibited = table();
        var incomingOnly = new StationDesign.Profile(StationDesign.LineLayout.DOUBLE,
                StationDesign.Use.IN, StationDesign.BlockEquipment.AUTO_FOUR,
                StationDesign.Detection.TRACK_CIRCUIT, StationDesign.BlockMode.AUTOMATIC,
                false, false);
        prohibited.addBlockGate(new BlockGateEntry(AREA, "G", "G", UUID.randomUUID(),
                incomingOnly, List.of(), "S2"));
        prohibited.addRoute(route("DEP", "A", "G", List.of("S1"), Map.of(),
                "L", "G", "上行"));
        var denied = assertThrows(IllegalArgumentException.class,
                () -> engine(prohibited, CbiConditionHooks.EMPTY));
        assertTrue(denied.getMessage().contains("未允许反方向"));
        t.updateRoute(route("DEP", "A", "G", List.of("S1"), Map.of(), "L", "", "上行"));
        assertTrue(t.validate().stream().anyMatch(error -> error.contains("实际发车站口")));

        var d64 = table();
        var d64Profile = new StationDesign.Profile(StationDesign.LineLayout.SINGLE,
                StationDesign.Use.BOTH, StationDesign.BlockEquipment.D64,
                StationDesign.Detection.NONE, StationDesign.BlockMode.SEMI_AUTOMATIC,
                false, false);
        d64.addBlockGate(new BlockGateEntry(AREA, "G", "G", UUID.randomUUID(),
                d64Profile, List.of(), "S2"));
        d64.addRoute(route("DEP", "A", "G", List.of("S1"), Map.of(),
                "L", "G", "上行"));
        var permitted = engine(d64, CbiConditionHooks.EMPTY);
        var gate = permitted.blockGate("G").orElseThrow();
        gate.ktxz = ON;
        gate.fsbjFb = ON;
        open(permitted, "DEP");
        assertTrue(permitted.isSignalCommandedOpen("A"));
        permitted.setOnline(false);
        permitted.tick();
        permitted.setOnline(true);
        permitted.setAllSectionsClear();
        permitted.setAllPointsNormal();
        permitted.setAllSignalsRedProved();
        permitted.tick();
        assertFalse(permitted.isSignalCommandedOpen("A"));
        assertEquals(UNKNOWN, gate.ktxz);
    }

    @Test
    void aBlockButtonPulseNeverResumesAcrossAFieldLossOrReload() {
        var table = table();
        var profile = new StationDesign.Profile(StationDesign.LineLayout.SINGLE,
                StationDesign.Use.BOTH, StationDesign.BlockEquipment.D64,
                StationDesign.Detection.NONE, StationDesign.BlockMode.SEMI_AUTOMATIC,
                false, false);
        table.addBlockGate(new BlockGateEntry(AREA, "G", "G", UUID.randomUUID(),
                profile, List.of(), "S2"));
        var active = engine(table, CbiConditionHooks.EMPTY);
        for (var role : List.of(Role.BSA, Role.FUA, Role.SGA))
            assertTrue(active.triggerBlockButton("G", role, true).accepted());
        assertEquals(ON, active.blockGate("G").orElseThrow().sgaDrive());
        var reloaded = new CbiRuntimeEngine(active.plan());
        reloaded.load(active.save());
        active.clearFieldInputs();
        for (var e : List.of(active, reloaded)) {
            var gate = e.blockGate("G").orElseThrow();
            assertEquals(OFF, gate.bsaDrive());
            assertEquals(OFF, gate.fuaDrive());
            assertEquals(OFF, gate.sgaDrive());
        }
    }

    @Test
    void aPointWithoutAnyTrackDetectionCannotBeMoved() {
        var t = CbiInterlockingTable.empty(List.of(), Set.of(AREA));
        t.addPoint(new PointEntry(AREA, "P", "P", Set.of("P"), false));
        var e = engine(t, CbiConditionHooks.EMPTY);
        var point = new PointPort(AREA, "P", Role.CA);
        assertFalse(e.pressPort(UUID.randomUUID(), point, 1, false).accepted());
        assertEquals(PointDrive.HOLD, e.pointCommand("P"));
    }

    @Test
    void occupiedOrUnknownPointSectionStopsManualAndRouteDrive() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S2"), Map.of("P", false), "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        var port = new PointPort(AREA, "P", Role.CA);
        e.setSectionOccupied("S1", true);
        assertFalse(e.pressPort(UUID.randomUUID(), port, 0, false).accepted());
        open(e, "R");
        assertTrue(e.activeRoute("R").isEmpty());
        e.setSectionOccupied("S1", UNKNOWN);
        assertFalse(e.pressPort(UUID.randomUUID(), port, 1, false).accepted());
        e.setSectionOccupied("S1", false);
        assertTrue(e.requestRoute("R").accepted());
        e.tick();
        assertEquals(PointDrive.REVERSE, e.pointCommand("P"));
        e.setSectionOccupied("S1", true);
        e.tick();
        assertEquals(PointDrive.HOLD, e.pointCommand("P"));
        e.setSectionOccupied("S1", UNKNOWN);
        e.tick();
        assertEquals(PointDrive.HOLD, e.pointCommand("P"));
    }

    @Test
    void aManualDoubleSwitchMoveIsCancelledIfEitherSectionIsLost() {
        var t = table();
        t.addPoint(new PointEntry(AREA, "P", "P", Set.of("P", "Q"), false, Set.of("S1")));
        t.addPoint(new PointEntry(AREA, "Q", "Q", Set.of("P", "Q"), false, Set.of("S2")));
        var e = engine(t, CbiConditionHooks.EMPTY);
        var prefix = new ZonePort(AREA, Set.of("P"), Role.ZFA);
        var point = new PointPort(AREA, "P", Role.CA);
        assertTrue(e.pressComboPorts(UUID.randomUUID(), prefix, point, 1, false).accepted());
        e.tick();
        assertEquals(PointDrive.REVERSE, e.pointCommand("P"));
        assertEquals(PointDrive.REVERSE, e.pointCommand("Q"));
        e.setSectionOccupied("S2", UNKNOWN);
        e.tick();
        assertEquals(PointDrive.HOLD, e.pointCommand("P"));
        assertEquals(PointDrive.HOLD, e.pointCommand("Q"));
        e.setSectionOccupied("S2", false);
        e.tick();
        assertEquals(PointDrive.HOLD, e.pointCommand("P"));
        assertEquals(PointDrive.HOLD, e.pointCommand("Q"));
    }

    @Test
    void doublePointMembersMustBothBeProvedAndCannotTakeOpposingRoutes() {
        var t = table();
        t.addPoint(new PointEntry(AREA, "P", "P", Set.of("P", "Q"), false,
                Set.of("S1")));
        t.addPoint(new PointEntry(AREA, "Q", "Q", Set.of("P", "Q"), false,
                Set.of("S1")));
        t.addRoute(route("R", "A", "B", List.of("S1"), Map.of("P", false, "Q", false),
                "U", "", ""));
        t.addRoute(route("OPPOSING", "C", "G", List.of("SIDE"),
                Map.of("P", true, "Q", true),
                "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        e.requestRoute("R");
        e.tick();
        assertEquals(PointDrive.REVERSE, e.pointCommand("P"));
        assertEquals(PointDrive.REVERSE, e.pointCommand("Q"));
        e.setPointFeedback("P", PointPosition.REVERSE, ON);
        e.setPointFeedback("Q", PointPosition.UNKNOWN, UNKNOWN);
        e.tick();
        assertFalse(e.isSignalCommandedOpen("A"));
        assertTrue(e.isPointSectionLocked("Q"));
        e.requestRoute("OPPOSING");
        e.tick();
        assertTrue(e.activeRoute("OPPOSING").isEmpty());
        e.setPointFeedback("Q", PointPosition.REVERSE, ON);
        e.tick();
        e.tick();
        assertTrue(e.isSignalCommandedOpen("A"));
    }

    @Test
    void guidingTotalLockRejectsActiveRouteAndCannotReopenLoadedConflict() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1"), Map.of("P", false), "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        e.requestRoute("R");
        e.tick();
        assertEquals(PointDrive.REVERSE, e.pointCommand("P"));
        var yzsa = new ZonePort(AREA, Set.of("P"), Role.YZSA);
        assertFalse(e.setLatchPort(UUID.randomUUID(), yzsa, true).accepted());
        assertEquals(PointDrive.REVERSE, e.pointCommand("P"));
        // A latched state restored from older saves must still inhibit the motor and aspect.
        var saved = e.save();
        var latches = saved.getCompound("Latched");
        latches.putBoolean(yzsa.encode(), true);
        e.load(saved);
        e.tick();
        assertEquals(PointDrive.HOLD, e.pointCommand("P"));
        e.setPointFeedback("P", PointPosition.REVERSE, ON);
        e.tick();
        assertFalse(e.isSignalCommandedOpen("A"));

        var straight = table();
        straight.addRoute(route("STRAIGHT", "A", "B", List.of("S1"), Map.of(),
                "U", "", ""));
        var clear = engine(straight, CbiConditionHooks.EMPTY);
        assertTrue(clear.setLatchPort(UUID.randomUUID(), yzsa, true).accepted());
        clear.requestRoute("STRAIGHT");
        clear.tick();
        assertTrue(clear.activeRoute("STRAIGHT").isEmpty());
        assertTrue(clear.setLatchPort(UUID.randomUUID(), yzsa, false).accepted());
        open(clear, "STRAIGHT");
        assertFalse(clear.setLatchPort(UUID.randomUUID(), yzsa, true).accepted());
    }

    @Test
    void discontinuousOrUnknownSamplesDoNotReleaseRoute() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1", "S2"), Map.of(), "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "R");
        e.setSectionOccupied("S1", true); e.tick();
        e.applyIdealFieldEcho();
        e.setSectionOccupied("S1", false); e.tick();
        for (int i = 0; i < 100; i++) e.tick();
        e.setSectionOccupied("S1", UNKNOWN); e.tick();
        e.setSectionOccupied("S1", false); e.tick();
        e.setSectionOccupied("S2", true); e.tick();
        e.setSectionOccupied("S2", false); e.tick();
        assertTrue(e.isSectionLocked("S1"));
        assertTrue(e.activeRoute("R").isPresent());

        var continuous = engine(t, CbiConditionHooks.EMPTY);
        open(continuous, "R");
        continuous.setSectionOccupied("S1", true); continuous.tick();
        continuous.applyIdealFieldEcho();
        continuous.setSectionOccupied("S2", true); continuous.tick();
        continuous.setSectionOccupied("S1", false); continuous.tick();
        assertFalse(continuous.isSectionLocked("S1"));
        continuous.setSectionOccupied("S2", false); continuous.tick();
        assertTrue(continuous.activeRoute("R").isEmpty());
    }

    @Test
    void laterSectionOccupiedFirstCannotCreatePassageProofAfterReload() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1", "S2", "S3"),
                Map.of(), "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "R");
        e.setSectionOccupied("S2", true);
        e.tick();
        e.setSectionOccupied("S1", true);
        e.tick();
        e.applyIdealFieldEcho();
        e.setSectionOccupied("S1", false);
        e.tick();
        e.setSectionOccupied("S2", false);
        e.tick();
        assertTrue(e.isSectionLocked("S1"));
        assertTrue(e.activeRoute("R").orElseThrow().passageInvalid);

        var restored = engine(t, CbiConditionHooks.EMPTY);
        restored.load(e.save());
        restored.setAllSectionsClear();
        restored.tick();
        assertTrue(restored.activeRoute("R").orElseThrow().passageInvalid);
        assertTrue(restored.isSectionLocked("S1"));

        var middleSkipped = engine(t, CbiConditionHooks.EMPTY);
        open(middleSkipped, "R");
        middleSkipped.setSectionOccupied("S1", true);
        middleSkipped.tick();
        middleSkipped.applyIdealFieldEcho();
        middleSkipped.setSectionOccupied("S3", true);
        middleSkipped.tick();
        assertTrue(middleSkipped.activeRoute("R").orElseThrow().passageInvalid);
        assertTrue(middleSkipped.isSectionLocked("S1"));
    }

    @Test
    void approachAppearingBeforeRedProofStartsUninterruptibleDelay() {
        var t = table();
        var r = new RouteEntry("R", AREA, "R", true,
                new SignalPort(AREA, "A", Role.LA), new SignalPort(AREA, "B", Role.LA),
                "B", List.of(), List.of("S1"), Map.of(), Map.of(), Map.of(),
                Set.of(), List.of("SIDE"), "U", "", "U");
        t.addRoute(r);
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "R");
        e.setSectionOccupied("SIDE", true);
        assertFalse(e.cancelRoute("R", false).accepted());
        e.setSectionOccupied("SIDE", false);
        assertTrue(e.cancelRoute("R", false).accepted());
        e.setSectionOccupied("SIDE", true);
        e.tick();
        var held = e.activeRoute("R").orElseThrow();
        assertTrue(held.approachLocked);
        assertEquals(CbiRuntimeEngine.TRAIN_APPROACH_RELEASE_TICKS,
                held.releaseTimerTicks);
        e.setSignalRedProved("A");
        e.tick();
        assertTrue(e.activeRoute("R").isPresent());
        assertTrue(e.activeRoute("R").orElseThrow().releaseTimerTicks > 0);
    }

    @Test
    void partialReleaseAllowsOnlyFreedResourcesAndPreservesEnemyExclusion() {
        var t = table();
        t.addRoute(route("ARR", "A", "B", List.of("S1", "S2"), Map.of("P", true), "U", "", ""));
        t.addRoute(route("NEW", "C", "G", List.of("S1", "SIDE"), Map.of("P", false), "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "ARR");
        e.setSectionOccupied("S1", true); e.tick();
        e.applyIdealFieldEcho();
        e.setSectionOccupied("S2", true); e.tick();
        e.setSectionOccupied("S1", false); e.tick();
        assertFalse(e.isSectionLocked("S1"));
        assertFalse(e.isPointSectionLocked("P"));
        var restored = engine(t, CbiConditionHooks.EMPTY);
        restored.load(e.save());
        restored.setSectionOccupied("S2", true);
        restored.requestRoute("NEW");
        restored.tick();
        assertTrue(restored.activeRoute("NEW").isPresent(), restored.lastReason());
        e.requestRoute("NEW"); e.tick();
        assertTrue(e.activeRoute("NEW").isPresent(), e.lastReason());
        assertTrue(e.activeRoute("ARR").isPresent());
    }

    @Test
    void deviceOverrideCannotIncreaseRouteAspectOrCabCode() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1"), Map.of(), "UU", "", "上行"));
        var graph = new LogicGraph();
        var yes = graph.add(LogicGraph.Op.TRUE, "", "", 0, 0);
        graph.add(LogicGraph.Op.LAMP, "A", "output", 160, 0).rule("", "L", yes.id);
        var hooks = CbiConditionHooks.EMPTY.withDeviceHook("A", HookSlot.ASPECT_OVERRIDE, graph);
        var e = engine(t, hooks);
        open(e, "R");
        assertEquals("H", e.signalAspectCommand("A"));
        assertFalse(e.isSignalCommandedOpen("A"));
        assertEquals("", e.trackCode("S1"));
        assertTrue(e.trackCodes("S1").isEmpty());

        var limited = new RouteEntry("LIMIT", AREA, "LIMIT", true,
                new SignalPort(AREA, "A", Role.LA), new SignalPort(AREA, "B", Role.LA),
                "B", List.of(), List.of("S1"), Map.of(), Map.of(), Map.of(),
                Set.of(), List.of(), "L", "", "UU", "上行");
        assertEquals("UU", CbiRuntimeEngine.deriveTrackCode(limited, "U"));
        assertEquals("", CbiRuntimeEngine.deriveTrackCode(limited, "H"));

        var wrongCode = table();
        wrongCode.addRoute(new RouteEntry("BAD_CODE", AREA, "BAD_CODE", true,
                new SignalPort(AREA, "A", Role.LA), new SignalPort(AREA, "B", Role.LA),
                "B", List.of(), List.of("S1"), Map.of(), Map.of(), Map.of(),
                Set.of(), List.of(), "UU", "", "L", "上行"));
        var codeEngine = engine(wrongCode, CbiConditionHooks.EMPTY);
        open(codeEngine, "BAD_CODE");
        assertTrue(codeEngine.isSignalCommandedOpen("A"));
        assertEquals("", codeEngine.trackCode("S1"));
    }
}
