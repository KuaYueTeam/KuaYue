package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.TrainDiagram.*;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;

class TrainDiagramTest {
    @Test
    void snapUsesTheRecordedSecondEvenAcrossMidnight() {
        var rows =
                List.of(
                        new Row("甲", 0, List.of("Ⅰ")),
                        new Row("乙", 1000, List.of("Ⅰ")),
                        new Row("丙", 2000, List.of("Ⅰ")));
        var calls =
                List.of(
                        new Point(0, 0, 85900, 85900, false, false),
                        new Point(1, 0, 86393, 86441, false, false),
                        new Point(2, 0, 86900, 86900, false, false));
        var plot = new TrainDiagram(rows, List.of(new Series("K1", true, true, true, calls)));
        var axis = new Axis(100, 85900, .25);
        int arrival = axis.x(86393), departure = axis.x(86441);
        assertNotEquals(86393, axis.timeAt(arrival));
        assertEquals(
                new Reading(86393, "K1  乙 到达  "),
                plot.read(axis, arrival, 101, p -> p.row() * 100, 0));
        var at = plot.read(axis, departure + 1, 100, p -> p.row() * 100, 0);
        assertEquals("K1  乙 出发  ", at.label());
        assertEquals("+1日 00:00:41", clock(at.second(), true));
        assertEquals(
                new Reading(axis.timeAt(arrival), ""),
                plot.read(axis, arrival, 125, p -> p.row() * 100, 0));
    }

    @Test
    void pointLabelsUseFourDigitsRegardlessOfDay() {
        assertEquals("0953", hhmm(9 * 3600 + 53 * 60 + 59));
        assertEquals("2359", hhmm(-1));
        assertEquals("0000", hhmm(86400));
        assertEquals("0007", hhmm(86400 * 3 + 420));
    }
}
