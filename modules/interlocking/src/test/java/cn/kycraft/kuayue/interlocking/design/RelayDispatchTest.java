package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.dispatch.InterlockingDispatch.Status.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.RouteIndicator;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;

import org.junit.jupiter.api.Test;

import java.util.*;

class RelayDispatchTest {
    @Test
    void separateExitProofAndOpticalFeedbackSurvivePrintingAndLossOfSignal() throws Exception {
        var base = RelayPlantTest.station("清河列车进路");
        var e = new InterlockingProject.Edits();
        e.station.routes = new LinkedHashMap<>();
        var b = base.edits.panels.values().iterator().next();
        e.panels.put(b.area(), b);
        var p = new InterlockingProject(base.sheets, e);
        var ids = new HashMap<String, String>();
        p.plan.signals.forEach((key, gate) -> ids.put(gate.number(), key));
        String s = ids.get("S3"), x = ids.get("X"), xf = ids.get("XF");
        var back = p.create(s, "reverse", "反方向", false);
        var normal = p.create(s, "normal", "正方向", false);
        e.directionOutlets.put(back.id(), x);
        e.departureOutlets.put(normal.id(), xf);
        read(p, back, s, "U");
        read(p, normal, s, "L");
        String center = Td5Layout.elementId(b.area(), s, RouteIndicator.lens(1));
        assertFalse(b.elements().containsKey(center));
        var feedback = new InterlockingProject.Page(s, RouteIndicator.feedback(1));
        p.rebuild();
        p = DesignFiles.decode(DesignFiles.encode(p));
        assertTrue(p.inputs(s).contains(RouteIndicator.feedback(1)));
        assertFalse(p.inputs(s).contains(RouteIndicator.feedback(0)));
        assertFalse(p.lamps(s).contains(RouteIndicator.feedback(1)));
        var trial = new DesignTrial();
        trial.reset(p);
        trial.signal(p, s, List.of("U"));
        assertEquals(Value.ON, trial.current(p, feedback));
        assertFalse(trial.lights(p, b).containsKey(center));
        trial.signal(p, s, List.of("L"));
        assertEquals(Value.OFF, trial.current(p, feedback));
        assertFalse(trial.lights(p, b).containsKey(center));
        assertEquals(xf, trial.departure(p, s).outlet());

        var plan = new RelayPlan(p);
        var plant = new RelayPlant(UUID.randomUUID(), "清河", "minecraft:overworld", plan);
        var sim = plant.sim;
        Arrays.fill(sim.islands, 0);
        sim.installed.set(0, plan.list.size());
        var levels = new LinkedHashMap<String, Integer>();
        levels.put("U", 100);
        levels.put(RouteIndicator.lens(1), 15);
        assertEquals(UNBOUND, RelayDispatch.sample(plant, s, levels).status());
        plant.bindings.put(s, UUID.randomUUID());
        assertEquals(MISSING, RelayDispatch.sample(plant, s, null).status());
        assertEquals(DISCONNECTED, RelayDispatch.sample(plant, s, levels).status());
        sim.endpoints.put(s, 0);
        sim.input(s, "U", Value.ON);
        sim.input(s, "L", Value.OFF);
        var feed = plant.field.core.feeds.computeIfAbsent(s, k -> new LampFeed());
        var fault = cn.kycraft.kuayue.interlocking.signal.Filaments.Fault.NORMAL;
        feed.step(RouteIndicator.lens(1), 1, 0, true, false, fault);
        InterlockingField.writeIndicatorFeedback(feed, (pin, value) -> sim.input(s, pin, value));
        sim.tick(1);
        assertEquals("", sim.fault);
        assertFalse(sim.panel(0).containsKey(center));
        // This fixture wires only the indicator. Supply the main head command independently.
        sim.lamps.put(s, Map.of("U", "亮"));
        // A visual snapshot alone (including a loaded one) cannot prove a signal.
        assertEquals(DARK, RelayDispatch.sample(plant, s, levels).status());
        energize(plant, s, "U");
        var pending = RelayDispatch.sample(plant, s, levels);
        assertEquals(PENDING, pending.status());
        assertEquals("X", pending.selected().orElseThrow().number());
        assertEquals(0, pending.lit());
        levels.put(RouteIndicator.lens(1), 30);
        feed.step(RouteIndicator.lens(1), 2, 15, true, false, fault);
        InterlockingField.writeIndicatorFeedback(feed, (pin, value) -> sim.input(s, pin, value));
        sim.tick(2);
        assertEquals(Value.ON, sim.inputs.get(feedback));
        assertFalse(sim.panel(0).containsKey(center));
        sim.lamps.put(s, Map.of("U", "亮", "L", "亮"));
        assertEquals(PENDING, RelayDispatch.sample(plant, s, levels).status());
        assertTrue(RelayDispatch.sample(plant, s, levels).selected().isEmpty());
        sim.lamps.put(s, Map.of("U", "亮"));
        var open = RelayDispatch.sample(plant, s, levels);
        assertEquals(OPEN, open.status());
        assertEquals(2, open.lit());
        assertEquals(List.of("U"), open.main());
        assertEquals(0, pending.lit());
        sim.input(s, "L", Value.ON);
        sim.tick(3);
        sim.lamps.put(s, Map.of("U", "亮"));
        assertEquals(CONFLICT, RelayDispatch.sample(plant, s, levels).status());
        assertFalse(sim.selections.containsKey(s));
        sim.input(s, "U", Value.OFF);
        levels.clear();
        levels.put("L", 100);
        levels.put(RouteIndicator.lens(1), 0);
        for (int tick = 3; tick <= 7; tick++)
            feed.step(RouteIndicator.lens(1), tick, 0, false, false, fault);
        InterlockingField.writeIndicatorFeedback(feed, (pin, value) -> sim.input(s, pin, value));
        sim.tick(4);
        sim.lamps.put(s, Map.of("L", "亮"));
        energize(plant, s, "L");
        var forward = RelayDispatch.sample(plant, s, levels);
        assertEquals(OPEN, forward.status());
        assertEquals("XF", forward.selected().orElseThrow().number());
        assertEquals(0, forward.lit());
        assertFalse(sim.panel(0).containsKey(center));
        sim.lamps.put(s, Map.of("B", "亮"));
        energize(plant, s, "B");
        assertEquals(SHUNT, RelayDispatch.sample(plant, s, Map.of("B", 100)).status());
        sim.disconnect(s);
        var lost = RelayDispatch.sample(plant, s, levels);
        assertEquals(DISCONNECTED, lost.status());
        assertTrue(lost.selected().isEmpty());
        assertTrue(lost.main().isEmpty());
    }

    private static void read(
            InterlockingProject p, InterlockingProject.Page page, String signal, String port) {
        var g = new LogicGraph();
        var source = g.add(Op.READ, signal, port, 0, 0);
        g.wire(source.id, g.add(Op.RESULT, page.owner(), page.member(), 120, 0), 0);
        p.edits.graphs.put(page.id(), g);
    }

    private static void energize(RelayPlant plant, String signal, String lamp) {
        var feed = plant.field.core.feeds.computeIfAbsent(signal, k -> new LampFeed());
        for (int tick = 0; tick < 7; tick++)
            for (var id : List.of("U", "L", "B"))
                feed.step(id, tick, 0, lamp.equals(id), false,
                        cn.kycraft.kuayue.interlocking.signal.Filaments.Fault.NORMAL);
    }
}
