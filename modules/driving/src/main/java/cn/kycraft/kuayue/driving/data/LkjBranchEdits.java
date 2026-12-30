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
            // Preserve the chosen default, including one that transfers to another journey.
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
        if (number < 0) return Result.refused("支线号不能为负数");
        if (number > 0 && number != found.choice().number()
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
        if (number == 0)
            return new Result(makeDefault(project, owner, connection, found.choice(), choices.get(found.index())), "");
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
        return new Result(replace(project, owner.withConnections(connections)), "");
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
        return new Result(replace(project, owner.withConnections(connections)), "");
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

    // Changing a positive number to 00 exchanges targets without losing the previous default.
    // Keep each choice ID with its target, including references from stock combinations.
    static Project makeDefault(Project project, Route owner, Connection branch, Choice previous, Choice into) {
        var connections = new ArrayList<>(owner.connections());
        var automatic = connections.stream().filter(c -> c.kind() == ChoiceKind.TRANSFER
                && branch.switchSignalId().equals(c.switchSignalId())).findFirst().orElse(null);
        var defaults = automatic == null ? branch : automatic;
        var current = defaults.choices().stream().filter(c -> c.id().equals(defaults.defaultChoiceId()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("原默认去向无效，请先核对分区"));
        if (current.number() != 0 || previous.number() <= 0)
            throw new IllegalArgumentException("请选择已有的正支线号与 00 对调");
        var name = current.routeId().equals(owner.id()) ? owner.signals().stream()
                .filter(s -> s.id().equals(branch.switchSignalId())).findFirst().orElseThrow().number() : current.name();
        var numbered = new Choice(current.id(), previous.number(), name, current.routeId(),
                current.entryAt(), current.direction(), current.targetSignalId());
        var choices = new ArrayList<>(branch.choices());
        if (automatic == null) {
            choices.set(choices.indexOf(current), into);
        } else {
            int index = connections.indexOf(automatic);
            connections.set(index, new Connection(automatic.id(), automatic.previousSignalId(), automatic.switchSignalId(),
                    automatic.kind(), into.id(), List.of(into), automatic.leaving()));
        }
        choices.set(branch.choices().indexOf(previous), numbered);
        connections.set(connections.indexOf(branch), new Connection(branch.id(), branch.previousSignalId(),
                branch.switchSignalId(), branch.kind(), automatic == null ? into.id() : branch.defaultChoiceId(), choices, branch.leaving()));
        return replace(project, owner.withConnections(connections));
    }

    /** Zero creates an unconditional handover. Positive numbers are confirmed branch proposals. */
    static Project connect(Project project, UUID source, UUID anchor, UUID destination, int number) {
        return link(project, source, anchor, destination, null, number);
    }

    /** Explicit signal-to-signal link from the line drawing. Number zero is automatic. */
    static Project link(Project project, UUID source, UUID anchor, UUID destination, UUID signalId, int number) {
        var owner = project.route(source).orElseThrow();
        var target = project.route(destination).orElseThrow();
        var local = owner.signals().stream().filter(s -> anchor.equals(s.id()) && s.direction() == owner.direction())
                .findFirst().orElse(null);
        var signal = local == null ? LkjStationTransfer.exit(project, owner, target) : local;
        if (signal == null || !signal.id().equals(anchor)) throw new IllegalArgumentException("原分区信号机已不存在");
        var entries = target.signals().stream().filter(s -> s.direction() == target.direction()
                && (signalId == null ? signal.equipment().equals(s.equipment()) : signalId.equals(s.id()))).toList();
        if (entries.size() != 1) throw new IllegalArgumentException("共同信号机已不存在或不唯一");
        var entry = entries.getFirst();
        if (signalId != null && local == null) throw new IllegalArgumentException("请在来源径路选择分区信号机");
        if (source.equals(destination) && (entry.at() - signal.at()) * owner.direction().sign() <= 0)
            throw new IllegalArgumentException("同一径路只能转移到前方信号机");
        if (LkjBranches.hasStockAt(project, owner, signal) && number > 0
                && (entry.kind() != SignalKind.EXIT || !Objects.equals(entry.stationId(), signal.stationId())))
            throw new IllegalArgumentException("股道出站支线请选择同站的目标出站信号机");
        var previous = local != null ? LkjBranches.previousSignal(owner, signal)
                : owner.signals().stream().filter(s -> s.direction() == owner.direction()).reduce((a,b) -> b).orElse(null);
        var existing = owner.connections().stream().filter(c -> anchor.equals(c.switchSignalId())).toList();
        if (existing.stream().anyMatch(c -> c.kind() == ChoiceKind.SIDING))
            throw new IllegalArgumentException("该信号机已有侧线分区，请核对组合接续");
        var into = new Choice(UUID.randomUUID(), number, entry.number(), destination, entry.at(), target.direction(), entry.id());
        if (number == 0) {
            if (existing.stream().anyMatch(c -> c.kind() == ChoiceKind.TRANSFER))
                throw new IllegalArgumentException("同一分区已有自动转移");
            var connections = new ArrayList<>(owner.connections());
            connections.add(new Connection(UUID.randomUUID(), previous == null ? null : previous.id(), anchor,
                    ChoiceKind.TRANSFER, into.id(), List.of(into), local == null ? owner.direction() : null));
            return replace(project, owner.withConnections(connections));
        }
        if (previous == null) throw new IllegalArgumentException("找不到分区前的同方向信号机");
        var connection = existing.stream().filter(c -> c.kind() == ChoiceKind.BRANCH).findFirst().orElse(null);
        var choices = new ArrayList<>(connection == null ? List.of(LkjBranches.continuation(owner, signal))
                : connection.choices());
        if (number < 1 || choices.stream().anyMatch(c -> c.number() == number || c.routeId().equals(destination) && entry.id().equals(c.targetSignalId())))
            throw new IllegalArgumentException("同一分区支线号须为正数，支线号和去向不能重复");
        choices.add(into);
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
                        choices, owner.signals().contains(switchSignal) ? null : owner.direction());
        if (connection == null) connections.add(value);
        else connections.set(connections.indexOf(connection), value);
        return replace(project, owner.withConnections(connections));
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
