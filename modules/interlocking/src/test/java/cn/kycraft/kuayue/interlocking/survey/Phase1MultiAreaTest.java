package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.AreaKind;
import cn.kycraft.kuayue.interlocking.plan.SwitchZones;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.*;

public class Phase1MultiAreaTest {
    private static List<CombinationTemplate.Pack> standard;

    @BeforeAll
    static void loadTemplates() throws Exception {
        standard = Station6502Test.standardPacks();
    }

    public static SurveyDocument qinghe(String name, double zOffset, String sigPrefix)
            throws Exception {
        var file = Path.of("src/test/resources/fixtures/qinghe/清河列车进路.nbt");
        var src =
                HistoricalDesignFixture.read(
                                NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()))
                        .sheets
                        .getFirst();
        var doc = new SurveyDocument();
        doc.id = UUID.randomUUID();
        doc.station = UUID.randomUUID();
        doc.dimension = src.dimension;
        doc.name = name;
        String edgePrefix = sigPrefix.isEmpty() ? "" : sigPrefix + "_";
        var rails = new ArrayList<Rail>();
        for (var r : src.map.rails) {
            var shape = r.shape().stream().map(v -> v.add(0, 0, zOffset)).toList();
            rails.add(
                    new Rail(
                            edgePrefix + r.edge(),
                            edgePrefix + r.a(),
                            edgePrefix + r.b(),
                            r.lo(),
                            r.hi(),
                            shape));
        }
        var gates = new ArrayList<Gate>();
        for (var g : src.map.gates) {
            var pt =
                    new Point(
                            edgePrefix + g.point().edge(),
                            g.point().at(),
                            g.point().xyz().add(0, 0, zOffset));
            gates.add(
                    new Gate(
                            pt,
                            g.forward(),
                            g.kind(),
                            UUID.randomUUID(),
                            sigPrefix + g.number(),
                            g.configuration()));
        }
        var insulators = new ArrayList<Insulator>();
        for (var ins : src.map.insulators) {
            var pt =
                    new Point(
                            edgePrefix + ins.point().edge(),
                            ins.point().at(),
                            ins.point().xyz().add(0, 0, zOffset));
            insulators.add(new Insulator(pt, UUID.randomUUID()));
        }
        var turns = new LinkedHashSet<String>();
        for (var t : src.map.turns) {
            if (edgePrefix.isEmpty()) {
                turns.add(t);
            } else {
                int arrow = t.indexOf('>');
                String left = edgePrefix + t.substring(0, arrow);
                String right = edgePrefix + t.substring(arrow + 1);
                turns.add(left + ">" + right);
            }
        }
        var forks = new LinkedHashMap<String, MeasuredFork>();
        src.map.forks.forEach(
                (node, f) ->
                        forks.put(
                                edgePrefix + node,
                                new MeasuredFork(
                                        edgePrefix + f.vertex(),
                                        f.exits().stream().map(e -> edgePrefix + e).toList(),
                                        f.normal(),
                                        f.fitted())));
        doc.map = new SurveyRails(rails, gates, insulators, turns, forks);
        for (var g : doc.map.gates)
            if (g.entry() && g.terminal() == null) CorridorFixtures.wire(doc, g.number(), null);
        for (var s : src.stocks()) {
            var copy = s.copy();
            copy.id = UUID.randomUUID();
            if (s.point != null)
                copy.point =
                        new Point(
                                edgePrefix + s.point.edge(),
                                s.point.at(),
                                s.point.xyz().add(0, 0, zOffset));
            if (!s.pins.isEmpty())
                copy.pins =
                        s.pins.stream()
                                .map(
                                        pt ->
                                                new Point(
                                                        edgePrefix + pt.edge(),
                                                        pt.at(),
                                                        pt.xyz().add(0, 0, zOffset)))
                                .toList();
            if (!s.path.isEmpty())
                copy.path =
                        s.path.stream()
                                .map(l -> new Leg(edgePrefix + l.edge(), l.from(), l.to()))
                                .toList();
            doc.stocks.add(copy);
        }
        return doc;
    }

    public static InterlockingProject configured(
            List<SurveyDocument> docs, List<UUID> managedAreas) {
        var edits = new InterlockingProject.Edits();
        edits.station.managedAreas.addAll(managedAreas);
        var p = new InterlockingProject(docs, edits);
        for (var e : p.station.ends.values()) {
            p.station.configure(
                    e.gate(),
                    new StationDesign.Profile(
                            e.layout() == StationDesign.LineLayout.UNKNOWN
                                    ? StationDesign.LineLayout.DOUBLE
                                    : e.layout(),
                            StationDesign.Use.BOTH,
                            StationDesign.BlockEquipment.AUTO_FOUR,
                            StationDesign.Detection.TRACK_CIRCUIT,
                            StationDesign.BlockMode.AUTOMATIC,
                            true,
                            false));
        }
        p.rebuild();
        return p;
    }

    private static SurveyDocument.Route routeBetween(
            SurveyDocument doc, UUID line, boolean up, String from, String to) {
        var a =
                doc.map.gates.stream()
                        .filter(g -> from.equals(g.number()))
                        .findFirst()
                        .orElseThrow()
                        .point();
        var b =
                doc.map.gates.stream()
                        .filter(g -> to.equals(g.number()))
                        .findFirst()
                        .orElseThrow()
                        .point();
        var r =
                new SurveyDocument.Route(
                        new RouteService(
                                line,
                                up ? RouteService.Direction.UP : RouteService.Direction.DOWN,
                                0));
        r.adopted = new SurveyDocument.RoutePlan();
        r.adopted.start = new SurveyDocument.Waypoint(a);
        r.adopted.end = new SurveyDocument.Waypoint(b);
        r.adopted.path = doc.map.path(List.of(a, b));
        assertFalse(r.path().isEmpty());
        Station6502Test.markEnds(r);
        return r;
    }

    private static String signalId(InterlockingProject p, String number) {
        return p.plan.signals.entrySet().stream()
                .filter(e -> e.getValue().number().equals(number))
                .findFirst()
                .orElseThrow()
                .getKey();
    }

    private static Rail straight(String edge, String a, String b, double x1, double x2, double z) {
        return new Rail(
                edge,
                a,
                b,
                0,
                Math.abs(x2 - x1),
                List.of(new Vec3(x1, 64, z), new Vec3(x2, 64, z)));
    }

    private static void connect(Set<String> turns, Rail a, boolean aPos, Rail b, boolean bPos) {
        turns.add(a.edge() + (aPos ? "+" : "-") + ">" + b.edge() + (bPos ? "+" : "-"));
        turns.add(b.edge() + (bPos ? "-" : "+") + ">" + a.edge() + (aPos ? "-" : "+"));
    }

    public static SurveyDocument pureInterval(String name) {
        var doc = new SurveyDocument();
        doc.id = UUID.randomUUID();
        doc.dimension = "minecraft:overworld";
        doc.name = name;
        var line = UUID.randomUUID();
        var approval = UUID.randomUUID();
        doc.lines.add(new SurveyDocument.Line(line, "干线", approval, "干线审批"));
        var r1 = straight("iv1", "ivn0", "ivn1", 0, 100, 0);
        var r2 = straight("iv2", "ivn1", "ivn2", 100, 200, 0);
        var r3 = straight("iv3", "ivn2", "ivn3", 200, 300, 0);
        var turns = new LinkedHashSet<String>();
        connect(turns, r1, true, r2, true);
        connect(turns, r2, true, r3, true);
        var gates =
                List.of(
                        new Gate(
                                r1.point(50),
                                true,
                                SignalKind.BLOCK,
                                UUID.randomUUID(),
                                "1",
                                SignalConfiguration.Preset.PASSING.configuration()),
                        new Gate(
                                r2.point(50),
                                true,
                                SignalKind.BLOCK,
                                UUID.randomUUID(),
                                "3",
                                SignalConfiguration.Preset.PASSING.configuration()),
                        new Gate(
                                r3.point(50),
                                true,
                                SignalKind.BLOCK,
                                UUID.randomUUID(),
                                "5",
                                SignalConfiguration.Preset.PASSING.configuration()));
        var insulators =
                List.of(
                        new Insulator(r1.point(50), UUID.randomUUID()),
                        new Insulator(r2.point(50), UUID.randomUUID()),
                        new Insulator(r3.point(50), UUID.randomUUID()));
        doc.map = new SurveyRails(List.of(r1, r2, r3), gates, insulators, turns);
        var route = new SurveyDocument.Route(new RouteService(line, RouteService.Direction.DOWN, 0));
        route.adopted = new SurveyDocument.RoutePlan();
        route.adopted.start = new SurveyDocument.Waypoint(r1.point(0));
        route.adopted.end = new SurveyDocument.Waypoint(r3.point(100));
        route.adopted.path =
                List.of(new Leg("iv1", 0, 100), new Leg("iv2", 0, 100), new Leg("iv3", 0, 100));
        Station6502Test.markEnds(route);
        doc.routes.add(route);
        return doc;
    }

    /** Adds a minimal 1-SwitchZone station layout (two throats linked by a non-stock runaround). */
    private static void addConnectedYard(
            List<Rail> rails,
            List<Gate> gates,
            List<Insulator> insulators,
            Set<String> turns,
            Map<String, MeasuredFork> forks,
            List<SurveyDocument.Stock> stocks,
            double zOffset,
            String prefix,
            boolean twoApproaches,
            UUID approvalA,
            UUID approvalB,
            List<SurveyDocument.Line> lines,
            List<SurveyDocument.Route> routes) {
        String p = prefix;
        var entryCfg = SignalConfiguration.Preset.ENTRY.configuration();
        var exitCfg = SignalConfiguration.Preset.EXIT.configuration();

        var w1 = straight(p + "w1", p + "wa", p + "p1", 0, 40, zOffset);
        var mainW = straight(p + "mw", p + "p1", p + "s1w", 40, 80, zOffset);
        var stock = straight(p + "stk", p + "s1w", p + "s1e", 80, 160, zOffset);
        var mainE = straight(p + "me", p + "s1e", p + "p2", 160, 200, zOffset);
        var e1 = straight(p + "e1", p + "p2", p + "ea", 200, 240, zOffset);
        var byW =
                new Rail(
                        p + "byw",
                        p + "p1",
                        p + "bm",
                        0,
                        Math.hypot(80, 20),
                        List.of(new Vec3(40, 64, zOffset), new Vec3(120, 64, zOffset + 20)));
        var byE =
                new Rail(
                        p + "bye",
                        p + "bm",
                        p + "p2",
                        0,
                        Math.hypot(80, 20),
                        List.of(new Vec3(120, 64, zOffset + 20), new Vec3(200, 64, zOffset)));

        rails.addAll(List.of(w1, mainW, stock, mainE, e1, byW, byE));
        connect(turns, w1, true, mainW, true);
        connect(turns, w1, true, byW, true);
        connect(turns, mainW, true, stock, true);
        connect(turns, stock, true, mainE, true);
        connect(turns, mainE, true, e1, true);
        connect(turns, byW, true, byE, true);
        connect(turns, byE, true, e1, true);
        forks.put(p + "p1", new MeasuredFork(p + "p1", List.of(p + "mw", p + "byw"), 0, 1));
        forks.put(p + "p2", new MeasuredFork(p + "p2", List.of(p + "me", p + "bye"), 0, 1));

        insulators.add(new Insulator(stock.point(10), UUID.randomUUID()));
        insulators.add(new Insulator(stock.point(stock.hi() - 10), UUID.randomUUID()));
        insulators.add(new Insulator(byW.point(byW.hi() / 2), UUID.randomUUID()));

        var stockDef = new SurveyDocument.Stock();
        stockDef.id = UUID.randomUUID();
        stockDef.name = p.isEmpty() ? "1" : "9";
        stockDef.point = stock.point(stock.hi() / 2);
        stockDef.path = List.of(new Leg(stock.edge(), 10, stock.hi() - 10));
        stocks.add(stockDef);

        if (twoApproaches) {
            var w2 =
                    new Rail(
                            p + "w2",
                            p + "wb",
                            p + "wa",
                            0,
                            Math.hypot(40, 15),
                            List.of(new Vec3(-40, 64, zOffset + 15), new Vec3(0, 64, zOffset)));
            var w0 = straight(p + "w0", p + "wc", p + "wa", -40, 0, zOffset);
            rails.addAll(List.of(w0, w2));
            connect(turns, w0, true, w1, true);
            connect(turns, w2, true, w1, true);
            forks.put(p + "wa", new MeasuredFork(p + "wa", List.of(p + "w0", p + "w2"), 0, 1));
            insulators.add(new Insulator(w1.point(w1.hi() / 2), UUID.randomUUID()));
            var gX1 =
                    new Gate(w0.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), p + "X1", entryCfg);
            var gX2 =
                    new Gate(w2.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), p + "X2", entryCfg);
            gates.addAll(List.of(gX1, gX2));
            UUID lineA = UUID.randomUUID();
            UUID lineB = UUID.randomUUID();
            lines.add(new SurveyDocument.Line(lineA, "甲线", approvalA, "甲方向"));
            lines.add(new SurveyDocument.Line(lineB, "乙线", approvalB, "乙方向"));
            var rA = new SurveyDocument.Route(new RouteService(lineA, RouteService.Direction.DOWN, 0));
            rA.adopted = new SurveyDocument.RoutePlan();
            rA.adopted.start = new SurveyDocument.Waypoint(gX1.point());
            rA.adopted.end = new SurveyDocument.Waypoint(stock.point(stock.hi() - 10));
            rA.adopted.path =
                    List.of(
                            new Leg(w0.edge(), 0, w0.hi()),
                            new Leg(w1.edge(), 0, w1.hi()),
                            new Leg(mainW.edge(), 0, mainW.hi()),
                            new Leg(stock.edge(), 0, stock.hi() - 10));
            var rB = new SurveyDocument.Route(new RouteService(lineB, RouteService.Direction.DOWN, 0));
            rB.adopted = new SurveyDocument.RoutePlan();
            rB.adopted.start = new SurveyDocument.Waypoint(gX2.point());
            rB.adopted.end = new SurveyDocument.Waypoint(stock.point(stock.hi() - 10));
            rB.adopted.path =
                    List.of(
                            new Leg(w2.edge(), 0, w2.hi()),
                            new Leg(w1.edge(), 0, w1.hi()),
                            new Leg(mainW.edge(), 0, mainW.hi()),
                            new Leg(stock.edge(), 0, stock.hi() - 10));
            Station6502Test.markEnds(rA);
            Station6502Test.markEnds(rB);
            routes.addAll(List.of(rA, rB));
        } else {
            gates.add(
                    new Gate(w1.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), p + "X", entryCfg));
        }
        gates.add(new Gate(stock.point(10), false, SignalKind.EXIT, UUID.randomUUID(), p + "S1", exitCfg));
        gates.add(
                new Gate(
                        stock.point(stock.hi() - 10),
                        true,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        p + "SE1",
                        exitCfg));
        gates.add(
                new Gate(e1.point(e1.hi()), false, SignalKind.ENTRY, UUID.randomUUID(), p + "S", entryCfg));
    }

    @Test
    void approvalIdMergesLinesIntoOneDirectionGroupWithIndependentOutlets() throws Exception {
        var doc = qinghe("清河", 0, "");
        var approval = UUID.randomUUID();
        var line1 = UUID.randomUUID();
        var line2 = UUID.randomUUID();
        doc.lines.add(new SurveyDocument.Line(line1, "京广客", approval, "京广干线"));
        doc.lines.add(new SurveyDocument.Line(line2, "京广货", approval, "京广干线"));
        doc.routes.add(routeBetween(doc, line1, false, "X", "SF"));
        doc.routes.add(routeBetween(doc, line2, true, "S", "XF"));

        var p = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        var groups = p.station.directionGroups();
        assertEquals(1, groups.size());
        var group = groups.getFirst();
        assertEquals(approval, group.key());
        assertEquals("京广干线", group.name());
        assertEquals(4, group.ends().size());

        String x = signalId(p, "X");
        String xf = signalId(p, "XF");
        p.station.configure(
                x,
                new StationDesign.Profile(
                        StationDesign.LineLayout.SINGLE,
                        StationDesign.Use.BOTH,
                        StationDesign.BlockEquipment.D64,
                        StationDesign.Detection.NONE,
                        StationDesign.BlockMode.SEMI_AUTOMATIC,
                        false,
                        false));
        assertEquals(StationDesign.BlockEquipment.D64, p.station.profile(x).equipment());
        assertEquals(StationDesign.BlockEquipment.UNKNOWN, p.station.profile(xf).equipment());

        p.station.configureGroup(
                group,
                new StationDesign.Profile(
                        StationDesign.LineLayout.DOUBLE,
                        StationDesign.Use.BOTH,
                        StationDesign.BlockEquipment.AUTO_FOUR,
                        StationDesign.Detection.TRACK_CIRCUIT,
                        StationDesign.BlockMode.AUTOMATIC,
                        true,
                        false));
        for (var end : group.ends()) {
            assertEquals(
                    StationDesign.BlockEquipment.AUTO_FOUR,
                    p.station.profile(end.gate()).equipment());
            assertTrue(p.station.profile(end.gate()).reverse());
        }

        var decoded = DesignFiles.decode(DesignFiles.encode(p));
        assertEquals(1, decoded.station.directionGroups().size());
        assertEquals(approval, decoded.station.directionGroups().getFirst().key());
        assertEquals("京广干线", decoded.station.directionGroups().getFirst().name());
    }

    @Test
    void standardTwoZoneStationHasNoThroatLabelsAndCompiles() throws Exception {
        var doc = qinghe("清河", 0, "");
        var p = configured(List.of(doc), List.of(doc.id));
        var area = doc.id.toString();
        var zones = SwitchZones.decompose(p.plan, area);
        assertEquals(2, zones.size());

        var built = Station6502.generate(p, standard).project();
        assertTrue(built.check().isEmpty(), () -> String.join("\n", built.check()));
        var panel = built.edits.panels.get(area);
        assertNotNull(panel);
        for (var el : panel.elements().values()) {
            assertFalse(el.name().contains("西咽喉"), el::name);
            assertFalse(el.name().contains("东咽喉"), el::name);
        }
        var fNames =
                built.edits.instances.entrySet().stream()
                        .filter(e -> built.edits.templates.get(e.getValue().template()).id.equals("F"))
                        .map(e -> built.name(e.getKey()))
                        .toList();
        assertEquals(2, fNames.size());
        for (var fn : fNames) {
            assertFalse(fn.contains("西咽喉"), fn);
            assertFalse(fn.contains("东咽喉"), fn);
        }
        assertEquals(1, RelayEquipmentPrintTest.panelCount(new RelayPlan(built)));
    }

    @Test
    void deadEndStationDecomposesToOneSwitchZoneAndOneCenteredPanel() {
        var doc = new SurveyDocument();
        doc.id = UUID.randomUUID();
        doc.dimension = "minecraft:overworld";
        doc.name = "尽头站";
        var w = straight("w", "wn", "p1", 0, 60, 0);
        var b1 = straight("b1", "p1", "s1", 60, 140, 0);
        var b2 =
                new Rail(
                        "b2",
                        "p1",
                        "s2",
                        0,
                        Math.hypot(80, 20),
                        List.of(new Vec3(60, 64, 0), new Vec3(140, 64, 20)));
        var turns = new LinkedHashSet<String>();
        connect(turns, w, true, b1, true);
        connect(turns, w, true, b2, true);
        var ins =
                List.of(
                        new Insulator(b1.point(20), UUID.randomUUID()),
                        new Insulator(b2.point(20), UUID.randomUUID()));
        var gates =
                List.of(
                        new Gate(
                                w.point(0),
                                true,
                                SignalKind.ENTRY,
                                UUID.randomUUID(),
                                "X",
                                SignalConfiguration.Preset.ENTRY.configuration()),
                        new Gate(
                                b1.point(20),
                                false,
                                SignalKind.EXIT,
                                UUID.randomUUID(),
                                "S1",
                                SignalConfiguration.Preset.EXIT.configuration()),
                        new Gate(
                                b2.point(20),
                                false,
                                SignalKind.EXIT,
                                UUID.randomUUID(),
                                "S2",
                                SignalConfiguration.Preset.EXIT.configuration()));
        doc.map = new SurveyRails(List.of(w, b1, b2), gates, ins, turns);
        for (var g : doc.map.gates)
            if (g.entry() && g.terminal() == null) CorridorFixtures.wire(doc, g.number(), null);
        for (int i = 0; i < 2; i++) {
            var b = i == 0 ? b1 : b2;
            var stk = new SurveyDocument.Stock();
            stk.id = UUID.randomUUID();
            stk.name = String.valueOf(i + 1);
            stk.point = b.point(50);
            stk.path = List.of(new Leg(b.edge(), 20, b.hi()));
            doc.stocks.add(stk);
        }

        var p = configured(List.of(doc), List.of(doc.id));
        String area = doc.id.toString();
        assertEquals(AreaKind.STATION, p.plan.areaKinds.get(area));
        var zones = SwitchZones.decompose(p.plan, area);
        assertEquals(1, zones.size());
        assertEquals("方向组合", zones.getFirst().name());
        var panel = Td5Layout.generate(doc, p.plan, p.edits.names, p.edits.paired, null, Map.of());
        long dsaCount =
                panel.elements().values().stream()
                        .filter(e -> e.name().contains("DSA"))
                        .count();
        assertEquals(1, dsaCount);
        var built = Station6502.generate(p, standard).project();
        assertEquals(List.of(), built.check());
        for (String code : List.of("F", "DY"))
            assertEquals(
                    1,
                    built.edits.instances.values().stream()
                            .filter(i -> built.edits.templates.get(i.template()).id.equals(code))
                            .count());
    }

    @Test
    void oneSwitchZoneConnectedYardAndMultiDirectionShareOneZone() {
        var doc = new SurveyDocument();
        doc.id = UUID.randomUUID();
        doc.dimension = "minecraft:overworld";
        doc.name = "共咽喉站";
        var rails = new ArrayList<Rail>();
        var gates = new ArrayList<Gate>();
        var ins = new ArrayList<Insulator>();
        var turns = new LinkedHashSet<String>();
        var forks = new LinkedHashMap<String, MeasuredFork>();
        var stocks = new ArrayList<SurveyDocument.Stock>();
        var approvalA = UUID.randomUUID();
        var approvalB = UUID.randomUUID();
        addConnectedYard(
                rails,
                gates,
                ins,
                turns,
                forks,
                stocks,
                0,
                "",
                true,
                approvalA,
                approvalB,
                doc.lines,
                doc.routes);
        doc.map = new SurveyRails(rails, gates, ins, turns, forks);
        for (var g : doc.map.gates)
            if (g.entry() && g.terminal() == null) CorridorFixtures.wire(doc, g.number(), null);
        doc.stocks.addAll(stocks);

        var p = configured(List.of(doc), List.of(doc.id));
        String area = doc.id.toString();
        var zones = SwitchZones.decompose(p.plan, area);
        assertEquals(1, zones.size());
        var groupKeys =
                p.station.directionGroups().stream()
                        .map(StationDesign.DirectionGroup::key)
                        .toList();
        assertEquals(3, groupKeys.size());
        assertTrue(groupKeys.containsAll(Set.of(approvalA, approvalB)));

        var built = Station6502.generate(p, standard).project();
        assertTrue(built.check().isEmpty(), () -> String.join("\n", built.check()));
        long fCount =
                built.edits.instances.values().stream()
                        .filter(i -> built.edits.templates.get(i.template()).id.equals("F"))
                        .count();
        assertEquals(1, fCount);
        assertEquals(1, RelayEquipmentPrintTest.panelCount(new RelayPlan(built)));
    }

    @Test
    void threeZoneStationCreatesThreeFThreeDyThreeRackButtonsAndCompiles() throws Exception {
        var doc = qinghe("三岔区站", 0, "");
        var rails = new ArrayList<>(doc.map.rails);
        var gates = new ArrayList<>(doc.map.gates);
        var ins = new ArrayList<>(doc.map.insulators);
        var turns = new LinkedHashSet<>(doc.map.turns);
        var forks = new LinkedHashMap<>(doc.map.forks);
        var stocks = new ArrayList<>(doc.stocks);
        var extraLines = new ArrayList<SurveyDocument.Line>();
        var extraRoutes = new ArrayList<SurveyDocument.Route>();
        addConnectedYard(
                rails,
                gates,
                ins,
                turns,
                forks,
                stocks,
                400,
                "Y",
                false,
                UUID.randomUUID(),
                UUID.randomUUID(),
                extraLines,
                extraRoutes);
        doc.map = new SurveyRails(rails, gates, ins, turns, forks);
        for (var g : doc.map.gates)
            if (g.entry() && g.terminal() == null) CorridorFixtures.wire(doc, g.number(), null);
        doc.stocks.clear();
        doc.stocks.addAll(stocks);

        var p = configured(List.of(doc), List.of(doc.id));
        String area = doc.id.toString();
        var zones = SwitchZones.decompose(p.plan, area);
        assertEquals(3, zones.size());
        assertEquals(
                List.of("岔区 1", "岔区 2", "岔区 3"),
                zones.stream().map(SwitchZones.SwitchZone::name).toList());

        var built = Station6502.generate(p, standard).project();
        assertTrue(built.check().isEmpty(), () -> String.join("\n", built.check()));
        long fCount =
                built.edits.instances.values().stream()
                        .filter(i -> built.edits.templates.get(i.template()).id.equals("F"))
                        .count();
        long dyCount =
                built.edits.instances.values().stream()
                        .filter(i -> built.edits.templates.get(i.template()).id.equals("DY"))
                        .count();
        assertEquals(3, fCount);
        assertEquals(3, dyCount);
        long dsaCount =
                built.edits.panels.get(area).elements().values().stream()
                        .filter(e -> e.name().contains("DSA"))
                        .count();
        assertEquals(3, dsaCount);
        assertEquals(1, RelayEquipmentPrintTest.panelCount(new RelayPlan(built)));
    }

    @Test
    void pureIntervalAutoDetectsAndProducesZeroZonesOrPanels() {
        var interval = pureInterval("甲乙区间");
        var p = new InterlockingProject(List.of(interval), new InterlockingProject.Edits());
        String area = interval.id.toString();
        assertEquals(AreaKind.INTERVAL, p.plan.areaKinds.get(area));
        assertTrue(SwitchZones.decompose(p.plan, area).isEmpty());

        var drawing = Station6502.generate(p, standard);
        var built = drawing.project();
        assertTrue(built.edits.panels.isEmpty());
        assertTrue(drawing.bus().isEmpty());
        long fOrDy =
                built.edits.instances.values().stream()
                        .filter(
                                i -> {
                                    String id = built.edits.templates.get(i.template()).id;
                                    return id.equals("F") || id.equals("DY");
                                })
                        .count();
        assertEquals(0, fOrDy);
        assertTrue(built.check().isEmpty(), () -> String.join("\n", built.check()));
    }

    @Test
    void multiStationSharedRoomGeneratesCompilesAndRoundTrips() throws Exception {
        var a = qinghe("甲站", 0, "A_");
        var b = qinghe("乙站", 300, "B_");
        var iv = pureInterval("甲乙区间");
        var p = configured(List.of(a, b, iv), List.of(a.id, b.id, iv.id));
        var built = Station6502.generate(p, standard).project();
        assertTrue(built.check().isEmpty(), () -> String.join("\n", built.check()));
        assertEquals(Set.of(a.id.toString(), b.id.toString()), built.edits.panels.keySet());
        assertFalse(built.edits.panels.containsKey(iv.id.toString()));

        var fNames =
                built.edits.instances.entrySet().stream()
                        .filter(e -> built.edits.templates.get(e.getValue().template()).id.equals("F"))
                        .map(e -> built.name(e.getKey()))
                        .toList();
        assertEquals(4, fNames.size());
        assertTrue(fNames.stream().anyMatch(n -> n.startsWith("甲站 ")));
        assertTrue(fNames.stream().anyMatch(n -> n.startsWith("乙站 ")));

        var decoded = DesignFiles.decode(DesignFiles.encode(built));
        assertEquals(List.of(a.id, b.id, iv.id), decoded.station.data.managedAreas);
        assertTrue(decoded.check().isEmpty(), () -> String.join("\n", decoded.check()));

        assertEquals(2, RelayEquipmentPrintTest.panelCount(new RelayPlan(decoded)));
    }

    @Test
    void mainLineRoutePreferredForBasicRouteSelection() {
        var doc = new SurveyDocument();
        doc.id = UUID.randomUUID();
        doc.dimension = "minecraft:overworld";
        doc.name = "正线优选站";
        var line = UUID.randomUUID();
        doc.lines.add(new SurveyDocument.Line(line, "正线", UUID.randomUUID(), "干线"));

        var w = straight("w", "wn", "p1", 0, 40, 0);
        var a1 = straight("a1", "p1", "p2", 40, 100, 0);
        var b1 =
                new Rail(
                        "b1",
                        "p1",
                        "bm",
                        0,
                        Math.hypot(30, 15),
                        List.of(new Vec3(40, 64, 0), new Vec3(70, 64, 15)));
        var b2 =
                new Rail(
                        "b2",
                        "bm",
                        "p2",
                        0,
                        Math.hypot(30, 15),
                        List.of(new Vec3(70, 64, 15), new Vec3(100, 64, 0)));
        var e = straight("e", "p2", "en", 100, 140, 0);
        var turns = new LinkedHashSet<String>();
        connect(turns, w, true, a1, true);
        connect(turns, w, true, b1, true);
        connect(turns, a1, true, e, true);
        connect(turns, b1, true, b2, true);
        connect(turns, b2, true, e, true);
        var x =
                new Gate(
                        w.point(0),
                        true,
                        SignalKind.ENTRY,
                        UUID.randomUUID(),
                        "X",
                        SignalConfiguration.Preset.ENTRY.configuration());
        var s =
                new Gate(
                        e.point(e.hi()),
                        true,
                        SignalKind.EXIT,
                        UUID.randomUUID(),
                        "S",
                        SignalConfiguration.Preset.EXIT.configuration());
        doc.map = new SurveyRails(List.of(w, a1, b1, b2, e), List.of(x, s), turns);

        var rMain = new SurveyDocument.Route(new RouteService(line, RouteService.Direction.DOWN, 0));
        rMain.adopted = new SurveyDocument.RoutePlan();
        rMain.adopted.start = new SurveyDocument.Waypoint(x.point());
        rMain.adopted.end = new SurveyDocument.Waypoint(s.point());
        rMain.adopted.path =
                List.of(
                        new Leg("w", 0, w.hi()),
                        new Leg("b1", 0, b1.hi()),
                        new Leg("b2", 0, b2.hi()),
                        new Leg("e", 0, e.hi()));
        Station6502Test.markEnds(rMain);
        doc.routes.add(rMain);

        var pWithMain = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        String chosenMain =
                pWithMain.edits.basic.values().stream()
                        .filter(id -> pWithMain.plan.ways.get(id).from().equals(signalId(pWithMain, "X")))
                        .findFirst()
                        .orElseThrow();
        assertTrue(
                pWithMain.plan.ways.get(chosenMain).spans().stream()
                        .anyMatch(sp -> pWithMain.plan.spanRange(sp).rail().edge().equals("b1")));

        rMain.adopted.pending = true;
        var pPending = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        String chosenFallback =
                pPending.edits.basic.values().stream()
                        .filter(id -> pPending.plan.ways.get(id).from().equals(signalId(pPending, "X")))
                        .findFirst()
                        .orElseThrow();
        assertTrue(
                pPending.plan.ways.get(chosenFallback).spans().stream()
                        .anyMatch(sp -> pPending.plan.spanRange(sp).rail().edge().equals("a1")));
    }
}
