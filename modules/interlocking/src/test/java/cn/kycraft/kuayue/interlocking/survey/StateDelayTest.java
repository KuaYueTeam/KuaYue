package cn.kycraft.kuayue.interlocking.survey;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.design.*;
import cn.kycraft.kuayue.interlocking.plan.InterlockingPlan.Kind;

import org.junit.jupiter.api.Test;

import java.util.List;

class StateDelayTest {
    final InterlockingProject p =
            new InterlockingProject(List.of(SurveyFixtures.station()), new Edits());
    final String set = p.addGroup(Kind.BUTTON, "封锁"), reset = p.addGroup(Kind.BUTTON, "解除");
    final Page page = new Page(p.plan.of(Kind.AREA).getFirst(), "全站封锁");
    final LogicGraph graph = p.graph(page);
    final DesignTrial trial = new DesignTrial(p);

    StateDelayTest() {
        var out = graph.output();
        out.initial = false;
        out.setDelayTicks = 3;
        out.resetDelayTicks = 2;
        graph.wire(graph.add(Op.READ, set, "按下", 0, 0).id, out, 0);
        graph.wire(graph.add(Op.READ, reset, "按下", 0, 0).id, out, 1);
        p.edits.graphs.put(page.id(), graph);
    }

    void check(Value s, Value r, Value expected, long remaining) {
        trial.set(set, "按下", s);
        trial.set(reset, "按下", r);
        trial.advance(p, "", null);
        assertEquals(expected, trial.current(p, page));
        assertEquals(remaining, trial.remainingTicks(page));
    }

    @Test
    void delayIsDirectionalAndOnlyAdvancesOnCommittedSteps() {
        check(Value.ON, Value.OFF, Value.OFF, 2);
        for (int i = 0; i < 5; i++) {
            trial.preview(p, page.id(), graph);
            trial.attributes(p, page.owner());
            assertEquals(2, trial.remainingTicks(page));
        }
        check(Value.ON, Value.OFF, Value.OFF, 1);
        check(Value.OFF, Value.OFF, Value.OFF, 0);
        check(Value.ON, Value.OFF, Value.OFF, 2);
        check(Value.ON, Value.OFF, Value.OFF, 1);
        check(Value.ON, Value.OFF, Value.ON, 0);
        check(Value.OFF, Value.ON, Value.ON, 1);
        check(Value.UNKNOWN, Value.ON, Value.OFF, 0);
        check(Value.ON, Value.OFF, Value.OFF, 2);
        check(Value.ON, Value.OFF, Value.OFF, 1);
        check(Value.ON, Value.OFF, Value.ON, 0);
        check(Value.OFF, Value.ON, Value.ON, 1);
        check(Value.OFF, Value.ON, Value.OFF, 0);
    }

    @Test
    void conflictsAreSettledBeforeTimingAndResetForgetsElapsedTime() {
        graph.output().conflict = Conflict.HOLD;
        check(Value.ON, Value.OFF, Value.OFF, 2);
        check(Value.ON, Value.ON, Value.OFF, 0);
        graph.output().conflict = Conflict.SET;
        check(Value.ON, Value.ON, Value.OFF, 2);
        trial.resetMemory();
        assertEquals(0, trial.remainingTicks(page));
        check(Value.ON, Value.ON, Value.OFF, 2);
        graph.output().setDelayTicks = 0;
        check(Value.ON, Value.ON, Value.ON, 0);
        graph.output().conflict = Conflict.RESET;
        check(Value.ON, Value.ON, Value.ON, 1);
        check(Value.ON, Value.ON, Value.OFF, 0);
    }

    @Test
    void persistedGraphStoresBothSettingsAndNoCountdown() {
        check(Value.ON, Value.OFF, Value.OFF, 2);
        var reopened =
                new InterlockingProject(
                        p.sheets, DesignFiles.decodeEdits(DesignFiles.edits(p.edits)));
        assertEquals(3, reopened.graph(page).output().setDelayTicks);
        assertEquals(2, reopened.graph(page).output().resetDelayTicks);
        assertEquals(0, new DesignTrial(reopened).remainingTicks(page));
        assertEquals("0.05", DesignTrial.seconds(1));
        assertEquals("180", DesignTrial.seconds(3600));
    }
}
