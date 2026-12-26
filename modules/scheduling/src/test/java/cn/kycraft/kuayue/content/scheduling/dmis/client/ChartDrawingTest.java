package cn.kycraft.kuayue.content.scheduling.dmis.client;

import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan;
import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.Site;
import cn.kycraft.kuayue.content.scheduling.dmis.DispatchPlan.Train;
import cn.kycraft.kuayue.content.scheduling.dmis.PlanFile;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ChartDrawingTest {
    private static DispatchPlan plan() {
        var sheet = new DispatchPlan();
        sheet.sites = List.of(site("甲"), site("乙"), site("丙"));
        return sheet;
    }

    private static Site site(String name) {
        return new Site(UUID.randomUUID(), name, List.of("Ⅰ"), List.of(UUID.randomUUID()));
    }

    private static Train service(String id) {
        var train = new Train("G123");
        train.runKey = id;
        train.add(0, 100);
        train.start().key = id + "-A";
        train.add(1, 120);
        train.end().key = id + "-B";
        return train;
    }

    @Test
    void drawAndCancelDoNotPublishOrLoseDwellTime() {
        var sheet = plan();
        var draft = new Train("K321");
        draft.origin = true;
        var view = new CompoundTag();
        new ChartDrawing(draft, null, 0).write(view);
        assertTrue(ChartDrawing.read(view, sheet).draft().calls.isEmpty());
        draft.add(0, 60);
        draft.add(0, 63);
        draft.add(1, 79);
        new ChartDrawing(draft, null, 0).write(view);
        var other = ChartDrawing.read(view, sheet).draft();
        assertTrue(other.origin);
        assertEquals(2, other.calls.size());
        assertEquals(63, other.start().dep);
        assertEquals("Ⅰ", other.end().track);
        other.add(2, 94);
        assertEquals(2, draft.calls.size());
        new ChartDrawing(null, null, 0).write(view);
        assertNull(ChartDrawing.read(view, sheet));
        assertTrue(sheet.trains.isEmpty());
    }

    @Test
    void continuingResolvesCurrentServiceWithoutOverwritingActualReports() {
        var sheet = plan();
        var original = service("first");
        var draft = PlanFile.copy(original);
        draft.calls.removeLast();
        draft.add(0, 105);
        draft.add(2, 130);
        var view = new CompoundTag();
        new ChartDrawing(draft, original, 1).write(view);
        var latest = service("first");
        latest.start().actualArrival = true;
        sheet.trains.add(service("another"));
        sheet.trains.add(latest);
        var restored = ChartDrawing.read(view, sheet);
        assertSame(latest, restored.editing());
        assertTrue(restored.draft().start().actualArrival);
        assertEquals(105, restored.draft().start().dep);
        assertEquals(2, restored.draft().end().row);
        assertEquals(100, latest.start().dep);
        assertEquals(1, latest.end().row);
        latest.start().key = "replacement";
        assertNull(ChartDrawing.read(view, sheet));
        sheet.trains.remove(latest);
        assertNull(ChartDrawing.read(view, sheet));
    }

    @Test
    void reportSelectionSurvivesResortingButNeverSwitchesToANamesake() {
        var a = service("A");
        var b = service("B");
        assertEquals(1, PlanWindows.reportRow(List.of(b, a), 1, "A", "A-B"));
        assertEquals(0, PlanWindows.reportRow(List.of(a, b), 1, "A", "A-B"));
        assertEquals(-1, PlanWindows.reportRow(List.of(a, b), 0, "A", "A-B"));
        assertEquals(-1, PlanWindows.reportRow(List.of(b), 1, "A", "A-B"));
        a.calls.removeFirst();
        assertEquals(0, ChartDrawing.index(a, "A-B", 1));
        assertEquals(-1, ChartDrawing.index(a, "A-A", 0));
    }

    @Test
    void rejectInvalidOrReversedPointsWithoutTouchingTheSheet() {
        var view = new CompoundTag();
        var sheet = plan();
        view.putString("ink.number", "K321");
        for (var points : List.of(new int[]{1}, new int[]{3, 10, 12}, new int[]{0, 10, 5},
                new int[]{0, 10, 12, 1, 11, 13})) {
            view.putIntArray("ink.points", points);
            assertNull(ChartDrawing.read(view, sheet));
        }
        assertTrue(sheet.trains.isEmpty());
    }
}
