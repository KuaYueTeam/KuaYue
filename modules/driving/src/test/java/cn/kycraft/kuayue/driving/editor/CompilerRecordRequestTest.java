package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjProjectEdits;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits.Kind;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class CompilerRecordRequestTest {
    private static Project project(List<Grade> grades) {
        var route = new Route(UUID.randomUUID(), 1, "测试径路", 100, Direction.FORWARD, null, null,
                List.of(new Mileage(0, 100, 10, 1)), grades, List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        return new Project(UUID.randomUUID(), "测试", "output", List.of(), List.of(route), Set.of(route.id()));
    }

    @Test
    void repeatedSaveCannotDeleteTheFollowingGradeAfterZeroRemoval() {
        var state = new AtomicReference<>(project(List.of(new Grade(10, 20, 1), new Grade(30, 40, 2))));
        UUID route = state.get().routes().getFirst().id();
        var gate = new CompilerRecordRequest();
        java.util.function.LongSupplier oldIndexSave = () -> {
            state.set(LkjProjectEdits.edit(state.get(), route, Kind.GRADE, 0, java.util.Map.ofEntries(java.util.Map.entry("from", "10"), java.util.Map.entry("to", "20"), java.util.Map.entry("perMille", "0"))));
            return 11;
        };
        assertTrue(gate.submit(oldIndexSave));
        assertFalse(gate.submit(oldIndexSave));
        assertFalse(gate.accept(10), "an earlier snapshot must not release the pending edit");
        assertFalse(gate.submit(oldIndexSave));
        assertEquals(List.of(new Grade(30, 40, 2)), state.get().routes().getFirst().grades());
        assertTrue(gate.accept(11));
        assertTrue(gate.submit(() -> {
            state.set(LkjProjectEdits.edit(state.get(), route, Kind.GRADE, 0, java.util.Map.ofEntries(java.util.Map.entry("from", "30"), java.util.Map.entry("to", "40"), java.util.Map.entry("perMille", "3"))));
            return 12;
        }));
        assertEquals(List.of(new Grade(30, 40, 3)), state.get().routes().getFirst().grades());
    }

    @Test
    void repeatedSaveCannotOverwriteTheFollowingGradeAfterMerge() {
        var state = new AtomicReference<>(project(List.of(
                new Grade(10, 20, 1), new Grade(20, 30, 2), new Grade(40, 50, 3))));
        UUID route = state.get().routes().getFirst().id();
        var gate = new CompilerRecordRequest();
        java.util.function.LongSupplier save = () -> {
            state.set(LkjProjectEdits.edit(state.get(), route, Kind.GRADE, 1, java.util.Map.ofEntries(java.util.Map.entry("from", "20"), java.util.Map.entry("to", "30"), java.util.Map.entry("perMille", "1"))));
            return 4;
        };
        assertTrue(gate.submit(save));
        assertFalse(gate.submit(save));
        assertEquals(List.of(new Grade(10, 30, 1), new Grade(40, 50, 3)), state.get().routes().getFirst().grades());
    }

    @Test
    void repeatedDeleteCannotRemoveTheRecordThatShiftedIntoItsIndex() {
        var state = new AtomicReference<>(project(List.of(new Grade(10, 20, 1), new Grade(30, 40, 2))));
        UUID route = state.get().routes().getFirst().id();
        var gate = new CompilerRecordRequest();
        java.util.function.LongSupplier delete = () -> {
            state.set(LkjProjectEdits.delete(state.get(), route, Kind.GRADE, 0));
            return 8;
        };
        assertTrue(gate.submit(delete));
        assertFalse(gate.submit(delete));
        assertEquals(List.of(new Grade(30, 40, 2)), state.get().routes().getFirst().grades());
    }

    @Test
    void failedResponseAllowsRetryAndUnsentRequestDoesNotLock() {
        var gate = new CompilerRecordRequest();
        assertFalse(gate.submit(() -> -1));
        assertFalse(gate.pending());
        assertTrue(gate.submit(() -> 9));
        assertFalse(gate.submit(() -> 10));
        assertTrue(gate.accept(9), "a failure snapshot completes the same request sequence");
        assertTrue(gate.submit(() -> 10));
        assertTrue(gate.accept(10));
        assertFalse(gate.pending());
    }
}
