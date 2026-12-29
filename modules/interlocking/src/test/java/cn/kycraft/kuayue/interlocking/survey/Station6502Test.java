package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.cbi.CbiInterlockingTable;

import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.design.Departure6502;
import cn.kycraft.kuayue.interlocking.design.Station6502;
import cn.kycraft.kuayue.interlocking.design.StationDesign;
import cn.kycraft.kuayue.interlocking.design.StationDiff;
import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.nbt.*;

import org.junit.jupiter.api.*;

import java.nio.file.Path;
import java.util.*;
import java.util.function.UnaryOperator;

public class Station6502Test {
    private static List<CombinationTemplate.Pack> standard;

    @BeforeAll
    static void standard() throws Exception {
        standard = standardPacks();
    }

    public static List<CombinationTemplate.Pack> standardPacks() throws Exception {
        var standard = new ArrayList<CombinationTemplate.Pack>();
        for (String exercise : List.of("bus_dd", "bus_lxz", "bus_q")) {
            var t = CombinationLibraryTest.fixture(exercise);
            standard.add(CombinationTemplate.collect(t.uuid, Map.of(t.uuid, t)));
        }
        for (String code :
                "1lxf 2lxf 64d_b1 64d_b2 axle_block 64d_b3 64f_fb 64f_jb dd dual_light dx dxf dy entry_light exit_light f indication_break key_check l lxz q sdf sdz1 sdz2 shunt_light yx"
                        .split(" ")) {
            var t = CombinationLibraryTest.fixture("standard/" + code);
            standard.add(CombinationTemplate.collect(t.uuid, Map.of(t.uuid, t)));
        }
        return standard;
    }

    private static SurveyDocument sheet(String name) throws Exception {
        var file = Path.of("src/test/resources/fixtures/qinghe/" + name + ".nbt");
        return cn.kycraft.kuayue.interlocking.design.HistoricalDesignFixture.read(
                        NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()))
                .sheets
                .getFirst();
    }

    @Test
    void terminalRetrofitUpdatesOneExistingInterfaceOnlyAfterRescan() throws Exception {
        var doc = sheet("清河列车进路");
        var original = doc.freeze();
        var p = new InterlockingProject(List.of(original), new InterlockingProject.Edits());
        new StationDiff(p).apply();
        var gate = signal(p, "X");
        assertNull(p.station.terminal(gate));
        CorridorFixtures.wire(doc, "X", null);
        var revised = SurveyCapture.refresh(original.copyForRevision(), doc.map).freeze();
        var bytes = SurveyDocumentCodec.encodeScan(List.of(revised), null);
        var next = new InterlockingProject(SurveyScan.read(bytes), p.edits.copy());
        var diff = new StationDiff(next);
        assertEquals(original.id(), revised.id());
        assertNull(p.station.terminal(gate));
        assertTrue(diff.changes.stream().anyMatch(c -> c.subject().id().equals(gate)
                && c.description().contains("未采到端子箱") && c.description().contains("站间外线端子箱")));
        diff.apply();
        assertNotNull(next.station.terminal(gate));
        assertTrue(new StationDiff(next).changes.isEmpty());
        assertNull(p.station.terminal(gate));
    }

    private static InterlockingProject raw(SurveyDocument doc) {
        for (var g : doc.map.gates)
            if (g.entry() && g.terminal() == null)
                CorridorFixtures.wire(
                        doc,
                        g.number(),
                        doc.map.axleCounters.stream()
                                .filter(x -> x.point().equals(g.point()))
                                .findFirst()
                                .orElse(null));
        var p = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        // The surveyed Qinghe sheets contain no block-system declarations.
        boolean branch = doc.map.gates.stream().anyMatch(g -> g.number().equals("D3"));
        for (var e : p.station.ends.values()) {

            boolean semi = branch && p.plan.signals.get(e.gate()).number().equals("SF");
            p.station.configure(
                    e.gate(),
                    new StationDesign.Profile(
                            semi
                                    ? StationDesign.LineLayout.SINGLE
                                    : StationDesign.LineLayout.DOUBLE,
                            semi || e.use() == StationDesign.Use.UNKNOWN
                                    ? StationDesign.Use.BOTH
                                    : e.use(),
                            semi
                                    ? StationDesign.BlockEquipment.D64
                                    : StationDesign.BlockEquipment.AUTO_FOUR,
                            semi
                                    ? StationDesign.Detection.NONE
                                    : StationDesign.Detection.TRACK_CIRCUIT,
                            semi
                                    ? StationDesign.BlockMode.SEMI_AUTOMATIC
                                    : StationDesign.BlockMode.AUTOMATIC,
                            true,
                            false));
        }
        if (branch)
            for (var w : p.plan.ways.values())
                if (w.from().equals(signal(p, "X4")) && w.to().equals(signal(p, "SF")))
                    p.station.delete(w.id());
        p.rebuild();
        return p;
    }

    private static void replace(SurveyDocument doc, UnaryOperator<Gate> change) {
        var m = doc.map;
        doc.map =
                new SurveyRails(
                        m.rails,
                        m.gates.stream().map(change).toList(),
                        m.insulators,
                        m.turns,
                        m.forks,
                        m.divisions,
                        m.axleCounters);
    }

    private static String signal(InterlockingProject p, String label) {
        return p.plan.signals.entrySet().stream()
                .filter(e -> e.getValue().number().equals(label))
                .findFirst()
                .orElseThrow()
                .getKey();
    }

    private static boolean has(InterlockingProject p, String title) {
        return p.edits.instances.keySet().stream().anyMatch(k -> title.equals(p.name(k)));
    }

    public static void registerMainLines(SurveyDocument doc) {
        var line = UUID.randomUUID();
        doc.lines.add(new SurveyDocument.Line(line, "清河线"));
        route(doc, line, false, "X", "SF");
        route(doc, line, true, "S", "XF");
    }

    public static void registerSingleTrack(SurveyDocument doc) {
        var line = UUID.randomUUID();
        doc.lines.add(new SurveyDocument.Line(line, "单线"));
        var a =
                doc.map.gates.stream()
                        .filter(g -> "X".equals(g.number()))
                        .findFirst()
                        .orElseThrow()
                        .point();
        var b =
                doc.map.gates.stream()
                        .filter(g -> "SF".equals(g.number()))
                        .findFirst()
                        .orElseThrow()
                        .point();
        var r = new SurveyDocument.Route(new RouteService(line, RouteService.Direction.BOTH, 0));
        r.adopted = new SurveyDocument.RoutePlan();
        r.adopted.start = new SurveyDocument.Waypoint(a);
        r.adopted.end = new SurveyDocument.Waypoint(b);
        r.adopted.path = doc.map.path(List.of(a, b));
        assertFalse(r.path().isEmpty());
        r.mileage.add(SurveyFixtures.mark(a, 10_000_000));
        r.mileage.add(
                SurveyFixtures.mark(
                        b, 10_000_000 + Math.round(SurveyRails.length(r.adopted.path) * 1000)));
        doc.routes.add(r);
    }

    static void markEnds(SurveyDocument.Route route) {
        boolean up = route.service.direction() == RouteService.Direction.UP;
        long length = Math.round(SurveyRails.length(route.path()) * 1000);
        route.mileage.add(SurveyFixtures.mark(route.startPoint(), up ? length : 0));
        route.mileage.add(SurveyFixtures.mark(route.endPoint(), up ? 0 : length));
    }

    private static void route(SurveyDocument doc, UUID line, boolean up, String from, String to) {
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
        var r = new SurveyDocument.Route(new RouteService(line, up ? RouteService.Direction.UP : RouteService.Direction.DOWN, 0));
        r.adopted = new SurveyDocument.RoutePlan();
        r.adopted.start = new SurveyDocument.Waypoint(a);
        r.adopted.end = new SurveyDocument.Waypoint(b);
        r.adopted.path = doc.map.path(List.of(a, b));
        assertFalse(r.path().isEmpty());
        markEnds(r);
        doc.routes.add(r);
    }

    @Test
    void twoMeasuredBlocksPreannounceFlashingTurnoutOnTheRightCarrier() {
        var papers = SurveyFixtures.papers(false);
        var line = papers.getFirst().lines.getFirst().id();
        for (int i = 0; i < 2; i++) {
            var station = papers.get(i);
            double lo = i == 0 ? 0 : 250, hi = lo + 50;
            var rail = station.map.rails.getFirst();
            station.routes.clear();
            var both =
                    new SurveyDocument.Route(
                            new RouteService(line, RouteService.Direction.BOTH, 0));
            both.adopted = new SurveyDocument.RoutePlan();
            both.adopted.path = List.of(new SurveyRails.Leg("main", lo, hi));
            both.adopted.start = new SurveyDocument.Waypoint(rail.point(lo));
            both.adopted.end = new SurveyDocument.Waypoint(rail.point(hi));
            both.centres.add(new SurveyDocument.Located(rail.point((lo + hi) / 2)));
            both.mileage.add(SurveyFixtures.mark(rail.point(lo), 10_000_000 + Math.round(lo * 1000)));
            both.mileage.add(SurveyFixtures.mark(rail.point(hi), 10_000_000 + Math.round(hi * 1000)));
            station.routes.add(both);
        }
        var doc = papers.getLast();
        var map = doc.map;
        var r = map.rails.get(1);
        doc.routes.clear();
        var annotation =
                new SurveyDocument.Route(new RouteService(line, RouteService.Direction.BOTH, 0));
        annotation.mileage.add(SurveyFixtures.mark(r.point(100), 10_100_000));
        annotation.mileage.add(SurveyFixtures.mark(r.point(200), 10_200_000));
        doc.routes.add(annotation);
        var gates = new ArrayList<>(map.gates);
        gates.replaceAll(g -> g.kind() != SignalKind.ENTRY ? g
                : new Gate(g.point(),g.forward(),g.kind(),g.id(),g.number(),
                        SignalConfiguration.Preset.ENTRY.configuration()));
        doc.map = new SurveyRails(map.rails, gates,
                List.of(new Insulator(r.point(150), UUID.randomUUID())), map.turns);
        var edits = new InterlockingProject.Edits();
        edits.station.managedAreas.add(doc.id());
        var p = new InterlockingProject(papers, edits);
        var last = p.plan.ways.values().stream().filter(w -> w.block()
                && p.plan.signals.get(w.from()).kind() == SignalKind.BLOCK
                && p.plan.signals.get(w.to()).entry()).findFirst().orElseThrow();
        var prior = p.plan.ways.values().stream().filter(w -> w.block() && w.to().equals(last.from()))
                .findFirst().orElseThrow();
        var t = new DesignTrial(p);
        t.set(last.from(), "开放", LogicGraph.Value.ON);
        t.set(last.from(), "显示 L", LogicGraph.Value.ON);
        t.set(last.to(), "显示 H", LogicGraph.Value.OFF);
        t.set(last.to(), "显示 UUS", LogicGraph.Value.ON);
        assertEquals("无码", t.advance(p, "", null).trackCodes().get(last.tracks().getFirst()).get("下行"));
        t.set(prior.from(), "接收方向", LogicGraph.Value.OFF);
        t.set(last.to(), "接收方向", LogicGraph.Value.ON);
        var sent = t.advance(p,"",null).trackCodes();
        assertEquals("UUS", sent.get(last.tracks().getFirst()).get("下行"));
        assertEquals("U2S", sent.get(prior.tracks().getFirst()).get("下行"));
        assertNotEquals("U2S", sent.get(prior.tracks().getFirst()).get("上行"));

        String track = prior.tracks().getFirst();
        var manual = new LogicGraph();
        var off = manual.add(LogicGraph.Op.FALSE, "", "", 0, 0);
        var out = manual.add(LogicGraph.Op.RESULT, track, "U2S码条件", 120, 0);
        manual.wire(off.id, out, 0);
        p.edits.graphs.put(new InterlockingProject.Page(track, "U2S码条件").id(), manual);
        p.rebuild();
        var revised = new DesignTrial(p);
        revised.set(prior.from(), "接收方向", LogicGraph.Value.OFF);
        revised.set(last.to(), "接收方向", LogicGraph.Value.ON);
        revised.set(last.from(), "开放", LogicGraph.Value.ON);
        revised.set(last.from(), "显示 L", LogicGraph.Value.ON);
        revised.set(last.to(), "显示 H", LogicGraph.Value.OFF);
        revised.set(last.to(), "显示 UUS", LogicGraph.Value.ON);
        assertEquals("L", revised.advance(p, "", null).trackCodes().get(track).get("下行"));
    }

    @Test
    void twoTracksOfOneLineDoNotRequireDoubleGreen() throws Exception {
        var doc = sheet("清河列车进路");
        var line = UUID.randomUUID();
        doc.lines.add(new SurveyDocument.Line(line, "清河线"));
        route(doc, line, false, "X", "SF");
        route(doc, line, true, "S", "XF");
        replace(
                doc,
                g ->
                        g.number().equals("S3")
                                ? new Gate(
                                        g.point(),
                                        g.forward(),
                                        g.kind(),
                                        g.id(),
                                        "S3",
                                        SignalConfiguration.Template.DUAL_EXIT_SHUNT.layout())
                                : g);
        var source = raw(doc);
        var drawing = Station6502.generate(source, standard);
        var p = drawing.project();
        assertTrue(source.edits.buses.isEmpty());
        assertEquals(source.edits.paired, p.edits.paired);
        assertEquals(6, p.edits.paired.size());
        assertTrue(has(p, "1LXF S3"));
        assertFalse(has(p, "2LXF S3"));
        var id = signal(p, "S3");
        var lamps = p.graph(new InterlockingProject.Page(id, "output")).output().rows;
        assertTrue(lamps.stream().anyMatch(r -> r.code().equals("L1")));
        assertFalse(lamps.stream().anyMatch(r -> r.code().contains("L2")));
        var direction = p.fields(id).stream().filter(m -> m.id().startsWith("route_")).toList();
        assertEquals(
                List.of("反方向发车 · X"),
                direction.stream().map(InterlockingProject.Member::name).toList());
        var page = new InterlockingProject.Page(id, direction.getFirst().key());
        assertEquals(signal(p, "X"), p.edits.directionOutlets.get(page.id()));
        assertTrue(
                p.edits.departureOutlets.entrySet().stream()
                        .anyMatch(
                                e ->
                                        InterlockingProject.Page.parse(e.getKey())
                                                        .owner()
                                                        .equals(id)
                                                && e.getValue().equals(signal(p, "XF"))));
        var board = p.edits.panels.values().iterator().next();
        for (int i = 0; i < RouteIndicator.LENSES; i++) {
            var lens = Td5Layout.elementId(board.area(), id, RouteIndicator.lens(i));
            assertFalse(board.elements().containsKey(lens));
            assertTrue(board.fixtures().stream().noneMatch(f -> f.element().equals(lens)));
        }
        assertTrue(p.inputs(id).contains(RouteIndicator.feedback(1)));
        assertTrue(board.elements().containsKey(Td5Layout.elementId(board.area(), id, "绿")));
        assertTrue(board.elements().containsKey(Td5Layout.elementId(board.area(), id, "白")));
        assertFalse(p.schema(id).signalFeedback(List.of("U")).get("B"));
        assertDoesNotThrow(() -> new RelayPlan(p));
        assertThrows(IllegalArgumentException.class, () -> Station6502.generate(p, standard));
    }

    @Test
    void ordinaryExitAndTwoAspectHaveNoPhantomLamps() throws Exception {
        var doc = sheet("清河列车进路");
        var config = SignalConfiguration.Preset.EXIT.templates;
        replace(
                doc,
                g ->
                        g.kind() == SignalKind.EXIT
                                ? new Gate(
                                        g.point(),
                                        g.forward(),
                                        g.kind(),
                                        g.id(),
                                        g.number(),
                                        config.get(g.number().equals("S3") ? 3 : 0).layout())
                                : g);
        // Phase 3 requires every AUTO/STATION block end to match an axle-counter point on the
        // survey sheet; Qinghe historical NBT predates axle counters, so attach synthetic ones on X*.
        var axles = new ArrayList<>(doc.map.axleCounters);
        for (var g : doc.map.gates)
            if (g.kind() == SignalKind.ENTRY && g.number().startsWith("X"))
                axles.add(new AxlePoint(g.point(), g.forward(), UUID.randomUUID()));
        doc.map =
                new SurveyRails(
                        doc.map.rails,
                        doc.map.gates,
                        doc.map.insulators,
                        doc.map.turns,
                        doc.map.forks,
                        doc.map.divisions,
                        axles);
        var src = raw(doc);
        for (var e : src.station.ends.values())
            if (src.plan.signals.get(e.gate()).number().startsWith("X"))
                src.station.configure(
                        e.gate(),
                        new StationDesign.Profile(
                                StationDesign.LineLayout.SINGLE,
                                StationDesign.Use.BOTH,
                                StationDesign.BlockEquipment.D64,
                                StationDesign.Detection.AXLE_COUNTER,
                                StationDesign.BlockMode.AUTO_INTERSTATION,
                                false,
                                false));
        var p = Station6502.generate(src, standard).project();
        assertTrue(has(p, "1LXF S3"));
        var panel = p.edits.panels.values().iterator().next();
        for (var id : p.plan.of(InterlockingPlan.Kind.SIGNAL))
            if (p.plan.signals.get(id).kind() == SignalKind.EXIT) {
                assertFalse(
                        panel.elements().containsKey(Td5Layout.elementId(panel.area(), id, "DA")));
                assertTrue(
                        panel.elements().containsKey(Td5Layout.elementId(panel.area(), id, "绿")));
                assertFalse(
                        panel.elements().containsKey(Td5Layout.elementId(panel.area(), id, "白")));
                var codes =
                        p.graph(new InterlockingProject.Page(id, "output")).output().rows.stream()
                                .map(LogicGraph.Rule::code)
                                .toList();
                assertEquals(
                        p.plan.signals.get(id).number().startsWith("S")
                                ? List.of("L", "H")
                                : List.of("L+U", "L", "U", "H"),
                        codes);
            }
    }

    @Test
    void stubsAndDualHeadSurviveRoundTrip() throws Exception {
        var src = raw(sheet("清河调车与二方向"));
        var generated = Station6502.generate(src, standard).project();
        var p = DesignFiles.decode(DesignFiles.encode(generated));
        assertEquals(List.of(), p.check());
        assertTrue(has(p, "2LXF XII"));
        assertTrue(has(p, "1LXF X4"));
        assertTrue(has(p, "DX D1"));
        assertFalse(has(p, "DXF D1"));
        assertTrue(has(p, "DX D3"));
        assertFalse(has(p, "DXF D3"));
        for (String name : List.of("D1", "D3", "S3")) {
            var id = signal(p, name);
            var desk = p.edits.panels.values().iterator().next();
            String da = Td5Layout.elementId(desk.area(), id, "DA");
            assertTrue(
                    p.edits.graphs.values().stream()
                            .anyMatch(
                                    g ->
                                            g.nodes.stream()
                                                    .anyMatch(
                                                            n ->
                                                                    n.target.equals(da)
                                                                            && n.port.equals(
                                                                                    "按下"))));
        }
    }

    @Test
    void td5FollowsMainHeadAndShowsFailedStopLamps() throws Exception {
        var p = Station6502.generate(raw(sheet("清河调车与二方向")), standard).project();
        var panel = p.edits.panels.values().iterator().next();
        var trial = new DesignTrial(p);
        for (var signal : p.plan.signals.entrySet()) {
            var id = signal.getKey();
            var kind = signal.getValue().kind();
            boolean entry = kind == SignalKind.ENTRY;
            var colors =
                    switch (kind) {
                        case ENTRY ->
                                List.of(
                                        Td5Layout.Hue.RED,
                                        Td5Layout.Hue.WHITE,
                                        Td5Layout.Hue.GREEN);
                        case EXIT -> List.of(Td5Layout.Hue.WHITE, Td5Layout.Hue.GREEN);
                        case SHUNT -> List.of(Td5Layout.Hue.WHITE);
                        default -> throw new AssertionError(kind);
                    };
            var lamps =
                    panel.fixtures().stream()
                            .filter(
                                    f -> {
                                        var el = panel.elements().get(f.element());
                                        return el.role() == Td5Layout.Role.LAMP
                                                && id.equals(el.source());
                                    })
                            .toList();
            assertEquals(colors, lamps.stream().map(Td5Layout.Fixture::color).toList());
            var first = lamps.getFirst();
            assertNotEquals(0, first.post());
            for (int i = 1; i < lamps.size(); i++) {
                assertEquals(0, lamps.get(i).post());
                assertTrue((lamps.get(i).pos().x() - first.pos().x()) * first.post() < 0);
            }
            var stop = new InterlockingProject.Page(first.element(), "闪光");
            assertEquals(LogicGraph.Value.OFF, trial.current(p, stop));
            trial.signal(p, id, List.of());
            assertEquals(LogicGraph.Value.OFF, trial.current(p, stop));
            for (int tick = 0; tick < 4; tick++) trial.advance(p, "", null);
            assertEquals(LogicGraph.Value.ON, trial.current(p, stop), signal.getValue().number());
            assertEquals(
                    LogicGraph.Value.ON,
                    trial.current(p, new InterlockingProject.Page(first.element(), "点亮")));
            trial.signal(p, id, entry ? List.of("H", "B") : List.of("B"));
            assertEquals(LogicGraph.Value.OFF, trial.current(p, stop));
            assertEquals(
                    LogicGraph.Value.ON,
                    trial.current(
                            p,
                            new InterlockingProject.Page(
                                    Td5Layout.elementId(panel.area(), id, "白"), "点亮")));
            if (kind != SignalKind.SHUNT) {
                var train =
                        new InterlockingProject.Page(
                                Td5Layout.elementId(panel.area(), id, "绿"), "点亮");
                assertEquals(LogicGraph.Value.OFF, trial.current(p, train));
                trial.signal(p, id, List.of(entry ? "U1" : "U"));
                assertEquals(LogicGraph.Value.ON, trial.current(p, train));
            }
            trial.restoreDevice(p, id);
        }
    }

    @Test
    void sixDirectionsDoNotChangeTheDeskOrEraseAHandDrawnStrip() throws Exception {
        var doc = sheet("清河列车进路");
        var p = raw(doc);
        var initial =
                Td5Layout.generate(doc, p.plan, p.edits.names, p.edits.paired, null, Map.of());
        replace(
                doc,
                g -> {
                    if (!g.number().equals("S3")) return g;
                    var c = g.configuration();
                    return new Gate(
                            g.point(),
                            g.forward(),
                            g.kind(),
                            g.id(),
                            g.number(),
                            new SignalConfiguration(
                                    c.columns(),
                                    c.highPost(),
                                    c.alignTop(),
                                    c.lift(),
                                    c.yaw(),
                                    c.division(),
                                    6));
                });
        var next = raw(doc);
        assertEquals(6, next.plan.signals.get(signal(next, "S3")).configuration().indicator());
        assertEquals(
                initial,
                Td5Layout.generate(
                        doc, next.plan, next.edits.names, next.edits.paired, null, Map.of()));
        var id = initial.bandId("test");
        initial.elements().put(id, new Td5Layout.Element("手绘", Td5Layout.Role.BAND, "manual"));
        var segment =
                new Td5Layout.Strip(
                        id, "", List.of(new Td5Layout.XY(1, 1), new Td5Layout.XY(2, 1)));
        initial.strips().add(segment);
        var fresh =
                Td5Layout.generate(
                        doc, next.plan, next.edits.names, next.edits.paired, initial, Map.of());
        assertEquals(initial, fresh);
        assertEquals(
                2,
                fresh.elements().values().stream().filter(e -> e.name().endsWith("进路排列")).count());
        for (var f : fresh.fixtures()) {
            var name = fresh.elements().get(f.element()).name();
            if (name.endsWith("进路排列")) assertEquals(Td5Layout.Hue.RED, f.color());
            if (name.endsWith(" 定表")) assertEquals(Td5Layout.Hue.GREEN, f.color());
            if (name.endsWith(" 反表")) assertEquals(Td5Layout.Hue.YELLOW, f.color());
        }
    }

    @Test
    void intermediateShuntUsesTheAuxiliaryButton() throws Exception {
        var doc = sheet("清河调车与二方向");
        replace(
                doc,
                g -> {
                    if (!g.number().equals("D1")) return g;
                    var rail = doc.map.rail(g.point());
                    return new Gate(
                            rail.point((rail.lo() + rail.hi()) / 2),
                            g.forward(),
                            g.kind(),
                            g.id(),
                            "D57",
                            g.configuration());
                });
        var p = Station6502.generate(raw(doc), standard).project();
        assertTrue(has(p, "DX D57"));
        assertTrue(has(p, "DXF D57"));
        assertFalse(has(p, "DXF D3"));
        String id = signal(p, "D57");
        var owner =
                p.edits.instances.keySet().stream()
                        .filter(k -> p.name(k).equals("DX D57"))
                        .findFirst()
                        .orElseThrow();
        var mount = p.bus.mount(owner);
        var front = p.bus.topology.legs(mount.site).get(mount.mapping.get("A"));
        assertTrue(front.toward().subtract(front.at()).dot(p.plan.directions.get(id)) > 0);
    }

    @Test
    void missingLampLocatesDeviceWithoutTouchingSource() throws Exception {
        var doc = sheet("清河列车进路");
        replace(
                doc,
                g ->
                        g.number().equals("S3")
                                ? new Gate(
                                        g.point(),
                                        g.forward(),
                                        g.kind(),
                                        g.id(),
                                        "S3",
                                        SignalConfiguration.Preset.SHUNT.configuration())
                                : g);
        var p = raw(doc);
        var ex = assertThrows(Station6502.Problem.class, () -> Station6502.generate(p, standard));
        assertEquals(signal(p, "S3"), ex.device);
        assertTrue(ex.getMessage().contains("S3"));
        assertTrue(p.edits.panels.isEmpty() && p.edits.instances.isEmpty());
    }

    private static Gate fitted(Gate g, String codes, int indicator) {
        var c =
                new SignalConfiguration(
                        List.of(SignalConfiguration.Column.parse(codes)),
                        true,
                        false,
                        0,
                        0,
                        false,
                        indicator);
        return new Gate(g.point(), g.forward(), g.kind(), g.id(), g.number(), c);
    }

    @Test
    void numberedLensesKeepBothCommandsAndProof() throws Exception {
        var doc = sheet("清河调车与二方向");
        replace(
                doc,
                g ->
                        switch (g.number()) {
                            case "S3" -> fitted(g, "L H U1 B1", 0);
                            case "XII" -> fitted(g, "L1 H U2S L2 B", 0);
                            case "D3" -> fitted(g, "B2 A2", 0);
                            case "SF" -> fitted(g, "U1 L3 H1 U2 B1", 0);
                            default -> g;
                        });
        var src = raw(doc);
        assertEquals(List.of(), Station6502.signalProblems(src));
        var p = Station6502.generate(src, standard).project();
        assertTrue(p.check().isEmpty());
        for (var entry :
                Map.of(
                                "S3",
                                List.of("L+U1", "L", "U1", "B1", "H"),
                                "XII",
                                List.of("L1+L2", "L1+U2", "L1", "U2", "B", "H"),
                                "D3",
                                List.of("B2", "A2"),
                                "SF",
                                List.of("H1+B1", "H1", "L3+U2", "L3", "U1+U2", "U1", "U2"))
                        .entrySet()) {
            var key = signal(p, entry.getKey());
            assertEquals(
                    entry.getValue(),
                    p.graph(new InterlockingProject.Page(key, "output")).output().rows.stream()
                            .map(LogicGraph.Rule::code)
                            .toList());
        }
        assertDoesNotThrow(() -> new RelayPlan(p));
    }

    @Test
    void rejectsAmbiguityAtImportAndAssemblyWithTheSameDevice() throws Exception {
        for (var spec :
                List.of(
                        "S3:L H U1 U2 B:0",
                        "S3:L H U B B1:0",
                        "D3:B A:3",
                        "SF:U1 L H U2 B:3",
                        "XII:L1 H U L2 B:6",
                        "D3:B A Z:0",
                        "SF:U1 H L B:0")) {
            var parts = spec.split(":");
            var doc = sheet("清河调车与二方向");
            replace(
                    doc,
                    g ->
                            parts[0].equals(g.number())
                                    ? fitted(g, parts[1], Integer.parseInt(parts[2]))
                                    : g);
            var src = raw(doc);
            var issues = Station6502.signalProblems(src);
            assertEquals(1, issues.size(), spec);
            var error =
                    assertThrows(
                            Station6502.Problem.class,
                            () -> Station6502.generate(src, standard),
                            spec);
            assertEquals(signal(src, parts[0]), error.device);
            assertEquals(error.getMessage(), issues.getFirst());
            assertTrue(issues.getFirst().contains(parts[0]));
            assertTrue(src.edits.panels.isEmpty());
        }
    }

    @Test
    void alarmIsIndependentPerThroatAndAcknowledgementDoesNotClearTheLamp() throws Exception {
        var p = Station6502.generate(raw(sheet("清河调车与二方向")), standard).project();
        var b = p.edits.panels.values().iterator().next();
        var zones = SwitchZones.decompose(p.plan, b.area());
        assertEquals(2, zones.size());
        var westZone = zones.getFirst();
        var eastZone = zones.getLast();
        var trial = new DesignTrial(p);
        String key = signal(p, "S"), other = signal(p, "XII");
        String dsa = Td5Layout.elementId(b.area(), b.area(), eastZone.id() + " DSA");
        var bell = new InterlockingProject.Page(dsa, "鸣铃");
        String dsd = Td5Layout.elementId(b.area(), b.area(), eastZone.id() + " DSD");
        String west = Td5Layout.elementId(b.area(), b.area(), westZone.id() + " DSD");
        for (var code : List.of("DSA", "TCA", "YZSA", "TGA", "ZQA", "ZRA")) {
            var e = b.elements().get(Td5Layout.elementId(b.area(), b.area(), eastZone.id() + " " + code));
            assertEquals(Set.of("DSA", "TCA", "YZSA").contains(code), e.maintained());
        }
        assertEquals(LogicGraph.Value.OFF, trial.current(p, bell));
        trial.set(key, "主灯丝断丝", LogicGraph.Value.ON);
        for (int tick = 0; tick < 59; tick++) trial.advance(p, "", null);
        assertEquals(LogicGraph.Value.OFF, trial.current(p, bell));
        trial.advance(p, "", null);
        assertEquals(LogicGraph.Value.ON, trial.current(p, bell));
        assertEquals(
                LogicGraph.Value.ON, trial.current(p, new InterlockingProject.Page(dsd, "点亮")));
        assertEquals(
                LogicGraph.Value.ON, trial.current(p, new InterlockingProject.Page(dsd, "闪光")));
        assertEquals(
                LogicGraph.Value.OFF, trial.current(p, new InterlockingProject.Page(west, "点亮")));
        trial.set(dsa, "按下", LogicGraph.Value.ON);
        assertEquals(LogicGraph.Value.OFF, trial.current(p, bell));
        assertEquals(
                LogicGraph.Value.ON, trial.current(p, new InterlockingProject.Page(dsd, "点亮")));
        assertEquals(
                LogicGraph.Value.ON, trial.current(p, new InterlockingProject.Page(dsd, "闪光")));
        trial.set(other, "主灯丝断丝", LogicGraph.Value.ON);
        trial.set(key, "主灯丝断丝", LogicGraph.Value.OFF);
        trial.advance(p, "", null);
        assertEquals(LogicGraph.Value.OFF, trial.current(p, bell));
        trial.set(other, "主灯丝断丝", LogicGraph.Value.OFF);
        trial.advance(p, "", null);
        assertEquals(LogicGraph.Value.ON, trial.current(p, bell));
        assertEquals(
                LogicGraph.Value.OFF, trial.current(p, new InterlockingProject.Page(dsd, "点亮")));
        trial.set(dsa, "按下", LogicGraph.Value.OFF);
        assertEquals(LogicGraph.Value.OFF, trial.current(p, bell));
    }

    private static InterlockingPlan.Way path(InterlockingProject p, String from, String to) {
        return p.plan.ways.values().stream()
                .filter(w -> w.from().equals(signal(p, from)) && w.to().equals(signal(p, to)))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void lineEndChangesCanBePreviewedWithoutRestoringDeletedRoutes() throws Exception {
        var doc = sheet("清河列车进路");
        var line = UUID.randomUUID();
        doc.lines.add(new SurveyDocument.Line(line, "清河线"));
        route(doc, line, false, "X", "SF");
        route(doc, line, true, "S", "XF");
        var p = raw(doc);
        var x = signal(p, "X");
        var xf = signal(p, "XF");
        var s3 = signal(p, "S3");
        assertEquals(StationDesign.Use.IN, p.station.use(x));
        assertEquals(StationDesign.Use.OUT, p.station.use(xf));
        assertTrue(p.station.ends.get(x).interval().isBlank());
        var reverse = path(p, "S3", "X").id();
        var removed = path(p, "X", "X4").id();
        var retained = path(p, "X", "X3");
        var guard =
                p.plan.of(InterlockingPlan.Kind.POINTS).stream()
                        .filter(k -> !retained.points().containsKey(k))
                        .findFirst()
                        .orElseThrow();
        p.station.configure(
                x,
                new StationDesign.Profile(
                        StationDesign.LineLayout.DOUBLE,
                        StationDesign.Use.IN,
                        StationDesign.BlockEquipment.AUTO_FOUR,
                        StationDesign.Detection.TRACK_CIRCUIT,
                        StationDesign.BlockMode.AUTOMATIC,
                        false,
                        false));
        assertNotEquals(p.station.profile(x), p.station.profile(xf));
        assertTrue(p.station.profile(xf).reverse());
        assertTrue(p.station.profile(signal(p, "S")).reverse());
        var preview = new StationDiff(p);
        assertTrue(
                preview.changes.stream()
                        .anyMatch(
                                c ->
                                        c.subject().id().equals(reverse)
                                                && c.type() == StationDiff.Type.REMOVE));
        assertTrue(p.station.data.routes.containsKey(reverse));
        preview.apply();
        assertFalse(p.enabledRoutes.contains(reverse));
        p.deleteRoute(removed);
        p.station.data.routes.get(retained.id()).guards().put(guard, true);
        var imported = DesignFiles.decode(DesignFiles.encode(p));
        assertTrue(new StationDiff(imported).changes.isEmpty());
        imported.station.configure(
                x,
                new StationDesign.Profile(
                        StationDesign.LineLayout.DOUBLE,
                        StationDesign.Use.IN,
                        StationDesign.BlockEquipment.AUTO_FOUR,
                        StationDesign.Detection.TRACK_CIRCUIT,
                        StationDesign.BlockMode.AUTOMATIC,
                        true,
                        false));
        var update = new StationDiff(imported);
        assertTrue(
                update.changes.stream()
                        .anyMatch(
                                c ->
                                        c.subject().id().equals(reverse)
                                                && c.type() == StationDiff.Type.ADD));
        assertFalse(update.changes.stream().anyMatch(c -> c.subject().id().equals(removed)));
        update.apply();
        assertFalse(imported.enabledRoutes.contains(removed));
        assertTrue(imported.enabledRoutes.contains(reverse));
        assertEquals(Map.of(guard, true), imported.station.data.routes.get(retained.id()).guards());
        var gen = new Departure6502(imported, doc.id().toString());
        var display = gen.classify(s3, gen.ways(s3));
        assertEquals(Set.of(x), display.outlets());
        assertFalse(display.dual());
        assertTrue(
                new StationDiff(DesignFiles.decode(DesignFiles.encode(imported)))
                        .changes.isEmpty());
    }

    @Test
    void rejectingAProposedAdditionKeepsItOutOfTheNextImport() throws Exception {
        var p = raw(sheet("清河列车进路"));
        var x = signal(p, "X");
        var id = path(p, "S3", "X").id();

        p.station.configure(
                x,
                new StationDesign.Profile(
                        StationDesign.LineLayout.DOUBLE,
                        StationDesign.Use.IN,
                        StationDesign.BlockEquipment.AUTO_THREE,
                        StationDesign.Detection.TRACK_CIRCUIT,
                        StationDesign.BlockMode.AUTOMATIC,
                        false,
                        false));
        new StationDiff(p).apply();
        p.station.configure(
                x,
                new StationDesign.Profile(
                        StationDesign.LineLayout.DOUBLE,
                        StationDesign.Use.IN,
                        StationDesign.BlockEquipment.AUTO_THREE,
                        StationDesign.Detection.TRACK_CIRCUIT,
                        StationDesign.BlockMode.AUTOMATIC,
                        true,
                        false));
        var changes = new StationDiff(p);
        changes.toggle(
                changes.changes.stream()
                        .filter(c -> c.subject().id().equals(id) && c.optional())
                        .findFirst()
                        .orElseThrow());
        changes.apply();
        assertFalse(p.enabledRoutes.contains(id));
        assertTrue(new StationDiff(p).changes.isEmpty());
        p.addRoute(id);
        assertTrue(p.enabledRoutes.contains(id));
        var generated = Station6502.generate(p, standard).project();
        assertTrue(generated.check().isEmpty());
    }

    @Test
    void separateDoubleDriveAndReassignWithoutRenumbering() throws Exception {
        var p = raw(sheet("清河列车进路"));
        var a = p.edits.paired.keySet().iterator().next();
        var b = p.edits.paired.get(a);
        p.bus.pair(a, "");
        var reopened = DesignFiles.decode(DesignFiles.encode(p));
        assertFalse(reopened.edits.paired.containsKey(a));
        assertFalse(reopened.edits.paired.containsKey(b));
        reopened.bus.pair(b, a);
        assertEquals(a, reopened.edits.paired.get(b));
        assertEquals(b, reopened.edits.paired.get(a));
    }

    @Test
    void receptionTerminatesOnTheNearButtonButRetainsTheFullSurveyedStock() throws Exception {
        var p = raw(sheet("清河列车进路"));
        for (var ends : List.of(List.of("X", "X3", "S3"), List.of("S", "S4", "X4"))) {
            var w = path(p, ends.get(0), ends.get(1));
            assertEquals(signal(p, ends.get(2)), p.plan.terminal(w));
            assertEquals(signal(p, ends.get(1)), w.to());
            assertEquals("接车 " + ends.get(0) + " → " + ends.get(2), p.name(w.id()));
            assertTrue(
                    p.plan.of(InterlockingPlan.Kind.STOCK).stream()
                            .anyMatch(k -> p.plan.members.get(k).contains(w.tracks().getLast())));
        }
        var departure = path(p, "S3", "XF");
        assertEquals(departure.to(), p.plan.terminal(departure));
    }

    @Test
    void changedViaDoesNotBringBackADeletedRouteBetweenTheSameSignals() throws Exception {
        var p = raw(sheet("清河列车进路"));
        new StationDiff(p).apply();
        String id = path(p, "X", "X3").id();
        p.deleteRoute(id);
        var facts = p.station.data.baseline;
        var original = facts.remove(id + "/进路");
        facts.put(
                "former/进路",
                new StationDiff.Fact(
                        "former",
                        original.name(),
                        original.field(),
                        original.value(),
                        original.display()));
        var preview = new StationDiff(p);
        assertTrue(
                preview.changes.stream()
                        .anyMatch(
                                c ->
                                        c.subject().id().equals(id)
                                                && c.type() == StationDiff.Type.CONFLICT));
        preview.apply();
        assertFalse(p.enabledRoutes.contains(id));
        var reopened = DesignFiles.decode(DesignFiles.encode(p));
        var retry = new StationDiff(reopened);
        var row =
                retry.changes.stream()
                        .filter(c -> c.subject().id().equals(id))
                        .findFirst()
                        .orElseThrow();
        assertEquals(StationDiff.Type.CONFLICT, row.type());
        retry.keep(row);
        retry.apply();
        assertTrue(new StationDiff(reopened).changes.isEmpty());
        assertFalse(reopened.enabledRoutes.contains(id));
    }

    @Test
    void aNeighbourStationDoesNotLeakIntoTheSelectedStation() throws Exception {
        var p = raw(sheet("清河列车进路"));
        var neighbour = SurveyFixtures.station();
        var other = new InterlockingProject(List.of(neighbour), new InterlockingProject.Edits());
        var points = other.plan.of(InterlockingPlan.Kind.POINTS).getFirst();
        var all = new InterlockingProject(List.of(neighbour, p.sheets.getFirst()), p.edits);
        var built = Station6502.generate(all, standard).project();
        assertFalse(built.plan.devices.containsKey(points));
        assertEquals(Set.of(p.station.managedStationAreas().getFirst()), built.edits.panels.keySet());
        assertEquals(List.of(), built.check());
    }

    @Test
    void adjacentSheetsDoNotContributeCombinationsOrPanelObjects() throws Exception {
        var p = raw(sheet("清河列车进路"));
        var docs = new ArrayList<>(p.sheets);
        docs.addAll(SurveyFixtures.papers(false));
        var all = new InterlockingProject(docs, p.edits);
        var built = Station6502.generate(all, standard).project();
        assertEquals(
                List.of(p.sheets.getFirst().id()),
                built.sheets.stream().map(SurveyDocument::id).toList());
        assertEquals(Set.of(p.station.managedStationAreas().getFirst()), built.edits.panels.keySet());
        assertEquals(p.station.data.managedAreas, built.station.data.managedAreas);
        assertEquals(List.of(), built.check());
    }

    @Test
    void changingADoubleDriveProposesRouteSpecificProtectionAndDoesNotOverwriteEdits()
            throws Exception {
        var p = raw(sheet("清河列车进路"));
        new StationDiff(p).apply();
        var w = path(p, "X", "X3");
        var route = p.station.data.routes.get(w.id());
        assertTrue(route.guards().isEmpty());
        var manual =
                p.plan.of(InterlockingPlan.Kind.POINTS).stream()
                        .filter(k -> !w.points().containsKey(k) && !p.edits.paired.containsKey(k))
                        .findFirst()
                        .orElseThrow();
        route.guards().put(manual, true);
        assertTrue(new StationDiff(p).changes.isEmpty());
        for (String point : w.points().keySet())
            if (p.edits.paired.containsKey(point)) p.bus.pair(point, "");
        var automatic = p.station.flanks.suggest(w).guards();
        assertFalse(automatic.isEmpty());
        assertTrue(Collections.disjoint(w.points().keySet(), automatic.keySet()));
        var diff = new StationDiff(p);
        var change =
                diff.changes.stream()
                        .filter(
                                c ->
                                        c.subject().id().equals(w.id())
                                                && c.subject().field().equals("防护道岔"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(StationDiff.Type.CONFLICT, change.type());
        assertEquals("无", change.before().display());
        assertTrue(change.current().contains(p.name(manual)));
        assertFalse(change.after().display().equals(change.before().display()));
        assertFalse(diff.selected.contains(change.key()));
        assertTrue(diff.impacts(w.id()).stream().anyMatch(v -> v.contains(p.name(manual))));
        diff.apply();
        var saved = DesignFiles.decode(DesignFiles.encode(p));
        assertEquals(Map.of(manual, true), saved.station.data.routes.get(w.id()).guards());
        var retry = new StationDiff(saved);
        var conflict =
                retry.changes.stream()
                        .filter(c -> c.key().equals(change.key()))
                        .findFirst()
                        .orElseThrow();
        retry.keep(conflict);
        retry.apply();
        assertTrue(new StationDiff(saved).changes.isEmpty());
        var choose = new StationDiff(p);
        choose.toggle(change);
        choose.apply();
        assertEquals(automatic, p.station.data.routes.get(w.id()).guards());
        assertTrue(new StationDiff(p).changes.isEmpty());
    }

    @Test
    void initialUnknownBlockHasPriorityOverIndicatorValidation() throws Exception {
        var doc = sheet("清河列车进路");
        replace(doc, g -> g.number().equals("S3") ? fitted(g, "L H U B", 6) : g);
        var p = new InterlockingProject(List.of(doc), new InterlockingProject.Edits());
        assertTrue(Station6502.signalProblems(p).isEmpty());
        var generator = new Departure6502(p, p.station.managedStationAreas().getFirst());
        var id = signal(p, "S3");
        var error =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> generator.classify(id, generator.ways(id)));
        assertTrue(error.getMessage().contains("制式"));
        var configured = raw(doc);
        assertFalse(Station6502.signalProblems(configured).isEmpty());
    }

    @Test
    void automaticGuardCannotOverwriteAnExistingFollowerOrAnEditMadeDuringPreview() throws Exception {
        var p = raw(sheet("清河列车进路"));
        new StationDiff(p).apply();
        var way = path(p, "X", "X3");
        var route = p.station.data.routes.get(way.id());
        for (String point : way.points().keySet())
            if (p.edits.paired.containsKey(point)) p.bus.pair(point, "");
        var suggestion = p.station.flanks.suggest(way).guards().entrySet().iterator().next();
        var preview = new StationDiff(p);
        route.followers().put(suggestion.getKey(), suggestion.getValue());
        assertThrows(IllegalArgumentException.class, preview::apply);
        var diff = new StationDiff(p);
        var conflict = diff.changes.stream().filter(c -> c.subject().id().equals(way.id())
                && c.subject().field().equals("防护道岔")).findFirst().orElseThrow();
        assertEquals(StationDiff.Type.CONFLICT, conflict.type());
        assertFalse(diff.selected.contains(conflict.key()));
        diff.toggle(conflict);
        assertThrows(IllegalArgumentException.class, diff::apply);
        assertTrue(route.guards().isEmpty());
        assertEquals(Map.of(suggestion.getKey(), suggestion.getValue()), route.followers());
    }

    @Test
    void departureDelayFollowsMeasuredRouteAndDivergingFrogNumber() throws Exception {
        var sheet = sheet("清河列车进路");
        registerMainLines(sheet);
        var p = raw(sheet);
        new StationDiff(p).apply();
        var main = path(p, "XII", "S");
        var side = path(p, "S3", "XF");
        for (int number : List.of(0, 12, 18, 30)) {
            for (var id : p.plan.arms.keySet()) p.edits.frog.put(id, number);
            assertFalse(p.shortDepartureRelease(main), p.name(main.id()));
            assertFalse(p.shortDepartureRelease(path(p, "X", "X3")));
            assertEquals(number == 12, p.shortDepartureRelease(side), "frog " + number);
        }
    }

    /** Rewire one measured joint. A stock boundary carries its exit signal with it. */
    public static InterlockingProject qingheWithJoint(String edge, double offset) throws Exception {
        var doc = sheet("清河列车进路");
        addJoint(doc, edge, offset);
        return raw(doc);
    }

    private static void addJoint(SurveyDocument doc, String edge, double offset) {
        var map = doc.map;
        var rail = map.rails.stream().filter(r -> r.edge().equals(edge)).findFirst().orElseThrow();
        var joints = new ArrayList<>(map.insulators);
        var point = rail.point(offset);
        joints.removeIf(j -> j.point().edge().equals(edge) && j.point().at() < rail.hi() / 2);
        joints.add(new Insulator(point, UUID.randomUUID()));
        var gates = new ArrayList<>(map.gates);
        if (edge.equals("17_4"))
            gates.replaceAll(g -> g.number().equals("SI")
                    ? new Gate(point, g.forward(), g.kind(), g.id(), g.number(), g.configuration())
                    : g);
        doc.map = new SurveyRails(map.rails, gates, joints, map.turns, map.forks, map.divisions, map.axleCounters);
    }

    @Test
    void aCrossingWithoutASharedQStillNeedsTheOtherPairNormal() throws Exception {
        var doc = sheet("清河列车进路");
        addJoint(doc, "9_15", 80);
        addJoint(doc, "13_11", 80);
        var p = raw(doc);
        var problem = assertThrows(Station6502.Problem.class, () -> Station6502.generate(p, standard));
        assertTrue(problem.getMessage().contains("共用 Q"), problem.getMessage());
        var way = p.plan.ways.values().stream()
                .filter(w -> w.from().equals(signal(p, "X")) && p.plan.terminal(w).equals(signal(p, "SII")))
                .findFirst().orElseThrow();
        var route = CbiInterlockingTable.generate(p).route(way.id()).orElseThrow();
        assertEquals(2, route.flankPoints().size());
        assertTrue(route.flankPoints().values().stream().allMatch(Boolean.TRUE::equals));
    }

    @Test
    void onlyTraversedSafetyTrackInvalidatesDeparture() throws Exception {
        var source = raw(sheet("清河调车与二方向"));
        var departure = source.enabledRoutes.stream().map(source.plan.ways::get)
                .filter(w -> w.to().equals(signal(source, "SF"))
                        && source.plan.signals.get(w.from()).kind() == SignalKind.EXIT)
                .findFirst().orElseThrow();
        var side = source.plan.of(InterlockingPlan.Kind.TRACK).stream()
                .filter(id -> source.enabledRoutes.stream().map(source.plan.ways::get)
                        .noneMatch(w -> source.station.ends.containsKey(w.to()) && w.tracks().contains(id)))
                .findFirst().orElseThrow();
        source.station.data.safetyTracks.add(side);
        assertEquals("", source.station.departureProblem(departure));
        assertTrue(Station6502.generate(source, standard).project().check().isEmpty());
        assertTrue(CbiInterlockingTable.generate(source)
                .routes().containsKey(departure.id()));
        source.station.data.safetyTracks.add(departure.tracks().getLast());
        assertTrue(source.station.departureProblem(departure).contains("安全线"));
        assertTrue(assertThrows(Station6502.Problem.class,
                () -> Station6502.generate(source, standard)).getMessage().contains("安全线"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> CbiInterlockingTable.generate(source))
                .getMessage().contains("安全线"));
    }
}
