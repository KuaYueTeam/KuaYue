package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.CircuitNetwork.Source;
import cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import cn.kycraft.kuayue.interlocking.design.RelayPlan.Expr;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan;
import cn.kycraft.kuayue.interlocking.plan.Td5Layout;
import cn.kycraft.kuayue.interlocking.survey.SurveyFixtures;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import java.util.*;

class RelayContactRuntimeTest {
    private static RelayRuntime circuit(CircuitNetwork network, Map<Source, Expr> supply,
            Map<Page, Expr> logic, Map<String, Td5Layout.Element> panel, Page probe) {
        var write = new RelayPlan.ExternalWrite(
                ChannelKey.device("minecraft:overworld", "J", "测量"), "J", "", Expr.read(probe));
        var d = new RelayPlan.Definition(Map.of(), Map.of(), logic, supply, Map.of(), Map.of(),
                List.of(), List.of(), Map.of(), Map.of(), Map.of("J", 0), List.of(), 2,
                network.topology(), Map.of(), Map.of(), Map.of(), panel, List.of(), Map.of(),
                Map.of(), Map.of(), Map.of(), Map.of(), List.of(write), List.of(), List.of(),
                List.of(), null);
        var sim = new RelayRuntime(new RelayPlan(d, new CompoundTag()));
        sim.islands[0] = 0;
        sim.islands[1] = 1;
        return sim;
    }

    @Test
    void uncertainContactCanBeBypassedBeforeOrAfterItsTapWasVisited() {
        var start = new Page("J", "%c:A");
        var junction = new Page("J", "%c:B");
        var bypass = new Page("J", "%c:C");
        var supply = new Page("J", "%c:D");
        var uncertain = new Source("J", "c", 1);
        var contact = new Source("J", "c", 2);
        var live = new Source("J", "c", 3);
        var input = new Page("J", "接点");
        for (boolean reverse : List.of(false, true)) {
            for (boolean via : List.of(false, true)) {
                var net = new CircuitNetwork();
                net.terminal(start);
                net.terminal(junction);
                if (!reverse) net.join(start, junction, uncertain, false);
                if (via) {
                    net.terminal(bypass);
                    net.terminal(supply);
                    net.join(start, bypass, contact, false);
                    net.join(bypass, junction, live, false);
                    net.join(junction, supply, live, false);
                } else net.join(start, junction, contact, false);
                if (reverse) net.join(start, junction, uncertain, false);
                net.feed(via ? supply : junction, live);
                var sim = circuit(net, Map.of(uncertain, Expr.UNKNOWN, contact, Expr.read(input),
                        live, Expr.LIVE), Map.of(), Map.of(), start);
                for (var value : List.of(Value.ON, Value.OFF, Value.UNKNOWN, Value.ON)) {
                    sim.input(input.owner(), input.member(), value);
                    var expected = net.solve(start, src -> src.equals(uncertain) ? Value.UNKNOWN
                            : src.equals(contact) ? value : Value.ON, new HashMap<>());
                    assertEquals(value == Value.ON ? Value.ON : Value.UNKNOWN, expected);
                    assertEquals(expected, sim.evaluateExternal(sim.plan.externalWrites.getFirst()));
                }
            }
        }
    }

    @Test
    void removalBetweenTicksRestartsPickupOnceEvenAfterReload() {
        var p = new InterlockingProject(List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
        var page = p.create(p.plan.of(InterlockingPlan.Kind.AREA).getFirst(), "TSTJ", "缓吸", true);
        var g = p.graph(page);
        g.output().setDelayTicks = 7;
        g.wire(g.add(Op.TRUE, "", "", 0, 0).id, g.output(), 0);
        p.edits.graphs.put(page.id(), g);
        var plan = new RelayPlan(p);
        var plant = new RelayPlant(UUID.randomUUID(), "试验", "minecraft:overworld", plan);
        var socket = plan.sockets.get(page).getFirst();
        RelayPlant.Unit rack = null;
        for (int i = 0; i <= socket.rack(); i++)
            rack = plant.install(RelayPlant.Kind.RACK, new BlockPos(i * 4, 64, 0), Direction.SOUTH, 2, 3);
        var hit = Vec3.atLowerCornerOf(rack.origin()).add(
                (socket.hole() - .5) * .2, .21 + (socket.layer() - 1) * .26, 1);
        for (var s : plan.list)
            if (s.rack() == rack.number()) plant.insert(rack, s.type());
        plant.tick(0);
        for (int now = 1; now <= 10; now++) {
            assertEquals(socket, plant.take(rack, hit));
            assertFalse(plant.sim.pending.containsKey(page.id()));
            assertEquals(socket, plant.insert(rack, socket.type()));
            plant.tick(now);
            assertEquals(now + 6, plant.sim.pending.get(page.id()).due());
            assertFalse(plant.sim.up.get(socket.index()));
        }
        plant = RelayPlant.load(plant.save());
        for (int now = 11; now < 16; now++) {
            plant.tick(now);
            assertNotEquals(Value.ON, plant.sim.memory.get(page.id()));
        }
        plant.tick(16);
        assertEquals(Value.ON, plant.sim.memory.get(page.id()));
        assertFalse(plant.sim.pending.containsKey(page.id()));
        plant.tick(17);
        assertTrue(plant.sim.up.get(socket.index()));
    }

    @Test
    void onePanelKeyOnIndependentCircuitsKeepsItsOwnLightsAndBell() {
        var src = new Page("J", "contact");
        var lamp = new Page("L", RailwayPorts.LIT_LAMP);
        var bell = new Page("L", RailwayPorts.BELL);
        var flash = new Page("L", RailwayPorts.FLASH_LAMP);
        for (int local : List.of(0, 1)) {
            var sim = circuit(new CircuitNetwork(), Map.of(),
                    Map.of(lamp, Expr.read(src), bell, Expr.read(src), flash, Expr.read(src)),
                    Map.of("L", new Td5Layout.Element("L", Td5Layout.Role.LAMP, "")), src);
            sim.islands[0] = local;
            sim.islands[1] = 1 - local;
            sim.setOwnerIslands("L", 0, 1);
            for (int tick = 0; tick < 3; tick++) {
                boolean on = tick != 1;
                sim.input("J", "contact", Value.of(on));
                sim.tick(tick);
                assertEquals(on ? 2 : 0, sim.panel(local).getOrDefault("L", 0));
                assertEquals(on, sim.ringing(local).contains("L"));
                assertTrue(sim.panel(1 - local).isEmpty());
                assertTrue(sim.ringing(1 - local).isEmpty());
            }
            sim.setOwnerIslands("L", 1 - local);
            sim.tick(3);
            assertTrue(sim.panel(local).isEmpty());
            assertTrue(sim.ringing(local).isEmpty());
        }
    }

    @Test
    void neitherRedIndicationNorUnknownLockContactIsPositiveProof() {
        for (String name : List.of("@red", "@local", "@custom")) {
            var page = new Page("J", name);
            var indication = new Page("L", RailwayPorts.RED_BAND);
            var sim = circuit(new CircuitNetwork(), Map.of(),
                    Map.of(page, Expr.UNKNOWN, indication, Expr.read(page)),
                    Map.of("L", new Td5Layout.Element("L", Td5Layout.Role.LAMP, "")), page);
            sim.setOwnerIslands("L", 0);
            sim.tick(1);
            assertEquals(3, sim.panel(0).get("L"));
            assertEquals(Value.UNKNOWN, sim.evaluateExternal(sim.plan.externalWrites.getFirst()));
        }
    }

    @Test
    void trialAndBothScansDistinguishOpenUnknownAndClosedContacts() {
        var p = new InterlockingProject(List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
        var input = new Page(p.plan.of(InterlockingPlan.Kind.TRACK).getFirst(), "空闲");
        var trial = new DesignTrial(p);
        var probe = new Page("J", "前接点");
        var sim = circuit(new CircuitNetwork(), Map.of(), Map.of(probe, Expr.read(input)), Map.of(), probe);
        var full = new RelayRuntime(sim.plan);
        full.islands[0] = 0;
        int tick = 0;
        for (var value : List.of(Value.ON, Value.UNKNOWN, Value.OFF, Value.UNKNOWN, Value.ON)) {
            trial.set(input.owner(), input.member(), value);
            assertEquals(value, trial.current(p, input));
            full.wake();
            for (var runtime : List.of(sim, full)) {
                runtime.input(input.owner(), input.member(), value);
                runtime.tick(tick);
                assertEquals(value, runtime.evaluateExternal(sim.plan.externalWrites.getFirst()));
            }
            tick++;
        }
    }

    @Test
    void fullAndIncrementalScansAgreeAcrossLossAndRestorationOfTrackDetection() throws Exception {
        var p = StandardPortAndTelemetryTest.buildQinghe6502();
        var plan = new RelayPlan(p);
        var sim = new RelayRuntime(plan);
        var full = new RelayRuntime(plan);
        for (var r : List.of(sim, full)) {
            Arrays.fill(r.islands, 0);
            r.installed.set(0, plan.list.size());
            for (String id : plan.terminals) {
                r.endpoints.put(id, 0);
                p.schema(id).initialFeedback().forEach((key, on) -> r.input(id, key, Value.of(on)));
            }
            for (var id : p.panelElements.keySet()) {
                r.endpoints.put(id, 0);
                r.input(id, "按下", Value.OFF);
            }
        }
        var track = plan.indications().sections().getFirst().sectionId();
        for (int t = 0; t < 15; t++) {
            full.wake();
            for (var r : List.of(sim, full)) {
                if (t == 2 || t == 6 || t == 10) {
                    r.input(track, "占用", Value.of(t != 10));
                    r.input(track, "空闲", Value.of(t == 10));
                    r.input(track, "接收有效", Value.of(t != 6));
                }
                r.tick(t);
                assertEquals("", r.fault);
            }
            assertEquals(full.memory, sim.memory);
            assertEquals(full.up, sim.up);
            assertEquals(full.pending, sim.pending);
            assertEquals(full.panel(0), sim.panel(0));
            assertEquals(full.ringing(0), sim.ringing(0));
            assertEquals(full.lamps, sim.lamps);
            assertEquals(full.outputs, sim.outputs);
            assertEquals(full.codes, sim.codes);
            assertEquals(full.points, sim.points);
            var current = sim.sampleTelemetry(part -> true);
            assertEquals(full.sampleTelemetry(part -> true), current);
            int[] calls = {0};
            assertSame(current, sim.sampleTelemetry(part -> { calls[0]++; return true; }));
            assertEquals(1, calls[0]);
            if (t == 6) {
                var sec = current.sections().getFirst();
                assertEquals(Value.ON, sec.occupied());
                assertEquals(Value.OFF, sec.valid());
            }
        }
        assertFalse(sim.sampleTelemetry(part -> false).sections().getFirst().online());
        assertTrue(sim.sampleTelemetry(part -> true).sections().getFirst().online());
    }
}
