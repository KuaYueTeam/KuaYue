package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import java.util.*;
import java.util.function.*;

/** Validation reports concrete record identities and uncovered intervals; it never fills gaps. */
public final class LkjValidator {
    private LkjValidator() {}

    public static List<Issue> check(Project project) {
        Project compiled;
        try {
            compiled = LkjStationTransfer.compile(project);
        } catch (IllegalArgumentException invalid) {
            return List.of(new Issue(Severity.ERROR, "交路转移", invalid.getMessage()));
        }
        return validate(compiled);
    }

    private static List<Issue> validate(Project project) {
        var errors = new ArrayList<Issue>();
        var included = project.routes();
        var referencedStations = new HashSet<UUID>();
        for (var r : included) {
            referencedStations.add(r.startStationId());
            referencedStations.add(r.endStationId());
            r.stations().forEach(v -> referencedStations.add(v.stationId()));
            r.boundaries().forEach(v -> referencedStations.add(v.stationId()));
            r.signals().forEach(v -> referencedStations.add(v.stationId()));
            r.tracks().forEach(v -> referencedStations.add(v.stationId()));
        }
        unique(
                project.stations().stream()
                        .filter(s -> referencedStations.contains(s.id()))
                        .toList(),
                Station::id,
                Station::number,
                "车站",
                errors);
        unique(project.journeys(), Journey::id, Journey::number, "交路", errors);
        var routeIds = new HashSet<UUID>();
        for (var r : included)
            if (!routeIds.add(r.id())) error(errors, "径路 " + r.id(), "身份重复");
        var paired = new HashSet<UUID>();
        for (var journey : project.journeys()) {
            if (journey.reverse()) {
                var normal = project.journey(journey.reverseOf()).orElse(null);
                if (normal == null || normal.reverse() || !paired.add(normal.id()))
                    error(errors, "交路 " + journey.number(), "反向交路的配对无效或重复");
            }
            if (journey.upRouteId() == null && journey.downRouteId() == null)
                error(errors, "交路 " + journey.number(), "没有已编制的方向入口");
            for (var direction : LineDirection.values()) {
                UUID entry = journey.routeId(direction);
                if (entry == null) continue;
                var path = project.route(entry).orElse(null);
                if (path == null || !journey.id().equals(path.journeyId()) || direction != path.lineDirection())
                    error(errors, "交路 " + journey.number() + "/" + direction, "方向入口引用无效");
            }
        }
        var stations = new HashSet<UUID>();
        project.stations().forEach(s -> stations.add(s.id()));
        var routes = new HashMap<UUID, Route>();
        project.routes().forEach(r -> routes.put(r.id(), r));
        if (project.routes().isEmpty()) error(errors, "工程", "没有已编制交路");
        for (var r : included) {
            UUID id = r.id();
            String loc =
                    r == null ? "交路 " + id : "交路 " + r.number() + "「" + r.name() + "」(" + id + ")";
            if (r == null) {
                error(errors, loc, "交路引用无效");
                continue;
            }
            if (!finite(r.length()) || r.length() <= 0) error(errors, loc, "长度无效或径路不连续");
            if (!stations.contains(r.startStationId()) || !stations.contains(r.endStationId()))
                error(errors, loc, "起止站未选择或引用无效");
            var start =
                    r.stations().stream()
                            .filter(s -> s.stationId().equals(r.startStationId()))
                            .findFirst();
            var end =
                    r.stations().stream()
                            .filter(s -> s.stationId().equals(r.endStationId()))
                            .findFirst();
            var journey = project.journey(r.journeyId()).orElse(null);
            if (journey == null) error(errors, loc, "所属交路引用无效");
            boolean entryPath = journey != null && (r.id().equals(journey.upRouteId()) || r.id().equals(journey.downRouteId()));
            if (entryPath && (start.isEmpty()
                    || end.isEmpty()
                    || r.direction().sign() * (end.get().at() - start.get().at()) <= 0))
                error(errors, loc, "起止站顺序与所选方向不一致");
            double gradeEnd = 0;
            for (var grade : r.grades().stream().sorted(Comparator.comparingDouble(Grade::from)).toList()) {
                range(grade.from(), grade.to(), r.length(), loc + "/坡段", errors);
                if (grade.from() < gradeEnd) error(errors, loc + "/坡段", "重叠区间 " + grade.from() + "—" + gradeEnd);
                gradeEnd = Math.max(gradeEnd, grade.to());
            }
            coverage(r.limits(), SpeedLimit::from, SpeedLimit::to, r.length(), loc + "/限速", errors);
            coverage(r.mileage(), Mileage::from, Mileage::to, r.length(), loc + "/里程", errors);
            for (var g : r.grades())
                if (!finite(g.perMille())) error(errors, loc + "/坡段 " + g.from(), "坡度未知");
            for (var s : r.limits())
                if (!finite(s.kmh()) || s.kmh() < 0 || s.kmh() > cn.kycraft.kuayue.driving.LkjCurve.MAX_SPEED_KPH)
                    error(errors, loc + "/限速 " + s.from(), "限速未知或无效");
            for (var m : r.mileage())
                if (!finite(m.kilometreAtFrom()) || Math.abs(m.sign()) != 1)
                    error(errors, loc + "/里程 " + m.from(), "里程映射无效");
            var signals = new HashMap<UUID, Signal>();
            for (var s : r.signals()) {
                if (signals.put(s.id(), s) != null)
                    error(errors, loc + "/信号 " + s.number(), "身份重复");
                point(s.at(), r, loc + "/信号 " + s.number(), errors);
                if (s.number().length() > MAX_SIGNAL_NUMBER)
                    error(errors, loc + "/信号", "信号机编号超过 " + MAX_SIGNAL_NUMBER + " 个字符：" + s.number());
                if (s.number().isBlank()) error(errors, loc + "/信号 " + s.number(), "缺少信号机编号");
                if (s.stationId() != null && !stations.contains(s.stationId()))
                    error(errors, loc + "/信号 " + s.number(), "车站引用无效");
            }
            for (var s : r.stations()) {
                point(s.at(), r, loc + "/站中心", errors);
                point(s.alignmentAt(), r, loc + "/开车基准", errors);
                if (!stations.contains(s.stationId())) error(errors, loc + "/站中心", "车站引用无效");
                if (s.alignmentSignalId() != null) {
                    var alignment = signals.get(s.alignmentSignalId());
                    if (alignment == null || alignment.kind() != SignalKind.EXIT || alignment.direction() != r.direction()
                            || !Objects.equals(alignment.stationId(), s.stationId()) || Math.abs(alignment.at() - s.alignmentAt()) > 1e-6)
                        error(errors, loc + "/开车基准", "本方向正线出站对标引用无效");
                }
                if (r.boundaries().stream().noneMatch(b -> b.stationId().equals(s.stationId())))
                    errors.add(new Issue(Severity.WARNING, loc + "/站界", "站界尚未编制"));
            }
            for (var b : r.boundaries()) {
                point(b.at(), r, loc + "/站界记录 " + (r.boundaries().indexOf(b) + 1), errors);
                if (!stations.contains(b.stationId())) error(errors, loc + "/站界", "车站引用无效");
            }
            for (var n : r.neutralSections()) {
                for (double at : n.markers())
                    point(at, r, loc + "/分相记录 " + (r.neutralSections().indexOf(n) + 1), errors);
                if (n.from() == null || n.to() == null)
                    errors.add(
                            new Issue(
                                    Severity.WARNING,
                                    loc + "/分相记录 " + (r.neutralSections().indexOf(n) + 1),
                                    "分相范围尚未编制"));
                else
                    range(
                            n.from(),
                            n.to(),
                            r.length(),
                            loc + "/分相记录 " + (r.neutralSections().indexOf(n) + 1),
                            errors);
            }
            for (var c : r.curves()) {
                range(
                        c.from(),
                        c.to(),
                        r.length(),
                        loc + "/曲线记录 " + (r.curves().indexOf(c) + 1),
                        errors);
                if (!finite(c.radius()) || c.radius() <= 0)
                    error(errors, loc + "/曲线记录 " + (r.curves().indexOf(c) + 1), "半径无效");
            }
            for (var f : r.facilities()) {
                if (f.kind() == FacilityKind.CROSSING)
                    point(f.from(), r, loc + "/道口 " + f.name(), errors);
                else range(f.from(), f.to(), r.length(), loc + "/工务 " + f.name(), errors);
            }
            var correctedSignals = new HashSet<UUID>();
            for (var c : r.corrections()) {
                point(c.at(), r, loc + "/校正记录 " + (r.corrections().indexOf(c) + 1), errors);
                var s = signals.get(c.signalId());
                if (s == null || s.direction() != c.direction())
                    error(errors, loc + "/校正记录 " + (r.corrections().indexOf(c) + 1), "信号机或方向引用无效");
                else if (s.at() != c.at())
                    error(errors, loc + "/校正点 " + s.number(), "校正位置须与信号机一致，请重新设置校正点");
                if (!correctedSignals.add(c.signalId()))
                    error(errors, loc, "同一信号机只能设置一个校正点");
            }
            var stockNumbers = new HashSet<String>();
            for (var track : r.tracks()) {
                String where = loc + "/股道 " + track.number() + "(" + track.id() + ")";
                if (!stations.contains(track.stationId())) error(errors, where, "车站引用无效");
                if (track.number() <= 0 || !stockNumbers.add(track.stationId() + "/" + track.number()))
                    error(errors, where, "本站股道号码无效或重复");
                var stockPath = track.pathRouteId() == null ? r : routes.get(track.pathRouteId());
                if (stockPath == null || !stockPath.journeyId().equals(r.journeyId()) || stockPath.lineDirection() != r.lineDirection()) {
                    error(errors, where, "股道实际径路引用无效");
                    stockPath = r;
                }
                var entrySignal = signals.get(track.entrySignalId());
                var mainExit = signals.get(track.mainExitSignalId());
                // A main path beginning or ending at the station centre does not travel
                // the opposite fan. Validate only the side actually used by this stock.
                boolean startsHere = track.mainLine() && track.entrySignalId() == null && track.from() != null
                        && Math.abs(track.from()) < 1e-6 && track.stationId().equals(r.startStationId())
                        && r.stations().stream().anyMatch(s -> s.stationId().equals(track.stationId())
                                && Math.abs(s.at()) < 1e-6);
                boolean endsHere = track.mainLine() && track.exitSignalId() == null && track.to() != null
                        && track.stationId().equals(r.endStationId()) && r.stations().stream().anyMatch(
                                s -> s.stationId().equals(track.stationId()) && Math.abs(s.at() - track.to()) < 1e-6);
                if ((!startsHere && !stockSignal(entrySignal, track, r, SignalKind.ENTRY))
                        || (!endsHere && !stockSignal(mainExit, track, r, SignalKind.EXIT)))
                    error(errors, where, "进站或正线出站引用不属于本站本方向主径路");
                final var actualPath = stockPath;
                if (!endsHere && (track.exitSignalId() == null || actualPath.signals().stream()
                        .noneMatch(signal -> signal.id().equals(track.exitSignalId()) && stockSignal(signal, track, actualPath, SignalKind.EXIT))))
                    error(errors, where, "股道出站引用不属于股道实际径路");
                var points = new ArrayList<>(Arrays.asList(track.from(), track.to()));
                var distances = new ArrayList<Double>();
                if (!startsHere) {
                    points.add(track.entryTurnoutAt());
                    distances.add(track.entryDistance());
                }
                if (!endsHere) {
                    points.add(track.exitTurnoutAt());
                    distances.add(track.exitDistance());
                }
                for (Double at : points) {
                    if (at == null) error(errors, where, "股道范围或岔尖位置尚未编制");
                    else point(at, stockPath, where, errors);
                }
                if (track.from() != null && track.to() != null && track.from() >= track.to())
                    error(errors, where, "股道起止范围无效");
                for (Double distance : distances)
                    if (distance == null || !finite(distance) || distance < 0)
                        error(errors, where, "进岔或出岔距离尚未编制或无效");
                if (!startsHere && !endsHere && (track.correctionDistance() == null || !finite(track.correctionDistance())))
                    error(errors, where, "修正距离尚未编制或无效");
            }
            var groups = r.connections().stream().filter(Connection::signalled).collect(java.util.stream.Collectors.groupingBy(Connection::switchSignalId));
            for (var group : groups.entrySet()) {
                if (group.getValue().size() <= 1) continue;
                var branches = group.getValue().stream().filter(c -> c.kind() == ChoiceKind.BRANCH).toList();
                var sidings = group.getValue().stream().filter(c -> c.kind() == ChoiceKind.SIDING).toList();
                if (group.getValue().size() == 2 && branches.size() == 1 && sidings.isEmpty()) {
                    var branch = branches.getFirst();
                    if (branch.choices().stream().noneMatch(v -> v.number() == 0 && v.id().equals(branch.defaultChoiceId())
                            && v.routeId().equals(r.id())))
                        error(errors, loc + "/分区 " + group.getKey(), "同分区有自动转移时，支线 00 应交由自动转移接续");
                    continue;
                }
                if (group.getValue().size() != 2 || branches.size() != 1 || sidings.size() != 1) {
                    error(errors, loc + "/组合 " + group.getKey(), "同一分界的支线或侧线分区重复");
                    continue;
                }
                var branch = branches.getFirst();
                var siding = sidings.getFirst();
                if (r.combinations().stream().noneMatch(c -> c.switchSignalId().equals(group.getKey())
                        && c.branchChoiceId().equals(branch.defaultChoiceId()) && c.sidingChoiceId().equals(siding.defaultChoiceId())))
                    error(errors, loc + "/组合 " + group.getKey(), "缺少默认支线与侧线组合");
            }
            var combinationKeys = new HashSet<String>();
            for (var combination : r.combinations()) {
                String where = loc + "/组合 " + combination.switchSignalId();
                String key = combination.switchSignalId() + "/" + combination.branchChoiceId() + "/" + combination.sidingChoiceId();
                if (!combinationKeys.add(key)) error(errors, where, "组合目标重复");
                var group = groups.getOrDefault(combination.switchSignalId(), List.of());
                if (group.size() != 2 || group.stream().noneMatch(c -> c.kind() == ChoiceKind.BRANCH && c.choices().stream().anyMatch(v -> v.id().equals(combination.branchChoiceId())))
                        || group.stream().noneMatch(c -> c.kind() == ChoiceKind.SIDING && c.choices().stream().anyMatch(v -> v.id().equals(combination.sidingChoiceId()))))
                    error(errors, where, "组合选项引用无效");
                var target = routes.get(combination.routeId());
                if (target == null) error(errors, where, "组合目标径路不存在");
                else {
                    point(combination.entryAt(), target, where, errors);
                    if (combination.direction() != target.direction()) error(errors, where, "组合接入方向无效");
                }
            }
            var terminals = new HashSet<Direction>();
            for (var c : r.connections()) {
                String where = loc + "/连接记录 " + (r.connections().indexOf(c) + 1);
                boolean automatic = c.kind() == ChoiceKind.TRANSFER;
                if (automatic && c.choices().size() != 1) error(errors, where, "自动转移须有且仅有一个目标");
                if (!c.signalled()) {
                    if (!automatic || c.previousSignalId() != null || c.leaving() != r.direction()
                            || !terminals.add(c.leaving()))
                        error(errors, where, "径路末端仅允许一个本方向的自动转移");
                } else {
                    var a = signals.get(c.previousSignalId());
                    var b = signals.get(c.switchSignalId());
                    if (c.leaving() != null || b == null || b.direction() != r.direction()
                            || ((!automatic || c.previousSignalId() != null) && (a == null
                            || a.direction() != b.direction() || a.direction().sign() * (b.at() - a.at()) <= 0)))
                        error(errors, where, "分区信号引用或方向无效");
                }
                if (c.choices().stream().noneMatch(v -> v.id().equals(c.defaultChoiceId())))
                    error(errors, where, "缺少有效默认连接");
                choiceIdentities(c, where, errors);
                for (var choice : c.choices()) {
                    var target = routes.get(choice.routeId());
                    if (target == null)
                        error(errors, loc + "/选择 " + choice.number(), "可选径路未包含在输出中");
                    else {
                        point(choice.entryAt(), target, loc + "/选择 " + choice.number(), errors);
                        if (choice.targetSignalId() != null && target.signals().stream().noneMatch(
                                s -> s.id().equals(choice.targetSignalId()) && s.direction() == choice.direction()
                                        && Math.abs(s.at() - choice.entryAt()) <= LkjBranches.EPSILON))
                            error(errors, loc + "/选择 " + choice.number(), "目标信号机已移除或接入位置已改变");
                        if (choice.direction() != target.direction())
                            error(errors, loc + "/选择 " + choice.number(), "接入方向与目标径路不一致");
                    }
                }
                if (c.kind() == ChoiceKind.BRANCH)
                    for (String problem : LkjBranches.check(project, r, c))
                        error(errors, where, problem);
            }
        }
        if (errors.stream().noneMatch(issue -> issue.severity() == Severity.ERROR)) {
            var data = new LoadedData(project.id(), project.stations(), included, project.journeys());
            for (var journey : project.journeys()) {
                for (var direction : LineDirection.values()) {
                    var origin = journey.routeId(direction);
                    if (origin == null) continue;
                    try {
                        cn.kycraft.kuayue.driving.LkjRuntime.validatePath(data, origin);
                    } catch (RuntimeException invalid) {
                        error(errors, "交路 " + journey.number() + "/" + direction,
                                "默认径路连接无效：" + invalid.getMessage());
                    }
                }
            }
        }
        // Positive branch numbers are unique per connection; a repeat across stocks is a hint.
        errors.addAll(LkjBranches.duplicateNumberHints(project));
        return List.copyOf(errors);
    }

    /**
     * A positive number selects one option, and the runtime takes the first match, so a repeated
     * number would silently pick the first record. Only siding numbers must be positive.
     */
    private static void choiceIdentities(Connection connection, String where, List<Issue> out) {
        var ids = new HashSet<UUID>();
        var numbers = new HashSet<Integer>();
        for (var choice : connection.choices()) {
            String at = where + "/选项 " + choice.number();
            if (!ids.add(choice.id())) error(out, at, "身份重复");
            if (choice.number() < 0) error(out, at, "号码无效: " + choice.number());
            else if (connection.kind() == ChoiceKind.SIDING && choice.number() == 0)
                error(out, at, "号码无效: 0");
            else if (!numbers.add(choice.number()))
                error(out, at, "号码无效或重复: " + choice.number());
        }
    }

    private static boolean stockSignal(Signal signal, Track track, Route path, SignalKind kind) {
        return signal != null && signal.kind() == kind && signal.direction() == path.direction()
                && Objects.equals(signal.stationId(), track.stationId());
    }

    private static boolean finite(double n) {
        return Double.isFinite(n);
    }

    private static void error(List<Issue> out, String location, String text) {
        out.add(new Issue(Severity.ERROR, location, text));
    }

    private static void point(double at, Route r, String loc, List<Issue> out) {
        if (!finite(at) || at < 0 || at > r.length()) error(out, loc, "位置超出径路: " + at);
    }

    private static void range(double from, double to, double length, String loc, List<Issue> out) {
        if (!finite(from) || !finite(to) || from < 0 || to > length || from >= to)
            error(out, loc, "区间无效: " + from + "—" + to);
    }

    private static <T> void coverage(
            List<T> values,
            ToDoubleFunction<T> from,
            ToDoubleFunction<T> to,
            double length,
            String loc,
            List<Issue> out) {
        var sorted = values.stream().sorted(Comparator.comparingDouble(from)).toList();
        double end = 0;
        for (var v : sorted) {
            double a = from.applyAsDouble(v), b = to.applyAsDouble(v);
            range(a, b, length, loc, out);
            if (a > end + 1e-6) error(out, loc, "缺口 " + end + "—" + a);
            if (a < end - 1e-6) error(out, loc, "重叠区间 " + a + "—" + end);
            end = Math.max(end, b);
        }
        if (end < length - 1e-6) error(out, loc, "缺口 " + end + "—" + length);
    }

    private static <T> void unique(
            List<T> list,
            Function<T, UUID> id,
            ToIntFunction<T> number,
            String loc,
            List<Issue> out) {
        var ids = new HashSet<UUID>();
        var numbers = new HashSet<Integer>();
        for (var v : list) {
            if (!ids.add(id.apply(v)))
                error(out, loc + "/号码 " + number.applyAsInt(v) + "(" + id.apply(v) + ")", "身份重复");
            if (number.applyAsInt(v) <= 0 || !numbers.add(number.applyAsInt(v)))
                error(
                        out,
                        loc + "/号码 " + number.applyAsInt(v) + "(" + id.apply(v) + ")",
                        "号码无效或重复: " + number.applyAsInt(v));
        }
    }
}
