package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.interlocking.survey.RailwaySnapshot.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.RouteService;
import cn.kycraft.kuayue.interlocking.survey.PaperMileage;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.*;

class SurveyLinesOverlapTest {
    private final UUID line = UUID.randomUUID();

    private static Point point(double x) {
        return new Point("rail", x, new Vec3(x, 0, 0));
    }

    private Part station(int from, int to, int centre, int stockCentre) {
        var stock = new Stock(UUID.randomUUID(), "I", point(stockCentre), false,
                List.of(new Leg("rail", stockCentre + 50, stockCentre - 50)));
        var mark = new Location(UUID.randomUUID(), "站中心", point(centre), false, null);
        var route = new Route(UUID.randomUUID(), new RouteService(line, false, 0),
                point(from), point(to), List.of(new Leg("rail", from, to)), List.of(),
                List.of(mark), Set.of(), PaperMileage.between(List.of(new Leg("rail", from, to)), from * 1000L, to * 1000L), List.of(), List.of());
        var area = new Area(UUID.randomUUID(), UUID.randomUUID(), "车站", "minecraft:overworld",
                null, List.of(new Line(line, "乙线", null, "")), List.of(stock), List.of(mark), List.of(route));
        return new Part(area, route);
    }

    @Test
    void changingCardsAtOneCentreKeepsBothLocalLinesAndTheThroughDistance() throws Exception {
        var lines = SurveyLines.read(cn.kycraft.kuayue.interlocking.survey.DiagramAtlas.transfer());
        assertEquals(3, lines.size());
        var through = lines.stream().filter(l -> l.stations().size() == 3).toList();
        assertEquals(1, through.size());
        var path = through.getFirst();
        assertEquals(List.of("甲", "乙", "丙"), path.stations().stream().map(s -> s.name()).toList());
        assertEquals(List.of(100d, 100d), path.sections().stream().map(s -> s.downMetres()).toList());
    }

    @Test
    void routeStartsBeyondStockLabelButUsesTheLast25Metres() {
        var next = station(100, 300, 200, 200);
        var path = SurveyLines.resolve(List.of(station(25, 100, 25, 0), next)).getFirst();
        assertEquals(0, path.stations().getFirst().downTrack());
        assertEquals(175, path.sections().getFirst().downMetres());
        assertThrows(IllegalArgumentException.class,
                () -> SurveyLines.resolve(List.of(station(50, 100, 50, 0), next)));
    }
}
