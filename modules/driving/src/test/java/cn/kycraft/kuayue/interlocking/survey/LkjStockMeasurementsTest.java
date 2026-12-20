package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;
import cn.kycraft.kuayue.interlocking.survey.StockMeasurements;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class StockMeasurementsTest {
    @Test void usesSameEntryShortestTrackDistancesWithBothSignsAndZero() {
        for (double sideLength : List.of(180d,380d,300d)) {
            var approach = rail("a","start","fork",20);
            var main = rail("m","fork","mainEnd",300);
            var side = rail("s","fork","sideEnd",sideLength);
            var x = gate(approach,10,SignalKind.ENTRY);
            var m = gate(main,290,SignalKind.EXIT);
            var s = gate(side,sideLength-10,SignalKind.EXIT);
            var map = new SurveyRails(List.of(approach,main,side),List.of(x,m,s),Set.of("m->a-","s->a-"));
            var allowed = List.of(new Leg("a",0,20),new Leg("m",0,300),new Leg("s",0,sideLength));
            var result = StockMeasurements.correction(map,allowed,x,m,s).orElseThrow();
            assertEquals(300,result.mainToEntry()); assertEquals(sideLength,result.sidingToEntry());
            assertEquals(sideLength-300,result.correction());
            assertTrue(StockMeasurements.correction(map,allowed,x,m,null).isEmpty());
        }
    }

    @Test void missingAllowedCorridorDoesNotBorrowAnotherLineOrInventZero() {
        var approach = rail("a","start","fork",20); var main = rail("m","fork","mainEnd",300);
        var side = rail("s","fork","sideEnd",380);
        var x = gate(approach,10,SignalKind.ENTRY); var m = gate(main,290,SignalKind.EXIT); var s = gate(side,370,SignalKind.EXIT);
        var map = new SurveyRails(List.of(approach,main,side),List.of(x,m,s),Set.of("m->a-","s->a-"));
        assertTrue(StockMeasurements.correction(map,List.of(new Leg("a",0,20),new Leg("m",0,300)),x,m,s).isEmpty());
    }

    @Test void measurementTakesShortestPermittedTrackPathRatherThanFirstOrSavedDetour() {
        var approach = rail("a","start","fork",20); var main = rail("m","fork","mainEnd",300);
        var longWay = rail("long","fork","sideFork",200); var shortWay = rail("short","fork","sideFork",100);
        var side = rail("s","sideFork","sideEnd",100);
        var x = gate(approach,10,SignalKind.ENTRY); var m = gate(main,290,SignalKind.EXIT); var sideExit = gate(side,90,SignalKind.EXIT);
        var map = new SurveyRails(List.of(approach,main,longWay,shortWay,side),List.of(x,m,sideExit),
                Set.of("m->a-","s->long-","s->short-","long->a-","short->a-"));
        var allowed = List.of(new Leg("a",0,20),new Leg("m",0,300),new Leg("long",0,200),new Leg("s",0,100),new Leg("short",0,100));
        var measurement = StockMeasurements.correction(map,allowed,x,m,sideExit).orElseThrow();
        assertEquals(300,measurement.mainToEntry()); assertEquals(200,measurement.sidingToEntry());
        assertEquals(-100,measurement.correction());
    }

    @Test void oppositeDirectionsMeasureTheirOwnExitAndEntryIdentities() {
        var docs = LkjStockImportTest.papers(180); var d = docs.getFirst();
        var side = d.map.rails.stream().filter(r -> r.edge().equals("s0")).findFirst().orElseThrow();
        var gates = d.map.gates.stream().map(g -> g.point().edge().equals("s0") && !g.forward()
                ? new Gate(side.point(30),false,g.kind(),g.id(),g.number()) : g).toList();
        d.map = new SurveyRails(d.map.rails,gates,d.map.turns);
        var p = LkjSurveyImportTest.append(cn.kycraft.kuayue.driving.data.LkjData.Project.empty("双向"),docs);
        var j = p.journeys().getFirst();
        var down = p.route(j.downRouteId()).orElseThrow().tracks().stream().filter(t -> t.stationId().equals(d.station) && !t.mainLine()).findFirst().orElseThrow();
        var up = p.route(j.upRouteId()).orElseThrow().tracks().stream().filter(t -> t.stationId().equals(d.station) && !t.mainLine()).findFirst().orElseThrow();
        assertEquals(down.stockId(),up.stockId()); assertEquals(80,down.correctionDistance()); assertEquals(60,up.correctionDistance());
        assertNotEquals(down.entrySignalId(),up.entrySignalId()); assertNotEquals(down.exitSignalId(),up.exitSignalId());
    }

    static Rail rail(String id,String a,String b,double length) { return new Rail(id,a,b,0,length,List.of(Vec3.ZERO,new Vec3(length,0,0))); }
    static Gate gate(Rail r,double at,SignalKind kind) { return new Gate(r.point(at),true,kind,UUID.randomUUID(),r.edge()); }
}
