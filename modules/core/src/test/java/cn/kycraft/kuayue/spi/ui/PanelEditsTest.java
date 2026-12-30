package cn.kycraft.kuayue.spi.ui;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PanelEditsTest {
    @Test void rejectedFirstEditRestoresDefaultEvenWithNoRevisionChange() {
        var edits = new PanelEdits();
        var server = PanelEdits.fields();
        var full = new CompoundTag();
        for (int i = 0; i < 256; i++) full.putInt("f" + i, i);
        assertTrue(server.apply(full));
        var before = new CompoundTag();
        before.putBoolean("open", false);
        var after = before.copy();
        after.putBoolean("open", true);
        assertTrue(edits.stage(before, after));
        assertFalse(server.apply(edits.take()));
        var restored = edits.confirm(server.snapshot());
        assertTrue(restored.contains("open"));
        assertFalse(restored.getBoolean("open"));
        assertEquals(1, server.revision());
        assertFalse(server.snapshot().contains("open"));
    }

    @Test void laterInputSurvivesInvalidPatchAndAuthoritativeFieldsAlwaysWin() {
        var edits = new PanelEdits();
        var before = new CompoundTag();
        before.putString("memo", "");
        var first = before.copy();
        first.putString("memo", "记".repeat(3000));
        assertTrue(edits.stage(before, first));
        assertEquals(first, edits.take());
        var next = first.copy();
        next.putString("memo", "changed");
        assertTrue(edits.stage(first, next));
        var invalid = next.copy();
        invalid.putString("memo", "x".repeat(4097));
        assertFalse(edits.stage(next, invalid));
        edits.confirm(first);
        assertEquals(next, edits.take());
        var authoritative = new CompoundTag();
        authoritative.putString("memo", "remote");
        assertEquals(authoritative, edits.confirm(authoritative));
        assertTrue(edits.confirm(new CompoundTag()).isEmpty());
    }
}
