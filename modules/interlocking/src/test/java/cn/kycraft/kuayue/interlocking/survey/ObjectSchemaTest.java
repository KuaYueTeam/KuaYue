package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.plan.*;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.survey.CombinationLibraryTest.*;
import static cn.kycraft.kuayue.interlocking.survey.StationBusTest.host;
import static cn.kycraft.kuayue.interlocking.survey.StationBusTest.peer;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration;
import cn.kycraft.kuayue.interlocking.signal.SignalConfiguration.Preset;
import cn.kycraft.kuayue.interlocking.survey.SurveyRails.Gate;

import org.junit.jupiter.api.Test;

import java.util.*;

class ObjectSchemaTest {
    private static void layout(InterlockingProject p, String id, String layout) {
        var g = p.plan.signals.get(id);
        p.plan.signals.put(
                id,
                new Gate(
                        g.point(),
                        g.forward(),
                        g.kind(),
                        g.id(),
                        g.number(),
                        new SignalConfiguration(
                                List.of(SignalConfiguration.Column.parse(layout)),
                                true,
                                false,
                                0,
                                0)));
        p.rebuild();
    }

    @Test
    void stationTrialSeedsRealLensesAndCoherentPositionWithoutWritingTheProject() {
        var p = stationProject();
        var x = p.plan.signals.keySet().iterator().next();
        var pt = p.plan.of(InterlockingPlan.Kind.POINTS).getFirst();
        var track = p.plan.of(InterlockingPlan.Kind.TRACK).getFirst();
        layout(p, x, "L H1 H2 U1 U2 B");
        var before = DesignFiles.edits(p.edits);
        var trial = new DesignTrial(p);
        assertEquals(Value.ON, trial.get(x, "H1"));
        assertEquals(Value.OFF, trial.get(x, "H2"));
        assertEquals(Value.UNKNOWN, trial.get(x, "H"));
        assertEquals(Value.ON, trial.get(pt, "定位表示"));
        assertEquals(Value.ON, trial.get(pt, "解锁表示"));
        assertEquals(Value.OFF, trial.get(pt, "锁闭表示"));
        assertEquals(Value.ON, trial.get(track, "空闲"));
        assertEquals(Value.ON, trial.get(track, "占用已知"));
        trial.occupation(track, Value.UNKNOWN);
        assertEquals(Value.OFF, trial.get(track, "占用已知"));
        trial.occupation(track, Value.ON);
        assertEquals(Value.OFF, trial.get(track, "空闲"));
        trial.signal(p, x, List.of("U1", "U2"));
        assertEquals(Value.OFF, trial.get(x, "H1"));
        assertEquals(Value.ON, trial.get(x, "U2"));
        assertEquals(Value.ON, trial.get(x, "开放"));
        assertEquals(Value.OFF, trial.get(x, "显示 H"));
        trial.position(pt, DesignTrial.Position.LOST);
        assertEquals(Value.ON, trial.get(pt, "失表示"));
        assertEquals(Value.OFF, trial.get(pt, "定位表示"));
        trial.position(pt, DesignTrial.Position.REVERSE);
        trial.lock(pt, Value.ON);
        assertEquals(Value.ON, trial.get(pt, "反位表示"));
        assertEquals(Value.OFF, trial.get(pt, "失表示"));
        assertEquals(Value.OFF, trial.get(pt, "解锁表示"));
        assertEquals(0, trial.step());
        var first = trial.advance(p, "", null);
        assertEquals(first.actions(), first.changedRequests());
        assertEquals(1, trial.step());
        assertTrue(trial.advance(p, "", null).changedRequests().isEmpty());
        assertEquals(Value.ON, trial.get(x, "U2"));
        trial.resetMemory();
        assertEquals(Value.ON, trial.get(pt, "反位表示"));
        trial.reset();
        assertEquals(Value.ON, trial.get(x, "H1"));
        assertEquals(Value.ON, trial.get(pt, "定位表示"));
        assertEquals(Value.OFF, trial.get(track, "占用"));
        assertArrayEquals(before, DesignFiles.edits(p.edits));
        layout(p, x, "A B");
        trial.reset(p);
        assertEquals(Value.ON, trial.get(x, "A"));
        assertEquals(Value.UNKNOWN, trial.get(x, "H1"));
    }

    @Test
    void mergedPinsMatchPhysicalLensesAndKeepConnectedIds() {
        var p = stationProject();
        var x = p.plan.signals.keySet().iterator().next();
        layout(p, x, "L H | U B");
        var t = template("light");
        var slot = host(t);
        t.sample(slot, Preset.EXIT_SHUNT.configuration());
        var d = CombinationTemplate.edit(pack(t));
        var g = new LogicGraph();
        var n = StateReader.SIGNAL.add(d, SELF, g, 20, 20);
        assertEquals(List.of("L", "H", "U", "B"), d.lamps(slot));
        assertFalse(n.states().contains("LU"));
        int yellow =
                n.extra.entrySet().stream()
                        .filter(e -> e.getValue().equals("U"))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        g.addState(n, "U2");
        g.addState(n, "A");
        var sink = g.add(Op.LAMP, slot, "output", 200, 20);
        sink.rule("", "US", yellow);
        sink.rule("", "H", g.add(Op.TRUE, "", "", 0, 0).id);
        String key = slot + "/output";
        d.edits.graphs.put(key, g);
        var saved = CombinationTemplate.export(d);
        var child = p.combinations.instantiate(saved, "X3", Map.of(slot, new Link(x, false)));
        var out = new Page(x, "output");
        assertFalse(p.graph(out).get(n.id).states().contains("U2"));
        assertTrue(p.check().isEmpty(), () -> p.check().toString());
        layout(p, x, "Z B L U H");
        assertEquals("U", p.graph(out).get(yellow).state(yellow));
        assertTrue(p.graph(out).get(n.id).states().contains("Z"));
        assertFalse(saved.main().graphs.get(key).get(n.id).states().contains("Z"));
        assertEquals("灭", p.schema(x).resolveLamps("US").orElseThrow().get("Z"));
        assertEquals("闪", p.schema(x).resolveLamps("US").orElseThrow().get("U"));
        var trial = new DesignTrial();
        trial.set(x, "U", Value.ON);
        var cmd = trial.preview(p, out.id(), p.graph(out));
        assertEquals(Map.of("U", "闪", "B", "灭", "L", "灭", "H", "灭", "Z", "灭"), cmd.lampModes());
        layout(p, x, "U1 L H U2 B");
        assertEquals(yellow, p.graph(out).output().sources.getFirst());
        assertEquals("U", p.graph(out).get(yellow).state(yellow));
        assertTrue(p.check().stream().anyMatch(v -> v.contains("缺少") && v.endsWith(" U")));
        assertTrue(p.check().stream().anyMatch(v -> v.contains("灯位") && v.contains("US")));
        assertFalse(p.combinations.candidates(child, slot, false).contains(x));
        layout(p, x, "U H B L");
        assertEquals(yellow, p.graph(out).output().sources.getFirst());
        assertTrue(p.check().isEmpty(), () -> p.check().toString());
    }

    @Test
    void publicReadSurvivesStateToAttributeChangeButCyclesAreRechecked() {
        var p = stationProject();
        var base = template("LXZ");
        var h = host(base);
        base.definitions.put("self/@a", new Member("@a", "LXJ", "列车信号", Op.STATE, false));
        base.inputs.put("self/#k", new Input("k", "k", false, false, false));
        var aux = template("test");
        var m = host(aux);
        var api = CombinationInterface.sample(base);
        var slot = peer(aux, api);
        var g = new LogicGraph();
        var r = g.add(Op.READ, slot, "@LXJ", 0, 0);
        r.reader = StateReader.STATE;
        var out = g.add(Op.BIND, SELF, binding(slot), 0, 0);
        out.bind(Map.of("#k", base.inputs.get("self/#k")));
        g.wire(r.id, out, 0);
        aux.graphs.put("self/" + binding(slot), g);
        var draft = CombinationTemplate.edit(pack(aux));
        assertTrue(draft.check().isEmpty(), () -> draft.check().toString());
        var x = p.plan.signals.keySet().iterator().next();
        String a = p.combinations.instantiate(pack(base), "A", Map.of(h, new Link(x, false)));
        String b = p.combinations.instantiate(pack(aux), "B", Map.of(m, new Link(x, false)));
        assertTrue(new DesignTrial().cycles(p).isEmpty());
        base.definitions.put("self/@a", new Member("@a", "LXJ", "改名", Op.RESULT, false));
        var echo = new LogicGraph();
        var i = echo.add(Op.READ, SELF, "#k", 0, 0);
        echo.wire(i.id, echo.add(Op.RESULT, SELF, "@a", 1, 1), 0);
        base.graphs.put("self/@a", echo);
        p.combinations.install(pack(base), true);
        assertEquals(a, p.edits.instances.get(b).children().get(slot).target());
        var read = p.graph(new Page(b, binding(slot))).get(r.id);
        assertEquals("@a", read.port);
        assertEquals(StateReader.ATTRIBUTE, StateReader.of(p, read));
        assertFalse(new DesignTrial().cycles(p).isEmpty());
        api.memory.add("LXJ");
        p.combinations.install(pack(aux), true);
        assertFalse(p.combinations.candidates(b, slot, false).contains(a));
    }

    @Test
    void circuitRequirementsIncludeDirectContactAndFeedWithoutUnusedLenses() {
        var p = stationProject();
        var t = template("reader");
        var h = host(t);
        t.sample(h, Preset.ENTRY.configuration());
        var c = t.board.add("侧灯", List.of());
        String a = c.point(20, 20), b = c.point(60, 20);
        var n = c.logic.add(Op.READ, h, "L", 0, 0);
        var yellow = c.logic.addState(n, "U2");
        c.logic.addState(n, "A");
        c.feeds.add(new CircuitBoard.Feed(a, n.id));
        c.contact(a, b, yellow, false);
        var u = RoleUsage.inspect(t, t.graphs, h);
        assertEquals(Set.of("U2", "L"), u.reads);
        var devices = List.copyOf(p.plan.signals.keySet());
        var x = devices.getFirst();
        var y = devices.getLast();
        layout(p, x, "L H U1 U2");
        layout(p, y, "U L H");
        var i = p.combinations.instantiate(pack(t), "入口", Map.of(h, new Link(x, false)));
        var j = p.combinations.instantiate(pack(t), "出口", Map.of(h, new Link(y, false)));
        assertTrue(p.combinations.candidates(i, h, false).contains(x));
        assertFalse(p.combinations.candidates(i, h, false).contains(y));
        assertEquals(1, p.bus.issues.size(), p.bus.issues.toString());
        assertTrue(p.bus.issues.iterator().next().contains("U2"));
        assertEquals(1, p.references(x, "U2").size());
        assertTrue(p.references(x, "A").isEmpty());
        var trial = new DesignTrial();
        trial.set(x, "L", Value.ON);
        trial.set(x, "U2", Value.ON);
        trial.set(y, "L", Value.ON);
        assertEquals(Value.ON, trial.current(p, new Page(i, CircuitBoard.tap("侧灯", b))));
        assertEquals(Value.UNKNOWN, trial.current(p, new Page(j, CircuitBoard.tap("侧灯", b))));
        layout(p, y, "L U2 H");
        assertTrue(p.bus.issues.isEmpty());
        assertEquals(yellow, p.bus.board(j).circuits.get("侧灯").wires.getFirst().control());
    }

    @Test
    void sampledMembersAreOptionsAndOnlyWiredMembersConstrainSearch() {
        var p = stationProject();
        var provider = template("p");
        var h = host(provider);
        var x = p.plan.signals.keySet().iterator().next();
        provider.definitions.put("self/@one", new Member("@one", "one", "甲", Op.STATE, false));
        provider.definitions.put("self/@two", new Member("@two", "two", "乙", Op.STATE, false));
        var api = CombinationInterface.sample(provider);
        var reader = template("reader");
        var m = host(reader);
        var slot = peer(reader, api);
        var c = reader.board.add("测试", List.of());
        c.feeds.add(
                new CircuitBoard.Feed(c.point(0, 0), c.logic.add(Op.READ, slot, "@one", 0, 0).id));
        provider.definitions.remove("self/@two");
        String a = p.combinations.instantiate(pack(provider), "A", Map.of(h, new Link(x, false)));
        String b = p.combinations.instantiate(pack(reader), "B", Map.of(m, new Link(x, false)));
        assertEquals(a, p.edits.instances.get(b).children().get(slot).target());
        provider.definitions.put("self/@one", new Member("@one", "renamed", "甲", Op.STATE, false));
        p.combinations.install(pack(provider), true);
        assertFalse(p.edits.instances.get(b).children().get(slot).bound());
        assertFalse(p.bus.issues.isEmpty());
    }

    @Test
    void valueTypesAreNamedAndPlugsRequireEveryField() {
        var a = GraphType.Bundle.bits(List.of("A", "B", "C"));
        assertEquals(a, GraphType.Bundle.bits(List.of("C", "A", "B")));
        assertTrue(a.provides(GraphType.Bundle.bits(List.of("B"))));
        assertNotEquals(a, GraphType.Bundle.bits(List.of("B")));
        assertFalse(a.provides(GraphType.Bundle.of(List.of("B"), RailwayOutputs.LAMP_MODE)));
        assertFalse(
                GraphType.Bundle.of(List.of("B"), RailwayOutputs.CAB_CODE)
                        .provides(GraphType.Bundle.of(List.of("B"), RailwayOutputs.LAMP_MODE)));
        var d = template("d");
        var h = host(d);
        d.sample(h, SignalConfiguration.Template.DUAL_EXIT.layout());
        var p = CombinationTemplate.edit(pack(d));
        assertTrue(p.validLamp(h, "L1+L2S"));
        assertFalse(p.validLamp(h, "L1+L1S"));
        assertFalse(p.validLamp(h, "L"));
        assertFalse(p.validLamp(h, "LU"));
        assertFalse(p.readable(h, h, "output"));
        assertEquals(RailwayOutputs.LAMP_MODE, p.schema(h).commands().fields().get("L2"));
    }

    @Test
    void inputBindingsUseDeclaredInputsAndRetainRemovedSockets() {
        var station = stationProject();
        var provider = template("controller");
        var h = host(provider);
        provider.inputs.put("self/#test", new Input("test", "别的输入", false, false, false));
        provider.inputs.put("self/#wire", new Input("lamp", "灯丝", false, false, false));
        var drive = template("drive");
        var m = host(drive);
        var api = new CombinationInterface();
        api.require("lamp", CombinationInterface.Type.INPUT);
        var slot = peer(drive, api);
        var graph = new LogicGraph();
        var n = graph.add(Op.BIND, SELF, binding(slot), 0, 0);
        n.bind(Map.of("#lamp", provider.inputs.get("self/#wire")));
        var power = graph.add(Op.TRUE, "", "", 0, 0);
        graph.wire(power.id, n, 0);
        drive.graphs.put("self/" + binding(slot), graph);
        var x = station.plan.signals.keySet().iterator().next();
        var a =
                station.combinations.instantiate(
                        pack(provider), "A", Map.of(h, new Link(x, false)));
        var b =
                station.combinations.instantiate(
                        pack(drive), "B", Map.of(m, new Link(x, false), slot, new Link(a, true)));
        var path = new Page(b, binding(slot));
        assertEquals(List.of("#wire"), station.graph(path).output().bindings);
        var field = provider.inputs.remove("self/#wire");
        station.combinations.install(pack(provider), true);
        assertEquals(power.id, station.graph(path).output().sources.getFirst());
        assertEquals(List.of("missing:#lamp"), station.graph(path).output().bindings);
        assertTrue(station.check().stream().anyMatch(s -> s.contains("缺少输入")));
        provider.inputs.put("self/#newKey", field);
        station.combinations.install(pack(provider), true);
        assertEquals(List.of("#newKey"), station.graph(path).output().bindings);
        var trial = new DesignTrial();
        assertEquals(Value.ON, trial.current(station, new Page(a, "#newKey")));
        assertEquals(Value.OFF, trial.current(station, new Page(a, "#test")));
    }

    @Test
    void retargetByPublicIdentityNeverByTheFirstChoice() {
        var p = stationProject();
        String a = p.addGroup(InterlockingPlan.Kind.COMBINATION, "A");
        String b = p.addGroup(InterlockingPlan.Kind.COMBINATION, "B");
        var k = p.create(a, "signal", "甲", true);
        p.create(b, "other", "甲", true);
        var g = new LogicGraph();
        var n = g.add(Op.READ, a, k.member(), 0, 0);
        n.reader = StateReader.STATE;
        StateReader.STATE.select(p, n, new StateReader.Source(b, ""));
        assertEquals(k.member(), n.port);
        assertFalse(p.readable(a, b, n.port));
        StateReader.STATE.select(p, n, new StateReader.Source(a, ""));
        var next = p.create(b, "signal", "乙", false);
        StateReader.STATE.select(p, n, new StateReader.Source(b, ""));
        assertEquals(next.member(), n.port);
        assertEquals(StateReader.ATTRIBUTE, StateReader.of(p, n));
    }

    @Test
    void displayCodeCannotBeASingleLampAndCarrierCommandsHaveIndependentFields() {
        var t = template("code");
        var h = host(t);
        t.sample(h, Preset.EXIT.configuration());
        var track = t.addRole(new Role("track", "轨道", InterlockingPlan.Kind.TRACK, "", 0, 0));
        var g = new LogicGraph();
        var power = g.add(Op.TRUE, "", "", 0, 0);
        var out = g.add(Op.CODE, track, "output", 100, 0);
        out.rule("上行", "LU", power.id);
        out.rule("127", "U2S", power.id);
        t.graphs.put(track + "/output", g);
        var draft = CombinationTemplate.edit(pack(t));
        assertTrue(draft.check().isEmpty(), () -> draft.check().toString());
        assertTrue(draft.inputs(h).contains("显示 LU"));
        assertFalse(draft.validLamp(h, "LU"));
        assertEquals(
                GraphType.Bundle.of(List.of("127", "上行"), RailwayOutputs.CAB_CODE),
                draft.schema(track).commands());
        var page = new Page(track, "output");
        var actual = draft.graph(page);
        assertEquals(
                Map.of("上行", "LU", "127", "U2S"),
                new DesignTrial().preview(draft, page.id(), actual).carrierCodes());
        actual.output().code(1, "H+B");
        assertTrue(draft.check().stream().anyMatch(s -> s.contains("发码无效")));
    }

    @Test
    void unusedReadCreatesNeitherAReferenceNorAnInstantaneousCycle() {
        var p = stationProject();
        var owner = p.addGroup(InterlockingPlan.Kind.COMBINATION, "reader");
        var a = p.create(owner, "a", "开关", false);
        var g = p.graph(a);
        g.add(Op.READ, owner, a.member(), 10, 20);
        g.wire(g.add(Op.TRUE, "", "", 0, 0).id, g.output(), 0);
        p.edits.graphs.put(a.id(), g);
        assertTrue(p.references(owner, a.member()).isEmpty());
        assertTrue(new DesignTrial().cycles(p).isEmpty());
        assertEquals(Value.ON, new DesignTrial().current(p, a));
    }

    @Test
    void onlyRemovingTheLastWireDropsTheMissingPin() {
        var t = template("m");
        String slot = host(t);
        t.sample(slot, Preset.EXIT_SHUNT.configuration());
        var p = CombinationTemplate.edit(pack(t));
        var g = new LogicGraph();
        var n = StateReader.SIGNAL.add(p, SELF, g, 0, 0);
        int u =
                n.extra.entrySet().stream()
                        .filter(e -> e.getValue().equals("U"))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        var or = g.add(Op.OR, "", "", 0, 0);
        g.wire(u, or, 0);
        g.wire(u, or, 1);
        var out = g.add(Op.LAMP, slot, "output", 0, 0);
        out.rule("", "L", or.id);
        p.edits.graphs.put(slot + "/output", g);
        p.edits.draft.sample(slot, Preset.ENTRY.configuration());
        p.normalize();
        int u1 =
                n.extra.entrySet().stream()
                        .filter(e -> e.getValue().equals("U1"))
                        .findFirst()
                        .orElseThrow()
                        .getKey();
        g.wire(u1, or, 0);
        p.normalize();
        assertTrue(n.owns(u));
        g.wire(u1, or, 1);
        p.normalize();
        assertFalse(n.owns(u));
        assertEquals(List.of(u1, u1), or.sources);
        assertTrue(p.check().isEmpty(), () -> p.check().toString());
    }
}
