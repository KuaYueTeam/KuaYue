package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.survey.*;

import org.junit.jupiter.api.Test;

import java.util.*;

class ExecutionParityTest {
    static RelayRuntime installed(InterlockingProject p) {
        var plan = new RelayPlan(p);
        var runtime = new RelayRuntime(plan);
        runtime.installed.set(0, plan.list.size());
        Arrays.fill(runtime.islands, 0);
        for (var id : p.objects.keySet()) runtime.endpoints.put(id, 0);
        return runtime;
    }

    @Test
    void stateScriptsAgreeForAllConflictsInterruptionsUnknownAndChangedDelay() {
        for (var conflict : Conflict.values()) {
            var p =
                    new InterlockingProject(
                            List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
            var area = p.plan.of(InterlockingPlan.Kind.AREA).getFirst();
            var set = p.addGroup(InterlockingPlan.Kind.BUTTON, "set");
            var reset = p.addGroup(InterlockingPlan.Kind.BUTTON, "reset");
            var page = p.create(area, "TSTJ", "state", true);
            var g = p.graph(page);
            var out = g.output();
            out.conflict = conflict;
            out.setDelayTicks = 3;
            out.resetDelayTicks = 2;
            g.wire(g.add(Op.READ, set, "按下", 0, 0).id, out, 0);
            g.wire(g.add(Op.READ, reset, "按下", 0, 0).id, out, 1);
            p.edits.graphs.put(page.id(), g);
            var trial = new DesignTrial(p);
            var runtime = installed(p);
            var random = new Random(1103);
            for (int tick = 0; tick < 160; tick++) {
                var s = tick < 8 ? Value.ON : Value.values()[random.nextInt(3)];
                var r = tick < 8 ? Value.OFF : Value.values()[random.nextInt(3)];
                if (tick == 60) out.setDelayTicks = 4;
                if (tick == 100) out.resetDelayTicks = 0;
                trial.set(set, "按下", s);
                trial.set(reset, "按下", r);
                runtime.input(set, "按下", s);
                runtime.input(reset, "按下", r);
                trial.advance(p, "", null);
                runtime.wake();
                runtime.tick(tick);
                assertEquals("", runtime.fault);
                assertEquals(
                        trial.current(p, page),
                        runtime.memory.getOrDefault(page.id(), Value.OFF),
                        conflict + " tick " + tick);
                var waiting = runtime.pending.get(page.id());
                assertEquals(
                        trial.remainingTicks(page),
                        waiting == null ? 0 : waiting.due() - tick,
                        conflict + " countdown at " + tick);
            }
        }
    }

    @Test
    void threeValuedExpressionsAgreeAfterCompilation() {
        for (var op : List.of(Op.AND, Op.OR, Op.XOR, Op.NOT)) {
            var p =
                    new InterlockingProject(
                            List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
            var area = p.plan.of(InterlockingPlan.Kind.AREA).getFirst();
            var left = p.addGroup(InterlockingPlan.Kind.BUTTON, "left");
            var right = p.addGroup(InterlockingPlan.Kind.BUTTON, "right");
            var page = p.create(area, "TRUTHJ", "truth", false);
            var g = new LogicGraph();
            var a = g.add(Op.READ, left, "按下", 0, 0);
            var b = g.add(Op.READ, right, "按下", 0, 0);
            var gate = g.add(op, "", "", 0, 0);
            g.wire(a.id, gate, 0);
            if (op != Op.NOT) g.wire(b.id, gate, 1);
            var out = g.add(Op.RESULT, area, page.member(), 0, 0);
            g.wire(gate.id, out, 0);
            p.edits.graphs.put(page.id(), g);
            var trial = new DesignTrial(p);
            var runtime = installed(p);
            int tick = 0;
            for (var av : Value.values())
                for (var bv : Value.values()) {
                    trial.set(left, "按下", av);
                    trial.set(right, "按下", bv);
                    runtime.input(left, "按下", av);
                    runtime.input(right, "按下", bv);
                    runtime.wake();
                    runtime.tick(tick++);
                    var expected = LogicExecution.evaluate(op, op.inputs, i -> i == 0 ? av : bv);
                    assertEquals(expected, trial.preview(p, page.id(), g).values().get(out.id));
                    var sockets = runtime.plan.sockets.get(page);
                    assertNotNull(sockets);
                    assertEquals(
                            expected == Value.ON,
                            runtime.up.get(sockets.getFirst().index()),
                            op + " " + av + " " + bv);
                    assertEquals("", runtime.fault);
                }
        }
    }

    @Test
    void delayedTransitionAndPriorityHaveExplicitSafeSemantics() {
        var first =
                LogicExecution.transition(
                        10, Value.OFF, Value.ON, Value.OFF, Conflict.RESET, 3, 2, null);
        assertEquals(new LogicExecution.Pending(Value.ON, 3, 12), first.pending());
        assertEquals(Value.OFF, first.value());
        var changed =
                LogicExecution.transition(
                        11, Value.OFF, Value.ON, Value.OFF, Conflict.RESET, 4, 2, first.pending());
        assertEquals(14, changed.pending().due());
        assertNull(
                LogicExecution.transition(
                                12,
                                Value.OFF,
                                Value.UNKNOWN,
                                Value.OFF,
                                Conflict.RESET,
                                4,
                                2,
                                changed.pending())
                        .pending());
        var rules =
                List.of(
                        new Rule("a", "one", "go"),
                        new Rule("b", "one", "wait"),
                        new Rule("c", "two", "go"));
        assertEquals(
                Map.of("one", "wait", "two", "stop"),
                LogicExecution.select(rules, i -> i == 1 ? Value.ON : Value.UNKNOWN, "stop"));
    }
}
