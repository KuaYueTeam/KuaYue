package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.Station64DTest.*;
import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class Station64FTest {
    @Test
    void forwardOnlyAndMonitoringCannotIssuePermission() {
        for (var layout : LineLayout.values())
            for (var use : Use.values())
                for (var mode : BlockMode.values())
                    for (var detection : Detection.values())
                        for (boolean reverse : List.of(true, false)) {
                            var p =
                                    new Profile(
                                            layout,
                                            use,
                                            BlockEquipment.F64,
                                            detection,
                                            mode,
                                            reverse,
                                            false);
                            assertEquals(
                                    layout == LineLayout.DOUBLE
                                            && (use == Use.IN || use == Use.OUT)
                                            && mode == BlockMode.SEMI_AUTOMATIC
                                            && detection != Detection.TRACK_CIRCUIT
                                            && !reverse,
                                    p.problem().isEmpty(),
                                    p::toString);
                        }
        var fb =
                new Profile(
                        LineLayout.DOUBLE,
                        Use.OUT,
                        BlockEquipment.F64,
                        Detection.NONE,
                        BlockMode.SEMI_AUTOMATIC,
                        false,
                        false);
        var jb =
                new Profile(
                        LineLayout.DOUBLE,
                        Use.IN,
                        BlockEquipment.F64,
                        Detection.AXLE_COUNTER,
                        BlockMode.SEMI_AUTOMATIC,
                        false,
                        false);
        assertTrue(OutsideLines.compatible(fb, jb));
        assertFalse(OutsideLines.compatible(fb, fb));
    }

    @Test
    void rejects64FDoubleProfileOnSingleTrackBothSurvey() {
        var sheets = corridorSheets(false, 0);
        var docA = sheets.getFirst();
        var rawA = new InterlockingProject(List.of(docA), new InterlockingProject.Edits());
        String sfa = signalByNumber(rawA, "SFA");
        assertEquals(LineLayout.SINGLE, rawA.station.ends.get(sfa).layout());
        assertEquals(Use.BOTH, rawA.station.ends.get(sfa).use());
        rawA.station.configure(
                sfa,
                new Profile(
                        LineLayout.DOUBLE,
                        Use.OUT,
                        BlockEquipment.F64,
                        Detection.NONE,
                        BlockMode.SEMI_AUTOMATIC,
                        false,
                        false));
        assertTrue(rawA.station.problem(sfa).contains("设计线数（复线）与测绘正线（单线）不一致"));
        assertFalse(Station6502.signalProblems(rawA).isEmpty());
        assertThrows(
                Station6502.Problem.class,
                () ->
                        Station6502.generate(
                                rawA,
                                cn.kycraft.kuayue.interlocking.survey.Station6502Test
                                        .standardPacks()));
    }

    @Test
    void manualCycleWithoutAxles() {
        manualCycle(false);
    }

    @Test
    void monitorFaultDoesNotOperatePrimaryLine() {
        manualCycle(true);
    }

    private void manualCycle(boolean monitor) {
        var rig = buildPair(BlockEquipment.F64, monitor);
        var a = rig.a();
        var b = rig.b();
        var fb = rig.b1A();
        var jb = rig.b1B();
        for (var project : List.of(a, b)) {
            var plan = RelayPlanCodec.decode(RelayPlanCodec.encode(new RelayPlan(project)));
            assertEquals(monitor ? 1 : 0, plan.axleBindings.size());
            assertFalse(
                    project.edits.instances.keySet().stream()
                            .anyMatch(k -> project.name(k).startsWith("64D")));
        }
        var ex = exchange(rig);
        var ta = new DesignTrial(a);
        var tb = new DesignTrial(b);
        initStationTracks(ta, a);
        initStationTracks(tb, b);
        tick(ex, ta, tb, 4);
        if (monitor) assertEquals(ON, read(ta, a, instanceByName(a, "计轴柜 SFA"), "@fault"));
        assertEquals(ON, read(ta, a, fb, "@ready"));
        pressJointButton(ex, ta, tb, ta, blockButton(rig, true, "YGA"));
        pressRoute(ex, ta, tb, ta, a, "S1A", "SFA", 80);
        assertEquals(ON, read(ta, a, fb, "@permit"));
        assertEquals(ON, read(ta, a, lxzForSignal(a, rig.exitA()), "@LXJ"));
        ta.occupation(rig.firstTrackA(), ON);
        tick(ex, ta, tb, 6);
        assertEquals(ON, read(tb, b, jb, "@occupied"));
        assertEquals(OFF, read(ta, a, fb, "@permit"));
        approach(ta, a, ON);
        approach(tb, b, ON);
        ta.occupation(rig.firstTrackA(), OFF);
        tick(ex, ta, tb, 10);
        pressRoute(ex, ta, tb, tb, b, "XB", "X1B", 80);
        assertEquals(ON, read(tb, b, jb, "@JSBJ"));
        tb.occupation(rig.firstTrackB(), ON);
        tick(ex, ta, tb, 6);
        assertEquals(ON, read(tb, b, jb, "@HDJ"));
        var stock =
                b.plan.devices.values().stream()
                        .filter(d -> "1G 股".equals(d.title()))
                        .findFirst()
                        .orElseThrow()
                        .id();
        tb.occupation(b.plan.members.get(stock).getFirst(), ON);
        tb.occupation(rig.firstTrackB(), OFF);
        approach(tb, b, OFF);
        tick(ex, ta, tb, 70);
        assertEquals(ON, read(ta, a, fb, "@occupied"));
        pressJointButton(ex, ta, tb, tb, blockButton(rig, false, "FUA"));
        tick(ex, ta, tb, 6);
        assertEquals(ON, read(ta, a, fb, "@ready"));
        assertEquals(OFF, read(tb, b, jb, "@occupied"));
        assertNotEquals(ON, read(ta, a, fb, "@permit"));
    }
}
