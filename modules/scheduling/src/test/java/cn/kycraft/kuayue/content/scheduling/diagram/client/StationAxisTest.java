package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.content.scheduling.diagram.TrainDiagram.Row;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

class StationAxisTest {
    private static final List<Row> STATIONS =
            List.of(
                    new Row("甲", 0, List.of("Ⅰ", "Ⅱ")), new Row("乙", 1000, List.of("Ⅰ")),
                    new Row("乙", 1000, List.of("3"), 0, "乙丙线"), new Row("丙", 3000, List.of()));
    private static final Set<Integer> OPEN = Set.of(0);

    @Test
    void onlyDistancesZoomAndThePointerKeepsItsPosition() {
        int[] rows = new int[4];
        assertEquals(0, StationAxis.layout(STATIONS, OPEN, rows, 25, 572, 1));
        int gap = rows[1] - rows[0] - 3 * StationAxis.TRACK;
        int pointer = rows[0] + 3 * StationAxis.TRACK + gap / 2;
        var anchor = StationAxis.anchor(STATIONS, OPEN, rows, pointer);
        int limit = StationAxis.layout(STATIONS, OPEN, rows, 25, 572, 3);
        assertEquals(3 * gap, rows[1] - rows[0] - 3 * StationAxis.TRACK);
        assertEquals(StationAxis.LINE_GAP, rows[2] - rows[1]);
        assertEquals(6 * gap, rows[3] - rows[2]);
        assertEquals(gap, anchor.scroll(rows));
        assertEquals(rows[3] + StationAxis.MARGIN - 572, limit);
        assertTrue(anchor.scroll(rows) < limit);
    }

    @Test
    void tightRowsCanZoomAndALineBreakStaysUnderThePointerEvenAfterScrolling() {
        int[] rows = new int[4];
        StationAxis.layout(STATIONS, OPEN, rows, 25, 260, 1);
        int gap = rows[1] - rows[0];
        for (int i = 0; i < rows.length; i++) rows[i] -= 50;
        int pointer = rows[2] - 19;
        var anchor = StationAxis.anchor(STATIONS, OPEN, rows, pointer);
        StationAxis.layout(STATIONS, OPEN, rows, 25, 260, 1.25);
        assertTrue(rows[1] - rows[0] > gap);
        assertEquals(pointer, rows[2] - 19 - anchor.scroll(rows));
    }
}
