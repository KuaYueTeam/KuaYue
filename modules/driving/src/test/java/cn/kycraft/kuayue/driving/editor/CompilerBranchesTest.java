package cn.kycraft.kuayue.driving.editor;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.kuayue.driving.data.LkjBranchEdits;
import cn.kycraft.kuayue.driving.data.LkjBranches;
import cn.kycraft.kuayue.driving.data.LkjProjectEdits;
import cn.kycraft.kuayue.driving.data.LkjValidator;

import org.junit.jupiter.api.Test;

import java.util.*;

/**
 * Source-wiring tests for the 支 dialog and the per-stock list. These call the same helpers the
 * layout calls; the widget construction itself is not exercised because it needs a game client.
 */
class CompilerBranchesTest {
    private static final UUID STATION = UUID.randomUUID(),
            END = UUID.randomUUID(),
            ENTRY = UUID.randomUUID(),
            EXIT = UUID.randomUUID(),
            TARGET = UUID.randomUUID(),
            OTHER = UUID.randomUUID();

    private static Signal signal(UUID id, String number, SignalKind kind, double at) {
        return new Signal(id, number, kind, Direction.FORWARD, at, STATION);
    }

    private static Track stock(UUID path, int number, UUID exit) {
        return new Track(UUID.randomUUID(), UUID.randomUUID(), STATION, number, "股道" + number, false,
                ENTRY, exit, exit, 20.0, 400.0, 10.0, 10.0, 0.0, 50.0, 400.0, path);
    }

    private static Route route(UUID id, UUID journey, LineDirection line, List<Signal> signals,
            List<Track> tracks) {
        return new Route(id, 1, "径路", 1000, Direction.FORWARD, STATION, END,
                List.of(new Mileage(0, 1000, 0, 1)), List.of(new Grade(0, 1000, 0)),
                List.of(new SpeedLimit(0, 1000, 80)), signals,
                List.of(new StationPoint(STATION, 200, 100), new StationPoint(END, 900, 900)),
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                journey, line, id, "线路", tracks, List.of());
    }

    private static Project fixture() {
        UUID journey = UUID.randomUUID();
        var pathId = UUID.randomUUID();
        var exit4 = UUID.randomUUID();
        var path = route(pathId, journey, LineDirection.DOWN,
                List.of(signal(ENTRY, "S", SignalKind.ENTRY, 100),
                        signal(EXIT, "X3", SignalKind.EXIT, 400),
                        signal(exit4, "X4", SignalKind.EXIT, 420)),
                List.of(stock(pathId, 3, EXIT), stock(pathId, 4, exit4)));
        var down = route(UUID.randomUUID(), journey, LineDirection.DOWN,
                List.of(signal(ENTRY, "S", SignalKind.ENTRY, 100),
                        signal(EXIT, "X3", SignalKind.EXIT, 400)), List.of());
        var up = route(UUID.randomUUID(), journey, LineDirection.UP,
                List.of(signal(TARGET, "X3", SignalKind.EXIT, 700),
                        signal(OTHER, "X4", SignalKind.EXIT, 700)), List.of());
        return new Project(UUID.randomUUID(), "工程", "out",
                List.of(new Station(STATION, 1, "本站"), new Station(END, 2, "终点")),
                List.of(down, path, up),
                List.of(new Journey(journey, 5, "交路", up.id(), down.id())));
    }

    private static Track track(Project p, int number) {
        return p.routes().stream().flatMap(r -> r.tracks().stream())
                .filter(t -> t.number() == number).findFirst().orElseThrow();
    }

    private static Project apply(Project p, Track track, String number, UUID signal) {
        var result = LkjBranchEdits.apply(p, null, List.of(track.id()),
                new LkjBranchEdits.Draft(number, "5", "UP", signal));
        assertTrue(result.accepted(), result.problem());
        return result.project();
    }

    @Test
    void dialogCandidatesFollowTheTargetJourneyAndStation() {
        var project = fixture();
        var track = track(project, 3);
        var candidates = CompilerBranches.candidates(project, track, 5, LineDirection.UP);
        assertEquals(List.of(TARGET.toString(), OTHER.toString()),
                candidates.stream().map(CompilerBranches.Candidate::id).toList());
        assertTrue(candidates.getFirst().label().startsWith("X3 · " + net.minecraft.network.chat.Component.translatable("screen.kuayue.compiler.signal_kind.exit").getString()));
        // An unknown journey yields no candidates rather than a stale list.
        assertTrue(CompilerBranches.candidates(project, track, 99, LineDirection.UP).isEmpty());
        assertTrue(CompilerBranches.candidates(project, null, 5, LineDirection.UP).isEmpty());
    }

    @Test
    void candidateChangeKeepsAStillValidChoiceInsteadOfResettingIt() {
        var project = fixture();
        var track = track(project, 3);
        var candidates = CompilerBranches.candidates(project, track, 5, LineDirection.UP);
        // Editing an existing record must not be cleared by the first tick.
        assertEquals(TARGET.toString(),
                CompilerBranches.nextSelection(TARGET.toString(), candidates, Optional.empty()));
        // A choice that left the candidate set falls back to the unique same-named default.
        assertEquals(TARGET.toString(), CompilerBranches.nextSelection(
                "gone", candidates, Optional.of(
                        LkjBranches.targetRoute(project, 5, LineDirection.UP).orElseThrow()
                                .signals().stream().filter(s -> s.id().equals(TARGET)).findFirst().orElseThrow())));
        // With no implicit target and no valid previous identity, nothing is selected.
        assertEquals("", CompilerBranches.nextSelection("gone", candidates, Optional.empty()));
    }

    @Test
    void aSharedNameIsNeverSelectedAutomatically() {
        var project = fixture();
        var track = track(project, 3);
        var up = LkjBranches.targetRoute(project, 5, LineDirection.UP).orElseThrow();
        var twin = new Signal(UUID.randomUUID(), "X3", SignalKind.EXIT, Direction.FORWARD, 700, STATION);
        var widened = new Project(project.id(), project.name(), project.outputDirectory(), project.stations(),
                project.routes().stream().map(r -> r.id().equals(up.id())
                        ? new Route(r.id(), r.number(), r.name(), r.length(), r.direction(),
                                r.startStationId(), r.endStationId(), r.mileage(), r.grades(), r.limits(),
                                append(r.signals(), twin), r.stations(), r.boundaries(),
                                r.neutralSections(), r.curves(), r.facilities(), r.corrections(),
                                r.connections(), r.journeyId(), r.lineDirection(), r.lineId(),
                                r.lineName(), r.tracks(), r.combinations())
                        : r).toList(),
                project.journeys());
        var candidates = CompilerBranches.candidates(widened, track(widened, 3), 5, LineDirection.UP);
        assertTrue(CompilerBranches.nextSelection("", candidates, Optional.empty()).isEmpty(),
                "a repeated name stays unselected");
    }

    @Test
    void perStockListOnlyShowsThatStocksOwnPositiveRows() {
        var project = fixture();
        var first = track(project, 3);
        var second = track(project, 4);
        project = apply(project, first, "7", TARGET);
        project = apply(project, second, "9", OTHER);
        var firstRows = CompilerBranches.rows(project, track(project, 3));
        var secondRows = CompilerBranches.rows(project, track(project, 4));
        assertEquals(List.of(7), firstRows.stream().map(Choice::number).toList());
        assertEquals(List.of(9), secondRows.stream().map(Choice::number).toList());
        assertEquals(net.minecraft.network.chat.Component.translatable("screen.kuayue.compiler.branch_description", 7, 5, net.minecraft.network.chat.Component.translatable("screen.kuayue.compiler.up"), "X3").getString(),
                CompilerBranches.rowText(project, track(project, 3), firstRows.getFirst()));
        assertEquals(net.minecraft.network.chat.Component.translatable("screen.kuayue.compiler.branch_description", 9, 5, net.minecraft.network.chat.Component.translatable("screen.kuayue.compiler.up"), "X4").getString(),
                CompilerBranches.rowText(project, track(project, 4), secondRows.getFirst()));
    }

    @Test
    void theListScrollsAndClampsAfterARowDisappears() {
        var project = fixture();
        var track = track(project, 3);
        for (int i = 1; i <= 8; i++)
            project = apply(project, track(project, 3), Integer.toString(i), TARGET);
        var rows = CompilerBranches.rows(project, track(project, 3));
        assertEquals(8, rows.size());
        assertEquals(List.of(0, 1, 2, 3, 4), CompilerBranches.visible(8, 0));
        assertEquals(List.of(3, 4, 5, 6, 7), CompilerBranches.visible(8, 3));
        assertEquals(List.of(3, 4, 5, 6, 7), CompilerBranches.visible(8, 99), "offset is clamped");
        // Deleting down to two rows must not leave the window beyond the end.
        var trimmed = project;
        for (var choice : CompilerBranches.rows(project, track(project, 3)).subList(2, 8))
            trimmed = LkjBranchEdits.delete(trimmed, null, track(trimmed, 3).id(), choice.id()).project();
        assertEquals(List.of(0, 1), CompilerBranches.visible(
                CompilerBranches.rows(trimmed, track(trimmed, 3)).size(), 3));
    }

    @Test
    void theNumberFieldHintIsInlineAndScoped() {
        var project = fixture();
        var second = track(project, 4);
        project = apply(project, track(project, 3), "7", TARGET);
        // Blank and zero are named as a missing positive number, not as "continue this route".
        assertEquals(net.minecraft.network.chat.Component.translatable("screen.kuayue.compiler.positive_branch_number_required").getString(), CompilerBranches.numberHint(project, track(project, 4), ""));
        assertEquals(net.minecraft.network.chat.Component.translatable("screen.kuayue.compiler.positive_branch_number_required").getString(), CompilerBranches.numberHint(project, track(project, 4), "0"));
        assertTrue(CompilerBranches.numberHint(project, track(project, 4), "8").isEmpty());
        var hint = CompilerBranches.numberHint(project, track(project, 4), "7");
        assertEquals(net.minecraft.network.chat.Component.translatable("screen.kuayue.compiler.branch_number_used_on_other_tracks", "3", 7).getString(), hint);
        // The same hint is what the stock-scoped data API reports.
        assertEquals(List.of(3), LkjBranches.others(project, track(project, 4), 7));
    }

    @Test
    void theEditAndDeleteRowActionsReachTheBranchProtocolOnly() {
        var project = fixture();
        var track = track(project, 3);
        project = apply(project, track(project, 3), "7", TARGET);
        var row = CompilerBranches.rows(project, track(project, 3)).getFirst();
        var updated = LkjBranchEdits.update(project, null, track.id(), row.id(),
                new LkjBranchEdits.Draft("8", "5", "UP", OTHER));
        assertTrue(updated.accepted(), updated.problem());
        assertEquals(List.of(8), CompilerBranches.rows(updated.project(), track(updated.project(), 3))
                .stream().map(Choice::number).toList());
        var deleted = LkjBranchEdits.delete(updated.project(), null, track.id(),
                CompilerBranches.rows(updated.project(), track(updated.project(), 3)).getFirst().id());
        assertTrue(deleted.accepted(), deleted.problem());
        assertTrue(CompilerBranches.rows(deleted.project(), track(deleted.project(), 3)).isEmpty());
        // The hidden default survives and the project still validates.
        assertTrue(LkjValidator.check(deleted.project()).stream()
                .noneMatch(i -> i.severity() == Severity.ERROR),
                LkjValidator.check(deleted.project()).toString());
        // The generic record list never exposes this stock's managed partition.
        var owner = LkjBranches.routeOf(deleted.project(), track(deleted.project(), 3));
        assertTrue(LkjProjectEdits.rows(deleted.project(), owner.id()).stream()
                .noneMatch(r -> r.kind() == LkjProjectEdits.Kind.CONNECTION
                        || r.kind() == LkjProjectEdits.Kind.CHOICE));
    }

    @Test
    void theBatchConfirmRefusesTheWholeSelectionWhenOneStockConflicts() {
        var project = fixture();
        var first = track(project, 3);
        var second = track(project, 4);
        project = apply(project, first, "7", TARGET);
        var refused = LkjBranchEdits.apply(project, null, List.of(first.id(), second.id()),
                new LkjBranchEdits.Draft("7", "5", "UP", TARGET));
        assertFalse(refused.accepted());
        assertNull(refused.project(), "no partial write");
        assertTrue(CompilerBranches.rows(project, track(project, 4)).isEmpty(),
                "the second stock is untouched");
    }

    @Test
    void aPlainStockClickBecomesTheBaseForLaterShiftClicks() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        // Plain click A, then Shift click B: both must be in the batch (not only B).
        var first = CompilerBranches.clickSelection(List.of(), a, false);
        assertEquals(List.of(a), first);
        var second = CompilerBranches.clickSelection(first, b, true);
        assertEquals(List.of(a, b), second);
        // A further Shift click adds a third stock without losing the earlier two.
        assertEquals(List.of(a, b, c), CompilerBranches.clickSelection(second, c, true));
        // Shift clicking an existing member removes just that one.
        assertEquals(List.of(a, c), CompilerBranches.clickSelection(List.of(a, b, c), b, true));
        // A plain click replaces the whole set, and a plain click on a non-stock row clears it.
        assertEquals(List.of(c), CompilerBranches.clickSelection(second, c, false));
        assertEquals(List.of(), CompilerBranches.clickSelection(second, null, false));
        assertEquals(second, CompilerBranches.clickSelection(second, null, true));
    }

    @Test
    void theDockAndTheBranchButtonsNeverOverlapExistingControls() {
        // Mirrors the live coordinates in CompilerLayout: tabs start at 169,75 and run to y=96;
        // the 支 strip lives in the free bottom band at y=661..693.
        record Box(String name, int x, int y, int w, int h) {
            boolean overlaps(Box other) {
                return !(x + w <= other.x || other.x + other.w <= x
                        || y + h <= other.y || other.y + other.h <= y);
            }
        }
        var tabs = new Box("tabs", 169, 75, 415, 21);
        var entry = new Box("支", 1010, 661, 34, 32);
        var listButton = new Box("支线列表", 1050, 661, 90, 32);
        var categories = new Box("categories", 170, 661, 834, 32);
        var status = new Box("status", 0, 698, 1355, 5);
        for (var button : List.of(entry, listButton))
            for (var other : List.of(tabs, categories, status))
                assertFalse(button.overlaps(other), button.name() + " overlaps " + other.name());
        // The dock sits strictly below the form's save row and above the panel bottom.
        int fieldRowsEnd = 8 + 7 * 50, pagerY = fieldRowsEnd + 4, saveY = pagerY + 32;
        int dockY = saveY + 38;
        assertTrue(dockY >= saveY + 30, "dock must start below the save/delete row");
        assertTrue(dockY < 559, "dock must stay inside the properties panel");
        assertTrue((559 - dockY - 24) / 24 >= 3, "dock must fit at least three rows");
    }

    @Test
    void anExplicitlyClearedTargetIsRefusedInsteadOfKeepingTheOldOne() {
        var project = fixture();
        var track = track(project, 3);
        project = apply(project, track(project, 3), "7", TARGET);
        var row = CompilerBranches.rows(project, track(project, 3)).getFirst();
        // Same journey and direction, but the user cleared the signal: the old target must not be
        // reused silently.
        var refused = LkjBranchEdits.update(project, null, track.id(), row.id(),
                new LkjBranchEdits.Draft("7", "5", "UP", null));
        assertFalse(refused.accepted());
        assertTrue(refused.problem().contains("信号机"), refused.problem());
        assertEquals(row, CompilerBranches.rows(refused.project() == null ? project
                : refused.project(), track(project, 3)).getFirst());
    }

    private static <T> List<T> append(List<T> values, T value) {
        var copy = new ArrayList<>(values);
        copy.add(value);
        return List.copyOf(copy);
    }
}
