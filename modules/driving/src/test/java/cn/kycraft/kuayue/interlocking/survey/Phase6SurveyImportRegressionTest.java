package cn.kycraft.kuayue.interlocking.survey;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.survey.LkjImportTestAccess;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

class Phase6SurveyImportRegressionTest {
    @Test
    void divisionGatesGetSyntheticUuidAndMissingExitFallsBackToFiniteStationCentre() {
        var doc = new SurveyDocument();
        doc.id = UUID.randomUUID();
        doc.station = UUID.randomUUID();
        doc.name = "测试站";
        UUID lineId = UUID.randomUUID();
        doc.lines.add(new SurveyDocument.Line(lineId, "下行线"));
        var rail =
                new SurveyRails.Rail(
                        "e1", "a", "b", 0, 200, List.of(new Vec3(0, 0, 0), new Vec3(200, 0, 0)));
        doc.map =
                new SurveyRails(
                        List.of(rail),
                        List.of(
                                new SurveyRails.Gate(
                                        rail.point(150),
                                        true,
                                        SurveyRails.SignalKind.BLOCK,
                                        null,
                                        "DIV",
                                        new SignalConfiguration(
                                                List.of(
                                                        new SignalConfiguration.Column(
                                                                List.of(
                                                                        new SignalConfiguration.Lamp(
                                                                                "L")))),
                                                false,
                                                false,
                                                0,
                                                0,
                                                true))),
                        Set.of());
        var source = new SurveyDocument.Route(new RouteService(lineId, RouteService.Direction.DOWN, 0));
        source.adopted = new SurveyDocument.RoutePlan();
        source.adopted.path = List.of(new SurveyRails.Leg("e1", 0, 200));
        source.centres.add(new SurveyDocument.Located(rail.point(80)));
        doc.routes.add(source);

        var project =
                LkjImportTestAccess.extract(
                        LkjData.Project.empty("S"), List.of(doc), Set.of(source.id()));
        var route = project.routes().getFirst();
        assertEquals(1, route.signals().size());
        assertNotNull(route.signals().getFirst().id());
        assertNotNull(route.signals().getFirst().sourceSignalId());
        var sp = route.stations().getFirst();
        assertTrue(Double.isFinite(sp.alignmentAt()));
        assertEquals(80, sp.alignmentAt(), 1e-6);
    }

    @Test
    void multipleForwardExitsSelectFiniteAheadExitRatherThanNaN() {
        var doc = new SurveyDocument();
        doc.id = UUID.randomUUID();
        doc.station = UUID.randomUUID();
        doc.name = "多出站站";
        UUID lineId = UUID.randomUUID();
        doc.lines.add(new SurveyDocument.Line(lineId, "下行线"));
        var rail =
                new SurveyRails.Rail(
                        "e1", "a", "b", 0, 200, List.of(new Vec3(0, 0, 0), new Vec3(200, 0, 0)));
        UUID e1 = UUID.randomUUID(), e2 = UUID.randomUUID();
        doc.map =
                new SurveyRails(
                        List.of(rail),
                        List.of(
                                new SurveyRails.Gate(
                                        rail.point(120),
                                        true,
                                        SurveyRails.SignalKind.EXIT,
                                        e1,
                                        "S1"),
                                new SurveyRails.Gate(
                                        rail.point(180),
                                        true,
                                        SurveyRails.SignalKind.EXIT,
                                        e2,
                                        "S2")),
                        Set.of());
        var source = new SurveyDocument.Route(new RouteService(lineId, RouteService.Direction.DOWN, 0));
        source.adopted = new SurveyDocument.RoutePlan();
        source.adopted.path = List.of(new SurveyRails.Leg("e1", 0, 200));
        source.centres.add(new SurveyDocument.Located(rail.point(80)));
        doc.routes.add(source);

        var project =
                LkjImportTestAccess.extract(
                        LkjData.Project.empty("S"), List.of(doc), Set.of(source.id()));
        var sp = project.routes().getFirst().stations().getFirst();
        assertTrue(Double.isFinite(sp.alignmentAt()));
        assertEquals(120, sp.alignmentAt(), 1e-6);
        var firstExit = project.routes().getFirst().signals().stream()
                .filter(s -> e1.equals(s.sourceSignalId())).findFirst().orElseThrow();
        assertEquals(firstExit.id(), sp.alignmentSignalId());
        assertNotEquals(e1, sp.alignmentSignalId());
    }
}
