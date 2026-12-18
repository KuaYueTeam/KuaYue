package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.survey.InterlockingPlan.*;
import static cn.kycraft.kuayue.interlocking.survey.LkjSavedIntervalsTest.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyRails.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.*;
import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;

class InterlockingDesignTest {
    private static final SignalConfiguration DIVISION =
            SignalConfiguration.Preset.PASSING.configuration().withDivision(true);

    private static List<SurveyDocument> split() {
        var docs = papers(false);
        var middle = docs.removeLast();
        var map = middle.map;
        var a = middle.copy();
        var b = middle.copy();
        b.id = UUID.randomUUID();
        a.routes.clear();
        b.routes.clear();
        var left = rail("main", 50, 150, "p50", "m", 50, 150);
        var right = rail("main", 150, 250, "m", "p250", 150, 250);
        var cut =
                new Gate(
                        left.point(150),
                        true,
                        SignalKind.BLOCK,
                        UUID.randomUUID(),
                        "103",
                        DIVISION);
        var joint = new Insulator(left.point(150), UUID.randomUUID());
        a.map =
                new SurveyRails(
                        List.of(left),
                        List.of(map.gates.getFirst(), cut),
                        List.of(joint),
                        Set.of());
        b.map =
                new SurveyRails(
                        List.of(right),
                        List.of(cut, map.gates.get(1)),
                        List.of(joint, new Insulator(right.point(205), UUID.randomUUID())),
                        Set.of());
        docs.add(b);
        docs.add(a);
        return docs;
    }

    @Test
    void reversePageOrderDoesNotAddAnLkjStationOrDuplicateSignal() {
        var docs = split();
        var copy = SurveyDocumentCodec.decode(SurveyDocumentCodec.encode(docs.getLast()));
        assertTrue(copy.map.gates.getLast().division());
        assertFalse(copy.map.gates.getLast().entry());
        assertEquals(2, LkjSurveyImport.options(docs).size());
        var compiled = LkjSurveyImportTest.append(LkjData.Project.empty("分管"), docs);
        for (var route : compiled.routes()) {
            assertEquals(300, route.length(), 1e-6);
            assertEquals(1, route.signals().stream().filter(s -> s.number().equals("103")).count());
            assertEquals(2, route.stations().size());
        }
        docs.removeLast();
        assertTrue(LkjSurveyImport.options(docs).isEmpty());
    }

    @Test
    void twoPapersShareAControlledSignalButNeverInventAJoint() {
        var docs = split();
        var a = docs.getLast();
        var b = docs.get(2);
        var west = InterlockingPlan.build(List.of(a));
        var east = InterlockingPlan.build(List.of(b));
        var one = InterlockingPlan.build(List.of(a, b));
        String id =
                one.signals.entrySet().stream()
                        .filter(e -> e.getValue().division())
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        assertTrue(west.external.contains(id));
        assertFalse(east.external.contains(id));
        assertFalse(one.external.contains(id));
        assertEquals(3, one.signals.size());
        assertEquals(2, one.of(Kind.JOINT).size());
        assertEquals(3, one.of(Kind.TRACK).size());
        var way =
                one.ways.values().stream()
                        .filter(w -> w.from().equals(id))
                        .findFirst()
                        .orElseThrow();
        assertTrue(way.block());
        assertEquals(2, way.tracks().size());
        a.map = new SurveyRails(a.map.rails, a.map.gates, Set.of());
        b.map = new SurveyRails(b.map.rails, b.map.gates, Set.of());
        assertEquals(1, InterlockingPlan.build(List.of(b, a)).of(Kind.TRACK).size());
    }

    static SurveyDocument station() {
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

    @Test
    void divergentRoutesHaveOneSharedApproachAndSeparateWholeConflicts() {
        var project = new InterlockingProject(List.of(station()), new Edits());
        var ids = project.plan.of(Kind.ROUTE);
        assertEquals(2, ids.size());
        assertEquals(Set.copyOf(ids), project.enabledRoutes);
        assertEquals(1, project.plan.of(Kind.POINTS).size());
        var a = project.plan.ways.get(ids.getFirst());
        var b = project.plan.ways.get(ids.getLast());
        assertEquals(a.tracks().getFirst(), b.tracks().getFirst());
        assertNotEquals(a.tracks().getLast(), b.tracks().getLast());
        var reasons = project.conflicts(a.id()).get(b.id());
        assertTrue(reasons.stream().anyMatch(r -> r.contains("相反")));
        project.enemy(a.id(), b.id());
        assertEquals(reasons.size() + 1, project.conflicts(a.id()).get(b.id()).size());
        for (String condition : List.of("分配条件", "保持条件", "开放条件")) {
            var page = new Page(a.id(), condition);
            assertEquals(condition, project.graph(page).output().port);
            assertTrue(project.graph(page).errors().isEmpty());
        }
        assertTrue(
                project.graph(new Page(a.from(), "output")).output().rows.stream()
                        .anyMatch(r -> r.code().equals("U1+U2")));
    }

    @Test
    void signalPriorityAndCodesAreIndependent() {
        var g = new LogicGraph();
        var t = g.add(Op.TRUE, "", "", 0, 0);
        var out = g.add(Op.CODE, "g", "output", 0, 0);
        out.rule("0", "L", t.id);
        out.rule("0", "U", t.id);
        out.rule("127", "HU", t.id);
        String key = out.socket(0);
        assertThrows(IllegalArgumentException.class, () -> out.channel("127", "128"));
        assertEquals("0 L · 127 HU", g.preview((n, k) -> Value.UNKNOWN).results().get(out.id));
        out.moveRow(0, 1);
        assertEquals(key, out.socket(1));
        assertEquals("0 U · 127 HU", g.preview((n, k) -> Value.UNKNOWN).results().get(out.id));
        var h = new LogicGraph();
        var lamp = h.add(Op.LAMP, "X", "output", 0, 0);
        int on = h.add(Op.TRUE, "", "", 0, 0).id;
        lamp.rule("", "U", on);
        lamp.rule("", "H", on);
        assertEquals("U", h.preview((n, k) -> Value.UNKNOWN).results().get(lamp.id));
        lamp.moveRow(1, 0);
        assertEquals("H", h.preview((n, k) -> Value.UNKNOWN).results().get(lamp.id));
    }

    @Test
    void carrierGroupsKeepLocalPriorityWiresAndIndependentNoCode() {
        var graph = new LogicGraph();
        int on = graph.add(Op.TRUE, "", "", 0, 0).id;
        int off = graph.add(Op.FALSE, "", "", 0, 0).id;
        var out = graph.add(Op.CODE, "section", "output", 0, 0);
        out.rule("下行", "L", off);
        out.rule("上行", "U", on);
        String upPort = out.socket(1);
        out.rule("下行", "LU", on);
        out.rule("127", "HU", off);
        assertEquals(List.of(0, 1), out.ruleGroups().get("下行"));
        assertEquals(List.of(2), out.ruleGroups().get("上行"));
        assertEquals(upPort, out.socket(2));
        assertEquals(List.of(off, on, on, off), out.sources);
        assertEquals(
                "下行 LU · 上行 U · 127 无码",
                graph.preview((n, k) -> Value.UNKNOWN).results().get(out.id));
        assertEquals(
                Map.of("下行", "LU", "上行", "U", "127", "无码"),
                graph.preview((n, k) -> Value.UNKNOWN).carrierCodes());
        out.moveRow(1, 2);
        assertEquals(upPort, out.socket(2));
        out.moveRow(0, 1);
        assertEquals(List.of(on, off, on, off), out.sources);
        assertThrows(IllegalArgumentException.class, () -> out.channel("下行", "上行"));
        out.channel("下行", "0");
        var edits = new Edits();
        edits.graphs.put("section/output", graph);
        var loaded = DesignFiles.decodeEdits(DesignFiles.edits(edits)).graphs.get("section/output");
        var stored = loaded.output();
        assertEquals(List.of("0", "上行", "127"), List.copyOf(stored.ruleGroups().keySet()));
        assertEquals(
                "0 LU · 上行 U · 127 无码",
                loaded.preview((n, k) -> Value.UNKNOWN).results().get(stored.id));
        stored.removeChannel("0");
        assertEquals(upPort, stored.socket(0));
        assertEquals(List.of(on, off), stored.sources);
        assertEquals(
                "上行 U · 127 无码", loaded.preview((n, k) -> Value.UNKNOWN).results().get(stored.id));
    }

    @Test
    void onlyOneResultAndNoCombinationalLoops() {
        var g = new LogicGraph();
        var result = g.add(Op.STATE, "A", "x", 0, 0);
        g.remove(result);
        assertSame(result, g.output());
        assertThrows(IllegalArgumentException.class, () -> g.add(Op.RESULT, "B", "y", 0, 0));
        var inv = g.add(Op.NOT, "", "", 0, 0);
        assertThrows(IllegalArgumentException.class, () -> g.wire(inv.id, inv, 0));
        assertEquals(Value.UNKNOWN, g.preview((n, k) -> Value.ON).values().get(inv.id));
    }

    @Test
    void reopenWithoutAtlasAndRefreshPreservesManualGraph(@TempDir Path root) throws Exception {
        var disk = new DesignFiles(new LkjPathVolume(UUID.randomUUID(), root));
        var doc = station();
        var p = new InterlockingProject(List.of(doc), new Edits());
        var id = p.plan.of(Kind.ROUTE).getFirst();
        var group = p.addGroup(Kind.ROUTES, "正线");
        p.member(group, id);
        var page = new Page(id, "分配条件");
        var graph = p.graph(page);
        graph.nodes.getFirst().x = 1023;
        p.edits.graphs.put(page.id(), graph);
        disk.save("乙站", p);
        doc.name = "改原件";
        p.deleteRoute(id);
        graph.nodes.clear();
        var back = disk.open("乙站");
        assertTrue(back.enabledRoutes.contains(id));
        assertEquals("乙站", back.sheets.getFirst().name());
        assertEquals(List.of(id), back.members(group));
        var refreshed = new InterlockingProject(List.of(doc), back.edits);
        assertFalse(back.diff(refreshed).isEmpty());
        assertEquals(1023, refreshed.graph(page).nodes.getFirst().x);
        assertEquals(List.of("乙站"), disk.list());
        assertThrows(IllegalArgumentException.class, () -> disk.save("../甲", back));
    }

    @Test
    void replacementAtADivisionRetainsOneSharedSignal() {
        var docs = split();
        var b = docs.get(2);
        var old = b.map.gates.getFirst();
        var replacement =
                new Gate(
                        old.point(),
                        old.forward(),
                        old.kind(),
                        UUID.randomUUID(),
                        old.number(),
                        old.configuration());
        b.map =
                new SurveyRails(
                        b.map.rails,
                        List.of(replacement, b.map.gates.getLast()),
                        b.map.insulators,
                        b.map.turns);
        var plan = InterlockingPlan.build(docs);
        assertEquals(1, plan.signals.values().stream().filter(Gate::division).count());
        var compiled = LkjSurveyImportTest.append(LkjData.Project.empty("替换分管"), docs);
        for (var route : compiled.routes())
            assertEquals(1, route.signals().stream().filter(s -> s.number().equals("103")).count());
    }

    @Test
    void emptyGroupsAndCrossMemberProofsNeverGrantPermission() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var routes = p.plan.of(Kind.ROUTE);
        var group = p.addGroup(Kind.ROUTES, "下行");
        var n = new LogicGraph().add(Op.READ, group, "开放", 0, 0);
        n.also.add("分配");
        var trial = new DesignTrial();
        assertEquals(Value.UNKNOWN, trial.read(p, n));
        for (var r : routes) {
            p.member(group, r);
        }
        var a = routes.getFirst();
        var b = routes.getLast();
        trial.set(a, "开放", Value.ON);
        trial.set(a, "分配", Value.OFF);
        trial.set(b, "开放", Value.OFF);
        trial.set(b, "分配", Value.ON);
        assertEquals(Value.OFF, trial.read(p, n));
        trial.set(b, "开放", Value.ON);
        assertEquals(Value.ON, trial.read(p, n));
        n.combine = "全部";
        assertEquals(Value.OFF, trial.read(p, n));
        assertTrue(p.check().isEmpty(), () -> p.check().toString());
    }

    @Test
    void automaticConflictsAreNotPermanentAndEighteenIsTheFrogNumber() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var routes = p.plan.of(Kind.ROUTE);

        var a = routes.getFirst();
        var b = routes.getLast();
        assertTrue(p.members(key("conflicts/" + a)).isEmpty());
        assertFalse(p.conflicts(a).isEmpty());
        p.enemy(a, b);
        assertEquals(List.of(b), p.members(key("conflicts/" + a)));
        p.edits.frog.put(p.plan.of(Kind.POINTS).getFirst(), 18);
        p.rebuild();
        var entry = p.plan.ways.get(a).from();
        var graph = p.graph(new Page(entry, "output"));
        assertTrue(
                graph.nodes.stream()
                        .anyMatch(
                                n ->
                                        n.op == Op.LAMP
                                                && n.rows.stream()
                                                        .anyMatch(r -> r.code().equals("U1S+U2"))));
        assertTrue(p.check().isEmpty(), () -> p.check().toString());
    }

    @Test
    void dynamicTrackGroupsUseTheirOwnItinerary() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var routes = p.plan.of(Kind.ROUTE);

        var a = p.plan.ways.get(routes.getFirst());
        var b = p.plan.ways.get(routes.getLast());
        var first = a.tracks().getFirst();
        String partA = key("part/" + a.id() + "/" + first),
                partB = key("part/" + b.id() + "/" + first);
        assertNotEquals(p.scope(partA, "紧后一段"), p.scope(partB, "紧后一段"));
        assertTrue(p.scope(partA, "紧前一段").isEmpty());
        var trial = new DesignTrial();
        var node = new LogicGraph().add(Op.READ, partA, "空闲", 0, 0);
        node.range = "仍持有的区段";
        trial.set(first, "空闲", Value.ON);
        assertEquals(Value.UNKNOWN, trial.read(p, node));
        trial.set(partA, "持有", Value.ON);
        trial.set(key("part/" + a.id() + "/" + a.tracks().getLast()), "持有", Value.OFF);
        assertEquals(Value.ON, trial.read(p, node));
    }

    @Test
    void levelButtonsDriveStateAndConflictsDoNotDependOnIterationOrder() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var area = p.plan.of(Kind.AREA).getFirst();
        var on = p.addGroup(Kind.BUTTON, "封锁");
        var off = p.addGroup(Kind.BUTTON, "解除");
        var page = new Page(area, "全站封锁");
        var g = p.graph(page);
        g.output().initial = true;
        for (var id : List.of(on, off)) {
            var input = g.add(Op.READ, id, "按下", 0, 0);
            g.wire(input.id, g.output(), id.equals(on) ? 0 : 1);
        }
        p.edits.graphs.put(page.id(), g);
        var trial = new DesignTrial();
        var allow = new Page(area, "允许办理");
        for (int[] row :
                new int[][] {
                    {0, 0, 1, 1}, {0, 1, 1, 0}, {0, 1, 0, 0}, {0, 0, 0, 0}, {1, 1, 0, 0}
                }) {
            trial.set(on, "按下", Value.of(row[0] == 1));
            trial.set(off, "按下", Value.of(row[1] == 1));
            assertEquals(Value.of(row[2] == 0), trial.current(p, allow));
            assertEquals(Value.of(row[2] == 1), trial.current(p, page));
            trial.advance(p, "", null);
            assertEquals(Value.of(row[3] == 1), trial.current(p, page));
        }
        trial.reset();
        assertEquals(Value.ON, trial.current(p, page));
        trial.set(on, "按下", Value.OFF);
        trial.set(off, "按下", Value.ON);
        trial.advance(p, "", null);
        assertEquals(Value.OFF, trial.current(p, page));
    }

    @Test
    void unsupportedDraftNodeReportsItsNumber() {
        var edits = new Edits();
        var graph = new LogicGraph();
        graph.add(Op.TRUE, "", "", 0, 0);
        edits.graphs.put("a/b", graph);
        var text = new String(DesignFiles.edits(edits), java.nio.charset.StandardCharsets.UTF_8);
        var data =
                text.replace("\"TRUE\"", "\"RETIRED\"")
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var error =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> new InterlockingProject(List.of(), DesignFiles.decodeEdits(data)));
        assertTrue(error.getMessage().contains("节点 #"));
    }

    @Test
    void basicOperationsAreStatelessAndKeepBothConstants() {
        var operations =
                Arrays.stream(Op.values()).filter(op -> !op.sink() && op != Op.READ).toList();
        assertEquals(
                Set.of(Op.AND, Op.OR, Op.XOR, Op.NOT, Op.FALSE, Op.TRUE), Set.copyOf(operations));
        var g = new LogicGraph();
        var a = g.add(Op.READ, "A", "a", 0, 0);
        var b = g.add(Op.READ, "B", "b", 0, 0);
        var nodes = new EnumMap<Op, Node>(Op.class);
        for (var op : operations) {
            var n = g.add(op, "", "", 0, 0);
            if (op.inputs > 0) g.wire(a.id, n, 0);
            if (op.inputs > 1) g.wire(b.id, n, 1);
            nodes.put(op, n);
        }
        for (var x : Value.values())
            for (var y : Value.values()) {
                var values = g.preview((n, k) -> n == a ? x : y).values();
                assertEquals(Value.ON, values.get(nodes.get(Op.TRUE).id));
                assertEquals(Value.OFF, values.get(nodes.get(Op.FALSE).id));
                assertEquals(x.inverse(), values.get(nodes.get(Op.NOT).id));
                assertEquals(and(List.of(x, y)), values.get(nodes.get(Op.AND).id));
                assertEquals(or(List.of(x, y)), values.get(nodes.get(Op.OR).id));
                assertEquals(
                        x == Value.UNKNOWN || y == Value.UNKNOWN ? Value.UNKNOWN : Value.of(x != y),
                        values.get(nodes.get(Op.XOR).id));
            }
    }

    @Test
    void routeNeedsAnObservedReleaseAndCannotRepeatWhileHeld() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var route = p.plan.of(Kind.ROUTE).getFirst();
        var button = key("button/" + route);
        var request = new Page(route, "请求");
        var released = new Page(button, "已松开");
        var trial = new DesignTrial();
        assertTrue(p.definition(released).state());
        assertTrue(p.references(button, "已松开").stream().anyMatch(r -> r.page().equals(request)));
        // Merely observing a released button does not commit its State.
        trial.set(button, "按下", Value.OFF);
        trial.preview(p, released.id(), p.graph(released));
        assertEquals(Value.OFF, trial.current(p, released));
        for (var row :
                new Value[][] {
                    {Value.ON, Value.OFF, Value.OFF},
                    {Value.OFF, Value.OFF, Value.OFF},
                    {Value.UNKNOWN, Value.OFF, Value.OFF},
                    {Value.ON, Value.OFF, Value.OFF},
                    {Value.OFF, Value.OFF, Value.OFF},
                    {Value.ON, Value.OFF, Value.ON},
                    {Value.ON, Value.ON, Value.OFF},
                    {Value.ON, Value.OFF, Value.OFF},
                    {Value.OFF, Value.OFF, Value.OFF},
                    {Value.ON, Value.OFF, Value.ON}
                }) {
            trial.set(button, "按下", row[0]);
            trial.set(button, "按下已知", Value.OFF);
            assertEquals(
                    Value.of(row[0] != Value.UNKNOWN), trial.current(p, new Page(button, "按下已知")));
            trial.set(route, "分配", row[1]);
            trial.advance(p, "", null);
            assertEquals(row[2], trial.current(p, request));
            assertEquals(Value.of(row[0] == Value.OFF), trial.current(p, released));
        }
        trial.reset();
        assertEquals(Value.OFF, trial.current(p, released));
        assertEquals(Value.OFF, trial.current(p, request));
    }

    @Test
    void sharedTrackRequiresFreshProofForEntryAndClearance() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var routes = p.plan.of(Kind.ROUTE);
        var a = routes.getFirst();
        var b = routes.getLast();
        var track = p.plan.ways.get(a).tracks().getFirst();
        assertEquals(track, p.plan.ways.get(b).tracks().getFirst());
        var partA = key("part/" + a + "/" + track);
        var partB = key("part/" + b + "/" + track);
        var trial = new DesignTrial();
        trial.set(partA, "持有", Value.ON);
        trial.set(partB, "持有", Value.ON);
        trial.set(a, "开放", Value.ON);
        trial.set(b, "开放", Value.OFF);
        trial.set(track, "接收有效", Value.ON);
        java.util.function.Consumer<Value> sample =
                occupied -> {
                    trial.set(track, "占用", occupied);
                    trial.set(track, "空闲", occupied.inverse());
                    trial.advance(p, "", null);
                };
        sample.accept(Value.ON);
        assertEquals(Value.OFF, trial.get(partA, "曾驶入"));
        sample.accept(Value.OFF);
        sample.accept(Value.UNKNOWN);
        sample.accept(Value.ON);
        assertEquals(Value.OFF, trial.get(partA, "曾驶入"));
        assertEquals(Value.OFF, trial.get(partB, "异常"));
        sample.accept(Value.OFF);
        sample.accept(Value.ON);
        assertEquals(Value.ON, trial.get(partA, "曾驶入"));
        assertEquals(Value.ON, trial.get(partB, "异常"));
        trial.set(b, "开放", Value.ON);
        sample.accept(Value.ON);
        assertEquals(Value.OFF, trial.get(partB, "曾驶入"));
        sample.accept(Value.UNKNOWN);
        sample.accept(Value.OFF);
        assertEquals(Value.OFF, trial.get(partA, "曾出清"));
        trial.set(partB, "持有", Value.OFF);
        sample.accept(Value.ON);
        sample.accept(Value.OFF);
        assertEquals(Value.ON, trial.get(partA, "曾出清"));
        assertEquals(Value.OFF, trial.get(partB, "曾出清"));
        assertEquals(Value.OFF, trial.get(partB, "异常"));
    }

    @Test
    void laterEntryIntoFirstTrackDoesNotExplainEarlierOccupancyAhead() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var way = p.plan.ways.get(p.plan.of(Kind.ROUTE).getFirst());
        String first = way.tracks().getFirst(), second = way.tracks().get(1);
        String firstPart = key("part/" + way.id() + "/" + first);
        String secondPart = key("part/" + way.id() + "/" + second);
        var trial = new DesignTrial();
        trial.set(way.id(), "开放", Value.ON);
        for (String track : List.of(first, second)) {
            trial.set(key("part/" + way.id() + "/" + track), "持有", Value.ON);
            trial.set(track, "占用", Value.OFF);
            trial.set(track, "接收有效", Value.ON);
        }
        trial.advance(p, "", null);
        trial.set(second, "占用", Value.ON);
        trial.advance(p, "", null);
        assertEquals(Value.ON, trial.get(secondPart, "异常"));
        trial.set(first, "占用", Value.ON);
        trial.advance(p, "", null);
        assertEquals(Value.ON, trial.get(firstPart, "曾驶入"));
        trial.advance(p, "", null);
        assertEquals(Value.OFF, trial.get(secondPart, "曾驶入"));
        assertEquals(Value.ON, trial.get(secondPart, "异常"));
    }

    @Test
    void conflictTable() {
        for (var mode : Conflict.values())
            for (Value old : List.of(Value.ON, Value.OFF)) {
                assertEquals(old, mode.next(old, Value.OFF, Value.OFF));
                assertEquals(Value.ON, mode.next(old, Value.ON, Value.OFF));
                assertEquals(Value.OFF, mode.next(old, Value.OFF, Value.ON));
                assertEquals(
                        mode == Conflict.HOLD ? old : Value.of(mode == Conflict.SET),
                        mode.next(old, Value.ON, Value.ON));
            }
    }

    @Test
    void routesAreReadyOnImportAndIncompleteDraftsRoundTrip(@TempDir Path root) throws Exception {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var routes = p.plan.of(Kind.ROUTE);
        assertEquals(2, p.enabledRoutes.size());
        assertEquals(2, p.buttons.size());
        var page = new Page(routes.getFirst(), "分配条件");
        var draft = p.graph(page);
        draft.add(Op.NOT, "", "", 24, 24);
        p.edits.graphs.put(page.id(), draft);
        p.deleteRoute(routes.getLast());
        var disk = new DesignFiles(new LkjPathVolume(UUID.randomUUID(), root));
        disk.save("未完", p);
        var back = disk.open("未完");
        assertEquals(Set.of(routes.getFirst()), back.enabledRoutes);
        assertTrue(back.check().stream().anyMatch(s -> s.contains("未连接")));
        back.addRoute(routes.getLast());
        assertEquals(2, back.enabledRoutes.size());
    }

    @Test
    void readersAreTypedAndGroupScopeIsAnOption() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var way = p.plan.of(Kind.ROUTE).getFirst();
        var g = p.graph(new Page(way, "分配条件"));
        var points =
                g.nodes.stream()
                        .filter(n -> n.reader == StateReader.POINTS)
                        .findFirst()
                        .orElseThrow();
        assertEquals(Set.copyOf(p.inputs(points.target)), Set.copyOf(points.states()));
        assertEquals("读取道岔状态", points.reader.title());
        // Two inverted outputs from the same reader must have separate NOT gates.
        var inverters =
                g.nodes.stream().filter(n -> n.op == Op.NOT).map(n -> n.y).sorted().toList();
        for (int i = 1; i < inverters.size(); i++)
            assertTrue(inverters.get(i) - inverters.get(i - 1) >= 36);
        assertEquals(
                p.plan.of(Kind.POINTS),
                StateReader.POINTS.sources(p, way).stream()
                        .map(StateReader.Source::target)
                        .toList());
        assertThrows(
                IllegalArgumentException.class,
                () -> StateReader.POINTS.select(p, points, new StateReader.Source(way, "")));
        var group =
                g.nodes.stream()
                        .filter(n -> n.reader == StateReader.TRACKS)
                        .findFirst()
                        .orElseThrow();
        assertEquals("全部经由段", group.range);
        assertEquals(List.of("空闲", "接收有效", "解锁"), group.states());
        assertEquals("全部", group.combine);
        var second = group.extra.keySet().iterator().next();
        StateReader.TRACKS.select(p, group, new StateReader.Source(way, "仍持有的区段"));
        assertSame(group, g.get(second));
        assertEquals("接收有效", group.state(second));
        var part = key("part/" + way + "/" + p.plan.ways.get(way).tracks().getFirst());
        assertTrue(StateReader.PART.sources(p, way).contains(new StateReader.Source(part, "")));
        assertFalse(StateReader.TRACK.sources(p, way).contains(new StateReader.Source(part, "")));
        assertTrue(
                StateReader.TRACKS.sources(p, part).contains(new StateReader.Source(part, "紧后一段")));
    }

    @Test
    void separateStatePinsKeepTheirOwnWiresAcrossSaveAndRemoval(@TempDir Path root)
            throws Exception {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var owner = p.plan.of(Kind.ROUTE).getFirst();
        var events = new LogicGraph();
        var n = events.add(Op.READ, p.plan.of(Kind.POINTS).getFirst(), "定位表示", 30, 45);
        n.reader = StateReader.POINTS;
        n.port = "定位表示";
        int lock = events.addState(n, "锁闭表示");
        int moving = events.addState(n, "转换中");
        var gate = events.add(Op.AND, "", "", 180, 45);
        events.wire(n.id, gate, 0);
        events.wire(lock, gate, 1);
        var inv = events.add(Op.NOT, "", "", 180, 120);
        events.wire(moving, inv, 0);
        var page = p.create(owner, "probe", "测试", false);
        events.add(Op.RESULT, owner, page.member(), 0, 0);
        p.edits.graphs.put(page.id(), events);
        var disk = new DesignFiles(new LkjPathVolume(UUID.randomUUID(), root));
        disk.save("道岔多端口", p);
        var back = disk.open("道岔多端口");
        var graph = back.graph(page);
        var reader = graph.get(n.id);
        assertSame(reader, graph.get(lock));
        assertEquals(StateReader.POINTS, reader.reader);
        assertEquals(List.of("定位表示", "锁闭表示", "转换中"), reader.states());
        var trial = new DesignTrial();
        trial.set(reader.target, "定位表示", Value.ON);
        trial.set(reader.target, "锁闭表示", Value.OFF);
        trial.set(reader.target, "转换中", Value.OFF);
        var values = trial.preview(back, page.id(), graph).values();
        assertEquals(Value.OFF, values.get(gate.id));
        assertEquals(Value.ON, values.get(inv.id));
        reader.changeState(lock, "解锁表示");
        trial.set(reader.target, "解锁表示", Value.ON);
        assertEquals(Value.ON, trial.preview(back, page.id(), graph).values().get(gate.id));
        graph.removeState(reader, reader.id);
        assertEquals(List.of(0, reader.id), graph.get(gate.id).sources);
        assertEquals("解锁表示", reader.port);
        assertEquals(List.of(moving), graph.get(inv.id).sources);
        graph.remove(reader);
        assertEquals(List.of(0), graph.get(inv.id).sources);
    }

    private static Node link(InterlockingProject p, Page dest, Page source, int socket) {
        var graph = p.graph(dest);
        var n = graph.add(Op.READ, source.owner(), source.member(), 0, 0);
        graph.wire(n.id, graph.output(), socket);
        p.edits.graphs.put(dest.id(), graph);
        return n;
    }

    @Test
    void hiddenReferencesAndFoldersSurviveRefresh(@TempDir Path root) throws Exception {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var a = p.addGroup(Kind.COMBINATION, "西咽喉");
        var b = p.addGroup(Kind.COMBINATION, "东咽喉");
        assertTrue(p.fields(a).isEmpty());
        var folder = p.folder("站内");
        p.edits.placement.put(a, folder);
        var state = p.create(a, "blocked", "封锁", true);
        var output = p.create(a, "echo", "复示", false);
        var copy = p.create(b, "other", "另一端", false);
        assertThrows(IllegalArgumentException.class, () -> p.create(a, "blocked", "同名", false));
        assertThrows(IllegalArgumentException.class, () -> p.create(a, "output", "输出", true));
        var g = p.graph(state);
        g.output().initial = true;
        g.output().conflict = Conflict.HOLD;
        p.edits.graphs.put(state.id(), g);
        link(p, output, state, 0);
        var read = link(p, copy, state, 0);
        var inv = p.graph(copy).add(Op.NOT, "", "", 0, 0);
        p.graph(copy).wire(read.id, inv, 0);
        p.graph(copy).wire(inv.id, p.graph(copy).output(), 0);
        var trial = new DesignTrial();
        assertEquals(Value.OFF, trial.current(p, copy));
        assertEquals(2, p.references(a, state.member()).size());
        assertTrue(p.references(a, output.member()).isEmpty());
        p.change(state, "lock", "封锁记忆", true);
        assertEquals(Value.ON, trial.current(p, output));
        assertEquals(Value.UNKNOWN, trial.current(p, copy));
        assertFalse(p.visiblePorts(b, a, "").contains(state.member()));
        assertTrue(p.check().stream().anyMatch(i -> i.contains("隐藏")));
        var disk = new DesignFiles(new LkjPathVolume(UUID.randomUUID(), root));
        disk.save("成员试验", p);
        var q = disk.open("成员试验");
        assertTrue(q.definition(state).hidden());
        assertEquals("lock", q.definition(state).id());
        assertEquals(folder, q.edits.placement.get(a));
        assertEquals(Conflict.HOLD, q.graph(state).output().conflict);
        assertTrue(q.graph(state).output().initial);
        q.removeFolder(folder);
        q.change(state, "newId", "新名称", false);
        q.rebuild();
        assertEquals(Value.OFF, trial.current(q, copy));
        assertEquals(2, q.references(a, state.member()).size());
        assertTrue(q.check().isEmpty(), () -> q.check().toString());
    }

    @Test
    void attributeCycleReportsPathAndStateBreaksIt() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        var a = p.addGroup(Kind.COMBINATION, "甲");
        var b = p.addGroup(Kind.COMBINATION, "乙");
        var first = p.create(a, "a", "允许", false);
        var second = p.create(b, "b", "条件", false);
        var memory = p.create(a, "c", "记忆", true);
        link(p, first, second, 0);
        var other = link(p, second, first, 0);
        var trial = new DesignTrial();
        assertEquals(Value.UNKNOWN, trial.current(p, first));
        assertTrue(
                p.check().stream()
                        .anyMatch(t -> t.contains("循环引用") && t.contains("允许") && t.contains("条件")));
        other.port = memory.member();
        link(p, memory, second, 0);
        assertTrue(trial.cycles(p).isEmpty());
        assertEquals(Value.OFF, trial.current(p, first));
    }

    @Test
    void outputOwnershipSurvivesRefresh() {
        var p = new InterlockingProject(List.of(station()), new Edits());
        for (var page : p.pages()) {
            var graph = p.graph(page);
            assertEquals(1, graph.nodes.stream().filter(n -> n.op.sink()).count());
            assertEquals(p.definition(page).type(), graph.output().op);
        }
        for (var part : p.partWays.keySet()) assertNull(p.definition(new Page(part, "output")));
        var point = p.plan.of(Kind.POINTS).getFirst();
        var page = new Page(point, "output");
        var g = p.graph(page);
        assertEquals(4, g.output().sources.size());
        assertThrows(IllegalArgumentException.class, () -> p.change(page, "output", "道岔", true));
        assertThrows(IllegalArgumentException.class, () -> p.delete(page));
        var constant = g.add(Op.TRUE, "", "", 0, 0);
        g.wire(constant.id, g.output(), 1);
        var trial = new DesignTrial();
        trial.set(point, "反位表示", Value.OFF);
        assertTrue(trial.preview(p, page.id(), g).results().get(g.output().id).contains("反位"));
        assertEquals(Value.OFF, trial.get(point, "反位表示"));
        g.output().target = "其他道岔";
        p.edits.graphs.put(page.id(), g);
        assertThrows(
                IllegalArgumentException.class, () -> new InterlockingProject(p.sheets, p.edits));
    }

    @Test
    void sharedBoundariesFollowOnlySurveyedIntervals() {
        var docs = split();
        var p = new InterlockingProject(List.of(docs.getFirst()), new Edits());
        var known =
                p.station.ends.keySet().stream()
                        .filter(k -> p.plan.signals.get(k).point().at() == 50)
                        .findFirst()
                        .orElseThrow();
        p.station.configure(
                known, new StationDesign.Profile(StationDesign.Block.FOUR, false, false));
        assertTrue(p.station.ends.get(known).interval().isEmpty());
        var partial = new InterlockingProject(List.of(docs.getFirst(), docs.getLast()), p.edits);
        assertEquals(docs.getLast().id().toString(), partial.station.ends.get(known).interval());
        assertTrue(partial.station.ends.get(known).neighbor().isEmpty());
        var complete = new InterlockingProject(docs, p.edits);
        assertEquals(docs.get(1).id().toString(), complete.station.ends.get(known).neighbor());
        assertEquals(StationDesign.Block.FOUR, complete.station.profile(known).block());
        assertEquals(2, complete.plan.boundaries.get(known).size());
    }
}
