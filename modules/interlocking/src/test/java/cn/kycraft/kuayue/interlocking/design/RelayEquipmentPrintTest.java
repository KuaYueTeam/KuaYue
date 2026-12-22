package cn.kycraft.kuayue.interlocking.design;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.Phase1MultiAreaTest;
import cn.kycraft.kuayue.interlocking.survey.Station6502Test;

import org.junit.jupiter.api.Test;

import java.util.List;

public class RelayEquipmentPrintTest {
    public static int panelCount(RelayPlan plan) {
        return plan.panels.size();
    }

    public static RelayPlan compileForPrint(InterlockingProject project) {
        return RelayEquipment.planPrint(project).plan();
    }

    @Test
    void pureIntervalPrintsOneSheetStationMissingPanelErrorsAndMultiStationPrintsTwo()
            throws Exception {
        var standard = Station6502Test.standardPacks();

        var interval = Phase1MultiAreaTest.pureInterval("甲乙区间");
        var ivProject = new InterlockingProject(List.of(interval), new InterlockingProject.Edits());
        var ivBuilt = Station6502.generate(ivProject, standard).project();
        var ivPrint = RelayEquipment.planPrint(ivBuilt);
        assertEquals(1, ivPrint.sheetCount());
        assertFalse(ivPrint.includesDesk());

        var stationDoc = Phase1MultiAreaTest.qinghe("缺盘站", 0, "");
        var station =
                Station6502.generate(
                                Phase1MultiAreaTest.configured(
                                        List.of(stationDoc), List.of(stationDoc.id())),
                                standard)
                        .project();
        station.edits.panels.clear();
        var ex =
                assertThrows(
                        IllegalArgumentException.class, () -> RelayEquipment.planPrint(station));
        assertEquals("请先为所有受管站场编制控制盘", ex.getMessage());

        var a = Phase1MultiAreaTest.qinghe("甲站", 0, "A_");
        var b = Phase1MultiAreaTest.qinghe("乙站", 300, "B_");
        var multi =
                Station6502.generate(
                                Phase1MultiAreaTest.configured(
                                        List.of(a, b, interval),
                                        List.of(a.id(), b.id(), interval.id())),
                                standard)
                        .project();
        var multiPrint = RelayEquipment.planPrint(multi);
        assertEquals(2, multiPrint.sheetCount());
        assertTrue(multiPrint.includesDesk());
        assertEquals(2, multiPrint.plan().panels.size());
    }
}
