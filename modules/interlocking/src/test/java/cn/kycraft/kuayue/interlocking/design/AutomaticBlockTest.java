package cn.kycraft.kuayue.interlocking.design;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import static cn.kycraft.kuayue.interlocking.design.Station64DTest.*;
import static cn.kycraft.kuayue.interlocking.design.StationDesign.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class AutomaticBlockTest {
    static void press(InterlockingProject p, DesignTrial t, String name) {
        var button = buttonByName(p, name + " LA");
        t.button(button, true);
        t.button(button, false);
    }

    @Test
    void simultaneousDeparturesDoNotOpenOrQueue() throws Exception {
        var docs = corridorSheets(false, 0);
        var packs = Station6502Test.standardPacks();
        var p = Station6502.generate(station(docs.get(0), "SFA", Use.BOTH,
                BlockEquipment.AUTO_FOUR, false, BlockMode.AUTOMATIC), packs).project();
        var q = Station6502.generate(station(docs.get(1), "XB", Use.BOTH,
                BlockEquipment.AUTO_FOUR, false, BlockMode.AUTOMATIC), packs).project();
        var i = Station6502.generate(new InterlockingProject(List.of(docs.get(2)),
                new InterlockingProject.Edits()), packs).project();
        var a = new DesignTrial(p);
        var b = new DesignTrial(q);
        var iv = new DesignTrial(i);
        initStationTracks(a, p);
        initStationTracks(b, q);
        initStationTracks(iv, i);
        var active = List.of(a, b, iv);
        var ex = new RelayExchange();
        for (int t = 0; t < 100; t++) {
            if (t == 10) {
                press(p, a, "S1A");
                press(q, b, "X1B");
            }
            if (t == 12) {
                press(p, a, "SFA");
                press(q, b, "XB");
            }
            ex.stepTrials(active);
            assertNotEquals(LogicGraph.Value.ON, a.get(signalByNumber(p, "S1A"), "开放"));
            assertNotEquals(LogicGraph.Value.ON, b.get(signalByNumber(q, "X1B"), "开放"));
        }
    }

    @Test
    void normalDepartureLosesAuthorityOnOccupancyAndDirectionLoss() throws Exception {
        var docs = corridorSheets(false, 0);
        var packs = Station6502Test.standardPacks();
        var p = Station6502.generate(station(docs.get(0), "SFA", Use.BOTH,
                BlockEquipment.AUTO_FOUR, false, BlockMode.AUTOMATIC), packs).project();
        var q = Station6502.generate(station(docs.get(1), "XB", Use.BOTH,
                BlockEquipment.AUTO_FOUR, false, BlockMode.AUTOMATIC), packs).project();
        var i = Station6502.generate(new InterlockingProject(List.of(docs.get(2)),
                new InterlockingProject.Edits()), packs).project();
        var a = new DesignTrial(p);
        var b = new DesignTrial(q);
        var iv = new DesignTrial(i);
        var exit = signalByNumber(p, "S1A");
        var active = List.of(a, b, iv);
        var ex = new RelayExchange();
        for (int fault = 0; fault < 3; fault++) {
            for (var trial : active) trial.reset();
            for (int t = 0; t < 62; t++) {
                if (t == 10) press(p, a, "S1A");
                if (t == 12) press(p, a, "SFA");
                if (t == 45) {
                    assertEquals(LogicGraph.Value.ON, a.get(exit, "U"));
                    if (fault != 0) for (var track : i.plan.of(
                            InterlockingPlan.Kind.TRACK))
                        iv.occupation(track, fault == 1 ? LogicGraph.Value.ON : LogicGraph.Value.UNKNOWN);
                }
                ex.stepTrials(t >= 45 && fault == 0 ? List.of(a, iv) : active);
            }
            assertEquals(LogicGraph.Value.ON, a.get(exit, "H"), "fault " + fault);
        }
    }
}
