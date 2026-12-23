package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class Td5PlannerRegressionTest {
    @Test
    void siteForNodeMatchesGeneratedJunctionDeviceKey() {
        var doc = SurveyFixtures.station();
        var stock = new SurveyDocument.Stock();
        stock.name = "I";
        var main = doc.map().rails.get(1);
        stock.point = main.point(30);
        stock.pins = List.of(stock.point);
        stock.path = List.of(new SurveyRails.Leg(main.edge(), 0, 60));
        doc.stocks.add(stock);

        var plan = InterlockingPlan.build(List.of(doc), null);
        String siteKey = plan.siteForNode(doc.dimension(), "fork");
        var layout = Td5Layout.generate(doc, plan, Map.of(), Map.of(), null, Map.of());
        assertFalse(layout.junctions().isEmpty());
        assertTrue(
                layout.junctions().stream()
                        .anyMatch(j -> j.device().equals(InterlockingPlan.key("points/" + siteKey))));
    }

    @Test
    void interlockingPlanRecordsCutSiteForCutMultiArcNode() {
        var r1 =
                new Rail(
                        "e",
                        "west",
                        "cutA",
                        0,
                        10,
                        List.of(new Vec3(0, 64, 0), new Vec3(10, 64, 0)));
        var r2 =
                new Rail(
                        "e",
                        "cutA",
                        "east",
                        10,
                        20,
                        List.of(new Vec3(10, 64, 0), new Vec3(20, 64, 0)));
        var rBranch =
                new Rail(
                        "e",
                        "cutA",
                        "branch",
                        10,
                        20,
                        List.of(new Vec3(10, 64, 0), new Vec3(20, 64, 4)));
        var sheet = new StationSheet();
        sheet.id();
        sheet.document.dimension = "minecraft:overworld";
        sheet.document.map =
                new SurveyRails(
                        List.of(r1, r2, rBranch),
                        List.of(
                                new Gate(r1.point(2), true, SignalKind.ENTRY),
                                new Gate(r1.point(10), true, SignalKind.SHUNT)),
                        Set.of("e+>e+"));
        sheet.station("测站", "CZ");
        var plan = InterlockingPlan.build(List.of(sheet.document), null);
        String siteKey = plan.siteForNode(sheet.document.dimension(), "cutA");
        assertTrue(siteKey.contains("/cut/"), siteKey);
        assertTrue(plan.devices.containsKey(InterlockingPlan.key("points/" + siteKey)));
    }
}
