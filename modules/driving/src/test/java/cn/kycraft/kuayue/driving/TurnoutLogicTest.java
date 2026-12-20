package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.interlocking.signal.turnout.TurnoutLogic;

import org.junit.jupiter.api.Test;

class TurnoutLogicTest {
    @Test
    void requestsDoNotForgePositionOrLockFeedback() {
        var logic = new TurnoutLogic();
        assertTrue(logic.position(TurnoutLogic.Position.NORMAL).accepted());
        assertEquals(TurnoutLogic.Position.UNKNOWN, logic.indicated());
        assertEquals(TurnoutLogic.Motion.IDLE, logic.motion());
        assertTrue(logic.lock(true).accepted());
        assertEquals(TurnoutLogic.Locked.UNKNOWN, logic.locked());
        logic.feedback(
                TurnoutLogic.Position.UNKNOWN,
                TurnoutLogic.Motion.MOVING,
                TurnoutLogic.Locked.UNLOCKED);
        assertEquals(TurnoutLogic.Position.NORMAL, logic.requested());
        assertTrue(logic.lockRequested());
    }

    @Test
    void inhibitRejectsCommandAndRestoreDoesNotReplayIt() {
        var logic = new TurnoutLogic();
        logic.position(TurnoutLogic.Position.REVERSE);
        logic.inhibit(true, "检修锁止");
        assertFalse(logic.position(TurnoutLogic.Position.NORMAL).accepted());
        assertEquals(TurnoutLogic.Position.REVERSE, logic.requested());
        var saved = new TurnoutLogic().state();
        logic.restore(saved);
        assertEquals(saved, logic.state());
        logic.restore(
                new TurnoutLogic.State(
                        TurnoutLogic.Position.NORMAL,
                        TurnoutLogic.Position.REVERSE,
                        TurnoutLogic.Motion.IDLE,
                        TurnoutLogic.Locked.LOCKED,
                        true,
                        true,
                        "锁止"));
        var snapshot = logic.state();
        logic.restore(snapshot);
        assertEquals(snapshot, logic.state());
        logic.restore(saved);
        assertEquals(TurnoutLogic.Position.UNKNOWN, logic.requested());
    }
}
