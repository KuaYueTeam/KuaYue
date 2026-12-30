package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.SELF;
import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.survey.Phase1MultiAreaTest.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.Station6502Test;
import java.util.*;
import org.junit.jupiter.api.*;

class CircuitAttributesTest {
    private static InterlockingProject base;

    @BeforeAll static void generate() throws Exception {
        var sheet = qinghe("清河", 0, "");
        var source = configured(List.of(sheet), List.of(sheet.id()));
        new StationDiff(source).apply();
        base = Station6502.generate(source, Station6502Test.standardPacks()).project();
    }

    private static InterlockingProject reopen(InterlockingProject p) {
        return DesignFiles.decode(DesignFiles.encodeProject(p));
    }

    private static String unit(String name) {
        return base.edits.instances.keySet().stream().filter(k -> name.equals(base.name(k)))
                .findFirst().orElseThrow(() -> new AssertionError(name));
    }

    @Test void permitIsPerInstanceAndDrivesBothPreviewAndCompiler() {
        var p = reopen(base);
        var a = new Page(unit("LXZ S3"), "#LXJPick");
        var b = new Page(unit("LXZ S4"), "#LXJPick");
        assertSame(CircuitAttributes.definition(p, a.owner()), CircuitAttributes.definition(p, b.owner()));
        assertEquals(Value.ON, new DesignTrial(p).current(p, a));
        var initial = new RelayCompiler(p);
        CircuitAttributes.set(p, a, null, false);
        var edited = reopen(p);
        var trial = new DesignTrial(edited);
        assertEquals(Value.OFF, trial.current(edited, a));
        assertEquals(Value.ON, trial.current(edited, b));
        var changed = new RelayCompiler(edited);
        var coil = new Page(a.owner(), "@LXJ");
        assertNotNull(initial.coils.get(coil));
        assertNotEquals(initial.coils.get(coil), changed.coils.get(coil));
        assertEquals(initial.coils.keySet(), changed.coils.keySet());
        assertEquals(initial.outputs.keySet(), changed.outputs.keySet());
        CircuitAttributes.reset(edited, a);
        edited.rebuild();
        assertEquals(CircuitAttributes.Form.DEFAULT, CircuitAttributes.value(edited, a).form());
        assertEquals(initial.coils.get(coil), new RelayCompiler(edited).coils.get(coil));
    }

    @Test void staticTurnoutAttributesRetainDigitalWiresAndTraceTheActualContact() {
        var p = reopen(base);
        var dd = unit("DD 5");
        var from = new Page(unit("Q 3G"), "@SJ");
        var to = new Page(dd, "#protectLock");
        for (String id : p.edits.instances.keySet()) {
            if (!Set.of("DD", "SDF").contains(p.combinations.templateCode(id))) continue;
            var attributes = new HashSet<String>();
            p.combinations.pins(id).forEach((key, port) -> { if (port.attribute()) attributes.add(key); });
            assertEquals(Set.of("#protectD", "#protectR", "#protectLock"), attributes);
        }
        assertFalse(InputCircuit.inputs(p, dd).contains(to.member()));
        assertFalse(InputCircuit.inputs(p, dd).isEmpty());
        assertFalse(InputCircuit.outputs(p, dd).contains(to.member()));
        CircuitAttributes.set(p, to, from, false);
        p = reopen(p);
        assertEquals(from, CircuitAttributes.value(p, to).source());
        var wiring = new CircuitSignals(p);
        var link = wiring.links.stream().filter(l -> l.from().equals(from) && l.to().equals(to))
                .findFirst().orElseThrow();
        assertFalse(wiring.visible(null, false, List.of()).contains(link));
        assertTrue(wiring.visible(to, false, List.of()).contains(link));
        assertTrue(wiring.visible(null, true, List.of()).contains(link));
        assertNotNull(new RelayPlan(p));
    }

    @Test void complexOrUnfinishedConditionCannotBeOverwrittenByOneClick() {
        var p = reopen(base);
        var page = new Page(unit("DD 5"), "#protectD");
        CircuitAttributes.set(p, page, null, false);
        var graph = p.edits.graphs.get(page.id());
        graph.add(Op.NOT, "", "", 20, 50);
        p.rebuild();
        assertEquals(CircuitAttributes.Form.GRAPH, CircuitAttributes.value(p, page).form());
        assertThrows(IllegalArgumentException.class, () -> CircuitAttributes.set(p, page, null, true));
        assertEquals(3, graph.nodes.size());
        var invalid = new LogicGraph();
        invalid.add(Op.STATE, page.owner(), page.member(), 0, 0);
        assertThrows(IllegalArgumentException.class, () -> InputCircuit.check(page, invalid));
        p.edits.graphs.put(page.id(), invalid);
        assertThrows(IllegalArgumentException.class, () -> reopen(p));
    }

    @Test void attributesAndPublishedOutputsBelongToTheDefinition() {
        var p = reopen(base);
        var one = unit("LXZ S3");
        var two = unit("LXZ S4");
        var t = CircuitAttributes.definition(p, one);
        var graph = t.graphs.get(new Page(SELF, "@LXJ").id());
        var newPin = CircuitAttributes.expose(p, new Page(one, "@LXJ"), graph,
                graph.output().id, 0, "附加检查", true);
        p.rebuild();
        assertTrue(CircuitAttributes.attribute(p, new Page(two, newPin.member())));
        assertFalse(InputCircuit.outputs(p, one).contains(newPin.member()));
        CircuitAttributes.publish(p, newPin, true);
        p = reopen(p);
        assertTrue(InputCircuit.outputs(p, two).contains(newPin.member()));
        assertFalse(InputCircuit.outputs(p, two).contains("#LXJHold"));
        assertNotNull(new RelayPlan(p));
    }

    @Test void publishingAGateKeepsItsExistingLoadsAndCreatesNoCoil() {
        var p = reopen(base);
        var owner = unit("LXZ S3");
        var t = CircuitAttributes.definition(p, owner);
        var g = t.graphs.get(new Page(SELF, "@LXJ").id());
        var root = g.get(g.output().sources.getFirst());
        assertEquals(Op.AND, root.op);
        var published = CircuitAttributes.publishGate(p, new Page(owner, "@LXJ"), g, null, root.id, "列车吸起条件");
        assertEquals(root.id, g.output().sources.getFirst());
        assertEquals(Op.READ, g.get(root.id).op);
        assertEquals(published.member(), g.get(root.id).port);
        var edited = reopen(p);
        assertTrue(InputCircuit.outputs(edited, owner).contains(published.member()));
        assertTrue(InputCircuit.outputs(edited, unit("LXZ S4")).contains(published.member()));
        assertFalse(new RelayCompiler(edited).coils.containsKey(published));
        CircuitAttributes.publish(edited, published, false);
        edited.rebuild();
        assertFalse(InputCircuit.outputs(edited, owner).contains(published.member()));
        assertNotNull(new RelayPlan(edited));
    }

    @Test void anExternalReceiverNeverShowsALocalDriver() {
        var p = reopen(base);
        int checked = 0;
        var links = new CircuitSignals(p).links;
        for (var e : p.edits.externalBindings.entrySet()) {
            if (!e.getValue().subscribe() || e.getValue().publish()) continue;
            var page = Page.parse(e.getKey());
            if (!p.combinations.inputs.containsKey(page.id())) continue;
            assertNull(p.combinations.connected(page));
            assertEquals(CircuitAttributes.Form.EXTERNAL, CircuitAttributes.value(p, page).form());
            var sources = links.stream().filter(link -> link.to().equals(page))
                    .map(link -> link.from().owner()).toList();
            assertEquals(List.of(e.getValue().terminalDevice()), sources, () -> p.name(page.owner()) + page.member());
            checked++;
        }
        assertTrue(checked > 0);
    }

    @Test void readerSurvivesRemovingItsFirstContactAndKeepsOtherSocketIds() {
        var board = new CircuitBoard.Circuit();
        var g = board.logic;
        var normal = g.add(Op.READ, "DD 5", "@DBJ", 0, 0);
        var reverse = g.add(Op.READ, "DD 5", "@FBJ", 0, 0);
        var locked = g.add(Op.READ, "DD 5", "@SJ", 0, 0);
        var second = g.add(Op.READ, "DD 3", "@DBJ", 0, 0);
        var gate = g.add(Op.AND, "", "", 0, 0);
        g.wire(reverse.id, gate, 0);
        g.wire(locked.id, gate, 1);
        board.contact("a", "b", normal.id, false);
        board.contact("c", "d", reverse.id, true);
        board.feeds.add(new CircuitBoard.Feed("e", locked.id));
        SharedReads.combine(board);
        assertSame(normal, g.get(reverse.id));
        assertSame(normal, g.get(locked.id));
        assertNotSame(second, normal);
        assertEquals(2, g.nodes.stream().filter(n -> n.op == Op.READ).count());
        assertEquals(List.of("@DBJ", "@FBJ", "@SJ"), normal.states());
        var preview = g.preview((n, port) -> Value.of(!port.equals("@DBJ")));
        assertEquals(Value.ON, preview.values().get(gate.id));
        board.removeRead(normal.id);
        assertNull(g.get(normal.id));
        assertSame(g.get(reverse.id), g.get(locked.id));
        assertEquals("@FBJ", g.get(reverse.id).state(reverse.id));
        assertEquals("@SJ", g.get(locked.id).state(locked.id));
        assertEquals(List.of(reverse.id, locked.id), gate.sources);
        assertEquals(-1, board.wires.getFirst().control());
        assertEquals(reverse.id, board.wires.getLast().control());
        assertEquals(locked.id, board.feeds.getFirst().source());
        board.removeRead(locked.id);
        assertTrue(board.feeds.isEmpty());
        assertEquals(List.of(reverse.id, 0), gate.sources);
        assertSame(second, g.get(second.id));
    }

    @Test void previousSchemasAreNotInterpretedAsEmptyCircuits() throws Exception {
        var edits = AuthoringCodec.editTag(base.edits);
        edits.putInt("SchemaVersion", 5);
        assertThrows(IllegalArgumentException.class, () -> AuthoringCodec.edits(edits));
        var pack = AuthoringCodec.templateTag(Station6502Test.standardPacks().getFirst());
        pack.putInt("SchemaVersion", 1);
        assertThrows(IllegalArgumentException.class, () -> AuthoringCodec.template(pack));
    }
}
