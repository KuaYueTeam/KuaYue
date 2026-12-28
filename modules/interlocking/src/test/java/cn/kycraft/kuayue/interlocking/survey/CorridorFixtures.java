package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyDocument.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Shared two-station + shared-interval corridor fixture for block-system tests. */
public final class CorridorFixtures {
    private CorridorFixtures() {}

    public static List<SurveyDocument> corridorSheets(boolean withAxles, int extraAxlesOnA) {
        UUID line = UUID.randomUUID();
        var docA = SurveyFixtures.document(line);
        docA.station = UUID.randomUUID();
        docA.name = "甲站";
        docA.dimension = "minecraft:overworld";
        var aw = SurveyFixtures.rail("aw", 0, 30, "aw0", "af1", 0, 30);
        var a1g = SurveyFixtures.rail("a1g", 0, 60, "af1", "af2", 30, 90);
        var a2g =
                new Rail(
                        "a2g",
                        "af1",
                        "af2",
                        0,
                        75,
                        List.of(
                                new Vec3(30, 0, 0),
                                new Vec3(42, 0, 16),
                                new Vec3(78, 0, 16),
                                new Vec3(90, 0, 0)));
        var am = SurveyFixtures.rail("main", 0, 20, "af2", "ae", 90, 110);
        var xa =
                new Gate(
                        aw.point(0),
                        true,
                        SignalKind.ENTRY,
                        UUID.randomUUID(),
                        "XA",
                        SignalConfiguration.Preset.ENTRY.configuration());
        var x1a =
                new Gate(
                        a1g.point(20),
                        false,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "X1A",
                        SignalConfiguration.Preset.EXIT.configuration());
        var s1a =
                new Gate(
                        a1g.point(46),
                        true,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "S1A",
                        SignalConfiguration.Preset.EXIT.configuration());
        var x2a =
                new Gate(
                        a2g.point(28),
                        false,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "X2A",
                        SignalConfiguration.Preset.EXIT.configuration());
        var s2a =
                new Gate(
                        a2g.point(47),
                        true,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "S2A",
                        SignalConfiguration.Preset.EXIT.configuration());
        var sfa =
                new Gate(
                        am.point(20),
                        false,
                        SignalKind.ENTRY,
                        UUID.randomUUID(),
                        "SFA",
                        SignalConfiguration.Preset.ENTRY.configuration());
        var axlesA = new ArrayList<AxlePoint>();
        if (withAxles) {
            axlesA.add(new AxlePoint(am.point(19.5), true, UUID.randomUUID()));
            for (int i = 0; i < extraAxlesOnA; i++) {
                axlesA.add(new AxlePoint(am.point(18.5 - i), true, UUID.randomUUID()));
            }
        }
        docA.map =
                new SurveyRails(
                        List.of(aw, a1g, a2g, am),
                        List.of(xa, x1a, s1a, x2a, s2a, sfa),
                        List.of(
                                new Insulator(a1g.point(20), UUID.randomUUID()),
                                new Insulator(a1g.point(46), UUID.randomUUID()),
                                new Insulator(a2g.point(28), UUID.randomUUID()),
                                new Insulator(a2g.point(47), UUID.randomUUID()),
                                new Insulator(am.point(20), UUID.randomUUID())),
                        Set.of(
                                "aw+>a1g+",
                                "aw+>a2g+",
                                "a1g->aw-",
                                "a2g->aw-",
                                "a1g+>main+",
                                "a2g+>main+",
                                "main->a1g-",
                                "main->a2g-"),
                        Map.of(),
                        List.of(),
                        axlesA);
        addStock(
                docA,
                "1G",
                a1g.point(33),
                List.of(a1g.point(20), a1g.point(46)),
                List.of(new Leg("a1g", 20, 46)));
        addStock(
                docA,
                "2G",
                a2g.point(37.5),
                List.of(a2g.point(28), a2g.point(47)),
                List.of(new Leg("a2g", 28, 47)));
        addBothRoute(
                docA,
                line,
                List.of(new Leg("aw", 0, 30), new Leg("a1g", 0, 60), new Leg("main", 0, 20)),
                aw.point(0),
                am.point(20),
                10_000_000,
                10_110_000);

        var docI = SurveyFixtures.document(line);
        docI.name = "甲乙区间";
        docI.dimension = "minecraft:overworld";
        var ab = SurveyFixtures.rail("main", 20, 140, "ae", "bw", 110, 230);
        docI.map =
                new SurveyRails(
                        List.of(ab),
                        List.of(
                                new Gate(
                                        ab.point(20),
                                        false,
                                        SignalKind.ENTRY,
                                        UUID.randomUUID(),
                                        "SFA",
                                        SignalConfiguration.Preset.ENTRY.configuration()),
                                new Gate(
                                        ab.point(140),
                                        true,
                                        SignalKind.ENTRY,
                                        UUID.randomUUID(),
                                        "XB",
                                        SignalConfiguration.Preset.ENTRY.configuration())),
                        List.of(
                                new Insulator(ab.point(20), UUID.randomUUID()),
                                new Insulator(ab.point(140), UUID.randomUUID())),
                        Set.of(),
                        Map.of(),
                        List.of(),
                        List.of());
        addBothRoute(
                docI,
                line,
                List.of(new Leg("main", 20, 140)),
                ab.point(20),
                ab.point(140),
                10_110_000,
                10_230_000);

        var docB = SurveyFixtures.document(line);
        docB.station = UUID.randomUUID();
        docB.name = "乙站";
        docB.dimension = "minecraft:overworld";
        var bm = SurveyFixtures.rail("main", 140, 160, "bw", "bf1", 230, 250);
        var b1g = SurveyFixtures.rail("b1g", 0, 60, "bf1", "bf2", 250, 310);
        var b2g =
                new Rail(
                        "b2g",
                        "bf1",
                        "bf2",
                        0,
                        75,
                        List.of(
                                new Vec3(250, 0, 0),
                                new Vec3(262, 0, 16),
                                new Vec3(298, 0, 16),
                                new Vec3(310, 0, 0)));
        var be = SurveyFixtures.rail("be", 0, 30, "bf2", "be0", 310, 340);
        var xb =
                new Gate(
                        bm.point(140),
                        true,
                        SignalKind.ENTRY,
                        UUID.randomUUID(),
                        "XB",
                        SignalConfiguration.Preset.ENTRY.configuration());
        var x1b =
                new Gate(
                        b1g.point(20),
                        false,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "X1B",
                        SignalConfiguration.Preset.EXIT.configuration());
        var s1b =
                new Gate(
                        b1g.point(46),
                        true,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "S1B",
                        SignalConfiguration.Preset.EXIT.configuration());
        var x2b =
                new Gate(
                        b2g.point(28),
                        false,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "X2B",
                        SignalConfiguration.Preset.EXIT.configuration());
        var s2b =
                new Gate(
                        b2g.point(47),
                        true,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "S2B",
                        SignalConfiguration.Preset.EXIT.configuration());
        var sfb =
                new Gate(
                        be.point(30),
                        false,
                        SignalKind.ENTRY,
                        UUID.randomUUID(),
                        "SFB",
                        SignalConfiguration.Preset.ENTRY.configuration());
        var axlesB =
                withAxles
                        ? List.of(new AxlePoint(bm.point(140.5), false, UUID.randomUUID()))
                        : List.<AxlePoint>of();
        docB.map =
                new SurveyRails(
                        List.of(bm, b1g, b2g, be),
                        List.of(xb, x1b, s1b, x2b, s2b, sfb),
                        List.of(
                                new Insulator(bm.point(140), UUID.randomUUID()),
                                new Insulator(b1g.point(20), UUID.randomUUID()),
                                new Insulator(b1g.point(46), UUID.randomUUID()),
                                new Insulator(b2g.point(28), UUID.randomUUID()),
                                new Insulator(b2g.point(47), UUID.randomUUID())),
                        Set.of(
                                "main+>b1g+",
                                "main+>b2g+",
                                "b1g->main-",
                                "b2g->main-",
                                "b1g+>be+",
                                "b2g+>be+",
                                "be->b1g-",
                                "be->b2g-"),
                        Map.of(),
                        List.of(),
                        axlesB);
        addStock(
                docB,
                "1G",
                b1g.point(33),
                List.of(b1g.point(20), b1g.point(46)),
                List.of(new Leg("b1g", 20, 46)));
        addStock(
                docB,
                "2G",
                b2g.point(37.5),
                List.of(b2g.point(28), b2g.point(47)),
                List.of(new Leg("b2g", 28, 47)));
        addBothRoute(
                docB,
                line,
                List.of(new Leg("main", 140, 160), new Leg("b1g", 0, 60), new Leg("be", 0, 30)),
                bm.point(140),
                be.point(30),
                10_230_000,
                10_340_000);
        wire(docA, "XA", null);
        wire(docA, "SFA", axlesA.isEmpty() ? null : axlesA.getFirst());
        wire(docB, "XB", docB.map.axleCounters.isEmpty() ? null : docB.map.axleCounters.getFirst());
        wire(docB, "SFB", null);
        syncIntervalBoundary(docI, docA, "SFA");
        syncIntervalBoundary(docI, docB, "XB");
        return List.of(docA, docB, docI);
    }

    public static void syncIntervalBoundary(
            SurveyDocument interval, SurveyDocument station, String number) {
        var source =
                station.map.gates.stream()
                        .filter(g -> number.equals(g.number()))
                        .findFirst()
                        .orElseThrow();
        var m = interval.map;
        var gates =
                m.gates.stream()
                        .map(
                                g ->
                                        !number.equals(g.number())
                                                ? g
                                                : new Gate(
                                                        g.point(),
                                                        g.forward(),
                                                        g.kind(),
                                                        source.id(),
                                                        g.number(),
                                                        g.configuration(),
                                                        source.terminal()))
                        .toList();
        interval.map =
                new SurveyRails(
                        m.rails, gates, m.insulators, m.turns, m.forks, m.divisions, m.axleCounters);
    }

    public static void removeTerminal(SurveyDocument doc, String number) {
        var m = doc.map;
        var gates = m.gates.stream().map(g -> !number.equals(g.number()) ? g :
                new Gate(g.point(), g.forward(), g.kind(), g.id(), g.number(), g.configuration())).toList();
        doc.map = new SurveyRails(m.rails, gates, m.insulators, m.turns, m.forks, m.divisions, m.axleCounters);
    }

    public static void wire(SurveyDocument doc, String number, AxlePoint head) {
        var m = doc.map;
        doc.map =
                new SurveyRails(
                        m.rails,
                        m.gates.stream()
                                .map(
                                        g ->
                                                !g.number().equals(number)
                                                        ? g
                                                        : new Gate(
                                                                g.point(),
                                                                g.forward(),
                                                                g.kind(),
                                                                g.id(),
                                                                g.number(),
                                                                g.configuration(),
                                                                new Terminal(
                                                                        UUID.randomUUID(),
                                                                        g.id(),
                                                                        head,
                                                                        head != null
                                                                                && head.forward()
                                                                                        != g
                                                                                                .forward())))
                                .toList(),
                        m.insulators,
                        m.turns,
                        m.forks,
                        m.divisions,
                        m.axleCounters);
    }

    public static void nameTerminal(SurveyDocument doc, String number, String name) {
        var m = doc.map;
        var gates = m.gates.stream().map(g -> !number.equals(g.number()) ? g :
                new Gate(g.point(), g.forward(), g.kind(), g.id(), g.number(), g.configuration(),
                        g.terminal().named(name))).toList();
        doc.map = new SurveyRails(m.rails, gates, m.insulators, m.turns, m.forks, m.divisions, m.axleCounters);
    }

    /** A head in the interval is surveyed both as a point and on B's own inbound terminal. */
    public static AxlePoint outsideHeadOnB(List<SurveyDocument> sheets) {
        var interval = sheets.getLast();
        var m = interval.map;
        var head = new AxlePoint(m.rails.getFirst().point(135), false, UUID.randomUUID());
        wire(sheets.get(1), "XB", head);
        interval.map = new SurveyRails(m.rails, m.gates, m.insulators, m.turns, m.forks, m.divisions, List.of(head));
        return head;
    }

    public static int mergedAxleCount(SurveyDocument a, SurveyDocument b) {
        return SheetMerge.merge(new StationSheet(a), new StationSheet(b), true)
                .map()
                .axleCounters
                .size();
    }

    private static void addStock(
            SurveyDocument doc, String name, Point center, List<Point> pins, List<Leg> path) {
        var s = new Stock();
        s.name = name;
        s.point = center;
        s.pins = pins;
        s.path = path;
        s.pending = false;
        doc.stocks.add(s);
    }

    private static void addBothRoute(
            SurveyDocument doc,
            UUID line,
            List<Leg> path,
            Point start,
            Point end,
            long startMm,
            long endMm) {
        var r = new Route(new RouteService(line, RouteService.Direction.BOTH, 0));
        r.adopted = new RoutePlan();
        r.adopted.path = path;
        r.adopted.start = new Waypoint(start);
        r.adopted.end = new Waypoint(end);
        r.mileage.add(SurveyFixtures.mark(start, startMm));
        r.mileage.add(SurveyFixtures.mark(end, endMm));
        doc.routes.add(r);
    }
}
