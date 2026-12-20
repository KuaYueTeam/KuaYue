package cn.kycraft.kuayue.driving.editor;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CompilerScrollTest {
    @Test
    void emptyAndShortListsCannotScrollAndFillTheAvailableTrack() {
        for (int total : new int[] {0, 1, 31}) {
            var scroll = CompilerScroll.of(559, total, 31, 20);
            assertEquals(0, scroll.offset());
            assertEquals(0, scroll.maximum());
            assertEquals(523, scroll.thumbHeight());
            assertEquals(0, scroll.drag(1000));
        }
    }

    @Test
    void draggingToEitherEndExposesTheFirstAndLastRows() {
        for (int total : new int[] {32, 100, 10000}) {
            var scroll = CompilerScroll.of(559, total, 31, 0);
            assertEquals(0, scroll.drag(-100));
            int lastOffset = scroll.drag(559 - CompilerScroll.ARROW - scroll.thumbHeight());
            assertEquals(total - 31, lastOffset);
            var last = CompilerScroll.of(559, total, 31, lastOffset);
            assertEquals(559 - CompilerScroll.ARROW, last.thumbTop() + last.thumbHeight());
            assertEquals(total - 31, scroll.drag(10000));
        }
    }

    @Test
    void thumbTracksContentProportionAndClampsAfterRecordsAreRemoved() {
        var half = CompilerScroll.of(636, 100, 50, 25);
        assertEquals(300, half.thumbHeight());
        assertEquals(168, half.thumbTop());
        assertEquals(25, half.drag(168));
        var reduced = CompilerScroll.of(636, 60, 50, half.offset());
        assertEquals(10, reduced.offset());
        assertEquals(500, reduced.thumbHeight());
        assertEquals(10, reduced.move(50));
        assertEquals(0, reduced.move(-50));
    }

    @Test
    void treeCollapseClampsToTheRemainingVisibleChildren() {
        var expanded = CompilerScroll.of(618, 150, 38, 112);
        assertEquals(112, expanded.offset());
        var collapsed = CompilerScroll.of(618, 39, 38, expanded.offset());
        assertEquals(1, collapsed.offset());
        assertEquals(1, collapsed.move(38));
        assertEquals(0, collapsed.move(-38));
    }
}
