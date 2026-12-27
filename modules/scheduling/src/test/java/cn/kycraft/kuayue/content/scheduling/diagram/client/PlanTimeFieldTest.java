package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.glfw.GLFW.*;

import org.junit.jupiter.api.Test;

class PlanTimeFieldTest {
    private final PlanTimeField field = new PlanTimeField(0);

    private void type(String text) {
        text.codePoints().forEach(field::character);
    }

    @Test
    void twoEditableRowsShareOneValue() {
        type("12:00:00");
        assertEquals(43200, field.seconds());
        assertEquals(10, field.value(3));
        assertEquals(0, field.value(4));
        field.select(3);
        type("05:30");
        assertEquals(6, field.value(0));
        assertEquals(36, field.value(1));
        assertEquals(0, field.value(2));
        assertEquals(330 * 72, field.seconds());
        field.select(4);
        type("01");
        assertEquals(301 * 72, field.seconds());
    }

    @Test
    void justOpeningTheRealRowDoesNotQuantizeFineTimes() {
        type("235959");
        field.select(3);
        field.key(GLFW_KEY_RIGHT, 0);
        assertEquals(19, field.value(3));
        assertEquals(59, field.value(4));
        assertEquals(86399, field.seconds());
        field.select(1);
        type("48");
        assertEquals(23 * 3600 + 48 * 60 + 59, field.seconds());
        field.key(GLFW_KEY_UP, 0);
        assertEquals(23 * 3600 + 48 * 60, field.seconds());
        field.key(GLFW_KEY_A, GLFW_MOD_CONTROL);
        type("0:0:1");
        assertEquals(1, field.seconds());
        assertEquals(0, field.value(4));
    }

    @Test
    void extendedHoursAndClipboard() {
        field.paste("24:10");
        assertEquals(86400 + 600, field.seconds());
        field.select(3);
        field.paste("24:10");
        assertEquals(1450 * 72, field.seconds());
        assertEquals(29, field.value(0));
        assertEquals(0, field.value(1));
        assertThrows(IllegalArgumentException.class, () -> field.paste("12:60"));
        assertEquals(1450 * 72, field.seconds());
        field.select(0);
        field.paste("123456");
        assertEquals(12 * 3600 + 34 * 60 + 56, field.seconds());
        field.key(GLFW_KEY_A, GLFW_MOD_CONTROL);
        field.key(GLFW_KEY_DELETE, 0);
        assertEquals(0, field.seconds());
    }

    @Test
    void correctionAfterAutoAdvanceLeavesNeighbouringFieldsAlone() {
        field.paste("11:22:33");
        type("09");
        field.key(GLFW_KEY_BACKSPACE, 0);
        assertEquals(22 * 60 + 33, field.seconds());
        field.select(1);
        assertThrows(IllegalArgumentException.class, () -> type("60"));
        assertEquals(22 * 60 + 33, field.seconds());
        type("3600");
        field.key(GLFW_KEY_BACKSPACE, 0);
        assertEquals(36 * 60, field.seconds());
    }

    @Test
    void firstClickEditsRealMinutesSecondClickSelectsRailwaySegment() {
        field.click(false, 1);
        type("00:45");
        assertEquals(3240, field.seconds());
        field.click(true, 1);
        type("32");
        assertEquals(32 * 60, field.seconds());
        var clock = new PlanTimeField(0, false);
        clock.click(false, 1);
        "32".codePoints().forEach(clock::character);
        assertEquals(32 * 60, clock.seconds());
    }

    @Test
    void extendedDepartureHoursOnlyNormalizeWhenDefaultDayZeroIsSelected() {
        var normalized = PlanForm.normalizeDeparture(86400 + 600, java.util.List.of(0));
        assertEquals(86400 + 600, normalized.seconds());
        assertEquals(java.util.List.of(1), normalized.dates());

        // Concrete day 1 with 24:10 must be rejected rather than silently turning into day 1 00:10.
        assertThrows(
                IllegalArgumentException.class,
                () -> PlanForm.normalizeDeparture(86400 + 600, java.util.List.of(1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> PlanForm.normalizeDeparture(86400 + 600, java.util.List.of(0, 1)));

        var normalDay1 = PlanForm.normalizeDeparture(600, java.util.List.of(1));
        assertEquals(86400 + 600, normalDay1.seconds());
        assertEquals(java.util.List.of(1), normalDay1.dates());
    }

    @Test
    void anotherOperatorCanFinishTheSamePairOfDigits() {
        var a = new PlanTimeField(0, false);
        var b = new PlanTimeField(0, false);
        a.enter();
        a.character('1');
        b.derive(a.seconds());
        b.cursor(a.cursor());
        b.character('3');
        assertEquals(13 * 3600, b.seconds());
    }
}
