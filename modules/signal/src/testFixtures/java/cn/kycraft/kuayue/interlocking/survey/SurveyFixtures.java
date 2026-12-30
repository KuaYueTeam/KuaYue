package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Shared station data for consumer tests. No compiler or interlocking implementation. */
public final class SurveyFixtures {
    public static List<SurveyDocument> papers(boolean detour) {
        return papers(detour, false);
    }

    public static List<SurveyDocument> papers(boolean detour, boolean independentCards) {
        UUID line=UUID.randomUUID(), other=UUID.randomUUID();var result=new ArrayList<SurveyDocument>();
        for(int n=0;n<2;n++) {
            double lo=n==0?0:250,hi=lo+50;var d=document(line);d.station=UUID.randomUUID();d.name=n==0?"甲":"乙";
            var rail=rail("main",lo,hi,"p"+lo,"p"+hi,lo,hi);
            d.map=new SurveyRails(List.of(rail),List.of(gate(rail,lo,true,SignalKind.ENTRY),gate(rail,hi,false,SignalKind.ENTRY),
                    gate(rail,lo+10,false,SignalKind.EXIT),gate(rail,hi-10,true,SignalKind.EXIT)),Set.of());
            if (independentCards) d.lines.add(new Line(other, "共线乙线"));
            for(boolean up: independentCards ? List.of(false, true) : List.of(false)) {
                var r=new Route(new RouteService(up ? other : line, true, 0));r.adopted=new RoutePlan();
                r.adopted.path=List.of(new Leg("main",up?hi:lo,up?lo:hi));
                r.adopted.start=new Waypoint(rail.point(up?hi:lo));r.adopted.end=new Waypoint(rail.point(up?lo:hi));
                if (d.centres.isEmpty()) d.centres.add(new Located(rail.point((lo+hi)/2)));
                if (!independentCards || n == (up ? 1 : 0)) {
                    long km = up ? 20_000_000 : n == 0 ? 10_000_000 : 10_550_000;
                    r.mileage.add(mark(r.startPoint(), km));
                    r.mileage.add(mark(rail.point(lo + 25), km + (up ? -25_000 : 25_000)));
                }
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
        if (independentCards) d.lines.add(new Line(other, "共线乙线"));
        for(boolean up:independentCards ? List.of(false, true) : List.of(false)) {
            var annotation=new Route(new RouteService(up ? other : line, true, 0));
            annotation.mileage.add(mark(b.point(100),up?19_600_000:10_100_000));
            annotation.mileage.add(mark(b.point(200),up?19_900_000:10_500_000));
            d.routes.add(annotation);
        }
        result.add(d);return result;
    }

    public static SurveyDocument document(UUID line) { var d=new SurveyDocument();d.id=UUID.randomUUID();d.lines.add(new Line(line,"实测线"));return d; }

    public static Rail rail(String edge,double lo,double hi,String a,String b,double x,double y) {return new Rail(edge,a,b,lo,hi,List.of(new Vec3(x,0,0),new Vec3(y,0,0)));}

    public static Gate gate(Rail rail,double at,boolean forward,SignalKind kind) {return new Gate(rail.point(at),forward,kind,UUID.randomUUID(),rail.edge()+at);}

    public static MileageMark mark(Point point,long mm) {var m=new MileageMark();m.point=point;m.millimetres=mm;return m;}

    /** Parallel approaches of different lengths join just outside the exit signals. */
    public static SurveyDocument parallelApproaches() {
        var d = document(UUID.randomUUID());
        d.station = UUID.randomUUID();
        d.stationCode = "AA";
        var left = rail("in", 0, 20, "a", "fork", 0, 20);
        var fast = rail("straight", 0, 30, "fork", "join", 20, 50);
        var slow = rail("detour", 0, 50, "fork", "join", 20, 50);
        var stock = rail("stock", 0, 100, "join", "b", 50, 150);
        var end = rail("out", 0, 20, "b", "c", 150, 170);
        d.map = new SurveyRails(List.of(left, fast, slow, stock, end),
                List.of(gate(left, 0, true, SignalKind.ENTRY), gate(stock, 10, false, SignalKind.EXIT),
                        gate(stock, 90, true, SignalKind.EXIT), gate(end, 20, false, SignalKind.ENTRY)),
                Set.of("in+>straight+", "in+>detour+", "straight+>stock+", "detour+>stock+", "stock+>out+",
                        "out->stock-", "stock->straight-", "stock->detour-", "straight->in-", "detour->in-"));
        var s = new Stock();
        s.name = "I";
        s.point = stock.point(50);
        s.pins = List.of(s.point);
        s.path = List.of(new Leg("stock", 10, 90));
        d.stocks.add(s);
        d.selection.line = d.lines.getFirst().id();
        return d;
    }

    public static SurveyDocument station() {
        var doc = document(UUID.randomUUID());
        doc.station = UUID.randomUUID();
        doc.name = "乙站";
        var west = rail("west", 0, 30, "w", "fork", 0, 30);
        var main = rail("main", 0, 60, "fork", "e", 30, 90);
        var loop =
                new Rail(
                        "loop",
                        "fork",
                        "s",
                        0,
                        70,
                        List.of(new Vec3(30, 0, 0), new Vec3(90, 0, 15)));
        var x =
                new Gate(
                        west.point(0),
                        true,
                        SignalKind.ENTRY,
                        UUID.randomUUID(),
                        "X",
                        SignalConfiguration.Preset.ENTRY.configuration());
        doc.map =
                new SurveyRails(
                        List.of(west, main, loop),
                        List.of(
                                x,
                                gate(main, 55, true, SignalKind.EXIT),
                                gate(loop, 60, true, SignalKind.EXIT)),
                        List.of(
                                new Insulator(main.point(18), UUID.randomUUID()),
                                new Insulator(loop.point(20), UUID.randomUUID())),
                        Set.of("west+>main+", "west+>loop+"));
        return doc;
    }
}
