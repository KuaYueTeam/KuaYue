package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.kuayue.driving.data.LkjData.*;
import cn.kycraft.lattice.create.content.train.drive.TrainGradeModel;
import java.util.*;
import org.junit.jupiter.api.Test;

class LkjSparseRouteTest {
    @Test void omittedGradesAreFlatOnlyInsideExplicitCoverage() {
        var grades = LkjRouteGrades.covered(100, 500, List.of(new LkjRouteGrades.Segment(200, 300, 10)));
        var profile = grades.ahead(0, 1, 600, TrainGradeModel.lattice());
        assertEquals(0, profile.work(100, 200).orElseThrow());
        assertTrue(profile.work(100, 500).isPresent());
        assertTrue(profile.work(99, 200).isEmpty());
        assertTrue(profile.work(400, 501).isEmpty());
        assertTrue(LkjRouteGrades.covered(100, 500, List.of()).ahead(0, 1, 600,
                TrainGradeModel.lattice()).work(100, 500).isPresent());
        assertTrue(new LkjRouteGrades(List.of()).ahead(0, 1, 600,
                TrainGradeModel.lattice()).work(100, 500).isEmpty());
    }

    static Route tracks(Route r, List<Track> tracks) {
        return new Route(r.id(), r.number(), r.name(), r.length(), r.direction(), r.startStationId(),
                r.endStationId(), r.mileage(), r.grades(), r.limits(), r.signals(), r.stations(),
                r.boundaries(), r.neutralSections(), r.curves(), r.facilities(), r.corrections(),
                r.connections(), r.journeyId(), r.lineDirection(), r.lineId(), r.lineName(), tracks);
    }
    static Track stock(UUID path, int number, double entry, double exit) {
        return new Track(UUID.randomUUID(), UUID.randomUUID(), null, number, "stock"+number, number==1,
                null, null, null, entry, exit, null, null, null, null, null, path);
    }

    @Test void defaultSelfRouteAndSelectedSidingExposeOneWindowAndSpliceTheirOwnSignalsAndTurnouts() {
        UUID mainId=UUID.randomUUID(), sideId=UUID.randomUUID(), stationId=UUID.randomUUID();
        UUID a=UUID.randomUUID(), b=UUID.randomUUID(), next=UUID.randomUUID(), conn=UUID.randomUUID();
        UUID mainChoice=UUID.randomUUID(), sideChoice=UUID.randomUUID();
        var connection=new Connection(conn,a,b,ChoiceKind.SIDING,mainChoice,List.of(
                new Choice(mainChoice,1,"main",mainId,500,Direction.FORWARD),
                new Choice(sideChoice,3,"side",sideId,1200,Direction.FORWARD)));
        var main = new Route(mainId,1,"main",2000,Direction.FORWARD,stationId,stationId,
                List.of(new Mileage(0,2000,0,1)),List.of(new Grade(450,550,10)),List.of(),
                List.of(new Signal(a,"A",SignalKind.BLOCK,Direction.FORWARD,100,null),
                        new Signal(b,"B",SignalKind.ENTRY,Direction.FORWARD,500,null)),
                List.of(new StationPoint(stationId,200,200)),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(connection));
        var side=new Route(sideId,2,"side",2000,Direction.FORWARD,stationId,stationId,
                List.of(new Mileage(0,2000,0,1)),List.of(new Grade(1200,1250,-5)),List.of(),
                List.of(new Signal(a,"A",SignalKind.BLOCK,Direction.FORWARD,800,null),
                        new Signal(b,"B",SignalKind.ENTRY,Direction.FORWARD,1200,null),
                        new Signal(next,"S3",SignalKind.EXIT,Direction.FORWARD,1500,null)),
                List.of(new StationPoint(stationId,1200,1200)),List.of(),List.of(),List.of(),List.of(),List.of(),List.of(connection));
        main=tracks(main,List.of(stock(mainId,1,550,600),stock(sideId,3,1250,1400),stock(UUID.randomUUID(),4,510,520)));
        var runtime=new LkjRuntime(new LoadedData(UUID.randomUUID(),List.of(new Station(stationId,1,"station")),List.of(main,side)));
        assertTrue(runtime.configure(1,1,100).accepted()); assertTrue(runtime.start(0,0).accepted());
        assertEquals(2,runtime.pieces().size(),"default choice really splits the main path into self-route pieces");
        assertEquals(1,runtime.permissions().size(),"the outgoing piece must not duplicate its starting B window");
        var panel=new LkjPanels();panel.openRoute(runtime.permissions());
        assertEquals(LkjPanels.Page.ROUTE,panel.view().page());panel.key("3",0);
        assertEquals(Map.of(conn,3),panel.routeSelection());
        assertEquals(List.of(550d,600d), runtime.snapshot().marks().stream().filter(m->m.kind().startsWith("turnout_")).map(LkjRuntime.Mark::from).toList());
        assertTrue(runtime.choose(Map.of(conn,3)).accepted());
        assertEquals(200,runtime.snapshot().position());
        assertEquals(1,runtime.permissions().size(),"selected full siding also repeats B but does not own another window");
        var marks=runtime.snapshot().marks().stream().filter(m->m.kind().startsWith("turnout_")).toList();
        assertEquals(List.of("stock3","stock3"),marks.stream().map(LkjRuntime.Mark::name).toList());
        assertEquals(List.of(550d,700d),marks.stream().map(LkjRuntime.Mark::from).toList());
        assertEquals(800,runtime.snapshot().signals().stream().filter(s->s.id().equals(next)).findFirst().orElseThrow().at());
        var grades=runtime.grades().ahead(0,1,1400,TrainGradeModel.lattice());
        assertEquals(0,grades.work(0,450).orElseThrow());
        assertTrue(grades.work(450,550).isPresent());
        assertEquals(0,grades.work(550,1300).orElseThrow());
        assertTrue(grades.work(1290,1301).isEmpty());
        UUID display=UUID.randomUUID();
        var state=new LkjHostEvents.State(UUID.randomUUID(),display,false,true,true,1,0,LkjMonitorHost.Status.MONITORING,runtime.snapshot());
        var view=LkjRouteProjection.of(state,display);
        assertEquals(350,view.features().stream().filter(f->f.kind()==LkjRouteView.Kind.TURNOUT_ENTRY).findFirst().orElseThrow().from());
        assertEquals(500,view.features().stream().filter(f->f.kind()==LkjRouteView.Kind.TURNOUT_EXIT).findFirst().orElseThrow().from());
        assertTrue(view.features().stream().anyMatch(f->f.kind()==LkjRouteView.Kind.GRADE
                && f.value()==0 && f.from()==350 && f.to()==1100));
        var drawing=LkjEngineeringPlot.project(view);
        assertTrue(drawing.lines().contains(new LkjEngineeringPlot.Line(LkjPlotAxis.x(350),
                LkjEngineeringPlot.GRADE_CENTER,LkjPlotAxis.x(1100),LkjEngineeringPlot.GRADE_CENTER)));
        assertTrue(drawing.lines().contains(new LkjEngineeringPlot.Line(LkjPlotAxis.x(350),
                LkjEngineeringPlot.CURVE_CENTER,LkjPlotAxis.x(1100),LkjEngineeringPlot.CURVE_CENTER)));
        assertFalse(view.features().stream().anyMatch(f->f.kind()==LkjRouteView.Kind.GRADE&&f.to()>1100));
    }

    @Test void explicitDirectionalSourceDoesNotMakeOrdinaryDualJourneyGuess() {
        var down=LkjRuntimeTest.route(UUID.randomUUID(),1,200,List.of(),List.of(),List.of());
        var up=LkjRuntimeTest.route(UUID.randomUUID(),1,400,List.of(),List.of(),List.of());
        var station=down.stations().getFirst().stationId();
        var data=new LoadedData(UUID.randomUUID(),List.of(new Station(station,1,"station")),List.of(down,up),
                List.of(new Journey(UUID.randomUUID(),1,"both",up.id(),down.id())));
        var runtime=new LkjRuntime(data);
        assertFalse(runtime.configure(1,1,100).accepted());
        assertTrue(runtime.configure(1,1,100,LineDirection.DOWN).accepted());
        assertTrue(runtime.start(0,0).accepted());assertEquals(200,runtime.snapshot().position());
        assertTrue(runtime.configure(1,1,100,LineDirection.UP).accepted());
        assertFalse(runtime.snapshot().positioned());
        assertTrue(runtime.start(1,0).accepted());assertEquals(400,runtime.snapshot().position());
    }
}
