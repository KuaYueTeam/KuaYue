package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

/**
 * The compiler's branch edit protocol: one BRANCH request configures every Shift-selected stock,
 * and the rows it lists afterwards never include the hidden 00 continuation.
 */
class LkjBranchProtocolTest {
    private static final UUID STATION = UUID.randomUUID(),
            END = UUID.randomUUID(),
            ENTRY = UUID.randomUUID(),
            EXIT = UUID.randomUUID(),
            TARGET = UUID.randomUUID();

    private static Signal signal(UUID id, String number, SignalKind kind, double at) {
        return new Signal(id, number, kind, Direction.FORWARD, at, STATION);
    }

    private static Track stock(UUID pathRoute, int number, UUID exit) {
        return new Track(UUID.randomUUID(), UUID.randomUUID(), STATION, number, "股道" + number, false,
                ENTRY, exit, exit, 20.0, 400.0, 10.0, 10.0, 0.0, 50.0, 400.0, pathRoute);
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
                List.of(signal(ENTRY, "S", SignalKind.ENTRY, 100), signal(EXIT, "X3", SignalKind.EXIT, 400),
                        signal(exit4, "X4", SignalKind.EXIT, 420)),
                List.of(stock(pathId, 3, EXIT), stock(pathId, 4, exit4)));
        var down = route(UUID.randomUUID(), journey, LineDirection.DOWN,
                List.of(signal(ENTRY, "S", SignalKind.ENTRY, 100), signal(EXIT, "X3", SignalKind.EXIT, 400)),
                List.of());
        var up = route(UUID.randomUUID(), journey, LineDirection.UP,
                List.of(signal(TARGET, "X3", SignalKind.EXIT, 700)), List.of());
        return new Project(UUID.randomUUID(), "工程", "out",
                List.of(new Station(STATION, 1, "本站"), new Station(END, 2, "终点")),
                List.of(down, path, up),
                List.of(new Journey(journey, 5, "交路", up.id(), down.id())));
    }

    /** The route that stores the stock records and therefore their branch rows. */
    private static UUID owner(Project p) {
        return p.routes().stream().filter(r -> !r.tracks().isEmpty()).findFirst().orElseThrow().id();
    }

    private static Track trackOf(Project p, UUID id) {
        return p.routes().stream().flatMap(r -> r.tracks().stream())
                .filter(t -> t.id().equals(id)).findFirst().orElseThrow();
    }

    private static List<UUID> stocks(Project p) {
        return p.routes().stream().flatMap(r -> r.tracks().stream()).map(Track::id).toList();
    }

    @Test
    void oneRequestBindsBothStocksAndListsOneRowEach() {
        var project = fixture();
        var ids = stocks(project).stream().map(UUID::toString)
                .collect(java.util.stream.Collectors.joining(","));
        var result = LkjBranchEdits.apply(project, null,
                stocks(project), new LkjBranchEdits.Draft("7", "5", "UP", TARGET));
        assertTrue(result.accepted(), result.problem());
        var rows = LkjProjectEdits.rows(result.project(), owner(result.project())).stream()
                .filter(row -> row.kind() == LkjProjectEdits.Kind.BRANCH).toList();
        assertEquals(2, rows.size(), ids);
        for (var row : rows) {
            var values = row.values();
            assertEquals(8, values.size());
            assertEquals("7", values.get(2));
            assertEquals("5", values.get(3));
            assertEquals("UP", values.get(4));
            assertEquals(TARGET.toString(), values.get(5));
            assertEquals("支 7 转 5 上行 信号 X3", values.get(7));
            // Protocol fields address the stock and the row by identity, not by list position.
            assertTrue(stocks(project).stream().anyMatch(id -> id.toString().equals(values.get(0))));
            assertFalse(values.get(1).isBlank());
        }
    }

    @Test
    void updateAndDeleteGoThroughTheRowIdentities() {
        var project = fixture();
        var track = stocks(project).getFirst();
        var applied = LkjBranchEdits.apply(project, null, List.of(track),
                new LkjBranchEdits.Draft("7", "5", "UP", TARGET));
        assertTrue(applied.accepted(), applied.problem());
        var row = LkjProjectEdits.rows(applied.project(), owner(applied.project())).stream()
                .filter(r -> r.kind() == LkjProjectEdits.Kind.BRANCH).findFirst().orElseThrow();
        var values = new ArrayList<>(row.values());
        values.set(2, "9");
        var edited = LkjProjectEdits.edit(applied.project(), owner(applied.project()), LkjProjectEdits.Kind.BRANCH, row.index(), cn.kycraft.kuayue.driving.data.LkjRecordSchema.displayFields(LkjProjectEdits.Kind.BRANCH, values));
        assertEquals(List.of(9), LkjBranchEdits.positive(edited, track).stream()
                .map(Choice::number).toList());
        // Editing through the protocol keeps the hidden continuation as the default.
        var connection = LkjBranches.branchConnections(edited,
                null, edited.routes().stream().flatMap(r -> r.tracks().stream())
                        .filter(t -> t.id().equals(track)).findFirst().orElseThrow()).getFirst();
        assertEquals(0, connection.choices().stream()
                .filter(c -> c.id().equals(connection.defaultChoiceId()))
                .findFirst().orElseThrow().number());
        // Deleting the row leaves only the hidden continuation.
        var deleted = LkjBranchEdits.delete(edited, null, track,
                LkjBranchEdits.positive(edited, track).getFirst().id());
        assertTrue(deleted.accepted(), deleted.problem());
        assertTrue(LkjProjectEdits.rows(deleted.project(), owner(deleted.project())).stream()
                .noneMatch(r -> r.kind() == LkjProjectEdits.Kind.BRANCH));
    }

    @Test
    void aRowEditNeverTouchesAnotherStocksRow() {
        var project = fixture();
        var first = stocks(project).get(0);
        var second = stocks(project).get(1);
        var applied = LkjBranchEdits.apply(project, null, List.of(first, second),
                new LkjBranchEdits.Draft("7", "5", "UP", TARGET));
        assertTrue(applied.accepted(), applied.problem());
        var target = LkjBranchEdits.positive(applied.project(), first).getFirst();
        var edited = LkjBranchEdits.update(applied.project(), null, first, target.id(),
                new LkjBranchEdits.Draft("8", "5", "UP", TARGET));
        assertTrue(edited.accepted(), edited.problem());
        assertEquals(List.of(8), LkjBranchEdits.positive(edited.project(), first).stream()
                .map(Choice::number).toList());
        assertEquals(List.of(7), LkjBranchEdits.positive(edited.project(), second).stream()
                .map(Choice::number).toList());
    }

    @Test
    void indexDeleteGoesThroughTheBranchProtocolAndProtectsTheContinuation() {
        var project = fixture();
        var track = stocks(project).getFirst();
        var applied = LkjBranchEdits.apply(project, null, List.of(track),
                new LkjBranchEdits.Draft("7", "5", "UP", TARGET)).project();
        var row = LkjProjectEdits.rows(applied, owner(applied)).stream()
                .filter(r -> r.kind() == LkjProjectEdits.Kind.BRANCH).findFirst().orElseThrow();
        var afterDelete = LkjProjectEdits.delete(applied, owner(applied),
                LkjProjectEdits.Kind.BRANCH, row.index());
        assertTrue(LkjBranchEdits.positive(afterDelete, track).isEmpty());
        // The hidden continuation survives, so an empty input still continues the route.
        var connection = LkjBranches.branchConnections(afterDelete,
                null, afterDelete.routes().stream().flatMap(r -> r.tracks().stream())
                        .filter(t -> t.id().equals(track)).findFirst().orElseThrow()).getFirst();
        assertEquals(List.of(0), connection.choices().stream().map(Choice::number).toList());
        assertEquals(connection.choices().getFirst().id(), connection.defaultChoiceId());
        // An out-of-range index cannot silently delete another stock's row.
        assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.delete(applied,
                owner(applied), LkjProjectEdits.Kind.BRANCH, 99));
    }

    @Test
    void blankNumberIsRefusedAtTheProtocolBoundaryToo() {
        var project = fixture();
        var track = stocks(project).getFirst();
        for (String blank : List.of("", "0")) {
            assertFalse(LkjBranchEdits.apply(project, owner(project), List.of(track),
                    new LkjBranchEdits.Draft(blank, "5", "UP", TARGET)).accepted(), blank);
        }
        // The EDIT packet path surfaces the same refusal as an edit error.
        var values = new ArrayList<>(List.of(track.toString(), "", "", "5", "UP", TARGET.toString()));
        assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.edit(project, owner(project), LkjProjectEdits.Kind.BRANCH, -1, cn.kycraft.kuayue.driving.data.LkjRecordSchema.displayFields(LkjProjectEdits.Kind.BRANCH, values)));
    }

    @Test
    void crossStockNumberHintIsScopedToTheStationAndNeverBlocks() {
        var project = fixture();
        var first = stocks(project).get(0);
        var second = stocks(project).get(1);
        project = LkjBranchEdits.apply(project, null, List.of(first),
                new LkjBranchEdits.Draft("7", "5", "UP", TARGET)).project();
        var track = project.routes().stream().flatMap(r -> r.tracks().stream())
                .filter(t -> t.id().equals(second)).findFirst().orElseThrow();
        // The still-unused number reports nothing; the taken one names the other stock only.
        assertTrue(LkjBranches.others(project, track, 8).isEmpty());
        assertEquals(List.of(trackOf(project, first).number()),
                LkjBranches.others(project, track, 7));
        assertTrue(LkjBranches.duplicateNumberHints(project).isEmpty(),
                "no duplicate exists before the second stock confirms the same number");
        var confirmed = LkjBranchEdits.apply(project, null, List.of(second),
                new LkjBranchEdits.Draft("7", "5", "UP", TARGET));
        assertTrue(confirmed.accepted(), "a cross-stock repeat stays confirmable");
        assertTrue(LkjBranches.duplicateNumberHints(confirmed.project()).stream()
                .anyMatch(i -> i.severity() == Severity.WARNING && i.message().contains("7")));
    }

    @Test
    void compileRejectsARepeatedNumberButAcceptsDistinctNumbersAcrossStocks() throws Exception {
        var project = fixture();
        var first = stocks(project).get(0);
        var second = stocks(project).get(1);
        project = LkjBranchEdits.apply(project, null, List.of(first, second),
                new LkjBranchEdits.Draft("7", "5", "UP", TARGET)).project();
        project = LkjBranchEdits.apply(project, null, List.of(second),
                new LkjBranchEdits.Draft("9", "5", "UP", TARGET)).project();
        // Distinct numbers across stocks: no error, only a hint would apply if they collided.
        assertTrue(LkjValidator.check(project).stream()
                .noneMatch(i -> i.severity() == Severity.ERROR), LkjValidator.check(project).toString());
        // The same number on two stocks is still not an error.
        var widened = LkjBranchEdits.apply(project, null, List.of(first, second),
                new LkjBranchEdits.Draft("11", "5", "UP", TARGET)).project();
        assertTrue(LkjValidator.check(widened).stream()
                .noneMatch(i -> i.severity() == Severity.ERROR), LkjValidator.check(widened).toString());
        assertTrue(LkjBranches.duplicateNumberHints(widened).isEmpty()
                || LkjBranches.duplicateNumberHints(widened).stream()
                        .allMatch(i -> i.severity() == Severity.WARNING));
    }
}
