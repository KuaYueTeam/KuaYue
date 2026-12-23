package cn.kycraft.kuayue.driving;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LkjPortTest {
    private static LkjState configured() {
        var state = new LkjState();
        for (var f : LkjSettings.Field.values())
            if (f.choices.isEmpty()) state.settings.set(f, "123");
        return state;
    }

    @Test
    void confirmationCommitsValidDraftAndCancelDiscardsIt() {
        var state = configured();
        var session = new LkjSession();
        session.key("settings", state);
        session.draft.set(LkjSettings.Field.DRIVER, "456");
        session.key("cancel", state);
        assertEquals("123", state.settings.get(LkjSettings.Field.DRIVER));
        session.key("settings", state);
        session.draft.set(LkjSettings.Field.DRIVER, "456");
        session.focus(24);
        session.key("confirm", state);
        assertEquals(LkjSession.Page.MAIN, session.page);
        assertEquals("456", state.settings.get(LkjSettings.Field.DRIVER));
        session.draft.set(LkjSettings.Field.DRIVER, "789");
        assertEquals("456", state.settings.get(LkjSettings.Field.DRIVER));
    }

    @Test
    void invalidConfirmationCannotReplaceDeviceSettings() {
        var state = configured();
        var session = new LkjSession();
        session.key("settings", state);
        session.draft.set(LkjSettings.Field.DRIVER, "1");
        session.focus(24);
        session.key("confirm", state);
        assertTrue(session.invalid);
        assertEquals(0, session.focus);
        assertEquals(LkjSession.Page.SETTINGS, session.page);
        assertEquals("123", state.settings.get(LkjSettings.Field.DRIVER));
    }

    @Test
    void numericAndSelectionBoundsRejectMalformedInput() {
        var s = new LkjSettings();
        assertFalse(s.set(LkjSettings.Field.LENGTH, "NaN"));
        assertFalse(s.set(LkjSettings.Field.WEIGHT, "123456789"));
        assertFalse(s.set(LkjSettings.Field.CATEGORY, "-1"));
        assertTrue(s.set(LkjSettings.Field.TRAIN_TYPE, "7"));
        assertEquals("无", s.display(LkjSettings.Field.TRAIN_TYPE));
        assertFalse(s.set(LkjSettings.Field.TRAIN_TYPE, "8"));
        assertTrue(s.set(LkjSettings.Field.SPEED_CLASS, "4"));
        assertTrue(s.set(LkjSettings.Field.CATEGORY, "1"));
        assertEquals("货车80", s.display(LkjSettings.Field.SPEED_CLASS));
        assertFalse(s.set(LkjSettings.Field.SPEED_CLASS, "1"));
    }

    @Test
    void unfinishedQueryActionsOnlyCloseTheOldMenu() {
        var state = configured();
        var session = new LkjSession();
        session.key("up", state);
        session.key("4", state);
        assertEquals(LkjSession.Page.MAIN, session.page);
        session.key("query", state);
        session.key("7", state);
        assertEquals(LkjSession.Page.MAIN, session.page);
    }

    @Test
    void driverHandlesPublishIndependentRequestsWithoutIntegratingSpeed() {
        var state = new CabState();
        assertFalse(state.control(0, 9));
        assertFalse(state.engaged);
        state.control(0, 8);
        state.control(1, 0);
        state.control(2, 3);
        state.control(3, 6);
        var input = state.input();
        assertEquals(
                cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.FORWARD,
                input.reverser());
        assertEquals(1, input.traction());
        assertEquals(3 / 8d, input.brakeI());
        assertEquals(6 / 8d, input.brakeD());
        state.control(1, 2);
        assertEquals(
                cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.REVERSE,
                state.input().reverser());
        assertEquals(3 / 8d, state.input().brakeI());
        assertEquals(6 / 8d, state.input().brakeD());
    }
}
