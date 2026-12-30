package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.content.scheduling.diagram.StockLibrary;
import cn.kycraft.kuayue.content.scheduling.diagram.Timetable.Stock;

import org.junit.jupiter.api.Test;

import java.util.List;

class StockEditorTest {
    @Test
    void copyEditDeleteAndCancelLeaveOriginalUnchanged() {
        var base = StockLibrary.PASSENGER;
        var saved = new StockLibrary(List.of(base));
        var editor = new StockEditor(saved, base);
        assertThrows(IllegalArgumentException.class, () -> editor.put(true, base));
        var variant = new Stock(base.name(), 100, .65, .8);
        editor.put(true, variant);
        assertEquals(variant, editor.selected());
        assertNotEquals(StockEditor.label(base), StockEditor.label(variant));
        var edited = new Stock("甲", 100, .65, .8);
        editor.put(false, edited);
        assertEquals(List.of(base, edited), editor.library().entries());
        editor.remove();
        assertEquals(base, editor.selected());
        editor.remove();
        assertNull(editor.selected());
        editor.put(true, edited);
        assertEquals(edited, editor.selected());
        assertEquals(List.of(base), saved.entries());
    }

    @Test
    void invalidNumericValuesAreRejectedBeforeSaving() {
        var editor = new StockEditor(new StockLibrary(List.of()), null);
        for (var invalid :
                List.of(
                        new Stock("", 120, .7, .8),
                        new Stock("甲", 601, .7, .8),
                        new Stock("乙", 120, 0, .8),
                        new Stock("丙", 120, .7, Double.NaN))) {
            assertThrows(IllegalArgumentException.class, () -> editor.put(true, invalid));
        }
        assertTrue(editor.library().entries().isEmpty());
    }

    @Test
    void scrollSelectionStaysOnAVisibleEntryAndDeletionRestoresLastPage() {
        var editor = new StockEditor(new StockLibrary(List.of()), null);
        for (int i = 0; i < 12; i++) editor.put(true, new Stock("车" + i, 80, .35, .9));
        editor.scroll(-10);
        assertEquals("车9", editor.selected().name());
        editor.move(-10);
        assertEquals("车0", editor.selected().name());
        editor.move(11);
        editor.remove();
        assertEquals("车10", editor.selected().name());
    }

    @Test
    void anotherOperatorSeesUnsavedLibraryAndSelectedRow() {
        var original = new cn.kycraft.kuayue.content.scheduling.diagram.StockLibrary(java.util.List.of());
        var a = new StockEditor(original, null);
        var b = new StockEditor(original, null);
        a.put(true, cn.kycraft.kuayue.content.scheduling.diagram.StockLibrary.PASSENGER);
        var state = new net.minecraft.nbt.CompoundTag();
        a.presentation(state, false);
        b.presentation(state, true);
        org.junit.jupiter.api.Assertions.assertEquals(a.selected(), b.selected());
        org.junit.jupiter.api.Assertions.assertEquals(a.library(), b.library());
        org.junit.jupiter.api.Assertions.assertTrue(original.entries().isEmpty());
    }
}
