package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;
import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.*;

/**
 * Branch configuration: one BRANCH connection per source stock, several positive Choices under
 * it, and a hidden 00 continuation that must stay the default. A target uses only the existing
 * Choice fields (routeId/entryAt/direction/name).
 */
class LkjBranchesTest {
    private static final UUID STATION = UUID.randomUUID(),
            END_STATION = UUID.randomUUID(),
            OTHER_STATION = UUID.randomUUID(),
            ENTRY = UUID.randomUUID(),
            EXIT = UUID.randomUUID(),
            TARGET_EXIT = UUID.randomUUID(),
            TARGET_NEXT = UUID.randomUUID(),
            SHARED = UUID.randomUUID();

    private static Signal signal(
            UUID id, String number, SignalKind kind, double at, Direction direction, UUID station) {
        return new Signal(id, number, kind, direction, at, station);
    }

    private static Route route(
            UUID id,
            UUID journey,
            LineDirection line,
            double length,
            List<Signal> signals,
            List<Track> tracks) {
        // A journey entry must run from the start station towards the end station.
        return new Route(
                id, 1, "径路", length, Direction.FORWARD, STATION, END_STATION,
                List.of(new Mileage(0, length, 0, 1)),
                List.of(new Grade(0, length, 0)),
                List.of(new SpeedLimit(0, length, 80)),
                signals,
                List.of(new StationPoint(STATION, 200, 100),
                        new StationPoint(END_STATION, length - 100, length - 100)),
                List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(),
                journey, line, id, "线路", tracks, List.of());
    }

    private static Route withTracks(Route r, List<Track> tracks) {
        return new Route(
                r.id(), r.number(), r.name(), r.length(), r.direction(), r.startStationId(),
                r.endStationId(), r.mileage(), r.grades(), r.limits(), r.signals(), r.stations(),
                r.boundaries(), r.neutralSections(), r.curves(), r.facilities(), r.corrections(),
                r.connections(), r.journeyId(), r.lineDirection(), r.lineId(), r.lineName(), tracks,
                r.combinations());
    }

    private static Route withSignals(Route r, List<Signal> signals) {
        return new Route(
                r.id(), r.number(), r.name(), r.length(), r.direction(), r.startStationId(),
                r.endStationId(), r.mileage(), r.grades(), r.limits(), signals, r.stations(),
                r.boundaries(), r.neutralSections(), r.curves(), r.facilities(), r.corrections(),
                r.connections(), r.journeyId(), r.lineDirection(), r.lineId(), r.lineName(), r.tracks(),
                r.combinations());
    }

    private static Project withRoutes(Project p, List<Route> routes) {
        return new Project(p.id(), p.name(), p.outputDirectory(), p.stations(), routes, p.journeys());
    }

    /**
     * Each stock owns its own exit signal, which is what makes its branch connection unique.
     */
    private static Track stock(UUID pathRouteId, int number, UUID exitSignalId) {
        return new Track(
                UUID.randomUUID(), UUID.randomUUID(), STATION, number, Integer.toString(number),
                number == 1, ENTRY, exitSignalId, exitSignalId, 50.0, 400.0, 20.0, 20.0, 0.0,
                100.0, 400.0, pathRouteId);
    }

    /** One journey whose DOWN entry is the stock's own path, plus a target UP entry. */
    private static Project fixture() {
        UUID journey = UUID.randomUUID();
        var sourceId = UUID.randomUUID();
        var stockPathId = UUID.randomUUID();
        var upId = UUID.randomUUID();
        var stockPath = withTracks(
                route(stockPathId, journey, LineDirection.DOWN, 1000,
                        List.of(
                                signal(ENTRY, "S", SignalKind.ENTRY, 100, Direction.FORWARD, STATION),
                                signal(EXIT, "X3", SignalKind.EXIT, 900, Direction.FORWARD, STATION)),
                        List.of()),
                List.of(stock(stockPathId, 3, EXIT)));
        var source = route(sourceId, journey, LineDirection.DOWN, 1000,
                List.of(
                        signal(ENTRY, "S", SignalKind.ENTRY, 100, Direction.FORWARD, STATION),
                        signal(EXIT, "X3", SignalKind.EXIT, 400, Direction.FORWARD, STATION)),
                List.of());
        var up = route(upId, journey, LineDirection.UP, 1300,
                List.of(
                        signal(ENTRY, "N", SignalKind.ENTRY, 50, Direction.FORWARD, STATION),
                        signal(TARGET_EXIT, "X3", SignalKind.EXIT, 800, Direction.FORWARD, STATION),
                        signal(TARGET_NEXT, "S4", SignalKind.EXIT, 1000, Direction.FORWARD, STATION),
                        // Same coordinate as the target but another station: never the target.
                        signal(SHARED, "X3", SignalKind.EXIT, 800, Direction.FORWARD, OTHER_STATION)),
                List.of());
        return new Project(
                UUID.randomUUID(), "支线工程", "output",
                List.of(new Station(STATION, 1, "本站"), new Station(END_STATION, 2, "终点站"),
                        new Station(OTHER_STATION, 3, "邻站")),
                List.of(source, stockPath, up),
                List.of(new Journey(journey, 1, "测试交路", upId, sourceId)));
    }

    /** The route that stores the branch rows of this fixture's single stock. */
    private static UUID onlyRouteId(Project p) {
        return LkjBranches.routeOf(p, trackOf(p, stockTrack(p))).id();
    }

    /**
     * Add a second stock to the same path route, with its own EXIT signal on that route, so both
     * stocks can own independent branch connections.
     */
    private static Project withSecondStock(Project project) {
        var first = trackOf(project, stockTrack(project));
        var pathId = stockPathId(project, first.id());
        var exit = UUID.randomUUID();
        var path = project.routes().stream().filter(r -> r.id().equals(pathId)).findFirst().orElseThrow();
        var widenedPath = withTracks(
                withSignals(path, append(path.signals(),
                        signal(exit, "X4", SignalKind.EXIT, 460, Direction.FORWARD, STATION))),
                append(path.tracks(), new Track(
                        UUID.randomUUID(), UUID.randomUUID(), STATION, 4, "4", false,
                        ENTRY, exit, exit, 50.0, 400.0, 20.0, 20.0, 0.0, 100.0, 400.0, pathId)));
        return withRoutes(project, project.routes().stream()
                .map(r -> r.id().equals(pathId) ? widenedPath : r).toList());
    }

    private static UUID secondStock(Project project) {
        return project.routes().stream().flatMap(r -> r.tracks().stream())
                .filter(t -> t.number() == 4).findFirst().orElseThrow().id();
    }

    private static UUID stockTrack(Project p) {
        return p.routes().stream().flatMap(r -> r.tracks().stream()).findFirst().orElseThrow().id();
    }

    private static Track trackOf(Project p, UUID trackId) {
        return p.routes().stream().flatMap(r -> r.tracks().stream())
                .filter(t -> t.id().equals(trackId)).findFirst().orElseThrow();
    }

    private static Connection only(Project p, UUID trackId) {
        var connections = LkjBranches.branchConnections(p, null, trackOf(p, trackId));
        assertEquals(1, connections.size(), "exactly one BRANCH connection per source stock");
        return connections.getFirst();
    }

    private static Project apply(
            Project p, List<UUID> tracks, String number, String journey, String direction, UUID signal) {
        var result = LkjBranchEdits.apply(p, null, tracks,
                new LkjBranchEdits.Draft(number, journey, direction, signal));
        assertTrue(result.accepted(), result.problem());
        return result.project();
    }

    @Test
    void editingAnExistingStockBranchToZeroExchangesTheDefaultWithoutDroppingAnOption() {
        var p = fixture();
        var stock = stockTrack(p);
        var linked = apply(p, List.of(stock), "4", "1", "UP", TARGET_EXIT);
        var choice = only(linked, stock).choices().getLast();
        var edited = LkjBranchEdits.update(linked, null, stock, choice.id(),
                new LkjBranchEdits.Draft("00", "1", "UP", TARGET_EXIT));
        assertTrue(edited.accepted(), edited.problem());
        var result = only(edited.project(), stock);
        assertEquals(choice.id(), result.defaultChoiceId());
        assertEquals(TARGET_EXIT, result.choices().getFirst().targetSignalId());
        assertEquals(4, result.choices().getLast().number());
        assertEquals(EXIT, result.choices().getLast().targetSignalId());
        assertTrue(LkjValidator.check(edited.project()).stream().noneMatch(i -> i.severity() == Severity.ERROR),
                () -> LkjValidator.check(edited.project()).toString());
    }

    @Test
    void aBlankOrZeroNumberIsRefusedAndTheUserNeverCreatesTheContinuation() {
        var project = fixture();
        var trackId = stockTrack(project);
        for (String blank : List.of("", "0", "00")) {
            var refused = LkjBranchEdits.apply(project, null, List.of(trackId),
                    new LkjBranchEdits.Draft(blank, "1", "UP", TARGET_EXIT));
            assertFalse(refused.accepted(), blank);
            assertTrue(refused.problem().contains("支线号"), refused.problem());
            assertTrue(LkjBranches.branchConnections(project, null, trackOf(project, trackId)).isEmpty(),
                    "no record is created for a blank number");
        }
        // The first positive branch creates the hidden 00 default internally.
        var next = apply(project, List.of(trackId), "7", "1", "UP", TARGET_EXIT);
        var connection = only(next, trackId);
        assertEquals(ChoiceKind.BRANCH, connection.kind());
        var track = trackOf(next, trackId);
        assertEquals(EXIT, connection.switchSignalId(), "B is the stock's own exit signal");
        var owner = LkjBranches.ownerRoute(next, track);
        var b = owner.signals().stream().filter(s -> s.id().equals(EXIT)).findFirst().orElseThrow();
        // A is the nearest same-direction signal before B, not any dialog target.
        assertEquals(ENTRY, connection.previousSignalId());
        assertTrue(connection.previousSignalId() != TARGET_EXIT);
        var continuation =
                connection.choices().stream().filter(c -> c.number() == 0).findFirst().orElseThrow();
        assertEquals(continuation.id(), connection.defaultChoiceId());
        assertEquals(owner.id(), continuation.routeId());
        assertEquals(owner.direction(), continuation.direction());
        assertEquals(b.at(), continuation.entryAt(), 1e-9);
        assertEquals(List.of(7), LkjBranchEdits.positive(next, trackId).stream()
                .map(Choice::number).toList(), "only the positive record is listed");
        // The dedicated BRANCH row is listed; the hidden 00 never becomes a generic CHOICE row.
        assertTrue(LkjProjectEdits.rows(next, onlyRouteId(next)).stream()
                .anyMatch(r -> r.kind() == LkjProjectEdits.Kind.BRANCH));
        assertTrue(LkjProjectEdits.rows(next, onlyRouteId(next)).stream()
                .noneMatch(r -> r.kind() == LkjProjectEdits.Kind.CONNECTION
                        || r.kind() == LkjProjectEdits.Kind.CHOICE));
        // The connection hangs on the stock's own path route, not on every path.
        assertEquals(stockPathId(next, trackId), LkjBranches.routeOf(next, track).id());
        assertTrue(next.routes().stream()
                .filter(r -> !r.id().equals(stockPathId(next, trackId)))
                .allMatch(r -> r.connections().isEmpty()));
    }

    private static UUID stockPathId(Project p, UUID trackId) {
        var track = trackOf(p, trackId);
        return track.pathRouteId() == null ? LkjBranches.routeOf(p, track).id() : track.pathRouteId();
    }

    @Test
    void severalPositiveBranchesStayUnderOneConnectionAndKeepTheContinuationDefault() {
        var project = fixture();
        var trackId = stockTrack(project);
        project = apply(project, List.of(trackId), "7", "1", "UP", TARGET_EXIT);
        project = apply(project, List.of(trackId), "9", "1", "UP", TARGET_NEXT);
        var connection = only(project, trackId);
        assertEquals(List.of(0, 7, 9),
                connection.choices().stream().map(Choice::number).sorted().toList());
        var continuation =
                connection.choices().stream().filter(c -> c.number() == 0).findFirst().orElseThrow();
        assertEquals(continuation.id(), connection.defaultChoiceId());
        assertEquals(List.of(7, 9),
                LkjBranchEdits.positive(project, trackId).stream().map(Choice::number).toList());
        var up = LkjBranches.targetRoute(project, 1, LineDirection.UP).orElseThrow();
        for (var choice : LkjBranchEdits.positive(project, trackId)) {
            assertEquals(up.id(), choice.routeId());
            assertEquals(up.direction(), choice.direction());
            assertTrue(up.signals().stream().anyMatch(
                    s -> s.number().equals(choice.name())
                            && Math.abs(s.at() - choice.entryAt()) < 1e-9));
        }
        assertEquals(2, LkjProjectEdits.rows(project, onlyRouteId(project)).stream()
                .filter(r -> r.kind() == LkjProjectEdits.Kind.BRANCH).count());
    }

    @Test
    void duplicateNumberInsideOneConnectionIsRefusedAndLeavesNoPartialState() {
        var project = fixture();
        var trackId = stockTrack(project);
        project = apply(project, List.of(trackId), "7", "1", "UP", TARGET_EXIT);
        var before = project;
        var refused = LkjBranchEdits.apply(project, null, List.of(trackId),
                new LkjBranchEdits.Draft("7", "1", "UP", TARGET_NEXT));
        assertFalse(refused.accepted());
        assertNull(refused.project(), "no partial project is returned");
        assertTrue(refused.problem().contains("支线号 7"), refused.problem());
        assertEquals(before, project, "the caller's project is untouched");
        assertEquals(List.of(0, 7), only(project, trackId).choices().stream()
                .map(Choice::number).sorted().toList());
        assertTrue(LkjValidator.check(project).stream().noneMatch(i -> i.severity() == Severity.ERROR),
                LkjValidator.check(project).toString());
    }

    @Test
    void aConflictOnTheSecondSelectedStockRefusesTheWholeBatch() {
        var project = fixture();
        var first = stockTrack(project);
        var widened = apply(withSecondStock(project), List.of(first), "7", "1", "UP", TARGET_EXIT);
        var second = secondStock(widened);
        var before = widened;
        var refused = LkjBranchEdits.apply(widened, null, List.of(first, second),
                new LkjBranchEdits.Draft("7", "1", "UP", TARGET_EXIT));
        assertFalse(refused.accepted());
        assertNull(refused.project(), "no partially edited project is produced");
        assertEquals(before, widened, "the second stock never receives a partial record");
        assertEquals(List.of(0, 7),
                only(widened, first).choices().stream().map(Choice::number).sorted().toList());
        assertTrue(LkjBranches.branchConnections(widened, null, trackOf(widened, second)).isEmpty());
    }

    @Test
    void shiftSelectionBindsTheSameTargetToEachStockWithAnIndependentList() {
        var widened = withSecondStock(fixture());
        var first = stockTrack(widened);
        var second = secondStock(widened);
        var batched = apply(widened, List.of(first, second), "7", "1", "UP", TARGET_EXIT);
        var target = LkjBranches.targetRoute(batched, 1, LineDirection.UP).orElseThrow();
        for (var id : List.of(first, second)) {
            var connection = only(batched, id);
            assertEquals(List.of(0, 7),
                    connection.choices().stream().map(Choice::number).sorted().toList());
            assertEquals(trackOf(batched, id).exitSignalId(), connection.switchSignalId(),
                    "each stock keeps its own B");
            var branch = connection.choices().stream().filter(c -> c.number() == 7)
                    .findFirst().orElseThrow();
            assertEquals(target.id(), branch.routeId());
        }
        // Two stocks on one path route produce two connections, one per B, and no stock has two.
        var owner = LkjBranches.routeOf(batched, trackOf(batched, first));
        assertEquals(2, owner.connections().size());
        assertEquals(2, owner.connections().stream().map(Connection::switchSignalId).distinct().count());
        // Editing one stock's row does not touch the other's list.
        var edited = LkjBranchEdits.update(batched, null, first,
                LkjBranchEdits.positive(batched, first).getFirst().id(),
                new LkjBranchEdits.Draft("8", "1", "UP", TARGET_NEXT));
        assertTrue(edited.accepted(), edited.problem());
        assertEquals(List.of(8), LkjBranchEdits.positive(edited.project(), first).stream()
                .map(Choice::number).toList());
        assertEquals(List.of(7), LkjBranchEdits.positive(edited.project(), second).stream()
                .map(Choice::number).toList());
        // The same number on two different stocks is a hint, never an error.
        assertTrue(LkjValidator.check(edited.project()).stream()
                .noneMatch(i -> i.severity() == Severity.ERROR),
                LkjValidator.check(edited.project()).toString());
    }

    @Test
    void negativeZeroAndUnresolvableTargetsNameTheConcreteField() {
        var project = fixture();
        var trackId = stockTrack(project);
        for (String invalid : List.of("-3", "abc")) {
            var refused = LkjBranchEdits.apply(project, null, List.of(trackId),
                    new LkjBranchEdits.Draft(invalid, "1", "UP", TARGET_EXIT));
            assertFalse(refused.accepted(), invalid);
        }
        // Zero and blank are refused as a missing branch number, not as "continue this route".
        for (String missing : List.of("", "0")) {
            var refused = LkjBranchEdits.apply(project, null, List.of(trackId),
                    new LkjBranchEdits.Draft(missing, "1", "UP", TARGET_EXIT));
            assertFalse(refused.accepted(), missing);
            assertTrue(refused.problem().contains("支线号"), refused.problem());
        }
        var noJourney = LkjBranchEdits.apply(project, null, List.of(trackId),
                new LkjBranchEdits.Draft("5", "99", "UP", TARGET_EXIT));
        assertTrue(noJourney.problem().contains("目标交路号"), noJourney.problem());
        var noDirection = LkjBranchEdits.apply(project, null, List.of(trackId),
                new LkjBranchEdits.Draft("5", "1", "SIDEWAYS", TARGET_EXIT));
        assertFalse(noDirection.accepted());
        var otherStation = LkjBranchEdits.apply(project, null, List.of(trackId),
                new LkjBranchEdits.Draft("5", "1", "UP", SHARED));
        assertTrue(otherStation.problem().contains("同一车站"), otherStation.problem());
        var notExit = LkjBranches.resolve(project, trackOf(project, trackId), 1, LineDirection.UP, ENTRY);
        assertFalse(notExit.valid());
        assertTrue(notExit.problem().contains("出站"), notExit.problem());
        assertTrue(LkjBranches.branchConnections(project, null, trackOf(project, trackId)).isEmpty());
    }

    @Test
    void twoSameNamedTargetsAreNeverChosenAutomatically() {
        var project = fixture();
        var trackId = stockTrack(project);
        var up = LkjBranches.targetRoute(project, 1, LineDirection.UP).orElseThrow();
        var twin = signal(UUID.randomUUID(), "X3", SignalKind.EXIT, 600, Direction.FORWARD, STATION);
        var widened = withRoutes(project, project.routes().stream()
                .map(r -> r.id().equals(up.id()) ? withSignals(r, append(r.signals(), twin)) : r).toList());
        assertEquals(2, LkjBranches.matching(widened, trackOf(widened, trackId), 1, LineDirection.UP, "X3").size());
        assertTrue(LkjBranches.implicitTarget(widened, trackOf(widened, trackId), 1, LineDirection.UP).isEmpty());
        var refused = LkjBranchEdits.apply(widened, null, List.of(trackId),
                new LkjBranchEdits.Draft("5", "1", "UP", null));
        assertFalse(refused.accepted());
        assertTrue(refused.problem().contains("信号机"), refused.problem());
        // Picking one explicitly still works.
        var chosen = LkjBranches.named(
                LkjBranches.matching(widened, trackOf(widened, trackId), 1, LineDirection.UP, "X3"), "X3");
        assertTrue(chosen.isEmpty(), "a shared name alone never resolves");
        var explicit = apply(widened, List.of(trackId), "5", "1", "UP", twin.id());
        var stored = LkjBranchEdits.positive(explicit, trackId).getFirst();
        assertEquals(twin.id(), LkjBranches.named(
                        LkjBranches.at(LkjBranches.targetRoute(explicit, 1, LineDirection.UP).orElseThrow(),
                                STATION, stored.entryAt()), stored.name())
                .orElseThrow().id());
    }

    private static <T> List<T> append(List<T> values, T value) {
        var copy = new ArrayList<>(values);
        copy.add(value);
        return List.copyOf(copy);
    }

    @Test
    void editingKeepsTheContinuationAndDeletingItIsRefused() {
        var project = fixture();
        var trackId = stockTrack(project);
        project = apply(project, List.of(trackId), "7", "1", "UP", TARGET_EXIT);
        var branch = LkjBranchEdits.positive(project, trackId).getFirst();
        var continuation = only(project, trackId).choices().stream()
                .filter(c -> c.number() == 0).findFirst().orElseThrow();
        var edited = LkjBranchEdits.update(project, null, trackId, branch.id(),
                new LkjBranchEdits.Draft("8", "1", "UP", TARGET_NEXT));
        assertTrue(edited.accepted(), edited.problem());
        var connection = only(edited.project(), trackId);
        assertEquals(continuation.id(), connection.defaultChoiceId());
        assertEquals(continuation,
                connection.choices().stream().filter(c -> c.number() == 0).findFirst().orElseThrow());
        assertEquals(List.of(8), LkjBranchEdits.positive(edited.project(), trackId).stream()
                .map(Choice::number).toList());
        assertFalse(LkjBranchEdits.update(project, null, trackId, continuation.id(),
                new LkjBranchEdits.Draft("9", "1", "UP", TARGET_EXIT)).accepted());
        assertFalse(LkjBranchEdits.delete(project, null, trackId, continuation.id()).accepted());
        var deleted = LkjBranchEdits.delete(project, null, trackId, branch.id());
        assertTrue(deleted.accepted(), deleted.problem());
        assertEquals(List.of(0), only(deleted.project(), trackId).choices().stream()
                .map(Choice::number).toList());
        assertTrue(LkjBranchEdits.positive(deleted.project(), trackId).isEmpty());
    }

    @Test
    void storedChoiceFieldsReadBackToTheExplicitTargetJourneyDirectionAndSignal() throws Exception {
        var project = fixture();
        var trackId = stockTrack(project);
        project = apply(project, List.of(trackId), "7", "1", "UP", TARGET_EXIT);
        var branch = LkjBranchEdits.positive(project, trackId).getFirst();
        var target = project.route(branch.routeId()).orElseThrow();
        assertEquals(1, project.journeyFor(target.id()).orElseThrow().number());
        assertEquals(LineDirection.UP, target.lineDirection());
        assertEquals(target.direction(), branch.direction());
        assertEquals(TARGET_EXIT, LkjBranches.named(
                        LkjBranches.at(target, STATION, branch.entryAt()), branch.name())
                .orElseThrow().id());
        assertEquals("支 7 转 1 上行 信号 X3", LkjBranches.describe(project, STATION, branch));
        assertEquals(project, LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(project)));
    }

    @Test
    void genericConnectionAndChoiceEntryCannotTouchAStockBranchOrItsHiddenDefault() {
        var project = fixture();
        var trackId = stockTrack(project);
        var branched = apply(project, List.of(trackId), "7", "1", "UP", TARGET_EXIT);
        var routeId = onlyRouteId(branched);
        var rows = LkjProjectEdits.rows(branched, routeId);
        // The managed branch is never exposed as a generic CONNECTION/CHOICE record.
        assertTrue(rows.stream().noneMatch(r -> r.kind() == LkjProjectEdits.Kind.CONNECTION));
        assertTrue(rows.stream().noneMatch(r -> r.kind() == LkjProjectEdits.Kind.CHOICE));
        var connection = only(branched, trackId);
        var continuation =
                connection.choices().stream().filter(c -> c.number() == 0).findFirst().orElseThrow();
        // Even with the raw identity, the generic editor cannot rewrite the partition.
        assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.edit(branched, routeId, LkjProjectEdits.Kind.CONNECTION, 0, java.util.Map.ofEntries(java.util.Map.entry("previousSignal", ENTRY.toString()), java.util.Map.entry("switchSignal", EXIT.toString()), java.util.Map.entry("kind", "BRANCH"), java.util.Map.entry("defaultNumber", "0"))));
        assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.edit(branched, routeId, LkjProjectEdits.Kind.CHOICE, 0, java.util.Map.ofEntries(java.util.Map.entry("connection", "1"), java.util.Map.entry("number", "9"), java.util.Map.entry("name", "X3"), java.util.Map.entry("route", TARGET_EXIT.toString()), java.util.Map.entry("entryAt", "800"), java.util.Map.entry("direction", "FORWARD"))));
        // Deleting by index cannot remove the partition or the hidden 00 default.
        assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.delete(branched, routeId,
                LkjProjectEdits.Kind.CONNECTION, 0));
        assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.delete(branched, routeId,
                LkjProjectEdits.Kind.CHOICE, connection.choices().indexOf(continuation)));
        // The branch protocol itself still protects the default.
        assertFalse(LkjBranchEdits.delete(branched, routeId, trackId, continuation.id()).accepted());
        assertFalse(LkjBranchEdits.update(branched, routeId, trackId, continuation.id(),
                new LkjBranchEdits.Draft("9", "1", "UP", TARGET_EXIT)).accepted());
    }

    @Test
    void aLegacySidingPartitionStillUsesTheGenericEditor() {
        var project = fixture();
        // A hand-written SIDING partition with no stock anchor keeps its historical behaviour.
        var sidingOwner = LkjBranches.routeOf(project, trackOf(project, stockTrack(project)));
        var main = new Choice(UUID.randomUUID(), 1, "正线", sidingOwner.id(), 900, Direction.FORWARD);
        var siding = new Connection(UUID.randomUUID(), ENTRY, EXIT, ChoiceKind.SIDING, main.id(),
                List.of(main, new Choice(UUID.randomUUID(), 3, "侧线", sidingOwner.id(), 900,
                        Direction.FORWARD)));
        var owner = LkjBranches.routeOf(project, trackOf(project, stockTrack(project)));
        var widened = withRoutes(project, project.routes().stream().map(r -> r.id().equals(owner.id())
                ? new Route(r.id(), r.number(), r.name(), r.length(), r.direction(), r.startStationId(),
                        r.endStationId(), r.mileage(), r.grades(), r.limits(), r.signals(), r.stations(),
                        r.boundaries(), r.neutralSections(), r.curves(), r.facilities(), r.corrections(),
                        append(r.connections(), siding), r.journeyId(), r.lineDirection(), r.lineId(),
                        r.lineName(), r.tracks(), r.combinations())
                : r).toList());
        var rows = LkjProjectEdits.rows(widened, owner.id());
        assertTrue(rows.stream().anyMatch(r -> r.kind() == LkjProjectEdits.Kind.CONNECTION),
                "a legacy siding partition stays visible and editable");
        assertTrue(LkjValidator.check(widened).stream()
                .noneMatch(i -> i.severity() == Severity.ERROR), LkjValidator.check(widened).toString());
    }

    @Test
    void convertingAStockExitToABranchThroughTheGenericEditorIsRefused() {
        var project = fixture();
        var trackId = stockTrack(project);
        var routeId = onlyRouteId(project);
        var route = LkjBranches.routeOf(project, trackOf(project, trackId));
        // Start from a generic partition at the same B, then try to flip it to BRANCH.
        var existing = new Connection(UUID.randomUUID(), ENTRY, EXIT, ChoiceKind.SIDING, null,
                List.of(new Choice(UUID.randomUUID(), 1, "正线", route.id(), 900, Direction.FORWARD)));
        var widened = withRoutes(project, project.routes().stream().map(r -> r.id().equals(routeId)
                ? new Route(r.id(), r.number(), r.name(), r.length(), r.direction(), r.startStationId(),
                        r.endStationId(), r.mileage(), r.grades(), r.limits(), r.signals(), r.stations(),
                        r.boundaries(), r.neutralSections(), r.curves(), r.facilities(), r.corrections(),
                        append(r.connections(), existing), r.journeyId(), r.lineDirection(), r.lineId(),
                        r.lineName(), r.tracks(), r.combinations())
                : r).toList());
        assertThrows(IllegalArgumentException.class, () -> LkjProjectEdits.edit(widened, routeId, LkjProjectEdits.Kind.CONNECTION, 0, java.util.Map.ofEntries(java.util.Map.entry("previousSignal", ENTRY.toString()), java.util.Map.entry("switchSignal", EXIT.toString()), java.util.Map.entry("kind", "BRANCH"), java.util.Map.entry("defaultNumber", "1"))));
    }

    @Test
    void creatingOrConvertingAStockBranchThroughTheGenericEditorIsRefused() {
        var project = fixture();
        var trackId = stockTrack(project);
        var routeId = onlyRouteId(project);
        // A brand-new generic CONNECTION (index -1) whose B is a stock's EXIT must be refused:
        // it would create an empty, hidden, uneditable managed partition.
        var create = List.of(ENTRY.toString(), EXIT.toString(), "BRANCH", "0");
        assertThrows(IllegalArgumentException.class,
                () -> LkjProjectEdits.edit(project, routeId, LkjProjectEdits.Kind.CONNECTION, -1, cn.kycraft.kuayue.driving.data.LkjRecordSchema.displayFields(LkjProjectEdits.Kind.CONNECTION, create)));
        assertTrue(LkjBranches.branchConnections(project, null, trackOf(project, trackId)).isEmpty());
        // A brand-new SIDING at the same B is still allowed: it is not the 支 protocol's shape.
        var siding = LkjProjectEdits.edit(project, routeId, LkjProjectEdits.Kind.CONNECTION, -1, java.util.Map.ofEntries(java.util.Map.entry("previousSignal", ENTRY.toString()), java.util.Map.entry("switchSignal", EXIT.toString()), java.util.Map.entry("kind", "SIDING"), java.util.Map.entry("defaultNumber", "0")));
        assertTrue(siding.routes().stream().flatMap(r -> r.connections().stream())
                .anyMatch(c -> c.kind() == ChoiceKind.SIDING));
        // A new BRANCH at a signal that no stock owns is also allowed.
        var free = LkjBranchEdits.apply(project, null, List.of(trackId), new LkjBranchEdits.Draft(
                "1", "1", "UP", TARGET_EXIT));
        assertTrue(free.accepted(), free.problem());
    }

    @Test
    void aSameNameSameCoordinateTargetIsRefusedAtConfirmTime() {
        var project = fixture();
        var trackId = stockTrack(project);
        var up = LkjBranches.targetRoute(project, 1, LineDirection.UP).orElseThrow();
        // Exact same station, coordinate AND number: the stored fields cannot tell them apart.
        var twin = signal(UUID.randomUUID(), "X3", SignalKind.EXIT, 800, Direction.FORWARD, STATION);
        var widened = withRoutes(project, project.routes().stream()
                .map(r -> r.id().equals(up.id()) ? withSignals(r, append(r.signals(), twin)) : r).toList());
        for (var chosen : List.of(TARGET_EXIT, twin.id())) {
            var outcome = LkjBranches.resolve(widened, trackOf(widened, trackId), 1, LineDirection.UP, chosen);
            assertFalse(outcome.valid(), "ambiguous identity must not resolve");
            assertTrue(outcome.problem().contains("同编号"), outcome.problem());
            var refused = LkjBranchEdits.apply(widened, null, List.of(trackId),
                    new LkjBranchEdits.Draft("7", "1", "UP", chosen));
            assertFalse(refused.accepted(), "confirm must refuse before saving");
        }
        assertTrue(LkjBranches.branchConnections(widened, null, trackOf(widened, trackId)).isEmpty());
    }

    @Test
    void aSameCoordinateDifferentNumberTargetStillRoundTripsThroughTheFiles() throws Exception {
        var project = fixture();
        var trackId = stockTrack(project);
        var up = LkjBranches.targetRoute(project, 1, LineDirection.UP).orElseThrow();
        // Same coordinate, different numbers: the stored number keeps the two distinguishable.
        var sibling = signal(UUID.randomUUID(), "X4", SignalKind.EXIT, 800, Direction.FORWARD, STATION);
        var widened = withRoutes(project, project.routes().stream()
                .map(r -> r.id().equals(up.id()) ? withSignals(r, append(r.signals(), sibling)) : r).toList());
        var applied = LkjBranchEdits.apply(widened, null, List.of(trackId),
                new LkjBranchEdits.Draft("7", "1", "UP", sibling.id()));
        assertTrue(applied.accepted(), applied.problem());
        var written = applied.project();
        var branch = LkjBranchEdits.positive(written, trackId).getFirst();
        assertEquals("X4", branch.name(), "the differing number is what preserves the identity");
        var decoded = LkjDataCodec.decodeProject(LkjDataCodec.encodeProject(written));
        var restored = LkjBranchEdits.positive(decoded, trackId).getFirst();
        assertEquals(branch, restored);
        var target = decoded.route(restored.routeId()).orElseThrow();
        assertEquals(sibling.id(), LkjBranches.named(
                        LkjBranches.at(target, STATION, restored.entryAt()), restored.name())
                .orElseThrow().id());
        assertTrue(LkjValidator.check(decoded).stream()
                .noneMatch(i -> i.severity() == Severity.ERROR), LkjValidator.check(decoded).toString());
    }

    @Test
    void validatorRefusesADuplicateNumberThatTheRuntimeWouldResolveByFirstMatch() {
        var project = fixture();
        var trackId = stockTrack(project);
        project = apply(project, List.of(trackId), "7", "1", "UP", TARGET_EXIT);
        var connection = only(project, trackId);
        // Forge a second option with the same number, bypassing the edit protocol.
        var duplicate = new Choice(
                UUID.randomUUID(), 7, "X3", connection.choices().getFirst().routeId(),
                connection.choices().getFirst().entryAt(), connection.choices().getFirst().direction());
        var choices = new ArrayList<>(connection.choices());
        choices.add(duplicate);
        var broken = connection(project, connection, choices);
        assertTrue(LkjValidator.check(broken).stream()
                .anyMatch(i -> i.severity() == Severity.ERROR && i.message().contains("重复")),
                LkjValidator.check(broken).toString());
        assertThrows(IllegalArgumentException.class, () -> LkjDataCodec.compile(broken));
    }

    private static Project connection(Project project, Connection original, List<Choice> choices) {
        var owner = project.routes().stream()
                .filter(r -> r.connections().contains(original)).findFirst().orElseThrow();
        var connections = new ArrayList<>(owner.connections());
        connections.set(connections.indexOf(original), new Connection(
                original.id(), original.previousSignalId(), original.switchSignalId(),
                original.kind(), original.defaultChoiceId(), choices));
        var value = new Route(
                owner.id(), owner.number(), owner.name(), owner.length(), owner.direction(),
                owner.startStationId(), owner.endStationId(), owner.mileage(), owner.grades(),
                owner.limits(), owner.signals(), owner.stations(), owner.boundaries(),
                owner.neutralSections(), owner.curves(), owner.facilities(), owner.corrections(),
                connections, owner.journeyId(), owner.lineDirection(), owner.lineId(),
                owner.lineName(), owner.tracks(), owner.combinations());
        return withRoutes(project, project.routes().stream()
                .map(r -> r.id().equals(owner.id()) ? value : r).toList());
    }
}
