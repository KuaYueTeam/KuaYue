package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.survey.SurveyFixtures.station;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;
import cn.kycraft.kuayue.storage.PathWorkVolume;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.file.Path;
import java.util.*;

class CombinationLibraryTest {
    static CombinationTemplate fixture(String name) throws Exception {
        try (var in =
                CombinationLibraryTest.class.getResourceAsStream(
                        "/data/kuayue/interlocking/templates/" + name + ".json")) {
            return TemplateLibrary.readTemplate(
                    new InputStreamReader(
                            Objects.requireNonNull(in), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    static CombinationTemplate template(String name) {
        var t = new CombinationTemplate();
        t.id = t.name = name;
        return t;
    }

    static Pack pack(CombinationTemplate... list) {
        var map = new LinkedHashMap<String, CombinationTemplate>();
        for (var t : list) map.put(t.uuid, t);
        return collect(list[0].uuid, map);
    }

    static InterlockingProject stationProject() {
        return new InterlockingProject(List.of(station()), new Edits());
    }

    @Test
    void benchAndPerInstanceOverride() throws Exception {
        var t = fixture("sdc");
        var bench = CombinationTemplate.edit(pack(t));
        var trial = new DesignTrial();
        trial.set("A", "定位表示", Value.ON);
        trial.set("B", "定位表示", Value.OFF);
        assertEquals(Value.OFF, trial.current(bench, new Page(SELF, "@DB")));
        trial.set("B", "定位表示", Value.ON);
        assertEquals(Value.ON, trial.current(bench, new Page(SELF, "@DB")));
        trial.set(SELF, "#n", Value.ON);
        var out = bench.graph(new Page("B", "output"));
        assertEquals("移动到定位", trial.preview(bench, "B/output", out).results().get(out.output().id));
        var doc = station();
        var rails = new ArrayList<>(doc.map.rails);
        rails.add(SurveyFixtures.rail("east", 0, 40, "e", "x", 90, 130));
        rails.add(SurveyFixtures.rail("side", 0, 50, "e", "z", 90, 140));
        doc.map = new SurveyRails(rails, doc.map.gates, doc.map.insulators, doc.map.turns);
        var p = new InterlockingProject(List.of(doc), new Edits());
        var pts = p.plan.of(Kind.POINTS);
        String a = pts.getFirst(), b = pts.get(1);
        var links = Map.of("A", new Link(a, false), "B", new Link(b, false));
        String first = p.combinations.instantiate(pack(t), "1/3", links);
        assertEquals(first, p.graph(new Page(a, "output")).nodes.getFirst().target);
        int count = p.objects.size();
        assertThrows(
                IllegalArgumentException.class,
                () -> p.combinations.instantiate(pack(t), "重叠", links));
        assertEquals(count, p.objects.size());
        p.combinations.detach(b);
        assertEquals(first, p.graph(new Page(b, "output")).nodes.getFirst().target);
        t.graphs.get("A/output").output().sources.set(0, 0);
        t.graphs.get("B/output").output().sources.set(0, 0);
        assertEquals(1, p.graph(new Page(a, "output")).output().sources.getFirst());
        p.combinations.install(pack(t), true);
        assertEquals(0, p.graph(new Page(a, "output")).output().sources.getFirst());
        assertEquals(1, p.graph(new Page(b, "output")).output().sources.getFirst());
        assertFalse(p.combinations.controllers.containsKey(b));
        assertEquals(1, p.combinations.controllers.size());
    }

    @Test
    void portableNestedProject(@TempDir Path tmp) throws Exception {
        var signal = fixture("xh");
        var t = template("outer");
        var child = t.addRole(new Role("C", "信号", Kind.COMBINATION, signal.uuid, 10, 10));
        var pk = pack(t, signal);
        var volume = new PathWorkVolume(UUID.randomUUID(), tmp);
        var library = new TemplateLibrary(volume);
        library.save(pk, false);
        var packed = volume.read("组合模板/" + pk.root() + ".nbt");
        var document = net.minecraft.nbt.NbtIo.readCompressed(new java.io.ByteArrayInputStream(packed),
                net.minecraft.nbt.NbtAccounter.create(32L << 20));
        assertEquals("kuayue:combination", document.getString("Format"));
        assertEquals(2, document.getInt("SchemaVersion"));
        assertTrue(document.getCompound("Data").contains("templates",net.minecraft.nbt.Tag.TAG_LIST));
        var stored = library.list(false).get(t.uuid);
        assertEquals(2, stored.templates().size());
        library.save(stored, true);
        assertEquals(2, library.list(true).get(t.uuid).templates().size());
        library.delete(t.uuid);
        assertTrue(library.list(false).isEmpty());
        var p = stationProject();
        var x =
                p.plan.of(Kind.SIGNAL).stream()
                        .filter(k -> !p.plan.external.contains(k))
                        .findFirst()
                        .orElseThrow();
        String root =
                p.combinations.instantiate(
                        stored, "outer", Map.of(child + "/X", new Link(x, false)));
        var files = new DesignFiles(volume);
        files.save("trial", p);
        var loaded = files.open("trial");
        var c = loaded.edits.instances.get(root).children().get(child).target();
        assertEquals(c, loaded.combinations.controllers.get(x).owner());
        assertEquals(c, loaded.graph(new Page(x, "output")).nodes.getFirst().target);
        loaded.combinations.detach(c);
        assertEquals(c, loaded.combinations.controllers.get(x).owner());
        signal.addRole(new Role("loop", "loop", Kind.COMBINATION, t.uuid, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> pack(t, signal));
    }

    @Test
    void sharedInputsAndMemory() {
        var child = template("child");
        child.inputs.put("self/#req", new DigitalPort("req", "请求", false, true, false));
        var w = CombinationTemplate.edit(pack(child));
        var state = w.create(SELF, "pulse", "记忆", true);
        var graph = w.graph(state);
        var read = graph.add(Op.READ, SELF, state.member(), 0, 0);
        var inv = graph.add(Op.NOT, "", "", 0, 0);
        graph.wire(read.id, inv, 0);
        graph.wire(inv.id, graph.output(), 0);
        graph.wire(read.id, graph.output(), 1);
        w.edits.graphs.put(state.id(), graph);
        child = CombinationTemplate.export(w).main();
        var parent = template("parent");
        var slot = parent.addRole(new Role("R", "R", Kind.COMBINATION, child.uuid, 10, 10));
        var p = stationProject();
        var c = p.combinations.instantiate(pack(child), "c", Map.of());
        var trial = new DesignTrial();
        var pin = new Page(c, "#req");
        assertEquals(Value.ON, trial.current(p, pin));
        for (boolean high : List.of(true, false)) {
            var source = parent.copy();
            source.uuid = UUID.randomUUID().toString();
            var g = new LogicGraph();
            var result = g.add(Op.RESULT, slot, "#req", 100, 0);
            g.wire(g.add(high ? Op.TRUE : Op.FALSE, "", "", 0, 0).id, result, 0);
            source.graphs.put(slot + "/#req", g);
            p.combinations.instantiate(pack(source, child), "p", Map.of(slot, new Link(c, true)));
        }
        assertEquals(Value.ON, trial.current(p, pin));
        p.combinations.changeInput(pin, new DigitalPort("req", "请求", true, true, false));
        assertEquals(Value.OFF, trial.current(p, pin));
        trial.advance(p, "", null);
        assertEquals(Value.ON, trial.current(p, new Page(c, state.member())));
        trial.advance(p, "", null);
        assertEquals(Value.OFF, trial.current(p, new Page(c, state.member())));
    }

    @Test
    void newRolesKeepInstanceLinksAndTemplateMembersFollowTheirDefinition() {
        var t = template("base");
        var bench = CombinationTemplate.edit(pack(t));
        var result = bench.create(SELF, "result", "判断", false);
        var logic = bench.graph(result);
        logic.wire(logic.add(Op.TRUE, "", "", 0, 0).id, logic.output(), 0);
        bench.edits.graphs.put(result.id(), logic);
        var original = CombinationTemplate.export(bench);
        var p = stationProject();
        var a = p.combinations.instantiate(original, "a", Map.of());
        var b = p.combinations.instantiate(original, "b", Map.of());
        var pageA = new Page(a, result.member());
        var pageB = new Page(b, result.member());
        assertFalse(p.combinations.canEdit(pageA));
        assertThrows(IllegalArgumentException.class, () -> p.delete(pageA));
        var local = p.create(a, "own", "本地逻辑", false);
        assertTrue(p.combinations.canEdit(local));
        var changed = original.main().copy();
        var g = changed.graphs.get(result.id());
        g.wire(g.add(Op.FALSE, "", "", 0, 0).id, g.output(), 0);
        String slot = changed.addRole(new Role("X", "道岔", Kind.POINTS, "", 100, 150));
        var sw = p.plan.of(Kind.POINTS).getFirst();
        var link = new Link(sw, true);
        assertEquals(Set.of(a, b), p.combinations.unassigned(changed).keySet());
        p.combinations.update(pack(changed), Map.of(a + "/" + slot, link));
        assertFalse(p.edits.instances.get(b).children().get(slot).bound());
        p.combinations.rebind(b, slot, link);
        p.combinations.update(pack(changed), Map.of(a + "/" + slot, link, b + "/" + slot, link));
        var trial = new DesignTrial();
        assertNotNull(p.definition(local));
        assertEquals(Value.OFF, trial.current(p, pageA));
        assertEquals(Value.OFF, trial.current(p, pageB));
        changed.roles.put(slot, new Role("Y", "改名", Kind.POINTS, "", 100, 150));
        p.combinations.install(pack(changed), true);
        assertEquals(link, p.edits.instances.get(b).children().get(slot));
        assertTrue(p.combinations.controllers.isEmpty());
        changed.roles.clear();
        p.combinations.install(pack(changed), true);
        assertTrue(p.edits.instances.get(b).children().isEmpty());
        assertTrue(p.objects.containsKey(sw));
    }

    @Test
    void parentMemoryAndPeerReferencesSurviveDetach() {
        var base = template("root");
        var left = base.addRole(new Role("A", "一号", Kind.POINTS, "", 10, 10));
        var right = base.addRole(new Role("B", "二号", Kind.POINTS, "", 10, 10));
        var bench = CombinationTemplate.edit(pack(base));
        assertThrows(IllegalArgumentException.class, () -> bench.create(left, "M", "记忆", true));
        assertThrows(
                IllegalArgumentException.class,
                () -> bench.combinations.input(left, "N", "请求", false, false));
        var memory = new Page(left, "output");
        var graph = bench.graph(memory);
        graph.wire(graph.add(Op.READ, right, "定位表示", 0, 0).id, graph.output(), 0);
        bench.edits.graphs.put(memory.id(), graph);
        var pack = CombinationTemplate.export(bench);
        var p = stationProject();
        var sw = p.plan.of(Kind.POINTS).getFirst();
        p.combinations.instantiate(
                pack, "parent", Map.of(left, new Link(sw, false), right, new Link(sw, true)));
        var trial = new DesignTrial();
        var page = p.create(sw, "M", "记忆", true);
        var local = p.graph(page);
        local.wire(local.add(Op.READ, sw, "定位表示", 0, 0).id, local.output(), 0);
        p.edits.graphs.put(page.id(), local);
        trial.set(sw, "定位表示", Value.ON);
        trial.advance(p, "", null);
        assertEquals(Value.ON, trial.current(p, page));
        p.combinations.detach(sw);
        trial.set(sw, "定位表示", Value.OFF);
        trial.advance(p, "", null);
        assertEquals(Value.ON, trial.current(p, page));
        assertTrue(
                p.graph(new Page(sw, "output")).nodes.stream()
                        .anyMatch(n -> n.op == Op.READ && n.target.equals(sw)));
        assertEquals(1, p.pages().stream().filter(page::equals).count());
    }

    @Test
    void nestedInputCycleAndVisibility() {
        var child = template("child");
        child.inputs.put("self/#req", new DigitalPort("req", "请求", false, false, false));
        var parent = template("parent");
        String key = parent.addRole(new Role("C", "共享", Kind.COMBINATION, child.uuid, 20, 20));
        var w = CombinationTemplate.edit(pack(parent, child));
        var sink = new Page(key, "#req");
        var g = w.graph(sink);
        g.wire(g.add(Op.READ, key, "#req", 0, 0).id, g.output(), 0);
        w.edits.graphs.put(sink.id(), g);
        var p = stationProject();
        var target = p.combinations.instantiate(pack(child), "child", Map.of());
        var root =
                p.combinations.instantiate(
                        CombinationTemplate.export(w),
                        "instance",
                        Map.of(key, new Link(target, true)));
        var c = p.edits.instances.get(root).children().get(key).target();
        var trial = new DesignTrial();
        assertFalse(trial.cycles(p).isEmpty());
        p.combinations.changeInput(new Page(c, "#req"), new DigitalPort("req", "请求", false, true, true));
        assertTrue(trial.cycles(p).isEmpty());
        assertTrue(p.readable(c, c, "#req"));
        assertFalse(p.readable(root, c, "#req"));
        assertEquals(Value.ON, trial.current(p, new Page(c, "#req")));
    }

    @Test
    void rejectsForeignSourceAndMismatchedOutput() throws Exception {
        var bad = fixture("sdc");
        bad.graphs.get("A/output").nodes.getFirst().target = "station";
        assertThrows(IllegalArgumentException.class, () -> pack(bad));
        var mismatch = fixture("sdc");
        mismatch.roles.put("A", new Role("A", "信号", Kind.SIGNAL, "", 0, 0));
        assertThrows(IllegalArgumentException.class, () -> pack(mismatch));
    }

    @Test
    void roleFeedsShareOneReceiverAndUseItsDeclaredOperator() {
        var child = template("child");
        for (boolean all : List.of(true, false)) {
            var name = all ? "both" : "either";
            child.inputs.put("self/#" + name, new DigitalPort(name, name, all, false, false, true, false));
        }
        var p = stationProject();
        var target = p.combinations.instantiate(pack(child), "child", Map.of());
        for (boolean high : List.of(true, false)) {
            var parent = template(high ? "source1" : "source2");
            String role = parent.addRole(new Role("C", "共享", Kind.COMBINATION, child.uuid, 0, 0));
            for (String pin : List.of("#both", "#either")) {
                var g = new LogicGraph();
                var read = g.add(high ? Op.TRUE : Op.FALSE, "", "", 0, 0);
                g.wire(read.id, g.add(Op.RESULT, role, pin, 100, 0), 0);
                parent.graphs.put(new Page(role, pin).id(), g);
            }
            p.combinations.instantiate(pack(parent, child), parent.name, Map.of(role, new Link(target, true)));
        }
        var trial = new DesignTrial(p);
        var both = new Page(target, "#both");
        var either = new Page(target, "#either");
        assertEquals(Value.OFF, trial.current(p, both));
        assertEquals(Value.ON, trial.current(p, either));
        for (var page : List.of(both, either)) {
            var g = p.graph(page);
            assertEquals(1, g.nodes.stream().filter(n -> n.op.sink()).count());
            assertEquals(page.equals(both) ? Op.AND : Op.OR, g.get(g.output().sources.getFirst()).op);
        }
    }

    @Test
    void receivingPortsAreIndependentAndSurviveHiding() {
        var child = template("child");
        child.inputs.put("self/#a", new DigitalPort("a", "输入 A", false, false, false));
        child.inputs.put("self/#b", new DigitalPort("b", "输入 B", false, false, false));
        var parent = template("parent");
        String role = parent.addRole(new Role("C", "组合", Kind.COMBINATION, child.uuid, 10, 10));
        var p = stationProject();
        var id =
                p.combinations.instantiate(
                        pack(parent, child),
                        "parent",
                        Map.of(
                                role,
                                new Link(
                                        p.combinations.instantiate(pack(child), "c", Map.of()),
                                        true)));
        String c = p.edits.instances.get(id).children().get(role).target();
        var first = new Page(c, "#a");
        var second = new Page(c, "#b");
        var g = p.graph(first);
        g.wire(g.add(Op.TRUE, "", "", 0, 0).id, g.output(), 0);
        p.edits.graphs.put(first.id(), g);
        var secondGraph = p.graph(second);
        secondGraph.wire(secondGraph.add(Op.READ, c, "#a", 0, 0).id, secondGraph.output(), 0);
        p.edits.graphs.put(second.id(), secondGraph);
        p.rebuild();
        var trial = new DesignTrial();
        assertTrue(trial.cycles(p).isEmpty());
        assertEquals(Value.ON, trial.current(p, new Page(c, "#b")));
        p.combinations.changeInput(new Page(c, "#a"), new DigitalPort("a", "A", false, false, true));
        assertEquals(List.of("#b"), p.combinations.publicPins(c));
        p.combinations.changeInput(new Page(c, "#a"), new DigitalPort("a", "A", false, false, false));
        assertEquals(Value.ON, trial.current(p, new Page(c, "#b")));
    }

    @Test
    void pendingRolesCanBeSavedAndBoundLater(@TempDir Path tmp) throws Exception {
        var t = fixture("sdc");
        var p = stationProject();
        var folder = p.folder("西咽喉");
        var id = p.combinations.create(pack(t), folder);
        assertEquals(folder, p.edits.placement.get(id));
        assertTrue(p.combinations.controllers.isEmpty());
        assertEquals(2, p.combinations.missing.size());
        var files = new DesignFiles(new PathWorkVolume(UUID.randomUUID(), tmp));
        files.save("待绑定", p);
        var saved = files.open("待绑定");
        var trial = new DesignTrial();
        assertEquals(Value.UNKNOWN, trial.current(saved, new Page(id, "@DB")));
        assertTrue(saved.check().stream().anyMatch(msg -> msg.contains("待绑定")));
        String sw = saved.plan.of(Kind.POINTS).getFirst();
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        saved.combinations.rebind(
                                id, "A", new Link(saved.plan.of(Kind.TRACK).getFirst(), false)));
        assertFalse(saved.edits.instances.get(id).children().get("A").bound());
        saved.combinations.rebind(id, "A", new Link(sw, false));
        assertFalse(saved.combinations.canEdit(new Page(sw, "output")));
        assertTrue(saved.combinations.canEdit(new Page(sw, "定位表示及锁闭")));
        assertThrows(
                IllegalArgumentException.class,
                () -> saved.combinations.rebind(id, "B", new Link(sw, false)));
        saved.combinations.rebind(id, "B", new Link(sw, true));
        assertTrue(saved.combinations.missing.isEmpty());
        saved.combinations.rebind(id, "A", new Link(sw, true));
        assertTrue(saved.edits.graphs.containsKey(sw + "/output"));
        assertTrue(saved.combinations.controllers.isEmpty());
        saved.combinations.rebind(id, "A", Link.pending());
        assertEquals(1, saved.combinations.missing.size());
        assertTrue(saved.edits.instances.get(id).children().get("B").bound());
    }

    @Test
    void roleOverridesAreLimitedToDeviceOutputs() throws Exception {
        var t = fixture("sdc");
        var p = CombinationTemplate.edit(pack(t));
        var key = new Page("A", "定位表示及锁闭");
        assertFalse(p.combinations.canEdit(key));
        assertTrue(p.combinations.canEdit(new Page("A", "output")));
        assertThrows(IllegalArgumentException.class, () -> p.change(key, "x", "x", false));
        assertThrows(IllegalArgumentException.class, () -> p.create("A", "own", "自有", false));
        t.graphs.put(key.id(), p.graph(key));
        assertThrows(IllegalArgumentException.class, () -> pack(t));
        t.graphs.remove(key.id());
        t.inputs.put("A/#req", new DigitalPort("req", "请求", false, false, false));
        assertThrows(IllegalArgumentException.class, () -> pack(t));
    }

    @Test
    void sectionAggregatesAndFansOutOneComputedCarrierMap(@TempDir Path tmp) throws Exception {
        var p = stationProject();
        var tracks = p.plan.of(Kind.TRACK);
        String a = tracks.getFirst(), b = tracks.get(1);
        String section = p.addGroup(Kind.SIGNAL_SECTION, "X1");
        String other = p.addGroup(Kind.SIGNAL_SECTION, "X2");
        var trial = new DesignTrial();
        var busy = new Page(section, "占用");
        var free = new Page(section, "空闲");
        assertEquals(Value.UNKNOWN, trial.current(p, busy));
        var original = new Page(a, "output");
        p.edits.graphs.put(original.id(), p.graph(original));
        p.addTracks(section, List.of(a, b));
        assertThrows(
                IllegalArgumentException.class,
                () -> p.addTracks(other, List.of(tracks.get(2), b)));
        assertTrue(p.members(other).isEmpty());
        assertNull(p.definition(original));
        var output = new Page(section, "output");
        assertEquals(Op.CODE, p.definition(output).type());
        trial.set(a, "占用", Value.ON);
        trial.set(a, "空闲", Value.OFF);
        trial.set(b, "占用", Value.OFF);
        trial.set(b, "空闲", Value.ON);
        assertEquals(Value.ON, trial.current(p, busy));
        assertEquals(Value.OFF, trial.current(p, free));
        trial.set(a, "占用", Value.OFF);
        trial.set(a, "空闲", Value.ON);
        assertEquals(Value.OFF, trial.current(p, busy));
        assertEquals(Value.ON, trial.current(p, free));
        assertEquals(Value.ON, trial.current(p, new Page(b, "空闲")));
        var codes = new LogicGraph();
        int yes = codes.add(Op.TRUE, "", "", 0, 0).id;
        var out = codes.add(Op.CODE, section, "output", 200, 0);
        out.rule("上行", "LU", yes);
        out.rule("上行", "L", yes);
        out.rule("127", "HU", yes);
        p.edits.graphs.put(output.id(), codes);
        var files = new DesignFiles(new PathWorkVolume(UUID.randomUUID(), tmp));
        files.save("联测", p);
        var loaded = files.open("联测");
        var step = trial.advance(loaded, "", null);
        assertEquals(Map.of("上行", "LU", "127", "HU"), step.trackCodes().get(a));
        assertSame(step.trackCodes().get(a), step.trackCodes().get(b));
        assertFalse(step.trackCodes().containsKey(section));
        assertEquals(section, loaded.sectionOf.get(a));
        loaded.member(section, a);
        assertNotNull(loaded.definition(original));
        assertSame(loaded.edits.graphs.get(original.id()), loaded.graph(original));
        assertEquals(List.of(b), loaded.codeRecipients(section));
    }
}
