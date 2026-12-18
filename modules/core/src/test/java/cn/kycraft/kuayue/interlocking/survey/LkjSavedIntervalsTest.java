package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.kuayue.driving.data.LkjData;
import java.util.*;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class LkjSavedIntervalsTest {
    static List<SurveyDocument> papers(boolean detour) {
        UUID line=UUID.randomUUID();var result=new ArrayList<SurveyDocument>();
        for(int n=0;n<2;n++) {
            double lo=n==0?0:250,hi=lo+50;var d=document(line);d.station=UUID.randomUUID();d.name=n==0?"甲":"乙";
            var rail=rail("main",lo,hi,"p"+lo,"p"+hi,lo,hi);
            d.map=new SurveyRails(List.of(rail),List.of(gate(rail,lo,true,SignalKind.ENTRY),gate(rail,hi,false,SignalKind.ENTRY),
                    gate(rail,lo+10,false,SignalKind.EXIT),gate(rail,hi-10,true,SignalKind.EXIT)),Set.of());
            for(boolean up:List.of(false,true)) {
                var r=new Route(new RouteService(line,up,0));r.adopted=new RoutePlan();
                r.adopted.path=List.of(new Leg("main",up?hi:lo,up?lo:hi));
                r.adopted.start=new Waypoint(rail.point(up?hi:lo));r.adopted.end=new Waypoint(rail.point(up?lo:hi));
                r.centres.add(new Located(rail.point((lo+hi)/2)));r.decreasing=up;
                if(n==(up?1:0))r.mileage.add(mark(r.startPoint(),up?20_000_000:10_000_000));
                d.routes.add(r);
            }
            result.add(d);
        }
        var d=document(line);var a=rail("main",50,70,"p50.0","fork",50,70);
        var b=rail("main",70,230,"fork","merge",70,230);var c=rail("main",230,250,"merge","p250.0",230,250);
        var rails=new ArrayList<Rail>(List.of(a,b,c));var turns=new HashSet<String>();
        var gates=new ArrayList<Gate>(List.of(gate(a,50,false,SignalKind.ENTRY),gate(c,250,true,SignalKind.ENTRY),gate(b,150,true,SignalKind.BLOCK)));
        if(detour) {
            var extra=rail("detour",0,300,"fork","merge",70,230);rails.add(extra);
            gates.add(gate(extra,150,true,SignalKind.BLOCK));turns.add("main+>detour+");turns.add("detour+>main+");
        }
        d.map=new SurveyRails(rails,gates,turns);
        for(boolean up:List.of(false,true)) {
            var annotation=new Route(new RouteService(line,up,0));annotation.decreasing=up;
            annotation.mileage.add(mark(b.point(100),up?19_600_000:10_100_000));
            annotation.mileage.add(mark(b.point(200),up?19_900_000:10_500_000));
            d.routes.add(annotation);
        }
        result.add(d);return result;
    }
    static SurveyDocument document(UUID line) { var d=new SurveyDocument();d.id=UUID.randomUUID();d.lines.add(new Line(line,"实测线"));return d; }
    static Rail rail(String edge,double lo,double hi,String a,String b,double x,double y) {return new Rail(edge,a,b,lo,hi,List.of(new Vec3(x,0,0),new Vec3(y,0,0)));}
    static Gate gate(Rail rail,double at,boolean forward,SignalKind kind) {return new Gate(rail.point(at),forward,kind,UUID.randomUUID(),rail.edge()+at);}
    static MileageMark mark(Point point,long mm) {var m=new MileageMark();m.point=point;m.millimetres=mm;return m;}

    @Test void unadoptedSavedIntervalAutomaticallyConnectsBothDirectionsWithoutChangingPaper() {
        var docs=papers(false);var before=docs.stream().map(SurveyDocument::copy).toList();
        var p=LkjSurveyImportTest.append(LkjData.Project.empty("自动接入"),docs);
        assertEquals(before,docs);assertTrue(docs.getLast().routes.stream().allMatch(r -> r.adopted==null));
        var j=p.journeys().getFirst();var down=p.route(j.downRouteId()).orElseThrow();var up=p.route(j.upRouteId()).orElseThrow();
        assertEquals(300,down.length());assertEquals(300,up.length());
        assertEquals(List.of(0d,100d,200d),down.mileage().stream().map(LkjData.Mileage::from).toList());
        assertEquals(List.of(0d,100d,200d),up.mileage().stream().map(LkjData.Mileage::from).toList());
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
        var p=LkjSurveyImport.append(LkjData.Project.empty("选长路"),docs,up.getFirst().id(),longer.id(),"长路");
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
        assertThrows(IllegalArgumentException.class,() -> LkjSurveyImport.append(old,docs.subList(0,2),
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
                assertEquals(station.stationId(),route.signals().stream().filter(v -> v.id().equals(gate.id())).findFirst().orElseThrow().stationId());
                assertEquals(1,route.signals().stream().filter(v -> v.id().equals(gate.id())).count());
            }
        }
    }
    @Test void explicitCalibrationAtPaperEndGovernsNextPaperAndIsNeverMergedAway() {
        for(long millimetres:List.of(10_050_000L,30_000_000L)) {
            var docs=papers(false);var source=docs.getFirst().routes.stream().filter(r -> !r.service().up()).findFirst().orElseThrow();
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
