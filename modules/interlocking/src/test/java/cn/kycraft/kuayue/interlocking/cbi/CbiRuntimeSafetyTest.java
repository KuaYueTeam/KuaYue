package cn.kycraft.kuayue.interlocking.cbi;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.cbi.CbiConditionHooks.HookSlot;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable.*;
import cn.kycraft.kuayue.interlocking.cbi.CbiRuntimeEngine.PointDrive;
import cn.kycraft.kuayue.interlocking.design.ChannelKey.Port;
import cn.kycraft.kuayue.interlocking.design.LogicGraph;
import cn.kycraft.kuayue.interlocking.design.StandardPorts.*;
import cn.kycraft.kuayue.interlocking.design.StationClearance;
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
    void everyOrderedPairOfRoutesRespectsTheFixtureConflictTable() {
        var t = table();
        // R1 and R2 have independent tracks, but their meet is prohibited by the authored table.
        // R3 shares R1's track and R2's destination. R4 shares R1's start and R2's track.
        // R5 can run in parallel with R1 and R2. Exercise both orders, including same-tick selection.
        t.addRoute(new RouteEntry("R1", AREA, "R1", true, new SignalPort(AREA, "A", Role.LA),
                new SignalPort(AREA, "B", Role.LA), "B", List.of(), List.of("S1"), Map.of(),
                Map.of(), Map.of(), Set.of("R2"), List.of(), "U", "", "U", ""));
        t.addRoute(route("R2", "C", "G", List.of("S2"), Map.of(), "U", "", ""));
        t.addRoute(route("R3", "B", "G", List.of("S1"), Map.of(), "U", "", ""));
        t.addRoute(route("R4", "A", "C", List.of("S2"), Map.of(), "U", "", ""));
        t.addRoute(route("R5", "G", "A", List.of("S3"), Map.of(), "U", "", ""));
        var enemies = Set.of("12", "13", "14", "23", "24");
        for (int a = 1; a <= 5; a++) for (int b = 1; b <= 5; b++) {
            if (a == b) continue;
            for (int delay : List.of(0, 3)) {
                String first = "R" + a, second = "R" + b;
                String scenario = first + " then " + second + " delay " + delay;
                boolean conflict = enemies.contains("" + Math.min(a,b) + Math.max(a,b));
                var e = engine(t, CbiConditionHooks.EMPTY);
                assertTrue(e.requestRoute(first).accepted(), scenario);
                for (int tick = 0; tick < delay; tick++) {
                    e.tick();
                    e.applyIdealFieldEcho();
                }
                e.requestRoute(second);
                for (int tick = 0; tick < 6; tick++) {
                    e.tick();
                    e.applyIdealFieldEcho();
                    if (conflict) assertFalse(e.activeRoute(first).isPresent()
                            && e.activeRoute(second).isPresent(), scenario);
                }
                // Simultaneous requests are processed in route-ID order. A previously
                // established route keeps its locks regardless of its number.
                boolean firstWins = delay != 0 || a < b;
                assertEquals(!conflict || firstWins, e.activeRoute(first).isPresent(), scenario);
                assertEquals(!conflict || !firstWins, e.activeRoute(second).isPresent(), scenario);
            }
        }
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
        assertFalse(e.isSignalCommandedOpen("A"));
        assertTrue(e.isSectionLocked("S1"));
        var line = e.blockGate("G").orElseThrow().line;
        line.put(Port.LQ1, OFF);
        e.tick();
        assertEquals("U", e.signalAspectCommand("A"));
        line.put(Port.CLEAR2, ON);
        e.tick();
        assertEquals("LU", e.signalAspectCommand("A"));
        line.put(Port.CLEAR3, ON);
        e.tick();
        assertEquals("L", e.signalAspectCommand("A"));
        e.applyIdealFieldEcho();
        e.tick();
        assertEquals(Map.of("上行", "L"), e.trackCodes("S1"));
        line.put(Port.CLEAR2, UNKNOWN);
        e.tick();
        assertEquals("U", e.signalAspectCommand("A"));
        assertTrue(e.trackCodes("S1").isEmpty());
        e.applyIdealFieldEcho();
        e.tick();
        assertEquals(Map.of("上行", "U"), e.trackCodes("S1"));
        line.put(Port.LQ1, UNKNOWN);
        e.tick();
        assertFalse(e.isSignalCommandedOpen("A"));
        assertTrue(e.trackCodes("S1").isEmpty());
        assertTrue(e.isSectionLocked("S1"));
        line.put(Port.LQ1, OFF);
        e.tick();
        assertFalse(e.isSignalCommandedOpen("A"));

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
        gate.ktj = gate.permit = ON;
        gate.xzj = OFF;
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
        assertFalse(e.isSignalCommandedOpen("A"));
        e.setPointFeedback("P", PointPosition.REVERSE, ON, ON);
        e.tick();
        assertFalse(e.isSignalCommandedOpen("A"));
        e.setPointFeedback("Q", PointPosition.REVERSE, ON, ON);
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
    void missingFinalSectionIsAbnormalAndBreaksPassageEvenIfItReturnsClear() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1", "S2"), Map.of(), "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "R");
        e.setSectionOccupied("S1", true);
        e.tick();
        e.applyIdealFieldEcho();
        e.setSectionOccupied("S2", true);
        e.tick();
        e.setSectionOccupied("S1", false);
        e.tick();
        for (int i = 1; i < CbiRuntimeEngine.SECTION_CLEAR_TICKS; i++) {
            assertTrue(e.isSectionLocked("S1"));
            e.tick();
        }
        assertFalse(e.isSectionLocked("S1"));
        assertTrue(e.isSectionLocked("S2"));
        e.setSectionOccupied("S2", UNKNOWN);
        e.tick();
        assertEquals(ON, e.sectionOccupiedValue("S2"));
        e.setSectionOccupied("S2", false);
        e.tick();
        assertTrue(e.isSectionLocked("S2"));
        e.setSectionOccupied("S2", true);
        e.tick();
        e.setSectionOccupied("S2", false);
        e.tick();
        assertFalse(e.isSectionLocked("S2"));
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
        for (int i = 1; i < CbiRuntimeEngine.SECTION_CLEAR_TICKS; i++) {
            assertTrue(continuous.isSectionLocked("S1"));
            continuous.tick();
        }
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
        assertFalse(e.isSignalCommandedOpen("A"));
        assertFalse(e.cancelRoute("R", false).accepted(), "A clear sample must not erase approach locking");
        assertTrue(e.cancelRoute("R", true).accepted());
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
        for (int i = 1; i < CbiRuntimeEngine.SECTION_CLEAR_TICKS; i++) {
            assertTrue(e.isSectionLocked("S1"));
            e.tick();
        }
        assertFalse(e.isSectionLocked("S1"));
        assertFalse(e.isPointSectionLocked("P"));
        var restored = engine(t, CbiConditionHooks.EMPTY);
        restored.load(e.save());
        restored.setSectionOccupied("S2", true);
        restored.requestRoute("NEW");
        restored.tick();
        assertTrue(restored.activeRoute("NEW").isEmpty(), "读档前的始端反馈不能办理新进路");
        restored.setSignalRedProved("C");
        restored.requestRoute("NEW");
        restored.tick();
        assertTrue(restored.activeRoute("NEW").isPresent(), restored.lastReason());
        e.requestRoute("NEW"); e.tick();
        assertTrue(e.activeRoute("NEW").isPresent(), e.lastReason());
        assertTrue(e.activeRoute("ARR").isPresent());
    }

    @Test
    void playerLampOrderDoesNotRewriteCabCodes() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1"), Map.of(), "UU", "", "上行"));
        var graph = new LogicGraph();
        var yes = graph.add(LogicGraph.Op.TRUE, "", "", 0, 0);
        graph.add(LogicGraph.Op.LAMP, "A", "output", 160, 0).rule("", "L", yes.id);
        var hooks = CbiConditionHooks.EMPTY.withDeviceHook("A", HookSlot.ASPECT_OVERRIDE, graph);
        var e = engine(t, hooks);
        open(e, "R");
        assertEquals("L", e.signalAspectCommand("A"));
        assertTrue(e.isSignalCommandedOpen("A"));
        assertEquals(Map.of("上行", "UU"), e.trackCodes("S1"));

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
        assertEquals("L", codeEngine.trackCode("S1"));
    }

    private static CbiRuntimeEngine approached() {
        var t = table();
        t.addRoute(new RouteEntry("R", AREA, "R", true,
                new SignalPort(AREA, "A", Role.LA), new SignalPort(AREA, "B", Role.LA), "B",
                List.of(), List.of("S1", "S2"), Map.of(), Map.of(), Map.of(), Set.of(),
                List.of("SIDE"), "U", "", "U"));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "R");
        e.applyIdealFieldEcho();
        e.setSectionOccupied("SIDE", true);
        e.tick();
        assertTrue(e.activeRoute("R").orElseThrow().approachLocked);
        return e;
    }

    @Test
    void approachSurvivesOneClearSampleAndFaultClosureEvenWithoutManualRelease() {
        var e = approached();
        e.setSectionOccupied("SIDE", false);
        e.tick();
        e.setSectionAbnormal("S1");
        e.tick();
        e.applyIdealFieldEcho();
        e.setSectionOccupied("S1", false);
        for (int i = 1; i < CbiRuntimeEngine.TRAIN_APPROACH_RELEASE_TICKS; i++) e.tick();
        assertFalse(e.triggerSectionFaultRelease("S1", true).accepted());
        e.tick();
        assertTrue(e.triggerSectionFaultRelease("S1", true).accepted());
        assertTrue(e.isSectionLocked("S2"));
    }

    @Test
    void humanReleaseRequiresContinuousClearanceAndFaultReleaseCannotBypassIt() {
        var e = approached();
        assertTrue(e.cancelRoute("R", true).accepted());
        e.applyIdealFieldEcho();
        e.tick();
        assertEquals(3599, e.activeRoute("R").orElseThrow().releaseTimerTicks);
        assertFalse(e.triggerSectionFaultRelease("S1", true).accepted());
        e.setSectionOccupied("S2", true);
        for (int i = 0; i < 90; i++) e.tick();
        e.setSectionOccupied("S2", false);
        for (int i = 0; i < 3599; i++) e.tick();
        assertTrue(e.isSectionLocked("S1"));
        assertFalse(e.triggerSectionFaultRelease("S1", true).accepted());
        e.tick();
        assertFalse(e.isSectionLocked("S1"));
    }

    @Test
    void sectionInFrontCannotBeReleasedEvenWithClosedProofAndNoTimer() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1", "S2"), Map.of(), "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "R");
        e.setSectionOccupied("S1", true);
        e.tick();
        e.applyIdealFieldEcho();
        for (int i = 0; i < 3700; i++) e.tick();
        assertFalse(e.triggerSectionFaultRelease("S2", true).accepted());
        assertTrue(e.isSectionLocked("S2"));
        e.setSectionOccupied("S1", false);
        e.tick();
        assertFalse(e.triggerSectionFaultRelease("S2", true).accepted());
        assertTrue(e.triggerSectionFaultRelease("S1", true).accepted());
        assertFalse(e.cancelRoute("R", true).accepted());
        assertTrue(e.triggerSectionFaultRelease("S2", true).accepted());
    }

    @Test
    void simultaneousSamplesAndSnapshotsCannotEstablishPassageOrder() {
        for (boolean reload : List.of(false, true)) {
            var e = approached();
            e.setSectionOccupied("S1", true);
            if (reload) e.tick();
            e.setSectionOccupied("S2", true);
            for (int i = 0; i < 8; i++) e.tick();
            if (reload) e.load(e.save());
            e.setAllSignalsRedProved();
            e.setSectionOccupied("S1", false);
            e.setSectionOccupied("S2", true);
            for (int i = 0; i < 100; i++) e.tick();
            assertTrue(e.isSectionLocked("S1"));
        }
    }

    @Test
    void commonRunningPointExcludesSamePositionButOptionalFollowerDoesNotHoldSignal() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1"), Map.of("P", true), "U", "", ""));
        t.addRoute(route("T", "C", "G", List.of("SIDE"), Map.of("P", true), "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "R");
        e.requestRoute("T");
        e.tick();
        assertTrue(e.activeRoute("T").isEmpty());
        t = table();
        t.addRoute(new RouteEntry("R", AREA, "R", true,
                new SignalPort(AREA, "A", Role.LA), new SignalPort(AREA, "B", Role.LA), "B",
                List.of(), List.of("SIDE"), Map.of(), Map.of(), Map.of("P", false), Set.of(),
                List.of(), "U", "", "U"));
        e = engine(t, CbiConditionHooks.EMPTY);
        e.requestRoute("R");
        e.tick();
        assertEquals(PointDrive.REVERSE, e.pointCommand("P"));
        assertTrue(e.isSignalCommandedOpen("A"));
        e.setSectionOccupied("S1", true);
        e.tick();
        assertEquals(PointDrive.HOLD, e.pointCommand("P"));
        assertTrue(e.isSignalCommandedOpen("A"));
        assertFalse(e.isPointSectionLocked("P"));
    }

    @Test
    void viaSequenceIsExactAndScopedToEachPanel() {
        var t = table();
        var start = new SignalPort(AREA, "A", Role.LA);
        var end = new SignalPort(AREA, "B", Role.LA);
        var via = new SectionPort(AREA, "S2", Role.BA);
        t.addRoute(new RouteEntry("ALT", AREA, "变通", true, start, end, "B",
                List.of(via.encode()), List.of("S2"), Map.of(), Map.of(), Map.of(), Set.of(),
                List.of(), "U", "", "U"));
        t.addRoute(route("BASIC", "A", "B", List.of("S1"), Map.of(), "U", "", ""));
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var e = engine(t, CbiConditionHooks.EMPTY);
        assertTrue(e.pressPort(a, start, 1, false).accepted());
        assertFalse(e.pressPort(b, via, 1, false).accepted());
        assertTrue(e.pressPort(a, via, 2, false).accepted());
        assertTrue(e.pressComboPorts(b, start, end, 2, false).accepted());
        e.tick();
        assertTrue(e.activeRoute("BASIC").isPresent());
        assertTrue(e.activeRoute("ALT").isEmpty());
        e = engine(t, CbiConditionHooks.EMPTY);
        assertTrue(e.pressPort(a, start, 1, false).accepted());
        assertTrue(e.pressPort(a, via, 2, false).accepted());
        assertTrue(e.pressPort(a, end, 3, false).accepted());
        e.tick();
        assertTrue(e.activeRoute("ALT").isPresent());
        assertTrue(e.activeRoute("BASIC").isEmpty());
    }

    private static RouteEntry guide(String id, String start, String end, String section) {
        return new RouteEntry(id, AREA, id, true, new SignalPort(AREA, start, Role.YA),
                new SignalPort(AREA, end, Role.LA), end, List.of(), List.of(section),
                Map.of(), Map.of("P", true), Map.of(), Set.of(), List.of(), "HB", "", "");
    }

    @Test
    void guideMayUseAFailedTrackButNeedsPointLockAndManualRelease() {
        var t = table();
        t.addRoute(guide("YA", "A", "B", "S1"));
        var e = engine(t, CbiConditionHooks.EMPTY);
        e.setSectionAbnormal("S1");
        e.requestRoute("YA");
        e.tick();
        assertFalse(e.isSignalCommandedOpen("A"));
        e.applyIdealFieldEcho();
        e.tick();
        assertEquals("HB", e.signalAspectCommand("A"));
        e.setSectionOccupied("S1", true);
        e.tick();
        assertFalse(e.isSignalCommandedOpen("A"));
        e.setSectionOccupied("S1", false);
        e.applyIdealFieldEcho();
        for (int i = 0; i < 100; i++) e.tick();
        assertTrue(e.isSectionLocked("S1"));
        assertFalse(e.triggerSectionFaultRelease("S1", true).accepted());
        assertTrue(e.cancelRoute("YA", true).accepted());
        e.tick();
        assertFalse(e.isSectionLocked("S1"));
    }

    @Test
    void totalLockAllowsConfirmedParallelGuidesButNeverAProvenEnemy() {
        var total = new ZonePort(AREA, Set.of("P"), Role.YZSA);
        var one = guide("one", "A", "B", "S1");
        for (boolean conflict : List.of(true, false)) {
            var t = table();
            var two = guide("two", "C", conflict ? "B" : "G", conflict ? "S1" : "S2");
            t.addRoute(one).addRoute(two);
            var e = engine(t, CbiConditionHooks.EMPTY);
            var panel = UUID.randomUUID();
            assertTrue(e.setLatchPort(panel, total, true).accepted());
            assertTrue(e.isPointRouteLockRequested("P"));
            assertTrue(e.pressPort(panel, one.startPort(), 1, false).requiresConfirmation());
            assertTrue(e.pressPort(panel, one.startPort(), 2, true).accepted());
            assertEquals(!conflict, e.pressPort(panel, two.startPort(), 3, true).accepted());
            e.tick();
            assertEquals("HB", e.signalAspectCommand("A"));
            assertEquals(conflict ? "H" : "HB", e.signalAspectCommand("C"));
            assertTrue(e.setLatchPort(panel, total, false).accepted());
            e.tick();
            assertEquals("H", e.signalAspectCommand("A"));
            assertEquals("H", e.signalAspectCommand("C"));
        }
    }

    @Test
    void foulingCheckNeedsRealIsolationAndIsNeverPartOfTheRunningSections() {
        var t = table();
        var check = new StationClearance.Check("SIDE", "P", false);
        t.addRoute(new RouteEntry("R", AREA, "R", true,
                new SignalPort(AREA, "A", Role.LA), new SignalPort(AREA, "B", Role.LA),
                "B", List.of(), List.of("S2"), Map.of(), Map.of(), Map.of(), Set.of(),
                List.of(), "U", "", "U", "上行", false, List.of(check)));
        var tag = CbiPlanCodec.encodeTag(CbiPlan.compile("超限", "minecraft:overworld",
                Set.of(AREA), t, CbiConditionHooks.EMPTY));
        var plan = CbiPlanCodec.decodeTag(tag);
        assertEquals(List.of(check), plan.table().routes().get("R").clearance());
        tag.getCompound("Table").getList("Routes", net.minecraft.nbt.Tag.TAG_COMPOUND)
                .getCompound(0).remove("Clearance");
        assertThrows(IllegalArgumentException.class, () -> CbiPlanCodec.decodeTag(tag));

        var e = new CbiRuntimeEngine(plan);
        e.setAllSectionsClear();
        e.setAllSignalsRedProved();
        e.setAllPointsNormal();
        e.setSectionOccupied("SIDE", UNKNOWN);
        open(e, "R");
        assertFalse(e.isSectionLocked("S2"));
        e.setSectionOccupied("SIDE", true);
        e.setPointFeedback("P", false);
        open(e, "R");
        assertTrue(e.isSignalCommandedOpen("A"));
        assertFalse(e.isSectionLocked("SIDE"));
        assertTrue(e.trackCodes("SIDE").isEmpty());
        e.setPointFeedback("P", PointPosition.UNKNOWN, UNKNOWN);
        e.tick();
        assertFalse(e.isSignalCommandedOpen("A"));
        assertTrue(e.isSectionLocked("S2"));
    }

    @Test
    void bothEndsOfAPairedGuardHoldUntilBothLocalSectionsHaveReleased() {
        var t = table();
        for (String id : List.of("Y", "Z"))
            t.addPoint(new PointEntry(AREA, id, id, Set.of("Y", "Z"), false,
                    Set.of(id.equals("Y") ? "S1" : "S2")));
        t.addRoute(new RouteEntry("R", AREA, "R", true,
                new SignalPort(AREA, "A", Role.LA), new SignalPort(AREA, "B", Role.LA),
                "B", List.of(), List.of("S1", "S2", "S3"), Map.of(), Map.of("Y", true, "Z", true),
                Map.of(), Set.of(), List.of(), "U", "", "U"));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "R");
        assertTrue(e.isSignalCommandedOpen("A"));
        e.setSectionOccupied("S1", true);
        e.tick();
        e.applyIdealFieldEcho();
        for (int i = 1; i <= 2; i++) {
            e.setSectionOccupied("S" + (i + 1), true);
            e.tick();
            e.setSectionOccupied("S" + i, false);
            for (int j = 0; j < CbiRuntimeEngine.SECTION_CLEAR_TICKS; j++) e.tick();
            assertFalse(e.isSectionLocked("S" + i));
            assertEquals(i == 1, e.isPointSectionLocked("Y"));
            assertEquals(i == 1, e.isPointSectionLocked("Z"));
        }
        assertTrue(e.isSectionLocked("S3"));
    }

    @Test
    void restartDuringPointMovementStillChecksEveryRouteSection() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1", "S2"), Map.of("P", true), "U", "", ""));
        var plant = new CbiPlant(UUID.randomUUID(), "minecraft:overworld",
                engine(t, CbiConditionHooks.EMPTY).plan());
        var e = plant.engine;
        e.setAllSectionsClear();
        e.setAllSignalsRedProved();
        e.setPointFeedback("P", PointPosition.REVERSE, ON, OFF);
        assertTrue(e.requestRoute("R").accepted());
        e.tick();
        assertEquals(CbiRuntimeEngine.RoutePhase.DRIVING_POINTS, e.activeRoute("R").orElseThrow().phase);
        e = CbiPlant.load(plant.save()).engine;
        e.setAllSectionsClear();
        e.setAllSignalsRedProved();
        e.setSectionOccupied("S2", true);
        for (int i = 0; i < 6; i++) {
            e.setPointFeedback("P", PointPosition.NORMAL, ON, ON);
            e.tick();
            assertTrue(e.isSectionLocked("S2"));
            assertFalse(e.isSignalCommandedOpen("A"));
        }
    }

    @Test
    void restartPreservesNonContiguousLocksAfterIndividualFaultRelease() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1", "S2", "S3"), Map.of(), "U", "", ""));
        var e = engine(t, CbiConditionHooks.EMPTY);
        open(e, "R");
        e.failSignalDrive("A");
        e.setAllSignalsRedProved();
        assertFalse(e.triggerSectionFaultRelease("S2", true).accepted());
        for (int i = 0; i < CbiRuntimeEngine.TRAIN_APPROACH_RELEASE_TICKS; i++) e.tick();
        var result = e.triggerSectionFaultRelease("S2", true);
        assertTrue(result.accepted(), result.message());
        e.load(e.save());
        e.setAllSectionsClear();
        e.setAllSignalsRedProved();
        e.tick();
        assertTrue(e.isSectionLocked("S1"));
        assertFalse(e.isSectionLocked("S2"));
        assertTrue(e.isSectionLocked("S3"));
        assertFalse(e.isSignalCommandedOpen("A"));
    }

    @Test
    void coalescedAllocationReportsToEachDeskOnlyOnceAndDropsStaleReplies() {
        var t = table();
        t.addRoute(route("R", "A", "B", List.of("S1", "S2"), Map.of(), "U", "", ""));
        var engine = engine(t, CbiConditionHooks.EMPTY);
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var c = UUID.randomUUID();
        var start = new SignalPort(AREA, "A", Role.LA);
        var end = new SignalPort(AREA, "B", Role.LA);
        engine.setSectionOccupied("S2", true);
        for (var desk : List.of(a, b, c)) {
            assertTrue(engine.pressPort(desk, start, 1, false).accepted());
            assertTrue(engine.pressPort(desk, end, 2, false).accepted());
            assertNull(engine.pollRouteResult(desk));
        }
        engine.clientDisconnected(c);
        engine.tick();
        assertTrue(engine.activeRoutes().isEmpty());
        assertNull(engine.pollRouteResult(c));
        for (var desk : List.of(a, b)) {
            var reply = engine.pollRouteResult(desk);
            assertFalse(reply.accepted());
            assertTrue(reply.message().contains("S2"));
            assertNull(engine.pollRouteResult(desk));
        }
        engine.setSectionOccupied("S2", false);
        for (var desk : List.of(a, b)) {
            engine.pressPort(desk, start, 3, false);
            engine.pressPort(desk, end, 4, false);
        }
        engine.discardRouteResult(a);
        engine.tick();
        assertTrue(engine.activeRoutes().containsKey("R"));
        assertNull(engine.pollRouteResult(a));
        assertTrue(engine.pollRouteResult(b).accepted());
    }
}
