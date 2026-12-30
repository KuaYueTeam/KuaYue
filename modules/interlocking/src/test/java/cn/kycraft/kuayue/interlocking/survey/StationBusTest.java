package cn.kycraft.kuayue.interlocking.survey;

import cn.kycraft.kuayue.interlocking.plan.*;

import static cn.kycraft.kuayue.interlocking.design.CircuitBoard.*;
import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.survey.CombinationLibraryTest.*;
import static cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class StationBusTest {
    static String line = "十五线";

    static CombinationTemplate box(String name) {
        var t = template(name);
        t.board.terminal("a", "A", false);
        t.board.terminal("b", "B", true);
        t.board.add(line, fields(FIFTEEN));
        return t;
    }

    static Value at(
            InterlockingProject p, DesignTrial trial, String owner, String term, String field) {
        return trial.current(p, new Page(owner, tap(line, pin(term, field))));
    }

    @Test
    void parallelAndNoBackfeed() {
        var t = box("Q");
        var c = t.board.circuits.get(line);
        for (String id : List.of("P", "Q", "K")) {
            t.inputs.put("self/#" + id, new DigitalPort(id, id, false, false, false));
            c.logic.add(Op.READ, SELF, "#" + id, 0, 0);
        }
        c.wires.removeFirst();
        c.contact("a:01", "b:01", 3, false);
        c.feeds.add(new Feed("a:01", 1));
        c.feeds.add(new Feed("a:02", 1));
        c.feeds.add(new Feed("b:01", 2));
        var p = CombinationTemplate.edit(pack(t));
        var tr = new DesignTrial();
        for (int i = 0; i < 8; i++) {
            boolean left = (i & 1) > 0, right = (i & 2) > 0, contact = i > 3;
            tr.set(SELF, "#P", Value.of(left));
            tr.set(SELF, "#Q", Value.of(right));
            tr.set(SELF, "#K", Value.of(contact));
            assertEquals(Value.of(left || contact && right), at(p, tr, SELF, "a", "01"));
            assertEquals(Value.of(right || contact && left), at(p, tr, SELF, "b", "01"));
            assertEquals(Value.of(left), at(p, tr, SELF, "a", "02"));
            assertEquals(Value.OFF, at(p, tr, SELF, "a", "03"));
        }
        assertTrue(tr.cycles(p).isEmpty());
        var p2 = CombinationTemplate.edit(CombinationTemplate.export(p));
        assertEquals(Value.ON, at(p2, tr, SELF, "a", "01"));
    }

    @Test
    void forkManuallyMappedThenReordered() {
        var p = stationProject();
        var busId = p.bus.create("6502");
        var bus = p.edits.buses.get(busId);
        var pt = p.plan.of(Kind.POINTS).getFirst();
        var t = box("DD");
        t.master = t.addRole(new Role("turnout", "宿主", Kind.POINTS, "", 0, 0));
        t.board.terminal("c", "C", true);
        var c = t.board.circuits.get(line);
        c.connect("a:02", "c:02");
        var dd = p.combinations.create(pack(t), "");
        p.bus.place(busId, dd, pt, "", "");
        var m = p.bus.mount(dd);
        var legs = p.bus.topology.directions(m);
        assertEquals(3, legs.size());
        var children = new ArrayList<String>();
        for (int i = 0; i < 3; i++) {
            var leg = legs.get(i);
            m.bind(List.of("a", "b", "c").get(i), leg);
            var span = p.bus.topology.legs(m.site).get(leg).span();
            var child = p.addGroup(Kind.COMBINATION, "Q" + i);
            children.add(child);
            p.bus.place(busId, child, p.plan.spans.get(span).track(), span, "");
        }
        String power = children.getFirst();
        var src = p.bus.edit(power).circuits.get(line);
        int node = src.logic.add(Op.TRUE, "", "", 0, 0).id;
        var pin = p.bus.board(power).terminals.keySet().iterator().next();
        for (String f : List.of("01", "02")) src.feeds.add(new Feed(pin(pin, f), node));
        bus.bundle("辅助", List.of("试验", "复核"));
        p.rebuild();
        assertEquals(4, p.bus.board(dd).circuits.get("辅助").wires.size());
        assertTrue(p.bus.issues.isEmpty(), p.bus.issues.toString());
        var tr = new DesignTrial();
        assertEquals(Value.ON, at(p, tr, dd, "b", "01"));
        assertEquals(Value.OFF, at(p, tr, dd, "c", "01"));
        assertEquals(Value.ON, at(p, tr, dd, "c", "02"));
        String insert = p.addGroup(Kind.COMBINATION, "P");
        var at = p.bus.mount(power);
        p.bus.place(busId, insert, at.host, at.site, "");
        p.bus.edit(insert).circuits.get(line).wires.clear();
        p.rebuild();
        boolean before = at(p, tr, dd, "b", "01") == Value.ON;
        bus.move(insert, -1);
        p.rebuild();
        assertNotEquals(before, at(p, tr, dd, "b", "01") == Value.ON);
        var restored =
                new InterlockingProject(
                        p.sheets, DesignFiles.decodeEdits(DesignFiles.edits(p.edits)));
        assertEquals(p.bus.neighbors, restored.bus.neighbors);
        assertEquals(m.mapping, restored.bus.mount(dd).mapping);
        assertEquals(at(p, tr, dd, "b", "01"), at(restored, tr, dd, "b", "01"));
        assertTrue(restored.bus.board(insert).circuits.get(line).wires.isEmpty());
        assertEquals(pt, p.combinations.master(dd));
        assertThrows(
                IllegalArgumentException.class,
                () -> p.bus.place(p.bus.create("另一路"), dd, pt, "", ""));
    }

    @Test
    void physicalLoopAndDigitalFeedback() {
        var t = box("LXZ");
        var c = t.board.circuits.get(line);
        c.connect("a:01", "b:01");
        var p = CombinationTemplate.edit(pack(t));
        var tr = new DesignTrial();
        assertEquals(Value.OFF, at(p, tr, SELF, "a", "01"));
        c = p.bus.board(SELF).circuits.get(line);
        var sense = c.logic.add(Op.READ, SELF, tap(line, "b:01"), 0, 0);
        var not = c.logic.add(Op.NOT, "", "", 0, 0);
        c.logic.wire(sense.id, not, 0);
        c.feeds.add(new Feed("a:01", not.id));
        p.rebuild();
        assertEquals(Value.UNKNOWN, at(p, tr, SELF, "a", "01"));
        assertFalse(tr.cycles(p).isEmpty());
    }

    static String host(CombinationTemplate t) {
        return t.master = t.addRole(new Role("signal", "信号机", Kind.SIGNAL, "", 0, 0));
    }

    static String peer(CombinationTemplate t, CombinationInterface spec) {
        return t.addInterface(new Role("peer", "引用", Kind.COMBINATION, "", 0, 0), spec);
    }

    @Test
    void peerInterfacesAndRoleBindings() {
        var p = stationProject();
        var base = template("LXZ");
        var h = host(base);
        base.definitions.put("self/@secret", new Member("@secret", "ZCJ", "ZCJ", Op.STATE, false));
        base.inputs.put("self/#internal", new DigitalPort("receive", "接入", false, false, false));
        var g = new LogicGraph();
        var v = g.add(Op.READ, SELF, "#internal", 0, 0);
        var out = g.add(Op.STATE, SELF, "@secret", 0, 0);
        g.wire(v.id, out, 0);
        base.graphs.put("self/@secret", g);
        var aux = template("LXF");
        var master = host(aux);
        var slot = peer(aux, CombinationInterface.sample(base));
        var c = aux.board.add("检查", List.of());
        var point = c.point(23, 47);
        var read = c.logic.add(Op.READ, slot, "@ZCJ", 0, 0);
        c.feeds.add(new Feed(point, read.id));
        var bench = CombinationTemplate.edit(pack(aux));
        var binding = new Page(slot, "#receive");
        var bg = bench.graph(binding);
        bg.wire(bg.add(Op.TRUE, "", "", 0, 0).id, bg.output(), 0);
        bench.edits.graphs.put(binding.id(), bg);
        var t = CombinationTemplate.export(bench);
        assertEquals(1, t.templates().size());
        var signal = p.plan.of(Kind.SIGNAL).getFirst();
        var other = p.plan.of(Kind.SIGNAL).getLast();
        var x = p.combinations.instantiate(t, "X", Map.of(master, new Link(signal, false)));
        assertFalse(p.edits.instances.get(x).children().get(slot).bound());
        var y = p.combinations.instantiate(pack(base), "Y", Map.of(h, new Link(signal, false)));
        assertEquals(Link.search(y), p.edits.instances.get(x).children().get(slot));
        assertFalse(p.combinations.controllers.containsKey(signal));
        assertTrue(p.bus.issues.isEmpty(), p.bus.issues.toString());
        var tr = new DesignTrial();
        assertEquals(Value.ON, tr.current(p, new Page(y, "#internal")));
        assertEquals(Value.OFF, tr.current(p, new Page(x, tap("检查", point))));
        tr.advance(p, "", null);
        assertEquals(Value.ON, tr.current(p, new Page(x, tap("检查", point))));
        var y2 = p.combinations.instantiate(pack(base), "Y2", Map.of(h, new Link(signal, false)));
        assertEquals(2, p.combinations.candidates(x, slot, true).size());
        assertEquals(Link.search(y), p.edits.instances.get(x).children().get(slot));
        p.combinations.rebind(x, slot, new Link(y2, true));
        p.combinations.rebind(y2, h, new Link(other, false));
        assertEquals(new Link(y2, true), p.edits.instances.get(x).children().get(slot));
        p.combinations.rebind(x, slot, Link.search(""));
        assertEquals(Link.search(y), p.edits.instances.get(x).children().get(slot));
        p.combinations.rebind(y, h, new Link(other, false));
        assertFalse(p.edits.instances.get(x).children().get(slot).bound());
    }

    @Test
    void recursiveReferencesNotRecursiveOwnership() {
        var p = stationProject();
        var t = template("SDZ");
        var host = t.master = t.addRole(new Role("pt", "道岔", Kind.POINTS, "", 0, 0));
        var spec = new CombinationInterface();
        spec.purpose = "SDZ";
        spec.require("ZCJ", CombinationInterface.Type.SIGNAL);
        var other = peer(t, spec);
        t.definitions.put("self/@a", new Member("@a", "ZCJ", "状态", Op.STATE, false));
        var master = p.plan.of(Kind.POINTS).getFirst();
        var a = p.combinations.instantiate(pack(t), "A", Map.of(host, new Link(master, false)));
        var b = p.combinations.instantiate(pack(t), "B", Map.of(host, new Link(master, false)));
        assertEquals(b, p.edits.instances.get(a).children().get(other).target());
        assertEquals(a, p.edits.instances.get(b).children().get(other).target());
        var parent = template("parent");
        var nested = template("nested");
        var required = new CombinationInterface();
        required.purpose = parent.id;
        nested.parentRole = peer(nested, required);
        String slot = parent.addRole(new Role("r", "子组合", Kind.COMBINATION, nested.uuid, 0, 0));
        var top =
                p.combinations.instantiate(pack(parent, nested), "P", Map.of(slot, Link.pending()));
        var child = p.edits.instances.get(top).children().get(slot).target();
        assertEquals(top, p.edits.instances.get(child).children().get(nested.parentRole).target());
        assertThrows(
                IllegalArgumentException.class,
                () -> p.bus.place(p.bus.create("6502"), child, master, "", ""));
    }

    @Test
    void uncertainContactAndChangeover() {
        var t = box("DD");
        t.master = t.addRole(new Role("p", "道岔", Kind.POINTS, "", 0, 0));
        t.board.terminal("c", "C", true);
        var c = t.board.circuits.get(line);
        c.wires.removeFirst();
        var ctrl = c.logic.add(Op.READ, t.master, "定位表示", 0, 0);
        var power = c.logic.add(Op.TRUE, "", "", 0, 0);
        c.feeds.add(new Feed("a:01", power.id));
        c.contact("a:01", "b:01", ctrl.id, false);
        c.contact("a:01", "c:01", ctrl.id, true);
        var p = CombinationTemplate.edit(pack(t));
        var tr = new DesignTrial();
        assertEquals(Value.UNKNOWN, at(p, tr, SELF, "b", "01"));
        assertEquals(Value.ON, at(p, tr, SELF, "a", "01"));
        for (boolean normal : new boolean[] {true, false}) {
            tr.set(t.master, "定位表示", Value.of(normal));
            assertEquals(Value.of(normal), at(p, tr, SELF, "b", "01"));
            assertEquals(Value.of(!normal), at(p, tr, SELF, "c", "01"));
        }
    }

    @Test
    void manualElevenLineFromSurveyThroughContactsIntoLamp() throws Exception {
        var p = stationProject();
        String bus = p.bus.create("乙站");
        String pt = p.plan.of(Kind.POINTS).getFirst();
        var dd = p.combinations.create(pack(fixture("bus_dd")), "");
        p.bus.place(bus, dd, pt, "", "");
        var junction = p.bus.mount(dd);
        var legs = p.bus.topology.legs(junction.site);
        var codes = Map.of("west", "A", "main", "B", "loop", "C");
        legs.forEach((id, leg) -> junction.bind(codes.get(leg.rail()), id));
        var way =
                p.plan.ways.values().stream()
                        .filter(
                                w ->
                                        w.spans().stream()
                                                .anyMatch(
                                                        k ->
                                                                p.plan.ends
                                                                        .get(k)
                                                                        .rail()
                                                                        .equals("main")))
                        .findFirst()
                        .orElseThrow();
        var source = p.combinations.create(pack(fixture("bus_test")), "");
        var approach = way.spans().getFirst();
        p.bus.place(bus, source, p.plan.spans.get(approach).track(), approach, "");
        var m = p.bus.mount(source);
        var directions = p.bus.topology.directions(m);
        m.bind("A", directions.getFirst());
        m.bind("B", directions.getLast());
        var section = p.combinations.create(pack(fixture("bus_q")), "");
        var span = way.spans().getLast();
        String track = p.plan.spans.get(span).track();
        p.bus.place(bus, section, track, span, "");
        m = p.bus.mount(section);
        directions = p.bus.topology.directions(m);
        m.bind("A", directions.getFirst());
        m.bind("B", directions.getLast());
        var signal = way.to();
        var lxz = p.combinations.create(pack(fixture("bus_lxz")), "");
        p.bus.place(bus, lxz, signal, "", "");
        m = p.bus.mount(lxz);
        directions = p.bus.topology.directions(m);
        m.bind("A", directions.getFirst());
        m.bind("B", directions.getLast());
        p.rebuild();
        assertTrue(p.bus.issues.isEmpty(), p.bus.issues.toString());
        var tr = new DesignTrial();
        var page = new Page(signal, "output");
        var loaded = DesignFiles.decode(DesignFiles.encode(p));
        var g = loaded.graph(page);
        for (int i = 0; i < 8; i++) {
            tr.set(source, "#supply", Value.of((i & 1) != 0));
            tr.set(track, "锁闭", Value.of((i & 2) != 0));
            tr.set(pt, "定位表示", Value.of((i & 4) != 0));
            tr.set(pt, "反位表示", Value.of((i & 4) == 0));
            var expected = i == 7 ? "L" : "H";
            assertEquals(
                    expected,
                    tr.preview(loaded, page.id(), g).results().get(g.output().id),
                    "inputs " + i);
            assertEquals(Value.of(i == 7), at(loaded, tr, lxz, "A", "11"));
            assertEquals(Value.OFF, at(loaded, tr, lxz, "B", "11"));
        }
    }

    @Test
    void extraCutDoesNotChangeLocalJunctionIdentity() throws Exception {
        var p = stationProject();
        var bus = p.bus.create("复测");
        String pt = p.plan.of(Kind.POINTS).getFirst();
        var owner = p.combinations.create(pack(fixture("bus_dd")), "");
        p.bus.place(bus, owner, pt, "", "");
        var m = p.bus.mount(owner);
        var codes = Map.of("west", "A", "main", "B", "loop", "C");
        p.bus.topology.legs(m.site).forEach((k, v) -> m.bind(codes.get(v.rail()), k));
        var doc = p.sheets.getFirst().copy();
        var main =
                doc.map.rails.stream()
                        .filter(r -> r.edge().equals("main"))
                        .findFirst()
                        .orElseThrow();
        var joints = new ArrayList<>(doc.map.insulators);
        joints.add(new SurveyRails.Insulator(main.point(11), UUID.randomUUID()));
        doc.map = new SurveyRails(doc.map.rails, doc.map.gates, joints, doc.map.turns);
        var revised =
                new InterlockingProject(
                        List.of(doc), DesignFiles.decodeEdits(DesignFiles.edits(p.edits)));
        var next = revised.bus.mount(owner);
        assertEquals(m.mapping, next.mapping);
        assertEquals(
                "main", revised.bus.topology.legs(next.site).get(next.mapping.get("B")).rail());
        assertTrue(revised.bus.issues.isEmpty(), revised.bus.issues.toString());
        next.bind("C", next.mapping.get("B"));
        assertEquals(m.mapping.get("C"), next.mapping.get("B"));
    }

    @Test
    void sameBusFieldOnAnotherParentStaysIsolated() {
        var p = stationProject();
        var a = p.bus.create("甲");
        var b = p.bus.create("乙");
        String signal = p.plan.of(Kind.SIGNAL).getLast();
        String l = p.addGroup(Kind.COMBINATION, "左");
        String r = p.addGroup(Kind.COMBINATION, "右");
        p.bus.place(a, l, signal, "", "");
        p.bus.place(b, r, signal, "", "");
        var c = p.bus.board(l).circuits.get(line);
        c.feeds.add(new Feed(c.wires.getFirst().a(), c.logic.add(Op.TRUE, "", "", 0, 0).id));
        p.rebuild();
        var tr = new DesignTrial();
        assertTrue(tr.levels(p, l).containsValue(Value.ON));
        assertFalse(tr.levels(p, r).containsValue(Value.ON));
    }

    @Test
    void twoInlineSignalBoxesAndOneEndCapKeepTheirOwnTerminals() {
        var p = stationProject();
        var parent = p.bus.create("全站");
        var x = p.plan.of(Kind.SIGNAL).getFirst();
        var site = p.plan.sites.get(x);
        var leg = p.bus.topology.legs(site).keySet().iterator().next();
        assertEquals(1, p.bus.topology.legs(site).size());
        var lxz = box("LXZ");
        host(lxz);
        var yx = box("YX");
        host(yx);
        var cap = box("端");
        cap.board.removeTerminal("b");
        var a = p.combinations.create(pack(lxz), "");
        var b = p.combinations.create(pack(yx), "");
        var end = p.combinations.create(pack(cap), "");
        p.bus.place(parent, a, x, "", "");
        var ma = p.bus.mount(a);
        ma.bind("a", "inside");
        ma.bind("b", leg);
        p.rebuild();
        var outside = new BusTopology.End(a, "inside");
        assertNull(p.bus.neighbors.get(outside));
        p.bus.place(parent, end, x, "", "");
        p.bus.mount(end).bind("a", leg);
        p.bus.place(parent, b, x, "", "");
        var mb = p.bus.mount(b);
        mb.bind("a", "inside");
        mb.bind("b", leg);
        p.rebuild();
        assertEquals(x, p.combinations.master(a));
        assertEquals(x, p.combinations.master(b));
        assertEquals(new BusTopology.End(b, leg), p.bus.neighbors.get(outside));
        assertEquals(
                new BusTopology.End(end, leg),
                p.bus.neighbors.get(new BusTopology.End(b, "inside")));
        assertTrue(p.bus.issues.isEmpty(), p.bus.issues.toString());
        var other = p.combinations.create(pack(cap), "");
        assertThrows(IllegalArgumentException.class, () -> p.bus.place(parent, other, x, "", ""));
        var c = p.bus.edit(end).circuits.get(line);
        c.feeds.add(new Feed("a:11", c.logic.add(Op.TRUE, "", "", 0, 0).id));
        p.rebuild();
        assertEquals(Value.ON, at(p, new DesignTrial(), a, "b", "11"));
        var copy = DesignFiles.decode(DesignFiles.encode(p));
        assertEquals(p.bus.neighbors, copy.bus.neighbors);
        copy.edits.buses.get(parent).move(b, -1);
        copy.rebuild();
        assertEquals(new BusTopology.End(end, leg), copy.bus.neighbors.get(outside));
        assertEquals(ma.mapping, copy.bus.mount(a).mapping);
        copy.bus.unmount(end);
        assertEquals(Value.OFF, at(copy, new DesignTrial(), a, "b", "11"));
    }

    @Test
    void capCannotOccupyAnOrdinaryTrackOrAnyPartOfAFork() {
        var p = stationProject();
        var bus = p.bus.create("全站");
        var t = box("末端");
        t.board.removeTerminal("b");
        var id = p.combinations.create(pack(t), "");
        var entry = p.plan.of(Kind.SIGNAL).getFirst();
        var exit = p.plan.of(Kind.SIGNAL).getLast();
        var fork = p.plan.of(Kind.POINTS).getFirst();
        var leg = p.bus.topology.legs(p.plan.sites.get(fork)).keySet().iterator().next();
        p.bus.place(bus, id, entry, "", "");
        assertThrows(IllegalArgumentException.class, () -> p.bus.place(bus, id, exit, "", ""));
        assertThrows(IllegalArgumentException.class, () -> p.bus.place(bus, id, fork, "", ""));
        assertThrows(IllegalArgumentException.class, () -> p.bus.place(bus, id, fork, "", leg));
        assertEquals(entry, p.bus.mount(id).host);
    }

    @Test
    void editingTerminalsCannotMakeACapInTheMiddle() {
        var p = stationProject();
        var bus = p.bus.create("全站");
        var t = box("串接");
        var id = p.combinations.create(pack(t), "");
        p.bus.place(bus, id, p.plan.of(Kind.SIGNAL).getLast(), "", "");
        assertThrows(IllegalArgumentException.class, () -> p.bus.removeTerminal(id, "a"));
        assertEquals(2, p.bus.board(id).terminals.size());
        var x = p.plan.of(Kind.SIGNAL).getFirst();
        p.bus.place(bus, id, x, "", "");
        var m = p.bus.mount(id);
        m.bind("a", "inside");
        m.bind("b", m.leg);
        p.bus.removeTerminal(id, "a");
        p.rebuild();
        assertEquals("", m.leg);
        assertEquals(Set.of("b"), m.mapping.keySet());
        assertTrue(p.bus.issues.isEmpty(), p.bus.issues.toString());
        var other = p.combinations.create(pack(t), "");
        p.bus.place(bus, other, x, "", "");
        assertThrows(IllegalArgumentException.class, () -> p.bus.removeTerminal(other, "b"));
        assertEquals(2, p.bus.board(other).terminals.size());
    }
}
