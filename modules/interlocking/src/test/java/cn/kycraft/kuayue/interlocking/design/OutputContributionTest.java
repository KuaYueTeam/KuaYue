package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.plan.*;
import cn.kycraft.kuayue.interlocking.survey.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class OutputContributionTest {
    static final String TYPE = "test:speed_indicator";

    static {
        var modes = new GraphType.Enumeration("test:speed", List.of("stop", "40", "80"));
        OutputTypes.register(
                new OutputTypes.Type(
                        TYPE,
                        (node, lamps) -> GraphType.Bundle.of(List.of("speed"), modes),
                        "stop",
                        (schema, selected) -> selected));
    }

    @Test
    void contributedOutputSurvivesEditingSaveCompilationAndBothExecutors() {
        var p =
                new InterlockingProject(
                        List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
        var owner = p.addGroup(InterlockingPlan.Kind.BUTTON, "speed display");
        p.edits.outputs.put(owner, TYPE);
        p.rebuild();
        var page = new InterlockingProject.Page(owner, "output");
        var g = p.graph(page);
        assertEquals(Op.OUTPUT, g.output().op);
        var high = g.add(Op.TRUE, "", "", 0, 0);
        var low = g.add(Op.FALSE, "", "", 0, 0);
        g.output().rule("speed", "80", low.id);
        g.output().rule("speed", "40", high.id);
        g.output().rule("speed", "80", high.id);
        p.edits.graphs.put(page.id(), g);
        assertTrue(g.errors().isEmpty(), g.errors().toString());
        assertTrue(p.schema(owner).commands().accepts("speed", "40"));
        p = DesignFiles.decode(DesignFiles.encode(p));
        assertEquals(TYPE, p.graph(page).output().outputType);
        var expected = new OutputTypes.Command(TYPE, Map.of("speed", "40"));
        var trial = new DesignTrial(p);
        assertEquals(expected, trial.advance(p, "", null).outputs().get(owner));
        var plan = new RelayPlan(p);
        var runtime = new RelayRuntime(plan);
        runtime.installed.set(0, plan.list.size());
        Arrays.fill(runtime.islands, 0);
        runtime.endpoints.put(owner, 0);
        runtime.tick(0);
        assertEquals("", runtime.fault);
        assertEquals(expected, runtime.outputs.get(owner));
        // A direct output also executes when the plant has no relay racks.
        Arrays.fill(runtime.islands, -1);
        runtime.wake();
        runtime.tick(1);
        assertEquals(expected, runtime.outputs.get(owner));
        // A condition becoming unknown cannot keep a previously permissive display.
        g = p.graph(page);
        for (int i = 0; i < g.output().sources.size(); i++) g.output().sources.set(i, 0);
        var safe = new OutputTypes.Command(TYPE, Map.of("speed", "stop"));
        assertEquals(safe, new DesignTrial(p).advance(p, "", null).outputs().get(owner));
        plan = new RelayPlan(p);
        runtime = new RelayRuntime(plan);
        runtime.endpoints.put(owner, 0);
        Arrays.fill(runtime.islands, 0);
        runtime.tick(0);
        assertEquals(safe, runtime.outputs.get(owner));
        g.output().rows.clear();
        g.output().sources.clear();
        assertEquals(safe, new DesignTrial(p).advance(p, "", null).outputs().get(owner));
        p.edits.outputs.put(owner, "test:missing");
        assertThrows(IllegalArgumentException.class, p::rebuild);
    }

    @Test
    void contributionIdentityAndChoiceAreValidated() {
        assertThrows(IllegalArgumentException.class, () -> OutputTypes.require("test:missing"));
        assertThrows(
                IllegalArgumentException.class,
                () -> OutputTypes.register(OutputTypes.require(TYPE)));
        var g = new LogicGraph();
        var n = g.add(Op.OUTPUT, "owner", "output", 0, 0);
        n.outputType = TYPE;
        n.rule("speed", "120", 0);
        assertTrue(
                g.errors().stream()
                        .anyMatch(e -> e.contains("gui.kuayue.design.output.error.choice")));
    }
}
