package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import java.util.*;

/**
 * Branch (支线) records over the existing {@link Connection}/{@link Choice} schema.
 *
 * <p>One source stock owns at most one {@code BRANCH} connection, stored on the route that owns
 * that stock record (its {@code pathRouteId}, or the route containing the record when null).
 * Several branches are several {@link Choice} rows under that one connection: two BRANCH
 * connections at the same switch signal would be read by {@code LkjRuntime.build} as several
 * junctions at one place and wrongly demand a {@link CombinedChoice}.
 *
 * <p>The number-0 choice is the "continue this route" default. It always exists, is the
 * connection's {@code defaultChoiceId}, and is hidden from the editor list; only positive
 * numbers are editable. A target uses only existing Choice fields: {@code routeId} is the target
 * route, {@code entryAt} is the target EXIT signal's coordinate on that route, {@code direction}
 * is that route's direction, and {@code name} keeps the target signal number. The signal number
 * is not redundant truth for route/direction: it is the only way a shared coordinate
 * (co-located signals, or two signals at the same metre) can be read back to one signal. The
 * target journey number and line direction are re-read from the target route.
 */
public final class LkjBranches {
    private LkjBranches() {}

    /** Coordinates are metres along a surveyed route; shared positions stay distinguishable. */
    public static final double EPSILON = 1e-6;
    /** Name kept on the hidden number-0 continuation record. */
    public static final String CONTINUATION = "本线";

    /** The route that physically stores this stock record. */
    public static Route routeOf(Project project, Track track) {
        return project.routes().stream()
                .filter(route -> route.tracks().stream().anyMatch(value -> value.id().equals(track.id())))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("股道记录没有所属交路"));
    }

    /** The stock's own directional path, which owns its branch connection. */
    public static Route ownerRoute(Project project, Track track) {
        if (track.pathRouteId() == null) return routeOf(project, track);
        return project.route(track.pathRouteId())
                .orElseThrow(() -> new IllegalArgumentException("股道实际径路引用无效"));
    }

    /**
     * Whether this connection is the compiler-managed branch of a stock (the 支 protocol's
     * output), as opposed to a legacy hand-written branch/SIDING partition. Only the managed form
     * carries the hidden 00 continuation and its own edit rules.
     */
    public static boolean managed(Project project, Route owner, Connection connection) {
        return connection.kind() == ChoiceKind.BRANCH
                && sourceTrack(project, owner, connection).isPresent();
    }

    /** Whether a stock of this route owns the given EXIT signal, i.e. it is a 支 anchor point. */
    public static boolean hasStockAt(Project project, Route owner, Signal signal) {
        if (signal == null || signal.kind() != SignalKind.EXIT) return false;
        return project.routes().stream()
                .flatMap(route -> route.tracks().stream())
                .filter(track -> signal.id().equals(track.exitSignalId()))
                .anyMatch(track -> {
                    try {
                        return owner.id().equals(ownerRoute(project, track).id());
                    } catch (RuntimeException invalid) {
                        return false;
                    }
                });
    }

    /** The stock owning a branch connection; never inferred from a numeric coincidence. */
    public static Optional<Track> sourceTrack(Project project, Route owner, Connection connection) {
        if (connection.kind() != ChoiceKind.BRANCH) return Optional.empty();
        for (var route : project.routes())
            for (var track : route.tracks()) {
                Route path;
                try {
                    path = ownerRoute(project, track);
                } catch (RuntimeException invalid) {
                    continue;
                }
                if (owner.id().equals(path.id()) && connection.switchSignalId().equals(track.exitSignalId()))
                    return Optional.of(track);
            }
        return Optional.empty();
    }

    /** Every branch connection of one stock, so duplicates can be reported instead of hidden. */
    public static List<Connection> branchConnections(Project project, Route source, Track track) {
        Route owner;
        try {
            owner = track.pathRouteId() == null
                    ? (source == null ? routeOf(project, track) : source)
                    : project.route(track.pathRouteId()).orElse(null);
        } catch (RuntimeException invalid) {
            return List.of();
        }
        if (owner == null || track.exitSignalId() == null) return List.of();
        return owner.connections().stream()
                .filter(connection -> connection.kind() == ChoiceKind.BRANCH)
                .filter(connection -> track.exitSignalId().equals(connection.switchSignalId()))
                .toList();
    }

    /** Exit signals of a route that run in its direction, optionally limited to one station. */
    public static List<Signal> exits(Route route, UUID stationId) {
        return route.signals().stream()
                .filter(signal -> signal.kind() == SignalKind.EXIT)
                .filter(signal -> signal.direction() == route.direction())
                .filter(signal -> stationId == null || stationId.equals(signal.stationId()))
                .toList();
    }

    /** Stored splice coordinate read back as EXIT signals; empty when the record is stale. */
    public static List<Signal> at(Route route, UUID stationId, double entryAt) {
        if (!Double.isFinite(entryAt)) return List.of();
        var scoped = exits(route, stationId).stream()
                .filter(signal -> Math.abs(signal.at() - entryAt) <= EPSILON)
                .toList();
        if (!scoped.isEmpty() || stationId == null) return scoped;
        return exits(route, null).stream()
                .filter(signal -> Math.abs(signal.at() - entryAt) <= EPSILON)
                .toList();
    }

    /** Only a unique name identifies a signal automatically; duplicates need a manual choice. */
    public static Optional<Signal> named(Collection<Signal> candidates, String number) {
        if (number == null || number.isBlank()) return Optional.empty();
        var matches = candidates.stream().filter(signal -> signal.number().equals(number)).toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    /** Target route for the explicit compiler inputs, or empty when unusable. */
    public static Optional<Route> targetRoute(Project project, int journeyNumber, LineDirection direction) {
        var journey =
                project.journeys().stream()
                        .filter(value -> !value.inactive() && value.number() == journeyNumber)
                        .findFirst()
                        .orElse(null);
        if (journey == null) return Optional.empty();
        UUID routeId = journey.routeId(direction);
        return routeId == null ? Optional.empty() : project.route(routeId);
    }

    /** Same-station, same-direction EXIT candidates for one target journey, optionally by name. */
    public static List<Signal> matching(
            Project project, Track track, int journeyNumber, LineDirection direction, String number) {
        var route = targetRoute(project, journeyNumber, direction).orElse(null);
        if (route == null || track == null || track.stationId() == null) return List.of();
        var candidates = exits(route, track.stationId());
        if (number == null || number.isBlank()) return candidates;
        return candidates.stream().filter(signal -> signal.number().equals(number)).toList();
    }

    /** Default target signal: same number as the source stock exit, only when that is unique. */
    public static Optional<Signal> implicitTarget(
            Project project, Track track, int journeyNumber, LineDirection direction) {
        Route owner;
        try {
            owner = ownerRoute(project, track);
        } catch (RuntimeException invalid) {
            return Optional.empty();
        }
        var source =
                owner.signals().stream()
                        .filter(signal -> signal.id().equals(track.exitSignalId()))
                        .findFirst()
                        .orElse(null);
        if (source == null) return Optional.empty();
        var candidates = matching(project, track, journeyNumber, direction, source.number());
        return candidates.size() == 1 ? Optional.of(candidates.getFirst()) : Optional.empty();
    }

    /**
     * Whether the stored Choice fields can express this exact target.
     *
     * <p>A branch target is persisted as routeId + entryAt + direction + the signal number in the
     * name. Two same-named EXIT signals at the same coordinate on one route are indistinguishable
     * in that representation, so the compiler must refuse at confirm time instead of saving a
     * record that can only fail later. Only a differing number keeps a shared coordinate lossless.
     */
    public static Optional<String> identityProblem(Route target, UUID stationId, Signal signal) {
        if (target == null || signal == null) return Optional.of("目标出站信号机无效");
        // Mirror the read-back exactly: the candidate set is the station-scoped coordinate lookup,
        // which is what a later edit and the display will resolve against.
        var candidates = at(target, stationId, signal.at());
        var collisions =
                candidates.stream().filter(value -> value.number().equals(signal.number())).toList();
        // A differing number is exactly what lets the stored record find its signal again, so a
        // shared coordinate is fine; only a repeated number at one place is truly unrepresentable.
        if (collisions.size() > 1)
            return Optional.of(
                    "该位置有同编号出站信号机 "
                            + signal.number()
                            + "，现有连接记录无法区分，请在编制资料中区分编号或位置");
        return Optional.empty();
    }

    /** A resolved target or the first concrete field that prevents resolution. */
    public record Outcome(Route route, Signal signal, String problem) {
        public boolean valid() {
            return route != null && signal != null;
        }
    }

    /**
     * Resolve the explicit compiler inputs: target journey number, target line direction and the
     * chosen target EXIT signal. Every failure names the concrete field.
     */
    public static Outcome resolve(
            Project project, Track track, int journeyNumber, LineDirection direction, UUID signalId) {
        if (track == null) return new Outcome(null, null, "找不到来源股道");
        if (track.stationId() == null) return new Outcome(null, null, "来源股道缺少所属车站");
        var journey =
                project.journeys().stream()
                        .filter(value -> !value.inactive() && value.number() == journeyNumber)
                        .findFirst()
                        .orElse(null);
        if (journey == null) return new Outcome(null, null, "目标交路号 " + journeyNumber + " 不存在");
        UUID routeId = journey.routeId(direction);
        if (routeId == null)
            return new Outcome(
                    null, null, "目标交路 " + journeyNumber + " 的" + label(direction) + "尚未编制");
        var route = project.route(routeId).orElse(null);
        if (route == null)
            return new Outcome(
                    null, null, "目标交路 " + journeyNumber + " 的" + label(direction) + "径路不存在");
        if (signalId == null) return new Outcome(route, null, "请选择目标出站信号机");
        var signal =
                route.signals().stream()
                        .filter(value -> value.id().equals(signalId))
                        .findFirst()
                        .orElse(null);
        if (signal == null) return new Outcome(route, null, "目标出站信号机不属于目标交路");
        if (signal.kind() != SignalKind.EXIT) return new Outcome(route, null, "目标信号机必须是出站信号");
        if (signal.direction() != route.direction())
            return new Outcome(route, null, "目标出站信号机方向与目标交路不一致");
        if (!track.stationId().equals(signal.stationId()))
            return new Outcome(route, null, "目标出站信号机与来源股道不属于同一车站");
        if (!Double.isFinite(signal.at()) || signal.at() < 0 || signal.at() > route.length())
            return new Outcome(route, null, "目标出站信号机位置超出目标径路");
        // Refuse an unreachable identity here, at confirm time, rather than saving a record that
        // only fails in the compile step and cannot be fixed by picking the other signal.
        var identity = identityProblem(route, track.stationId(), signal);
        if (identity.isPresent()) return new Outcome(route, null, identity.get());
        return new Outcome(route, signal, "");
    }

    /** A is the nearest same-direction signal strictly before the stock's own exit signal B. */
    public static Signal previousSignal(Route owner, Signal switchSignal) {
        if (switchSignal == null) return null;
        return owner.signals().stream()
                .filter(signal -> signal.direction() == switchSignal.direction())
                .filter(signal -> signal.at() < switchSignal.at() - EPSILON)
                .max(Comparator.comparingDouble(Signal::at))
                .orElse(null);
    }

    /** The hidden number-0 record: continue this route from the stock's own exit signal. */
    public static Choice continuation(Route owner, Signal switchSignal) {
        return new Choice(
                UUID.randomUUID(), 0, CONTINUATION, owner.id(), switchSignal.at(), owner.direction(), switchSignal.id());
    }

    /** "支 X 转 Y 上行 信号 Z", the compiler record-list format for one positive branch. */
    public static String describe(Project project, UUID stationId, Choice choice) {
        String prefix = "支 " + choice.number();
        var target = project.route(choice.routeId()).orElse(null);
        if (target == null) return prefix + " 目标径路引用失效";
        int journeyNumber = project.journeyFor(target.id()).map(Journey::number).orElse(target.number());
        var candidates = at(target, stationId, choice.entryAt());
        var signal =
                named(candidates, choice.name())
                        .or(() -> candidates.size() == 1 ? Optional.of(candidates.getFirst()) : Optional.empty());
        String number =
                signal.map(Signal::number)
                        .orElseGet(
                                () ->
                                        choice.name().isBlank()
                                                ? position(choice.entryAt()) + "m"
                                                : "不唯一");
        return prefix + " 转 " + journeyNumber + " " + label(target.lineDirection()) + " 信号 " + number;
    }

    /**
     * Problems of one branch connection. Each message names the concrete field; an empty list
     * means the record can be compiled.
     */
    public static List<String> check(Project project, Route owner, Connection connection) {
        var problems = new ArrayList<String>();
        if (connection.kind() != ChoiceKind.BRANCH) return List.copyOf(problems);
        var ids = new HashSet<UUID>();
        for (var choice : connection.choices())
            if (!ids.add(choice.id())) problems.add("支线选项身份重复");
        var switchSignal =
                owner.signals().stream()
                        .filter(signal -> signal.id().equals(connection.switchSignalId()))
                        .findFirst()
                        .orElse(null);
        var track = sourceTrack(project, owner, connection).orElse(null);
        // Only a stock-owned branch is the 支 protocol's output. A hand-written branch partition
        // with no source stock keeps its previous tolerance so old projects still compile; the
        // generic connection checks and number checks above already cover it.
        if (track == null) return List.copyOf(problems);
        if (switchSignal == null) problems.add("切换信号机不属于当前径路");
        else if (!switchSignal.id().equals(track.exitSignalId()))
            problems.add("切换信号机不是来源股道的出站信号");
        var previous = previousSignal(owner, switchSignal);
        if (previous == null && switchSignal != null)
            problems.add("切换信号机前没有同方向信号机");
        else if (previous != null && !previous.id().equals(connection.previousSignalId()))
            problems.add("前一信号机不是本径路同方向最近信号");
        var defaults = connection.choices().stream().filter(choice -> choice.number() == 0).toList();
        if (defaults.size() != 1) {
            problems.add(defaults.isEmpty() ? "缺少本线默认支线记录" : "本线默认支线记录重复");
        } else {
            var value = defaults.getFirst();
            if (!value.id().equals(connection.defaultChoiceId()))
                problems.add("本线默认支线必须是默认选项");
            if (!value.routeId().equals(owner.id()))
                problems.add("本线默认支线必须继续当前股道所属交路");
            if (value.direction() != owner.direction())
                problems.add("本线默认支线方向与当前径路不一致");
            if (switchSignal != null
                    && (!Double.isFinite(value.entryAt())
                            || Math.abs(value.entryAt() - switchSignal.at()) > EPSILON))
                problems.add("本线默认支线必须从本股道出站信号机继续");
        }
        for (var choice : connection.choices()) {
            if (choice.number() <= 0) continue;
            String where = "支线 " + choice.number();
            var target = project.route(choice.routeId()).orElse(null);
            if (target == null) {
                problems.add(where + " 目标径路不存在");
                continue;
            }
            if (project.journeyFor(target.id()).isEmpty())
                problems.add(where + " 目标径路不属于已编制交路，无法反查交路号");
            if (choice.direction() != target.direction())
                problems.add(where + " 接入方向与目标径路不一致");
            var candidates = at(target, track == null ? null : track.stationId(), choice.entryAt());
            if (candidates.isEmpty()) {
                problems.add(where + " 目标位置没有出站信号机");
                continue;
            }
            var matches =
                    choice.name().isBlank()
                            ? candidates
                            : candidates.stream()
                                    .filter(signal -> signal.number().equals(choice.name()))
                                    .toList();
            if (matches.isEmpty()) {
                problems.add(where + " 目标出站信号机与记录不符");
                continue;
            }
            if (matches.size() > 1) {
                problems.add(where + " 目标出站信号机不唯一，请手动选择");
                continue;
            }
            var signal = matches.getFirst();
            if (track.stationId() != null && !track.stationId().equals(signal.stationId()))
                problems.add(where + " 目标出站信号机与来源股道不属于同一车站");
        }
        return List.copyOf(problems);
    }

    /**
     * Positive numbers repeated across different stocks are a hint, never an error: the runtime
     * selects inside each junction window, and only a repeat inside one connection is ambiguous.
     */
    public static List<Issue> duplicateNumberHints(Project project) {
        var hints = new ArrayList<Issue>();
        for (var route : project.routes())
            for (var connection : route.connections()) {
                var track = sourceTrack(project, route, connection).orElse(null);
                if (track == null || track.stationId() == null) continue;
                for (var choice : connection.choices()) {
                    if (choice.number() <= 0) continue;
                    // Report each colliding pair once, from the lower stock number, so the check
                    // output does not repeat the same hint twice.
                    for (var other : others(project, track, choice.number())) {
                        if (other >= track.number()) continue;
                        hints.add(new Issue(
                                Severity.WARNING,
                                "交路 " + route.number() + "/股道 " + track.number(),
                                "股道 " + other + " 也使用支线号 " + choice.number()
                                        + "（不同股道，仅提示）"));
                    }
                }
            }
        return List.copyOf(hints);
    }

    /**
     * Other stocks of the same station that already use this positive number, in the compiler's
     * scope of one station. Repeats inside one stock are a hard error elsewhere; across stocks
     * they are only a hint the user may confirm.
     */
    public static List<Integer> others(Project project, Track track, int number) {
        if (number <= 0 || track == null || track.stationId() == null) return List.of();
        var result = new ArrayList<Integer>();
        for (var route : project.routes())
            for (var connection : route.connections()) {
                if (connection.kind() != ChoiceKind.BRANCH) continue;
                var other = sourceTrack(project, route, connection).orElse(null);
                if (other == null || other.id().equals(track.id())) continue;
                if (!track.stationId().equals(other.stationId())) continue;
                if (connection.choices().stream().anyMatch(choice -> choice.number() == number)
                        && !result.contains(other.number())) result.add(other.number());
            }
        result.sort(Comparator.naturalOrder());
        return List.copyOf(result);
    }

    private static String position(double entryAt) {
        return java.math.BigDecimal.valueOf(entryAt).stripTrailingZeros().toPlainString();
    }

    public static String label(LineDirection direction) {
        return direction == LineDirection.UP ? "上行" : "下行";
    }
}
