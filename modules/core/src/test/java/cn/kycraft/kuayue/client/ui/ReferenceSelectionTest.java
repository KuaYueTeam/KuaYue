package cn.kycraft.kuayue.client.ui;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
class ReferenceSelectionTest {
    record Option(String id, String label) {}
    @Test void filteringAndScrollingNeverReplaceTheSelectedIdentity() {
        var state = new ReferenceSelection<Option>(Option::id, Option::label, 2);
        state.candidates(List.of(new Option("1", "Alpha"), new Option("2", "Beta"), new Option("3", "Alphabet")));
        state.select("2"); state.scroll(100);
        assertEquals(List.of("2", "3"), state.visible().stream().map(Option::id).toList());
        state.query(" ALP ");
        assertEquals(List.of("1", "3"), state.visible().stream().map(Option::id).toList());
        assertEquals("2", state.selected());
        assertEquals("Beta", state.selection().orElseThrow().label());
        state.candidates(List.of(new Option("1", "translated")));
        assertEquals("2", state.selected()); assertTrue(state.selection().isEmpty());
        state.query(""); state.scroll(-100); assertEquals("1", state.visible().getFirst().id());
    }
    @Test void candidateChangesDoNotShareMutableState() {
        var list = new ArrayList<>(List.of(new Option("1", "One")));
        var first = new ReferenceSelection<Option>(Option::id, Option::label, 7);
        var second = new ReferenceSelection<Option>(Option::id, Option::label, 7);
        first.candidates(list); list.clear(); first.select("1");
        assertEquals(1, first.visible().size()); assertEquals("", second.selected());
        assertThrows(IllegalArgumentException.class, () -> new ReferenceSelection<Option>(Option::id, Option::label, 0));
    }
}
