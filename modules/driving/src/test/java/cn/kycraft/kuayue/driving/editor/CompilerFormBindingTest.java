package cn.kycraft.kuayue.driving.editor;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind;
import java.util.*;
class CompilerFormBindingTest {
    @Test void bindingsUseStableNamesAndSnapshotsSurvivePageReplacement() {
        var form = new CompilerFormBinding(Kind.LIMIT, Map.of("from", "0", "to", "100", "kmh", "80"));
        String[] input = {"45"}; form.bind("kmh", () -> input[0]);
        var saved = form.snapshot(); input[0] = "60";
        assertEquals("45", saved.get("kmh")); assertEquals("60", form.value("kmh"));
        assertEquals(List.of("0", "100", "60"), form.displayValues());
        assertThrows(IllegalArgumentException.class, () -> form.bind("translated label", () -> "9"));
        var next = new CompilerFormBinding(Kind.LIMIT, form.snapshot());
        form.bind("from", () -> "10"); assertEquals("0", next.value("from"));
    }
}
