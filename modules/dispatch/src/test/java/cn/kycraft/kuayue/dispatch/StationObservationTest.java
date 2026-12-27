package cn.kycraft.kuayue.dispatch;

import static cn.kycraft.kuayue.dispatch.StationObservation.State.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class StationObservationTest {
    private record Point(String area, String forkId, boolean reverse) implements StationObservation.Point {
        @Override public boolean proves(boolean requested) { return reverse == requested; }
    }

    private record Signal(StationObservation.State opening) implements StationObservation.Signal {
        public String area() { return "A"; }
        public String signalId() { return "X"; }
        public String name() { return "X"; }
        public Set<String> aspects() { return Set.of(opening == ON ? "U" : "H"); }
    }

    private record Section(String sectionId, StationObservation.State occupancy)
            implements StationObservation.Section {
        public String area() { return "A"; }
        public StationObservation.State lock() { return ON; }
        public StationObservation.State releasing() { return OFF; }
    }

    private record Observation(List<Signal> signals, List<Section> sections, List<Point> points)
            implements StationObservation {
        public boolean online() { return true; }
        public Set<String> disconnectedAreas() { return Set.of(); }
    }

    @Test
    void sourceMustProveAllTurnoutsInTheSelectedArea() {
        var path = Map.of("1", true, "3", false);
        var first = new Point("A", "1", true);
        assertFalse(StationObservation.connected(path, "A", Map.of("1", first)));
        for (var other : List.of(new Point("B", "3", false), new Point("A", "3", true)))
            assertFalse(StationObservation.connected(path, "A", Map.of("1", first, "3", other)));
        assertTrue(StationObservation.connected(path, "A", Map.of("1", first, "3", new Point("A", "3", false))));
    }

    @Test
    void independentSourceCanProveARouteButCannotInventATrainNumber() {
        var diagram = new DmisDiagram("A", List.of(
                new DmisDiagram.Window("X", "X", 1, 0, List.of()),
                new DmisDiagram.Window("I", "ⅠG", 5, 0, List.of("stock"))),
                List.of(new DmisDiagram.Path("X", "I", "X", List.of("throat"), Map.of("1", true))));
        var book = new DmisTracker(diagram);
        var sample = new Observation(List.of(new Signal(ON)),
                List.of(new Section("throat", OFF), new Section("stock", OFF)), List.of(new Point("A", "1", true)));
        book.tick(sample, 1);
        assertTrue(book.rows.isEmpty());
        book.report(0, "X", "K123", "甲");
        book.tick(sample, 2);
        assertTrue(book.advise(sample, 2, (number, text) -> number.equals("K123")));
        assertFalse(book.advise(sample, 3, (number, text) -> fail("Repeated notice")));
    }
}
