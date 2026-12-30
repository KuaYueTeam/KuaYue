package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import cn.kycraft.kuayue.driving.data.LkjData;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits;
import cn.kycraft.kuayue.driving.survey.LkjSurveyImport;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** A single line with a measured 20 m detour on track 3 at each station. */
public final class ThreeStationSurvey {
    private ThreeStationSurvey() {}

    public static LkjData.Project project() {
        var line = UUID.randomUUID();
        var docs = List.of(station(line, 0, "甲"), station(line, 1, "乙"), station(line, 2, "丙"));
        var options = LkjSurveyImport.options(docs).stream().filter(o -> o.length() == 3000).toList();
        var up = options.stream().filter(o -> o.direction() == LkjData.LineDirection.UP).findFirst().orElseThrow();
        var down = options.stream().filter(o -> o.direction() == LkjData.LineDirection.DOWN).findFirst().orElseThrow();
        var project = LkjSurveyImport.append(LkjSurveyImportTest.reviewed(LkjData.Project.empty("三站"), docs),
                up.id(), down.id(), "甲乙丙");
        for (var r : project.routes()) {
            project = LkjProjectEdits.edit(project, r.id(), LkjProjectEdits.Kind.LIMIT, -1,
                    Map.of("from", "0", "to", Double.toString(r.length()), "kmh", "100"));
        }
        return project;
    }

    private static SurveyDocument station(UUID line, int n, String name) {
        var d = SurveyFixtures.document(line);
        d.station = UUID.randomUUID();
        d.name = name;
        int x = n * 1000;
        var approach = SurveyFixtures.rail("j" + n, 500, 700, "a" + n, "f" + n, x, x + 200);
        var main = SurveyFixtures.rail("m" + n, 0, 300, "f" + n, "g" + n, x + 200, x + 500);
        var side = new Rail("s" + n, main.a(), main.b(), 0, 320,
                List.of(new Vec3(x + 200, 0, 0), new Vec3(x + 270, 0, Math.sqrt(1500)),
                        new Vec3(x + 350, 0, Math.sqrt(1500)), new Vec3(x + 430, 0, Math.sqrt(1500)),
                        new Vec3(x + 500, 0, 0)));
        var tail = SurveyFixtures.rail("j" + (n + 1), 0, 500, "g" + n, "a" + (n + 1), x + 500, x + 1000);
        var gates = new ArrayList<Gate>();
        gates.add(new Gate(approach.point(550), true, SignalKind.BLOCK, UUID.randomUUID(), "A" + name));
        gates.add(new Gate(approach.point(600), true, SignalKind.ENTRY, UUID.randomUUID(), "X" + name));
        gates.add(new Gate(tail.point(100), false, SignalKind.ENTRY, UUID.randomUUID(), "S" + name));
        gates.add(new Gate(tail.point(200), true, SignalKind.BLOCK, UUID.randomUUID(), "T" + name));
        var turns = new HashSet<String>();
        for (var rail : List.of(main, side)) {
            var stock = new Stock();
            stock.name = rail == main ? "1" : "3";
            stock.point = rail.point(rail.hi() / 2);
            stock.path = List.of(new Leg(rail.edge(), 50, rail.hi() - 50));
            d.stocks.add(stock);
            d.centres.add(new Located(stock.point));
            gates.add(new Gate(rail.point(50), false, SignalKind.EXIT, UUID.randomUUID(), "S" + stock.name + name));
            gates.add(new Gate(rail.point(rail.hi() - 50), true, SignalKind.EXIT, UUID.randomUUID(), "X" + stock.name + name));
            turns.add(approach.edge() + "+>" + rail.edge() + "+");
            turns.add(rail.edge() + "+>" + tail.edge() + "+");
            turns.add(tail.edge() + "->" + rail.edge() + "-");
            turns.add(rail.edge() + "->" + approach.edge() + "-");
        }
        d.map = new SurveyRails(List.of(approach, main, side, tail), gates,
                List.of(new Insulator(tail.point(200), UUID.randomUUID())), turns);
        var route = new Route(new RouteService(line, true, 0));
        route.adopted = new RoutePlan();
        route.adopted.path = List.of(new Leg(approach.edge(), 500, 700), new Leg(main.edge(), 0, 300),
                new Leg(tail.edge(), 0, 500));
        route.adopted.start = new Waypoint(approach.point(500));
        route.adopted.end = new Waypoint(tail.point(500));
        route.mileage.add(SurveyFixtures.mark(route.startPoint(), x * 1000L));
        route.mileage.add(SurveyFixtures.mark(route.endPoint(), (x + 1000L) * 1000));
        d.routes.add(route);
        return d;
    }
}
