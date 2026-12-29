package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;
import static cn.kycraft.kuayue.interlocking.survey.SurveyFixtures.*;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.kuayue.driving.data.LkjData;
import java.util.*;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class LkjSavedIntervalsTest {
    @Test void unadoptedSavedIntervalAutomaticallyConnectsBothDirectionsWithoutChangingPaper() {
        var docs=SurveyFixtures.papers(false, true);var before=docs.stream().map(SurveyDocument::copy).toList();
        var options = LkjSurveyImport.options(docs);
        var project = LkjSurveyImportTest.reviewed(LkjData.Project.empty("自动接入"), docs);
        var upId = options.stream().filter(o -> o.lineId().equals(docs.getFirst().lines.getLast().id())
                && o.direction() == LkjData.LineDirection.UP).findFirst().orElseThrow().id();
        var downId = options.stream().filter(o -> o.lineId().equals(docs.getFirst().lines.getFirst().id())
                && o.direction() == LkjData.LineDirection.DOWN).findFirst().orElseThrow().id();
        var p = LkjSurveyImport.append(project, upId, downId, "甲乙交路");
        assertEquals(before,docs);assertTrue(docs.getLast().routes.stream().allMatch(r -> r.adopted==null));
        var j=p.journeys().getFirst();var down=p.route(j.downRouteId()).orElseThrow();var up=p.route(j.upRouteId()).orElseThrow();
        assertEquals(300,down.length());assertEquals(300,up.length());
        assertEquals(List.of(0d,25d,100d,200d),down.mileage().stream().map(LkjData.Mileage::from).toList());
        assertEquals(List.of(0d,25d,100d,200d),up.mileage().stream().map(LkjData.Mileage::from).toList());
        assertEquals(10.15,down.kilometre(150),1e-9);assertEquals(19.85,up.kilometre(150),1e-9);
        assertTrue(down.signals().stream().anyMatch(s -> s.kind()==LkjData.SignalKind.BLOCK));
        assertEquals(10.55,down.kilometre(250),1e-9);assertEquals(19.55,up.kilometre(250),1e-9);
    }
    @Test void unequalPhysicalAlternativesStaySelectableAndDoNotAppearInReverseWithoutPermittedTurns() {
        var docs=papers(true);var options=LkjSurveyImport.options(docs);
        var down=options.stream().filter(o -> o.direction()==LkjData.LineDirection.DOWN).toList();
        var up=options.stream().filter(o -> o.direction()==LkjData.LineDirection.UP).toList();
        assertEquals(2,down.size());assertEquals(1,up.size());
        assertEquals(Set.of(300d,440d),down.stream().map(LkjSurveyImport.ImportOption::length).collect(java.util.stream.Collectors.toSet()));
        var longer=down.stream().max(Comparator.comparingDouble(LkjSurveyImport.ImportOption::length)).orElseThrow();
        var p=LkjSurveyImport.append(LkjSurveyImportTest.reviewed(LkjData.Project.empty("选长路"),docs),up.getFirst().id(),longer.id(),"长路");
        assertEquals(440,p.route(p.journeys().getFirst().downRouteId()).orElseThrow().length());
    }
    @Test void duplicatePhysicalSurveyDoesNotCreateAnotherRouteOption() {
        var docs=papers(false);var duplicate=docs.getLast().copy();duplicate.id=UUID.randomUUID();
        var original=duplicate.map;
        duplicate.map=new SurveyRails(List.of(original.rails.getFirst(),rail("main",70,150,"fork","middle",70,150),
                rail("main",150,230,"middle","merge",150,230),original.rails.getLast()),original.gates,original.turns);
        docs.add(duplicate);
        assertEquals(2,LkjSurveyImport.options(docs).size());
        var p=LkjSurveyImportTest.append(LkjData.Project.empty("重复图"),docs);
        assertEquals(10.15,p.route(p.journeys().getFirst().downRouteId()).orElseThrow().kilometre(150),1e-9);
    }
    @Test void missingIntervalCannotAppendHalfAJourney() {
        var docs=papers(false);var options=LkjSurveyImport.options(docs);var old=LkjData.Project.empty("保留");
        assertThrows(IllegalArgumentException.class,() -> LkjSurveyImport.append(LkjSurveyImportTest.reviewed(old,docs.subList(0,2)),
                options.stream().filter(o -> o.direction()==LkjData.LineDirection.UP).findFirst().orElseThrow().id(),
                options.stream().filter(o -> o.direction()==LkjData.LineDirection.DOWN).findFirst().orElseThrow().id(),"失败"));
        assertTrue(old.journeys().isEmpty());assertTrue(old.routes().isEmpty());
    }
    @Test void sharedBoundarySignalRetainsItsStationInBothTravelOrders() {
        var docs=papers(false);var interval=docs.getLast();var gates=new ArrayList<Gate>(interval.map.gates);
        for(int n=0;n<2;n++) {
            var station=docs.get(n);double boundary=n==0?50:250;
            var actual=station.map.gates.stream().filter(g -> g.kind()==SignalKind.ENTRY&&g.point().at()==boundary).findFirst().orElseThrow();
            for(int i=0;i<gates.size();i++)if(gates.get(i).kind()==SignalKind.ENTRY&&gates.get(i).point().at()==boundary) {
                var prior=gates.get(i);gates.set(i,new Gate(prior.point(),prior.forward(),prior.kind(),actual.id(),actual.number()));
            }
        }
        interval.map=new SurveyRails(interval.map.rails,gates,interval.map.turns);
        var project=LkjSurveyImportTest.append(LkjData.Project.empty("真实共用边界"),docs);
        for(var route:project.routes()) {
            assertEquals(300,route.length());assertEquals(2,route.stations().size());
            for(int n=0;n<2;n++) {
                var station=docs.get(n);double boundary=n==0?50:250;
                var gate=station.map.gates.stream().filter(g -> g.kind()==SignalKind.ENTRY&&g.point().at()==boundary).findFirst().orElseThrow();
                assertEquals(station.stationId(),route.signals().stream().filter(v -> gate.id().equals(v.sourceSignalId())).findFirst().orElseThrow().stationId());
                assertEquals(1,route.signals().stream().filter(v -> gate.id().equals(v.sourceSignalId())).count());
            }
        }
    }
    @Test void explicitCalibrationAtPaperEndGovernsNextPaperAndIsNeverMergedAway() {
        for(long millimetres:List.of(10_050_000L,30_000_000L)) {
            var docs=papers(false);var source=docs.getFirst().routes.stream().filter(r -> r.sign() > 0).findFirst().orElseThrow();
            source.mileage.add(mark(source.endPoint(),millimetres));
            var project=LkjSurveyImportTest.append(LkjData.Project.empty("图幅接缝重标"),docs);
            var down=project.route(project.journeys().getFirst().downRouteId()).orElseThrow();
            assertEquals(10.025,down.kilometre(25),1e-9);
            assertEquals(millimetres/1_000_000d,down.kilometre(50),1e-9);
            assertEquals(millimetres/1_000_000d+.025,down.kilometre(75),1e-9);
            assertTrue(down.mileage().stream().anyMatch(m -> m.from()==50));
            assertEquals(10.125,down.kilometre(125),1e-9);
        }
    }
}
