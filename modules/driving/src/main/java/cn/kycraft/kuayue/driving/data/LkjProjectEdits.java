package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import java.util.*;

/** Form operations use typed records. Numbers are assigned once and references retain UUIDs. */
public final class LkjProjectEdits {
    private LkjProjectEdits() {}

    public enum Kind {
        ROUTE("交路", "号码,名称,长度(m),方向(FORWARD/REVERSE)"),
        STATION("车站", "号码,站名,站中心(m),开车基准(m)"),
        TRACK("股道", "车站,股道号,名称,正线,进站信号,股道出站,正线出站,进岔位置(m),出岔位置(m),进岔距离(m),出岔距离(m),修正距离(m),股道起点(m),股道终点(m)"),
        MILEAGE("里程", "起点(m),终点(m),起点公里标(km),增减方向(1/-1)"),
        GRADE("坡段", "起点(m),终点(m),坡度(‰)"),
        LIMIT("限速", "起点(m),终点(m),限速(km/h)"),
        SIGNAL("信号机", "编号,类型(ENTRY/EXIT/BLOCK/CHAIN),方向(FORWARD/REVERSE),位置(m),所属车站(可空)"),
        BOUNDARY("站界", "车站,方向(FORWARD/REVERSE),位置(m)"),
        NEUTRAL("分相", "方向(FORWARD/REVERSE),起点(m可空),终点(m可空),提示点(m空格分隔)"),
        CURVE("平面曲线", "起点(m),终点(m),半径(m),右曲线(true/false)"),
        FACILITY("工务", "类型(CROSSING/BRIDGE/TUNNEL),名称,起点(m),终点(m)"),
        CORRECTION("校正点", "关联信号,位置(m),方向(FORWARD/REVERSE),自动校正(true/false)"),
        COMBINATION("支线侧线组合", "切换信号,支线选项,侧线选项,目标径路,接入位置(m),方向(FORWARD/REVERSE)"),
        CONNECTION("分支分区", "前一信号,切换信号,类型(BRANCH/SIDING),默认选项号码"),
        CHOICE("支线/侧线", "分区序号,号码,名称,目标径路,接入位置(m),方向(FORWARD/REVERSE)"),
        BRANCH(
                "支线",
                "来源股道,支线记录,支线号,目标交路号,目标行别(UP/DOWN),目标出站信号机,来源出站位置(m),显示文本");
        public final String label;
        public final List<String> fields;

        Kind(String label, String fields) {
            this.label = label;
            this.fields = List.of(fields.split(","));
        }
    }

    public record Row(Kind kind, int index, String title, List<String> values) {
        public Row {
            values = List.copyOf(values);
        }
    }

    public static List<Row> rows(Project p, UUID route) {
        var rows = new ArrayList<Row>();
        var r = p.routes().stream().filter(v -> v.id().equals(route)).findFirst().orElse(null);
        if (r == null) return rows;
        rows.add(
                row(
                        Kind.ROUTE,
                        p.routes().indexOf(r),
                        p.journeyFor(r.id()).map(Journey::number).orElse(r.number()),
                        p.journeyFor(r.id()).map(Journey::name).orElse(r.name()),
                        r.length(),
                        r.direction()));
        for (var s : r.stations()) {
            var st =
                    p.stations().stream()
                            .filter(v -> v.id().equals(s.stationId()))
                            .findFirst()
                            .orElseThrow();
            rows.add(
                    row(
                            Kind.STATION,
                            r.stations().indexOf(s),
                            st.number(),
                            st.name(),
                            s.at(),
                            s.alignmentAt()));
        }
        for (var v : r.tracks())
            rows.add(row(Kind.TRACK, r.tracks().indexOf(v), v.stationId(), v.number(), v.name(),
                    v.mainLine(), v.entrySignalId(), v.exitSignalId(), v.mainExitSignalId(),
                    v.entryTurnoutAt(), v.exitTurnoutAt(), v.entryDistance(), v.exitDistance(),
                    v.correctionDistance(), v.from(), v.to()));
        for (var v : r.mileage())
            rows.add(
                    row(
                            Kind.MILEAGE,
                            r.mileage().indexOf(v),
                            v.from(),
                            v.to(),
                            v.kilometreAtFrom(),
                            v.sign()));
        for (var v : r.grades())
            rows.add(row(Kind.GRADE, r.grades().indexOf(v), v.from(), v.to(), v.perMille()));
        for (var v : r.limits())
            rows.add(row(Kind.LIMIT, r.limits().indexOf(v), v.from(), v.to(), v.kmh()));
        for (var v : r.signals())
            rows.add(
                    row(
                            Kind.SIGNAL,
                            r.signals().indexOf(v),
                            v.number(),
                            v.kind(),
                            v.direction(),
                            v.at(),
                            v.stationId()));
        for (var v : r.boundaries())
            rows.add(
                    row(
                            Kind.BOUNDARY,
                            r.boundaries().indexOf(v),
                            v.stationId(),
                            v.direction(),
                            v.at()));
        for (var v : r.neutralSections())
            rows.add(
                    row(
                            Kind.NEUTRAL,
                            r.neutralSections().indexOf(v),
                            v.direction(),
                            v.from(),
                            v.to(),
                            v.markers().stream()
                                    .map(Object::toString)
                                    .collect(java.util.stream.Collectors.joining(" "))));
        for (var v : r.curves())
            rows.add(
                    row(
                            Kind.CURVE,
                            r.curves().indexOf(v),
                            v.from(),
                            v.to(),
                            v.radius(),
                            v.right()));
        for (var v : r.facilities())
            rows.add(
                    row(
                            Kind.FACILITY,
                            r.facilities().indexOf(v),
                            v.kind(),
                            v.name(),
                            v.from(),
                            v.to()));
        for (var v : r.corrections())
            rows.add(
                    row(
                            Kind.CORRECTION,
                            r.corrections().indexOf(v),
                            v.signalId(),
                            v.at(),
                            v.direction(),
                            v.automatic()));
        for (var v : r.connections()) {
            // A stock-managed BRANCH partition is edited only through the 支 protocol, so its
            // generic CONNECTION/CHOICE rows (including the hidden 00 record) are not listed.
            if (LkjBranches.managed(p, r, v)) continue;
            int ci = r.connections().indexOf(v);
            int def =
                    v.choices().stream()
                            .filter(c -> c.id().equals(v.defaultChoiceId()))
                            .mapToInt(Choice::number)
                            .findFirst()
                            .orElse(0);
            rows.add(
                    row(
                            Kind.CONNECTION,
                            ci,
                            v.previousSignalId(),
                            v.switchSignalId(),
                            v.kind(),
                            def));
            for (var choice : v.choices())
                rows.add(
                        row(
                                Kind.CHOICE,
                                ci * 10000 + v.choices().indexOf(choice),
                                ci + 1,
                                choice.number(),
                                choice.name(),
                                choice.routeId(),
                                choice.entryAt(),
                                choice.direction()));
        }
        for (var v : r.combinations())
            rows.add(row(Kind.COMBINATION, r.combinations().indexOf(v), v.switchSignalId(),
                    v.branchChoiceId(), v.sidingChoiceId(), v.routeId(), v.entryAt(), v.direction()));
        // Branch rows are listed per stock and never include the hidden number-0 continuation.
        int branchIndex = 0;
        for (var track : r.tracks()) {
            var exitAt =
                    r.signals().stream()
                            .filter(signal -> signal.id().equals(track.exitSignalId()))
                            .map(Signal::at)
                            .findFirst()
                            .orElse(null);
            for (var choice : LkjBranchEdits.positive(p, track.id())) {
                var target = p.route(choice.routeId()).orElse(null);
                String journey =
                        target == null
                                ? ""
                                : p.journeyFor(target.id())
                                        .map(j -> Integer.toString(j.number()))
                                        .orElseGet(() -> Integer.toString(target.number()));
                rows.add(
                        row(
                                Kind.BRANCH,
                                branchIndex++,
                                track.id(),
                                choice.id(),
                                choice.number(),
                                journey,
                                target == null ? "" : target.lineDirection().name(),
                                signalId(target, track.stationId(), choice),
                                exitAt,
                                LkjBranches.describe(p, track.stationId(), choice)));
            }
        }
        return List.copyOf(rows);
    }

    /** The target signal identity read back from the stored coordinate and kept number. */
    private static String signalId(Route target, UUID stationId, Choice choice) {
        if (target == null) return "";
        var candidates = LkjBranches.at(target, stationId, choice.entryAt());
        return LkjBranches.named(candidates, choice.name())
                .or(() -> candidates.size() == 1 ? Optional.of(candidates.getFirst()) : Optional.empty())
                .map(signal -> signal.id().toString())
                .orElse("");
    }

    private static Row row(Kind kind, int index, Object... values) {
        var list = Arrays.stream(values).map(v -> Objects.toString(v, "")).toList();
        return new Row(kind, index, kind.label + " · " + String.join(" / ", list), list);
    }

    private static String stationNumber(Project p, UUID id) {
        return p.stations().stream()
                .filter(s -> s.id().equals(id))
                .map(s -> "" + s.number())
                .findFirst()
                .orElse("");
    }

    private static String signalNumber(Route r, UUID id) {
        return r.signals().stream()
                .filter(s -> s.id().equals(id))
                .map(Signal::number)
                .findFirst()
                .orElse("无效引用");
    }

    private static UUID station(Project p, String value) {
        if (value.isBlank()) return null;
        UUID id = UUID.fromString(value);
        if (p.stations().stream().noneMatch(s -> s.id().equals(id)))
            throw new IllegalArgumentException("车站引用无效");
        return id;
    }

    private static UUID signal(Route r, String value) {
        UUID id = UUID.fromString(value);
        if (r.signals().stream().noneMatch(s -> s.id().equals(id)))
            throw new IllegalArgumentException("信号机不属于当前径路");
        return id;
    }

    private static UUID optionalSignal(Route r, String value) {
        return value.isBlank() ? null : signal(r, value);
    }

    private static UUID optionalId(String value) {
        return value.isBlank() ? null : UUID.fromString(value);
    }

    public static Project range(Project p, UUID route, String start, String end, boolean included) {
        throw new IllegalArgumentException("编译包含整个工程，起止站在导入时确定");
    }

    public static Project edit(Project p, UUID route, Kind kind, int index, List<String> v) {
        // A branch row carries its own identity-based protocol: only the leading target fields are
        // submitted, while the listed row also holds read-only display columns.
        if (kind != Kind.BRANCH && v.size() != kind.fields.size())
            throw new IllegalArgumentException("字段数量不匹配");
        if (kind == Kind.BRANCH && v.size() < 6)
            throw new IllegalArgumentException("支线字段数量不匹配");
        if (kind == Kind.ROUTE) {
            int number =
                    v.get(0).isBlank()
                            ? p.journeys().stream().mapToInt(Journey::number).max().orElse(0) + 1
                            : Integer.parseInt(v.get(0));
            Route old = index < 0 ? null : p.routes().get(index);
            UUID id = old == null ? UUID.randomUUID() : old.id();
            var b = old == null ? new Builder(id) : new Builder(old);
            b.number = number;
            b.name = v.get(1);
            b.length = d(v, 2);
            b.direction = Direction.valueOf(v.get(3));
            var routes = new ArrayList<>(p.routes());
            if (old == null) routes.add(b.build());
            else routes.set(index, b.build());
            var journeys = new ArrayList<>(p.journeys());
            if (old == null) journeys.add(new Journey(b.journeyId, number, b.name, null, id));
            else {
                var journey = p.journeyFor(old.id()).orElseThrow();
                journeys.set(journeys.indexOf(journey), new Journey(journey.id(), number, b.name,
                        journey.upRouteId(), journey.downRouteId()));
            }
            return new Project(p.id(), p.name(), p.outputDirectory(), p.stations(), routes, journeys);
        }
        var r = find(p, route);
        var b = new Builder(r);
        var stations = new ArrayList<>(p.stations());
        switch (kind) {
            case TRACK -> {
                var old = index < 0 ? null : r.tracks().get(index);
                int number = v.get(1).isBlank()
                        ? b.tracks.stream().mapToInt(Track::number).max().orElse(0) + 1
                        : Integer.parseInt(v.get(1));
                UUID stock = old == null ? UUID.randomUUID() : old.stockId();
                var stockPath = old == null || old.pathRouteId() == null ? r : find(p, old.pathRouteId());
                set(b.tracks, index, new Track(old == null ? UUID.randomUUID() : old.id(), stock,
                        Objects.requireNonNull(station(p, v.get(0)), "请选择车站"), number, v.get(2),
                        old != null && old.mainLine(), optionalSignal(r, v.get(4)), optionalSignal(stockPath, v.get(5)),
                        optionalSignal(r, v.get(6)), optional(v, 7), optional(v, 8), optional(v, 9),
                        optional(v, 10), optional(v, 11), optional(v, 12), optional(v, 13), old == null ? r.id() : old.pathRouteId()));
            }
            case STATION -> {
                UUID sid = index < 0 ? UUID.randomUUID() : r.stations().get(index).stationId();
                int number =
                        v.get(0).isBlank()
                                ? stations.stream().mapToInt(Station::number).max().orElse(0) + 1
                                : Integer.parseInt(v.get(0));
                var same = stations.stream().filter(s -> s.number() == number).findFirst();
                if (index < 0 && same.isPresent()) sid = same.get().id();
                UUID finalId = sid;
                stations.removeIf(s -> s.id().equals(finalId));
                stations.add(new Station(sid, number, v.get(1)));
                UUID alignmentId = index < 0 || r.stations().get(index).alignmentAt() != d(v, 3)
                        ? null : r.stations().get(index).alignmentSignalId();
                set(b.stations, index, new StationPoint(sid, d(v, 2), d(v, 3), alignmentId));
            }
            case MILEAGE ->
                    set(
                            b.mileage,
                            index,
                            new Mileage(d(v, 0), d(v, 1), d(v, 2), Integer.parseInt(v.get(3))));
            case GRADE -> set(b.grades, index, new Grade(d(v, 0), d(v, 1), d(v, 2)));
            case LIMIT -> set(b.limits, index, new SpeedLimit(d(v, 0), d(v, 1), d(v, 2)));
            case SIGNAL ->
                    set(
                            b.signals,
                            index,
                            new Signal(
                                    index < 0 ? UUID.randomUUID() : r.signals().get(index).id(),
                                    v.get(0),
                                    SignalKind.valueOf(v.get(1)),
                                    Direction.valueOf(v.get(2)),
                                    d(v, 3),
                                    SignalKind.valueOf(v.get(1)) == SignalKind.BLOCK ? null : station(p, v.get(4))));
            case BOUNDARY ->
                    set(
                            b.boundaries,
                            index,
                            new Boundary(
                                    index < 0 ? UUID.randomUUID() : r.boundaries().get(index).id(),
                                    Objects.requireNonNull(station(p, v.get(0)), "请选择车站"),
                                    Direction.valueOf(v.get(1)),
                                    d(v, 2)));
            case NEUTRAL ->
                    set(
                            b.neutral,
                            index,
                            new NeutralSection(
                                    index < 0
                                            ? UUID.randomUUID()
                                            : r.neutralSections().get(index).id(),
                                    Direction.valueOf(v.get(0)),
                                    optional(v, 1),
                                    optional(v, 2),
                                    v.get(3).isBlank()
                                            ? List.of()
                                            : Arrays.stream(v.get(3).strip().split("\\s+"))
                                                    .map(Double::parseDouble)
                                                    .toList()));
            case CURVE ->
                    set(
                            b.curves,
                            index,
                            new Curve(
                                    index < 0 ? UUID.randomUUID() : r.curves().get(index).id(),
                                    d(v, 0),
                                    d(v, 1),
                                    d(v, 2),
                                    booleanValue(v.get(3))));
            case FACILITY ->
                    set(
                            b.facilities,
                            index,
                            new Facility(
                                    index < 0 ? UUID.randomUUID() : r.facilities().get(index).id(),
                                    FacilityKind.valueOf(v.get(0)),
                                    v.get(1),
                                    d(v, 2),
                                    d(v, 3)));
            case CORRECTION ->
                    set(
                            b.corrections,
                            index,
                            new Correction(
                                    index < 0 ? UUID.randomUUID() : r.corrections().get(index).id(),
                                    signal(r, v.get(0)),
                                    d(v, 1),
                                    Direction.valueOf(v.get(2)),
                                    booleanValue(v.get(3))));
            case COMBINATION -> {
                UUID target = UUID.fromString(v.get(3));
                var targetRoute = p.route(target).orElseThrow(() -> new IllegalArgumentException("目标径路不存在"));
                set(b.combinations, index, new CombinedChoice(signal(r, v.get(0)),
                        UUID.fromString(v.get(1)), UUID.fromString(v.get(2)), target, d(v, 4), targetRoute.direction()));
            }
            case BRANCH -> {
                // Branch rows address their source stock and option by identity, so a Shift
                // selection can bind the same confirmed target to several stocks in one request.
                UUID trackId = UUID.fromString(v.get(0));
                UUID choiceId = v.get(1).isBlank() ? null : UUID.fromString(v.get(1));
                var draft =
                        new LkjBranchEdits.Draft(
                                v.get(2),
                                v.get(3),
                                v.get(4),
                                v.get(5).isBlank() ? null : UUID.fromString(v.get(5)));
                var result =
                        choiceId == null
                                ? LkjBranchEdits.apply(p, route, List.of(trackId), draft)
                                : LkjBranchEdits.update(p, route, trackId, choiceId, draft);
                if (!result.accepted()) throw new IllegalArgumentException(result.problem());
                return result.project();
            }
            case CONNECTION -> {
                var old = index < 0 ? null : r.connections().get(index);
                requireUnmanaged(p, r, old, "分支分区");
                // Creating or converting a BRANCH at a stock's own exit signal would bypass the 支
                // protocol and could leave a hidden, uneditable empty partition; refuse both the
                // new-record (index < 0) and the conversion case.
                if (ChoiceKind.valueOf(v.get(2)) == ChoiceKind.BRANCH
                        && LkjBranches.hasStockAt(p, r, optionalSignalQuietly(r, v.get(1))))
                    throw new IllegalArgumentException("请用支线功能为股道出站信号机建立支线");
                var choices = old == null ? List.<Choice>of() : old.choices();
                int def = Integer.parseInt(v.get(3));
                UUID defaultId =
                        choices.stream()
                                .filter(c -> c.number() == def)
                                .map(Choice::id)
                                .findFirst()
                                .orElse(null);
                set(
                        b.connections,
                        index,
                        new Connection(
                                old == null ? UUID.randomUUID() : old.id(),
                                signal(r, v.get(0)),
                                signal(r, v.get(1)),
                                ChoiceKind.valueOf(v.get(2)),
                                defaultId,
                                choices));
            }
            case CHOICE -> {
                int ci = Integer.parseInt(v.get(0)) - 1;
                var connection = b.connections.get(ci);
                requireUnmanaged(p, r, connection, "支线选项");
                var choices = new ArrayList<>(connection.choices());
                int ix = index < 0 ? -1 : index % 10000;
                if (index >= 0 && index / 10000 != ci)
                    throw new IllegalArgumentException("不能移动已有选项所属分区");
                int number =
                        v.get(1).isBlank()
                                ? choices.stream().mapToInt(Choice::number).max().orElse(0) + 1
                                : Integer.parseInt(v.get(1));
                var targetRoute = p.route(UUID.fromString(v.get(3)))
                        .orElseThrow(() -> new IllegalArgumentException("目标径路不存在"));
                var choice =
                        new Choice(
                                ix < 0 ? UUID.randomUUID() : choices.get(ix).id(),
                                number,
                                v.get(2),
                                targetRoute.id(),
                                d(v, 4),
                                Direction.valueOf(v.get(5)));
                set(choices, ix, choice);
                b.connections.set(
                        ci,
                        new Connection(
                                connection.id(),
                                connection.previousSignalId(),
                                connection.switchSignalId(),
                                connection.kind(),
                                connection.defaultChoiceId() == null
                                        ? choice.id()
                                        : connection.defaultChoiceId(),
                                choices));
            }
            default -> throw new IllegalArgumentException("记录类型无效");
        }
        return project(p, stations, replace(p.routes(), route, b.build()));
    }

    public static Project delete(Project p, UUID route, Kind kind, int index) {
        if (kind == Kind.ROUTE) {
            var routes = new ArrayList<>(p.routes());
            routes.remove(index);
            var removed = p.routes().get(index);
            var journeys = p.journeys().stream().map(j -> new Journey(j.id(), j.number(), j.name(),
                    removed.id().equals(j.upRouteId()) ? null : j.upRouteId(),
                    removed.id().equals(j.downRouteId()) ? null : j.downRouteId())).toList();
            return new Project(p.id(), p.name(), p.outputDirectory(), p.stations(), routes, journeys);
        }
        if (kind == Kind.BRANCH) {
            // The listed branch index addresses one row of this snapshot; deleting it goes through
            // the branch protocol so the hidden 00 continuation can never be removed.
            var row = rows(p, route).stream()
                    .filter(value -> value.kind() == Kind.BRANCH && value.index() == index)
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("支线记录已失效，请重新选择"));
            var result = LkjBranchEdits.delete(
                    p, route, UUID.fromString(row.values().get(0)),
                    UUID.fromString(row.values().get(1)));
            if (!result.accepted()) throw new IllegalArgumentException(result.problem());
            return result.project();
        }
        var target = find(p, route);
        var b = new Builder(target);
        switch (kind) {
            case TRACK -> b.tracks.remove(index);
            case STATION -> b.stations.remove(index);
            case MILEAGE -> b.mileage.remove(index);
            case GRADE -> b.grades.remove(index);
            case LIMIT -> b.limits.remove(index);
            case SIGNAL -> b.signals.remove(index);
            case BOUNDARY -> b.boundaries.remove(index);
            case NEUTRAL -> b.neutral.remove(index);
            case CURVE -> b.curves.remove(index);
            case FACILITY -> b.facilities.remove(index);
            case CORRECTION -> b.corrections.remove(index);
            case COMBINATION -> b.combinations.remove(index);
            case CONNECTION -> {
                requireUnmanaged(p, target, index < 0 || index >= b.connections.size()
                        ? null : b.connections.get(index), "分支分区");
                b.connections.remove(index);
            }
            case CHOICE -> {
                int ci = index / 10000;
                var c = b.connections.get(ci);
                requireUnmanaged(p, target, c, "支线选项");
                var choices = new ArrayList<>(c.choices());
                choices.remove(index % 10000);
                b.connections.set(
                        ci,
                        new Connection(
                                c.id(),
                                c.previousSignalId(),
                                c.switchSignalId(),
                                c.kind(),
                                c.defaultChoiceId(),
                                choices));
            }
            default -> throw new IllegalArgumentException();
        }
        return project(p, p.stations(), replace(p.routes(), route, b.build()));
    }

    /** A stock-managed branch may only be changed through the 支 protocol. */
    private static void requireUnmanaged(Project p, Route route, Connection connection, String what) {
        if (connection != null && LkjBranches.managed(p, route, connection))
            throw new IllegalArgumentException(what + "属于股道支线，请使用支线功能编辑");
    }

    private static Signal optionalSignalQuietly(Route route, String value) {
        try {
            UUID id = UUID.fromString(value);
            return route.signals().stream().filter(signal -> signal.id().equals(id))
                    .findFirst().orElse(null);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static boolean booleanValue(String value) {
        if (!value.equals("true") && !value.equals("false"))
            throw new IllegalArgumentException("布尔字段请填写 true 或 false");
        return Boolean.parseBoolean(value);
    }

    private static double d(List<String> v, int i) {
        double d = Double.parseDouble(v.get(i));
        if (!Double.isFinite(d)) throw new IllegalArgumentException("请填写有限数值");
        return d;
    }

    private static Double optional(List<String> v, int i) {
        return v.get(i).isBlank() ? null : d(v, i);
    }

    private static <T> void set(List<T> list, int index, T value) {
        if (index < 0) list.add(value);
        else list.set(index, value);
    }

    private static Route find(Project p, UUID id) {
        return p.routes().stream()
                .filter(r -> r.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("请先选择交路"));
    }

    private static List<Route> replace(List<Route> routes, UUID id, Route value) {
        return routes.stream().map(r -> r.id().equals(id) ? value : r).toList();
    }

    private static Project project(Project p, List<Station> s, List<Route> r) {
        return new Project(p.id(), p.name(), p.outputDirectory(), s, r, p.journeys());
    }

    private static final class Builder {
        UUID id, start, end, journeyId, lineId;
        LineDirection lineDirection = LineDirection.DOWN;
        String lineName = "";
        int number;
        String name = "";
        double length;
        Direction direction = Direction.FORWARD;
        List<Mileage> mileage = new ArrayList<>();
        List<Grade> grades = new ArrayList<>();
        List<SpeedLimit> limits = new ArrayList<>();
        List<Signal> signals = new ArrayList<>();
        List<StationPoint> stations = new ArrayList<>();
        List<Boundary> boundaries = new ArrayList<>();
        List<NeutralSection> neutral = new ArrayList<>();
        List<Curve> curves = new ArrayList<>();
        List<Facility> facilities = new ArrayList<>();
        List<Correction> corrections = new ArrayList<>();
        List<Connection> connections = new ArrayList<>();
        List<Track> tracks = new ArrayList<>();
        List<CombinedChoice> combinations = new ArrayList<>();

        Builder(UUID id) {
            this.id = id;
            journeyId = id;
            lineId = id;
        }

        Builder(Route r) {
            id = r.id();
            journeyId = r.journeyId();
            lineId = r.lineId();
            lineDirection = r.lineDirection();
            lineName = r.lineName();
            tracks.addAll(r.tracks());
            combinations.addAll(r.combinations());
            number = r.number();
            name = r.name();
            length = r.length();
            direction = r.direction();
            start = r.startStationId();
            end = r.endStationId();
            mileage.addAll(r.mileage());
            grades.addAll(r.grades());
            limits.addAll(r.limits());
            signals.addAll(r.signals());
            stations.addAll(r.stations());
            boundaries.addAll(r.boundaries());
            neutral.addAll(r.neutralSections());
            curves.addAll(r.curves());
            facilities.addAll(r.facilities());
            corrections.addAll(r.corrections());
            connections.addAll(r.connections());
        }

        Route build() {
            return new Route(
                    id,
                    number,
                    name,
                    length,
                    direction,
                    start,
                    end,
                    mileage,
                    grades,
                    limits,
                    signals,
                    stations,
                    boundaries,
                    neutral,
                    curves,
                    facilities,
                    corrections,
                    connections, journeyId, lineDirection, lineId, lineName, tracks, combinations);
        }
    }
}
