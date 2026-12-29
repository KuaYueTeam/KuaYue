package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import java.util.*;

/**
 * Atomic 支线 (branch) edits over the existing Connection/Choice records.
 *
 * <p>Every operation validates the whole batch first and only then returns the next project; a
 * refused batch leaves the caller's project untouched, so a conflict on one selected stock can
 * never leave another stock half-configured. The hidden number-0 continuation record is created
 * with the connection and is never editable or deletable here.
 */
public final class LkjBranchEdits {
    private LkjBranchEdits() {}

    /** Result of a batch: either the next project or the reason it was refused. */
    public record Result(Project project, String problem) {
        public static Result refused(String problem) {
            return new Result(null, problem);
        }

        public boolean accepted() {
            return project != null;
        }
    }

    /** What the branch dialog captured for one selected stock. */
    public record Draft(String number, String journey, String direction, UUID signalId) {}

    /**
     * Apply one branch configuration to every selected stock: Shift-selected stocks in the
     * editor get the same target, each keeping its own independent list afterwards.
     *
     * <p>The user may only enter a positive number; the hidden 00 continuation is created by the
     * compiler itself as the connection default and is never a user input. A positive number
     * requires an explicit target and must not already exist in the same connection.
     */
    public static Result apply(Project project, UUID route, List<UUID> trackIds, Draft draft) {
        if (trackIds == null || trackIds.isEmpty()) return Result.refused("请先选择股道");
        int number;
        {
            Integer parsed = parse(draft.number());
            // A blank or zero entry would silently mean "continue this route", which is what the
            // hidden default already does; the user must type the branch number they intend.
            if (parsed == null) return Result.refused("请填写支线号");
            if (parsed <= 0) return Result.refused("支线号必须是正数");
            number = parsed;
        }
        // Validate and apply on the evolving project: two selected stocks can share a route, and
        // writing back to the original project would drop the earlier stock's edit.
        int journey;
        LineDirection lineDirection;
        try {
            journey = parseJourney(draft.journey());
            lineDirection = direction(draft.direction());
        } catch (IllegalArgumentException invalid) {
            return Result.refused(invalid.getMessage());
        }
        if (draft.signalId() == null) return Result.refused("请选择目标出站信号机");
        var next = project;
        for (var trackId : new LinkedHashSet<>(trackIds)) {
            var track = track(next, trackId);
            if (track == null) return Result.refused("所选股道已不存在");
            if (LkjBranches.branchConnections(next, null, track).size() > 1)
                return Result.refused("股道 " + track.number() + " 存在多个支线分区，请先删除重复分区");
            var owner = LkjBranches.ownerRoute(next, track);
            var switchSignal =
                    owner.signals().stream()
                            .filter(signal -> signal.id().equals(track.exitSignalId()))
                            .findFirst()
                            .orElse(null);
            if (switchSignal == null)
                return Result.refused(
                        "股道 " + track.number() + " 的股道出站信号机不属于其实际径路，无法建立分区");
            var previous = LkjBranches.previousSignal(owner, switchSignal);
            if (previous == null)
                return Result.refused(
                        "股道 " + track.number() + " 的出站信号机前没有同方向信号机，无法建立分区");
            var existing = LkjBranches.branchConnections(next, owner, track);
            var connection = existing.isEmpty() ? null : existing.getFirst();
            var choices =
                    new ArrayList<>(connection == null ? List.<Choice>of() : connection.choices());
            // The hidden 00 continuation is created by the compiler, never by the user, and always
            // becomes the connection default so an omitted input continues the current route.
            var continuation =
                    choices.stream().filter(choice -> choice.number() == 0).findFirst().orElse(null);
            if (continuation == null) {
                continuation = LkjBranches.continuation(owner, switchSignal);
                choices.add(continuation);
            }
            int wanted = number;
            if (choices.stream().anyMatch(choice -> choice.number() == wanted))
                return Result.refused(
                        "股道 " + track.number() + " 的支线号 " + wanted + " 已存在，不能在同一分区重复");
            var outcome = LkjBranches.resolve(next, track, journey, lineDirection, draft.signalId());
            if (!outcome.valid())
                return Result.refused("股道 " + track.number() + "：" + outcome.problem());
            var target = outcome.route();
            var signal = outcome.signal();
            choices.add(
                    new Choice(
                            UUID.randomUUID(), wanted, signal.number(), target.id(), signal.at(),
                            target.direction(), signal.id()));
            next = store(next, owner, connection, previous, switchSignal, choices, continuation.id());
        }
        return new Result(next, "");
    }

    /** Change one positive branch row to the edited target values. */
    public static Result update(
            Project project, UUID route, UUID trackId, UUID choiceId, Draft draft) {
        var found = locate(project, trackId, choiceId);
        if (found == null) return Result.refused("支线记录已失效，请重新选择");
        if (found.choice().number() <= 0) return Result.refused("本线默认记录不能修改");
        Integer number =
                draft.number() == null || draft.number().isBlank()
                        ? found.choice().number()
                        : parse(draft.number());
        if (number == null) return Result.refused("请填写支线号");
        if (number <= 0) return Result.refused("支线号必须是正数");
        if (number != found.choice().number()
                && found.connection().choices().stream()
                        .anyMatch(choice -> choice.number() == number))
            return Result.refused("同一分区的支线号 " + number + " 已存在");
        // A stale old target must not block the edit: when the dialog supplies a complete new
        // target (journey + direction + signal) it is resolved on its own, and only a partial
        // edit falls back to reading the previous target.
        var current = project.route(found.choice().routeId()).orElse(null);
        boolean explicit = draft.journey() != null && !draft.journey().isBlank()
                && draft.direction() != null && !draft.direction().isBlank()
                && draft.signalId() != null;
        if (current == null && !explicit)
            return Result.refused("原目标径路已失效，请重新选择目标");
        int journey;
        LineDirection lineDirection;
        try {
            journey =
                    draft.journey() == null || draft.journey().isBlank()
                            ? project.journeyFor(current.id()).map(Journey::number).orElse(current.number())
                            : parseJourney(draft.journey());
            lineDirection =
                    draft.direction() == null || draft.direction().isBlank()
                            ? current.lineDirection()
                            : direction(draft.direction());
        } catch (IllegalArgumentException invalid) {
            return Result.refused(invalid.getMessage());
        } catch (NullPointerException stale) {
            return Result.refused("原目标径路已失效，请重新选择目标");
        }
        // An explicit target is required: a cleared selection must not silently keep the old
        // target, because the user would believe they chose something else.
        UUID signalId = draft.signalId();
        if (signalId == null) return Result.refused("请选择目标出站信号机");
        var outcome = LkjBranches.resolve(project, found.track(), journey, lineDirection, signalId);
        if (!outcome.valid()) return Result.refused(outcome.problem());
        var target = outcome.route();
        var signal = outcome.signal();
        var choices = new ArrayList<>(found.connection().choices());
        choices.set(
                found.index(),
                new Choice(
                        found.choice().id(), number, signal.number(), target.id(), signal.at(),
                        target.direction(), signal.id()));
        var connection = found.connection();
        var owner = found.owner();
        var defaultId =
                connection.defaultChoiceId() != null
                        ? connection.defaultChoiceId()
                        : choices.stream().filter(choice -> choice.number() == 0)
                                .map(Choice::id).findFirst().orElse(null);
        var connections = new ArrayList<>(owner.connections());
        connections.set(
                connections.indexOf(connection),
                new Connection(
                        connection.id(), connection.previousSignalId(), connection.switchSignalId(),
                        connection.kind(), defaultId, choices));
        return new Result(replace(project, rebuild(owner, connections)), "");
    }

    /**
     * Delete one positive branch row. The hidden 00 continuation is protected because deleting it
     * would leave a connection without the "continue this route" default.
     */
    public static Result delete(Project project, UUID route, UUID trackId, UUID choiceId) {
        var found = locate(project, trackId, choiceId);
        if (found == null) return Result.refused("支线记录已失效，请重新选择");
        if (found.choice().number() <= 0) return Result.refused("本线默认记录不能删除");
        var choices = new ArrayList<>(found.connection().choices());
        choices.remove(found.index());
        var connection = found.connection();
        var owner = found.owner();
        var connections = new ArrayList<>(owner.connections());
        connections.set(
                connections.indexOf(connection),
                new Connection(
                        connection.id(), connection.previousSignalId(), connection.switchSignalId(),
                        connection.kind(), connection.defaultChoiceId(), choices));
        return new Result(replace(project, rebuild(owner, connections)), "");
    }

    /** Positive rows of one stock in stored order, for the record list and edit dialog. */
    public static List<Choice> positive(Project project, UUID trackId) {
        var track = track(project, trackId);
        if (track == null) return List.of();
        var connections = LkjBranches.branchConnections(project, null, track);
        if (connections.size() != 1) return List.of();
        return connections.getFirst().choices().stream()
                .filter(choice -> choice.number() > 0)
                .sorted(Comparator.comparingInt(Choice::number))
                .toList();
    }

    /** Positive numbers already used by one stock, so a duplicate can be refused before sending. */
    public static Set<Integer> numbers(Project project, UUID trackId) {
        return positive(project, trackId).stream()
                .map(Choice::number)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private record Located(Route owner, Track track, Connection connection, Choice choice, int index) {}

    private static Located locate(Project project, UUID trackId, UUID choiceId) {
        for (var route : project.routes())
            for (var track : route.tracks()) {
                if (!track.id().equals(trackId)) continue;
                var connections = LkjBranches.branchConnections(project, route, track);
                if (connections.size() != 1) return null;
                var connection = connections.getFirst();
                for (int i = 0; i < connection.choices().size(); i++)
                    if (connection.choices().get(i).id().equals(choiceId))
                        return new Located(
                                LkjBranches.ownerRoute(project, track), track, connection,
                                connection.choices().get(i), i);
            }
        return null;
    }

    /** Apply one confirmed network proposal at its common physical exit, with or without a stock row. */
    static Project connect(Project project, UUID source, UUID exit, UUID destination, int number) {
        var owner = project.route(source).orElseThrow();
        var target = project.route(destination).orElseThrow();
        var signal = LkjBranches.exits(owner, null).stream().filter(s -> exit.equals(s.id())).findFirst().orElseThrow();
        var entry = LkjBranches.exits(target, signal.stationId()).stream()
                .filter(s -> signal.equipment().equals(s.equipment())).findFirst().orElseThrow();
        var previous = LkjBranches.previousSignal(owner, signal);
        if (previous == null) throw new IllegalArgumentException("找不到出站信号机前的同方向信号机");
        LkjBranches.identityProblem(target, signal.stationId(), entry).ifPresent(problem -> {
            throw new IllegalArgumentException(problem);
        });
        var existing = owner.connections().stream().filter(c -> exit.equals(c.switchSignalId())).toList();
        var connection = existing.isEmpty() ? null : existing.getFirst();
        if (existing.size() > 1 || connection != null && connection.kind() != ChoiceKind.BRANCH)
            throw new IllegalArgumentException("出站信号机已有其他分区，请核对编制数据");
        var choices = new ArrayList<>(connection == null ? List.of(LkjBranches.continuation(owner, signal))
                : connection.choices());
        if (number < 1 || choices.stream().anyMatch(c -> c.number() == number || c.routeId().equals(destination)))
            throw new IllegalArgumentException("支线号必须是正数，且同一出站信号机的支线号和去向不能重复");
        choices.add(new Choice(UUID.randomUUID(), number, entry.number(), destination, entry.at(), target.direction(), entry.id()));
        return store(project, owner, connection, previous, signal, choices,
                connection == null ? choices.getFirst().id() : connection.defaultChoiceId());
    }

    private static Project store(
            Project project,
            Route owner,
            Connection connection,
            Signal previous,
            Signal switchSignal,
            List<Choice> choices,
            UUID defaultId) {
        var connections = new ArrayList<>(owner.connections());
        var value =
                new Connection(
                        connection == null ? UUID.randomUUID() : connection.id(),
                        previous.id(),
                        switchSignal.id(),
                        ChoiceKind.BRANCH,
                        defaultId,
                        choices);
        if (connection == null) connections.add(value);
        else connections.set(connections.indexOf(connection), value);
        return replace(project, rebuild(owner, connections));
    }

    private static Route rebuild(Route owner, List<Connection> connections) {
        return new Route(
                owner.id(), owner.number(), owner.name(), owner.length(), owner.direction(),
                owner.startStationId(), owner.endStationId(), owner.mileage(), owner.grades(),
                owner.limits(), owner.signals(), owner.stations(), owner.boundaries(),
                owner.neutralSections(), owner.curves(), owner.facilities(), owner.corrections(),
                connections, owner.journeyId(), owner.lineDirection(), owner.lineId(),
                owner.lineName(), owner.tracks(), owner.combinations());
    }

    private static Project replace(Project project, Route value) {
        var routes = new ArrayList<>(project.routes());
        for (int i = 0; i < routes.size(); i++)
            if (routes.get(i).id().equals(value.id())) {
                routes.set(i, value);
                return new Project(
                        project.id(), project.name(), project.outputDirectory(), project.stations(),
                        routes, project.journeys(), project.surveyEdits(), project.survey());
            }
        throw new IllegalArgumentException("分支分区所属径路已失效");
    }

    private static Track track(Project project, UUID trackId) {
        for (var route : project.routes())
            for (var track : route.tracks())
                if (track.id().equals(trackId)) return track;
        return null;
    }

    private static Integer parse(String value) {
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static int parseJourney(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("请填写目标交路号");
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException ignored) {
            throw new IllegalArgumentException("目标交路号必须是数字");
        }
    }

    private static LineDirection direction(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("请选择目标行别");
        try {
            return LineDirection.valueOf(value.strip());
        } catch (IllegalArgumentException ignored) {
            throw new IllegalArgumentException("目标行别无效");
        }
    }
}
