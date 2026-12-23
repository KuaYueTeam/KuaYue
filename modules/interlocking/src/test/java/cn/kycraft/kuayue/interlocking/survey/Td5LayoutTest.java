package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.plan.*;


import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;

import net.minecraft.nbt.*;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.nio.file.*;
import java.util.*;

class Td5LayoutTest {
    @Test
    void indexFollowsTheSignalLetterInBothViews() {
        var xy = new Td5Layout.XY(10, 3);
        for (var entry :
                Map.of("XI", "Ⅰ", "SII", "Ⅱ", "D15", "15", "S3", "3", "XF", "F").entrySet()) {
            var label = new Td5Layout.Label(entry.getKey(), xy, 9);
            for (var flipped : List.of(false, true)) {
                var runs = label.runs(flipped);
                assertEquals(2, runs.size());
                assertEquals(entry.getKey().substring(0, 1), runs.getFirst().text());
                assertEquals(entry.getValue(), runs.getLast().text());
                assertEquals(!flipped, runs.getLast().pos().x() > runs.getFirst().pos().x());
                assertEquals(!flipped, runs.getLast().pos().y() > runs.getFirst().pos().y());
                assertTrue(runs.getLast().size() < runs.getFirst().size());
            }
            assertEquals(entry.getKey(), label.text());
        }
        for (String plain : List.of("X", "S", "3G", "ⅠG", "X引导", "1/3", "站名"))
            assertEquals(1, new Td5Layout.Label(plain, xy, 9).runs(false).size());
    }

    @Test
    void bothQingheProjects() throws Exception {
        for (String name : List.of("清河列车进路", "清河调车与二方向")) {
            var file = Path.of("src/test/resources/fixtures/qinghe/" + name + ".nbt");
            var project =
                    cn.kycraft.kuayue.interlocking.design.HistoricalDesignFixture.read(
                            NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
            var sheet = project.sheets.getFirst();
            var board =
                    Td5Layout.generate(
                            sheet,
                            project.plan,
                            project.edits.names,
                            project.edits.paired,
                            null,
                            Map.of());
            var middle = new HashMap<String, Double>();
            for (var s : board.strips()) {
                if (!board.isStockMiddle(s)) continue;
                for (int i = 1; i < s.path().size(); i++) {
                    var a = s.path().get(i - 1);
                    var b = s.path().get(i);
                    middle.merge(s.track(), Math.hypot(a.x() - b.x(), a.y() - b.y()), Double::sum);
                }
            }
            assertEquals(4, middle.size());
            for (double width : middle.values()) assertEquals(2, width, 1e-6);
            assertEquals(40, board.columns());
            assertEquals(15, board.rows());
            assertEquals(10, board.junctions().size());
            assertEquals(
                    7,
                    board.elements().values().stream()
                            .filter(e -> e.name().endsWith(" CA"))
                            .count());
            assertTrue(
                    board.strips().stream()
                            .allMatch(
                                    s ->
                                            project.plan
                                                    .of(InterlockingPlan.Kind.TRACK)
                                                    .contains(s.track())));
            project.edits.panels.put(board.area(), board);
            var copy = DesignFiles.decode(DesignFiles.encode(project));
            assertEquals(board, copy.edits.panels.get(board.area()));
            board.elements()
                    .forEach(
                            (id, e) -> {
                                assertTrue(copy.objects.containsKey(id));
                                assertEquals(
                                        e.role() == Td5Layout.Role.BUTTON,
                                        copy.inputs(id).contains("按下"));
                                assertTrue(
                                        copy.fields(id).stream()
                                                .anyMatch(m -> m.key().equals("闪光")));
                                for (var m : copy.fields(id))
                                    assertTrue(
                                            copy.graph(new InterlockingProject.Page(id, m.key()))
                                                    .validOutput(m.type(), id, m.key()));
                            });
        }
    }

    @Test
    void independentGuideButtonsPerEntry() throws Exception {
        var file = Path.of("src/test/resources/fixtures/qinghe/清河列车进路.nbt");
        var p =
                cn.kycraft.kuayue.interlocking.design.HistoricalDesignFixture.read(
                        NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
        var sheet = p.sheets.getFirst();
        var board =
                Td5Layout.generate(sheet, p.plan, p.edits.names, p.edits.paired, null, Map.of());
        var guides = new HashMap<String, String>();
        var locks = new HashSet<String>();
        var positions = new HashSet<Td5Layout.XY>();
        for (var fixture : board.fixtures()) {
            String id = fixture.element();
            var e = board.elements().get(id);
            if (e.role() != Td5Layout.Role.BUTTON) continue;
            assertTrue(positions.add(fixture.pos()), e.name());
            if (e.name().contains("YZSA")) locks.add(id);
            if (!e.name().endsWith(" YA 引导按钮")) continue;
            var signal = p.plan.signals.get(e.source());
            assertEquals(SignalKind.ENTRY, signal.kind());
            assertNull(guides.put(signal.number(), id));
            assertTrue(
                    board.labels().stream()
                            .anyMatch(
                                    l ->
                                            l.text().equals(signal.number() + "引导")
                                                    && l.pos().x() == fixture.pos().x()));
        }
        assertEquals(Set.of("X", "XF", "S", "SF"), guides.keySet());
        assertEquals(2, locks.size());
        var key = guides.get("X");
        var indicator =
                board.elements().entrySet().stream()
                        .filter(e -> e.getValue().name().equals("X 复示白"))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        var graph = new LogicGraph();
        var button = graph.add(LogicGraph.Op.READ, key, "按下", 0, 0);
        graph.add(LogicGraph.Op.RESULT, indicator, "点亮", 120, 0).sources.set(0, button.id);
        var page = new InterlockingProject.Page(indicator, "点亮");
        p.edits.panels.put(board.area(), board);
        p.edits.graphs.put(page.id(), graph);
        var copy = DesignFiles.decode(DesignFiles.encode(p));
        var redrawn =
                Td5Layout.generate(
                        copy.sheets.getFirst(),
                        copy.plan,
                        copy.edits.names,
                        copy.edits.paired,
                        null,
                        Map.of());
        assertEquals(board.elements().get(key), redrawn.elements().get(key));
        var trial = new DesignTrial(copy);
        assertEquals(LogicGraph.Value.OFF, trial.current(copy, page));
        trial.set(key, "按下", LogicGraph.Value.ON);
        assertEquals(LogicGraph.Value.ON, trial.current(copy, page));
        for (var id : guides.values())
            if (!id.equals(key)) assertEquals(LogicGraph.Value.OFF, trial.get(id, "按下"));
        for (var id : locks) assertEquals(LogicGraph.Value.OFF, trial.get(id, "按下"));
        trial.set(key, "按下", LogicGraph.Value.OFF);
        assertEquals(LogicGraph.Value.OFF, trial.current(copy, page));
    }

    @Test
    void guideOnlyOnControllingStationSheet() {
        var boundary = new Vec3(0, 64, 0);
        var outside = new Rail("AB", "A", "M", 0, 50, List.of(new Vec3(-50, 64, 0), boundary));
        var inside = new Rail("AB", "M", "B", 50, 100, List.of(boundary, new Vec3(50, 64, 0)));
        var entry = new Gate(inside.point(50), true, SignalKind.ENTRY, UUID.randomUUID(), "X");
        var station = new SurveyDocument();
        station.id = UUID.randomUUID();
        station.station = UUID.randomUUID();
        station.map = new SurveyRails(List.of(inside), List.of(entry), Set.of());
        var interval = new SurveyDocument();
        interval.id = UUID.randomUUID();
        interval.map = new SurveyRails(List.of(outside), List.of(entry), Set.of());
        for (var docs : List.of(List.of(station, interval), List.of(interval, station))) {
            var plan = InterlockingPlan.build(docs, null);
            for (var doc : docs) {
                var board = Td5Layout.generate(doc, plan, Map.of(), Map.of(), null, Map.of());
                assertEquals(
                        doc == station ? 1 : 0,
                        board.elements().values().stream()
                                .filter(e -> e.name().equals("X YA 引导按钮"))
                                .count());
            }
        }
    }

    private static class Survey {
        final List<Rail> rails = new ArrayList<>();
        final Set<String> turns = new HashSet<>();
        final List<Gate> signals = new ArrayList<>();
        final Map<String, Vec3> points = new HashMap<>();

        void point(String name, int x, int z) {
            points.put(name, new Vec3(x, 64, z));
        }

        void edge(String a, String b) {
            Vec3 x = points.get(a), y = points.get(b);
            rails.add(new Rail(a + b, a, b, 0, x.distanceTo(y), List.of(x, y)));
        }

        InterlockingProject project() {
            for (var r : rails)
                for (var q : rails)
                    if (r.b().equals(q.a())) {
                        turns.add(r.edge() + "+>" + q.edge() + "+");
                        turns.add(q.edge() + "->" + r.edge() + "-");
                    }
            var s = new SurveyDocument();
            s.id = UUID.randomUUID();
            s.dimension = "minecraft:overworld";
            s.name = "试验站";
            s.map = new SurveyRails(rails, signals, turns);
            return new InterlockingProject(List.of(s), new InterlockingProject.Edits());
        }

        Td5Layout generate() {
            var p = project();
            return Td5Layout.generate(
                    p.sheets.getFirst(), p.plan, Map.of(), Map.of(), null, Map.of());
        }
    }

    static Survey parallel(int lower, int upper, int reach, boolean lead, int height) {
        Survey s = new Survey();
        s.point("W", -120, 0);
        s.point("A", reach, 0);
        s.point("B", reach + upper, 0);
        s.point("E", reach + upper + 200, 0);
        s.point("V", -120, height);
        s.point("O", 0, height);
        s.point("P", lower, height);
        s.point("F", reach + upper + 200, height);
        s.edge("W", "A");
        s.edge("A", "B");
        s.edge("B", "E");
        if (lead) s.edge("V", "O");
        if (lower != 0) {
            s.edge("O", "P");
            s.edge("P", "F");
        } else s.edge("O", "F");
        s.edge("O", "A");
        s.edge(lower == 0 ? "O" : "P", "B");
        return s;
    }

    @Test
    void parallelApproaches() {
        for (int lo : new int[] {0, 40, 60, 100})
            for (int up : new int[] {40, 80, 100})
                for (int reach : new int[] {60, 100})
                    for (boolean lead : new boolean[] {false, true})
                        for (int height : new int[] {40, -40}) {
                            if (lo >= up + reach || lo == 0 && !lead) continue;
                            var b = parallel(lo, up, reach, lead, height).generate();
                            assertEquals(lo == 0 || !lead ? 3 : 4, b.junctions().size());
                            Set<Td5Layout.XY> contacts = new HashSet<>();
                            for (var j : b.junctions()) assertTrue(contacts.add(j.pos()));
                            Set<List<Td5Layout.XY>> used = new HashSet<>();
                            for (var s : b.strips())
                                for (int i = 1; i < s.path().size(); i++) {
                                    var a = s.path().get(i - 1);
                                    var z = s.path().get(i);
                                    assertTrue(used.add(List.of(a, z)));
                                    assertTrue(used.add(List.of(z, a)));
                                    if (a.y() == z.y()) continue;
                                    assertEquals(.5, Math.abs(a.y() - z.y()), 1e-6);
                                    assertEquals(.5, Math.abs(a.x() - z.x()), 1e-6);
                                }
                        }
    }

    @Test
    void impossibleLayoutsGiveTheCause() {
        var s = parallel(0, 40, 100, false, 40);
        assertTrue(assertThrows(Td5Layout.Limit.class, s::generate).getMessage().contains("缺少对侧"));
        s.point("Q", 80, 120);
        s.edge("O", "Q");
        s.edge("V", "O");
        assertTrue(assertThrows(Td5Layout.Limit.class, s::generate).getMessage().contains("5 条岔臂"));
    }

    @Test
    void buttonFeedsARealLightGraphAndSurvivesRebuild() {
        var s = parallel(40, 40, 100, true, 40);
        var w = s.rails.getFirst();
        s.signals.add(new Gate(w.point(0), true, SignalKind.ENTRY, UUID.randomUUID(), "X"));
        var p = s.project();
        var sheet = p.sheets.getFirst();
        var board =
                Td5Layout.generate(sheet, p.plan, p.edits.names, p.edits.paired, null, Map.of());
        p.edits.panels.put(board.area(), board);
        p.rebuild();
        var button =
                board.elements().entrySet().stream()
                        .filter(e -> e.getValue().role() == Td5Layout.Role.BUTTON)
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        String band = board.strips().getFirst().element();
        var graph = new LogicGraph();
        var source = graph.add(LogicGraph.Op.READ, button, "按下", 0, 0);
        graph.add(LogicGraph.Op.RESULT, band, "白光", 120, 0).sources.set(0, source.id);
        var page = new InterlockingProject.Page(band, "白光");
        p.edits.graphs.put(page.id(), graph);
        var copy = DesignFiles.decode(DesignFiles.encode(p));
        var trial = new DesignTrial(copy);
        assertEquals(LogicGraph.Value.OFF, trial.current(copy, page));
        assertEquals(LogicGraph.Value.ON, trial.get(button, "按下已知"));
        trial.set(button, "按下", LogicGraph.Value.ON);
        assertEquals(LogicGraph.Value.ON, trial.current(copy, page));
        trial.set(button, "按下", LogicGraph.Value.OFF);
        assertEquals(LogicGraph.Value.OFF, trial.current(copy, page));
    }

    @Test
    void blockedScissorsControl() {
        Survey s = new Survey();
        for (int i = 0; i < 2; i++) {
            s.point("W" + i, -100, 40 * i);
            s.point("A" + i, 0, 40 * i);
            s.point("B" + i, 100, 40 * i);
            s.point("E" + i, 300, 40 * i);
            s.edge("W" + i, "A" + i);
            s.edge("A" + i, "B" + i);
            s.edge("B" + i, "E" + i);
        }
        s.edge("A0", "B1");
        s.edge("A1", "B0");
        var r = s.rails.getLast();
        s.signals.add(
                new Gate(r.point(r.hi() / 2), true, SignalKind.SHUNT, UUID.randomUUID(), "D1"));
        var ex = assertThrows(Td5Layout.Limit.class, s::generate);
        assertTrue(ex.getMessage().contains("D1") && ex.getMessage().contains("叉间"));
    }
}
