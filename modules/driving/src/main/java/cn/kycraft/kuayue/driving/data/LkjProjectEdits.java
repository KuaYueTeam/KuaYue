package cn.kycraft.kuayue.driving.data;

import static cn.kycraft.kuayue.driving.data.LkjData.*;

import java.util.*;

/** Form operations use typed records. Numbers are assigned once and references retain UUIDs. */
public final class LkjProjectEdits {
    private LkjProjectEdits() {}

    public enum Kind {
        ROUTE("交路"),
        STATION("车站"),
        TRACK("股道"),
        MILEAGE("里程"),
        GRADE("坡段"),
        LIMIT("限速"),
        SIGNAL("信号机"),
        BOUNDARY("站界"),
        NEUTRAL("分相"),
        CURVE("平面曲线"),
        FACILITY("工务"),
        CORRECTION("校正点"),
        COMBINATION("支线侧线组合"),
        CONNECTION("分支分区"),
        CHOICE("支线/侧线"),
        BRANCH("支线");
        public final String label;

        Kind(String label) {
            this.label = label;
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
        for (int i = 0; i < r.stations().size(); i++) {
            var s = r.stations().get(i);
            var st =
                    p.stations().stream()
                            .filter(v -> v.id().equals(s.stationId()))
                            .findFirst()
                            .orElse(null);
            if (st == null) continue;
            rows.add(row(Kind.STATION, i, st.number(), st.name(), s.at(), s.alignmentAt()));
        }
        for (int i = 0; i < r.tracks().size(); i++) {
            var v = r.tracks().get(i);
            rows.add(
                    row(
                            Kind.TRACK,
                            i,
                            v.stationId(),
                            v.number(),
                            v.name(),
                            v.mainLine(),
                            v.entrySignalId(),
                            v.exitSignalId(),
                            v.mainExitSignalId(),
                            v.entryTurnoutAt(),
                            v.exitTurnoutAt(),
                            v.entryDistance(),
                            v.exitDistance(),
                            v.correctionDistance(),
                            v.from(),
                            v.to()));
        }
        for (int i = 0; i < r.mileage().size(); i++) {
            var v = r.mileage().get(i);
            rows.add(row(Kind.MILEAGE, i, v.from(), v.to(), v.kilometreAtFrom(), v.sign()));
        }
        for (int i = 0; i < r.grades().size(); i++) {
            var v = r.grades().get(i);
            rows.add(row(Kind.GRADE, i, v.from(), v.to(), v.perMille()));
        }
        for (int i = 0; i < r.limits().size(); i++) {
            var v = r.limits().get(i);
            rows.add(row(Kind.LIMIT, i, v.from(), v.to(), v.kmh()));
        }
        for (int i = 0; i < r.signals().size(); i++) {
            var v = r.signals().get(i);
            rows.add(
                    row(
                            Kind.SIGNAL,
                            i,
                            v.number(),
                            v.kind(),
                            v.direction(),
                            v.at(),
                            v.stationId(),
                            r.corrections().stream().anyMatch(c -> c.signalId().equals(v.id()) && c.automatic()),
                            v.huAdvance()));
        }
        for (int i = 0; i < r.boundaries().size(); i++) {
            var v = r.boundaries().get(i);
            rows.add(row(Kind.BOUNDARY, i, v.stationId(), v.direction(), v.at()));
        }
        for (int i = 0; i < r.neutralSections().size(); i++) {
            var v = r.neutralSections().get(i);
            rows.add(
                    row(
                            Kind.NEUTRAL,
                            i,
                            v.direction(),
                            v.from(),
                            v.to(),
                            v.markers().stream()
                                    .map(Object::toString)
                                    .collect(java.util.stream.Collectors.joining(" "))));
        }
        for (int i = 0; i < r.curves().size(); i++) {
            var v = r.curves().get(i);
            rows.add(row(Kind.CURVE, i, v.from(), v.to(), v.radius(), v.right()));
        }
        for (int i = 0; i < r.facilities().size(); i++) {
            var v = r.facilities().get(i);
            rows.add(row(Kind.FACILITY, i, v.kind(), v.name(), v.from(), v.to()));
        }
        for (int i = 0; i < r.corrections().size(); i++) {
            var v = r.corrections().get(i);
            rows.add(
                    row(
                            Kind.CORRECTION,
                            i,
                            v.signalId(),
                            v.at(),
                            v.direction(),
                            v.automatic()));
        }
        for (int ci = 0; ci < r.connections().size(); ci++) {
            var v = r.connections().get(ci);
            // A stock-managed BRANCH partition is edited only through the 支 protocol, so its
            // generic CONNECTION/CHOICE rows (including the hidden 00 record) are not listed.
            if (LkjBranches.managed(p, r, v)) continue;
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
            for (int chi = 0; chi < v.choices().size(); chi++) {
                var choice = v.choices().get(chi);
                rows.add(
                        row(
                                Kind.CHOICE,
                                ci * 10000 + chi,
                                ci + 1,
                                choice.number(),
                                choice.name(),
                                choice.routeId(),
                                choice.entryAt(),
                                choice.direction()));
            }
        }
        for (int i = 0; i < r.combinations().size(); i++) {
            var v = r.combinations().get(i);
            rows.add(
                    row(
                            Kind.COMBINATION,
                            i,
                            v.switchSignalId(),
                            v.branchChoiceId(),
                            v.sidingChoiceId(),
                            v.routeId(),
                            v.entryAt(),
                            v.direction()));
        }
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
        return LkjBranches.targetSignal(target, stationId, choice)
                .map(signal -> signal.id().toString())
                .orElse("");
    }

    private static Row row(Kind kind, int index, Object... values) {
        var list = Arrays.stream(values).map(v -> Objects.toString(v, "")).toList();
        return new Row(kind, index, kind.label + " · " + String.join(" / ", list), list);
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

    private static final int MAX_NUMBER = 99_999_999;

    /** Allocate after the current high water mark without renumbering any existing entry. */
    public static int nextNumber(Project p) {
        int max = p.journeys().stream().mapToInt(Journey::number).max().orElse(0);
        return availableAfter(p, max);
    }

    /** Prefer the adjacent number but never take another journey's number. */
    public static int availableAfter(Project p, int number) {
        var used = new HashSet<Integer>();
        for (var j : p.journeys()) used.add(j.number());
        int next = number;
        do {
            next = next >= MAX_NUMBER ? 1 : next + 1;
            if (!used.contains(next) && next != number) return next;
        } while (next != number);
        throw new IllegalArgumentException("没有可用的交路号");
    }

    private static int parseNumber(String text) {
        if (!text.strip().matches("[0-9]{1,8}") || Integer.parseInt(text.strip()) == 0)
            throw new IllegalArgumentException("交路号须为 1 至 8 位正整数");
        return Integer.parseInt(text.strip());
    }

    /** Both numbers change atomically. Blank disables export but keeps reverse edits and UUIDs. */
    public static Project renumber(Project p, UUID normalId, String normal, String reverse) {
        var base = p.journey(normalId).filter(j -> !j.reverse()).orElseThrow(
                () -> new IllegalArgumentException("请重新选择正向交路"));
        var pair = p.reverseOf(normalId).orElse(null);
        int a = parseNumber(normal);
        int b = reverse.isBlank() ? 0 : parseNumber(reverse);
        if (pair == null && b != 0) throw new IllegalArgumentException("本交路无独立的反向径路");
        if (a == b) throw new IllegalArgumentException("正反向交路号不能相同");
        for (var j : p.journeys()) {
            if (j == base || j == pair || j.inactive()) continue;
            if (j.number() == a || j.number() == b)
                throw new IllegalArgumentException("交路号 " + j.number() + " 已使用");
        }
        var numbers = new HashMap<UUID, Integer>();
        numbers.put(base.id(), a);
        if (pair != null) numbers.put(pair.id(), b);
        var journeys = p.journeys().stream().map(j -> !numbers.containsKey(j.id()) ? j
                : new Journey(j.id(), numbers.get(j.id()), j.name(), j.upRouteId(), j.downRouteId(),
                        j.reverseOf())).toList();
        var routes = p.routes().stream().map(r -> numbers.containsKey(r.journeyId())
                && r.number() != numbers.get(r.journeyId()) ? r.withNumber(numbers.get(r.journeyId())) : r).toList();
        return new Project(p.id(), p.name(), p.outputDirectory(), p.stations(), routes, journeys,
                p.surveyEdits(), p.survey());
    }

    public static Project edit(Project p, UUID route, Kind kind, int index, Map<String, String> fields) {
        return edit(p, route, new LkjRecordSchema.Edit(kind, index,
                LkjRecordSchema.parse(kind, fields)));
    }

    public static Project edit(Project p, UUID route, LkjRecordSchema.Edit operation) {
        Kind kind = operation.kind();
        int index = operation.index();
        var v = operation.draft();
        if (kind == Kind.ROUTE) {
            Route old = index < 0 ? null : p.routes().get(index);
            int number = v.text("number").isBlank() ? (old == null ? nextNumber(p) : old.number())
                    : parseNumber(v.text("number"));
            UUID id = old == null ? UUID.randomUUID() : old.id();
            var b = old == null ? new Builder(id) : new Builder(old);
            b.number = number;
            b.name = v.text("name");
            b.length = v.number("length");
            b.direction = v.enumeration("direction", Direction.class);
            var routes = new ArrayList<>(p.routes());
            var journeys = new ArrayList<>(p.journeys());
            if (old == null) {
                if (journeys.stream().anyMatch(j -> j.number() == number))
                    throw new IllegalArgumentException("交路号 " + number + " 已使用");
                // A hand-written entry has no survey yet. Its reverse is independently editable.
                var reverse = new Builder(UUID.randomUUID());
                reverse.lineId = b.lineId;
                reverse.lineDirection = LineDirection.UP;
                reverse.number = availableAfter(p, number);
                reverse.name = b.name;
                reverse.length = b.length;
                routes.add(reverse.build());
                routes.add(b.build());
                journeys.add(new Journey(b.journeyId, number, b.name, null, id));
                journeys.add(new Journey(reverse.journeyId, reverse.number, b.name,
                        reverse.id, null, b.journeyId));
                return new Project(p.id(), p.name(), p.outputDirectory(), p.stations(), routes, journeys,
                        p.surveyEdits(), p.survey());
            }
            var replacement = b.build();
            routes.set(index, replacement);
            var journey = p.journeyFor(old.id()).orElseThrow();
            journeys.set(journeys.indexOf(journey), new Journey(journey.id(), number, b.name,
                    journey.upRouteId(), journey.downRouteId(), journey.reverseOf()));
            var edited = new Project(p.id(), p.name(), p.outputDirectory(), p.stations(), routes, journeys,
                    LkjSurveyEdits.changed(p, old, replacement), p.survey());
            var normal = journey.reverse() ? p.journey(journey.reverseOf()).orElseThrow() : journey;
            var pair = p.reverseOf(normal.id()).orElse(null);
            String reverse = pair == null || pair.inactive() ? "" : Integer.toString(pair.number());
            return renumber(edited, normal.id(), Integer.toString(journey.reverse() ? normal.number() : number),
                    journey.reverse() ? Integer.toString(number) : reverse);
        }
        var r = find(p, route);
        var b = new Builder(r);
        var stations = new ArrayList<>(p.stations());
        switch (kind) {
            case TRACK -> {
                var old = index < 0 ? null : r.tracks().get(index);
                int number = v.text("number").isBlank()
                        ? b.tracks.stream().mapToInt(Track::number).max().orElse(0) + 1
                        : v.integer("number");
                UUID stock = old == null ? UUID.randomUUID() : old.stockId();
                var stockPath = old == null || old.pathRouteId() == null ? r : find(p, old.pathRouteId());
                set(b.tracks, index, new Track(old == null ? UUID.randomUUID() : old.id(), stock,
                        Objects.requireNonNull(station(p, v.text("station")), "请选择车站"), number, v.text("name"),
                        old != null && old.mainLine(), optionalSignal(r, v.text("entrySignal")), optionalSignal(stockPath, v.text("exitSignal")),
                        optionalSignal(r, v.text("mainExitSignal")), v.number("entryTurnoutAt"), v.number("exitTurnoutAt"), v.number("entryDistance"),
                        v.number("exitDistance"), v.number("correctionDistance"), v.number("from"), v.number("to"), old == null ? r.id() : old.pathRouteId()));
            }
            case STATION -> {
                UUID sid = index < 0 ? UUID.randomUUID() : r.stations().get(index).stationId();
                int number =
                        v.text("number").isBlank()
                                ? stations.stream().mapToInt(Station::number).max().orElse(0) + 1
                                : v.integer("number");
                var same = stations.stream().filter(s -> s.number() == number).findFirst();
                if (index < 0 && same.isPresent()) sid = same.get().id();
                UUID finalId = sid;
                stations.removeIf(s -> s.id().equals(finalId));
                stations.add(new Station(sid, number, v.text("name")));
                UUID alignmentId = index < 0 || r.stations().get(index).alignmentAt() != v.number("alignmentAt")
                        ? null : r.stations().get(index).alignmentSignalId();
                set(b.stations, index, new StationPoint(sid, v.number("at"), v.number("alignmentAt"), alignmentId));
            }
            case MILEAGE ->
                    set(
                            b.mileage,
                            index,
                            new Mileage(v.number("from"), v.number("to"), v.number("kilometreAtFrom"), v.integer("sign")));
            case GRADE -> set(b.grades, index, new Grade(v.number("from"), v.number("to"), v.number("perMille")));
            case LIMIT -> set(b.limits, index, new SpeedLimit(v.number("from"), v.number("to"), v.number("kmh")));
            case SIGNAL -> {
                var old = index < 0 ? null : r.signals().get(index);
                var type = v.enumeration("kind", SignalKind.class);
                var next = new Signal(old == null ? UUID.randomUUID() : old.id(), v.text("number"), type,
                        v.enumeration("direction", Direction.class), v.number("at"),
                        type == SignalKind.BLOCK ? null : station(p, v.text("station")),
                        old == null ? null : old.sourceSignalId(), v.enumeration("huAdvance", HuAdvance.class));
                set(b.signals, index, next);
                signalCorrection(b, old, next, v.bool("automatic"));
            }
            case BOUNDARY ->
                    set(
                            b.boundaries,
                            index,
                            new Boundary(
                                    index < 0 ? UUID.randomUUID() : r.boundaries().get(index).id(),
                                    Objects.requireNonNull(station(p, v.text("station")), "请选择车站"),
                                    v.enumeration("direction", Direction.class),
                                    v.number("at")));
            case NEUTRAL ->
                    set(
                            b.neutral,
                            index,
                            new NeutralSection(
                                    index < 0
                                            ? UUID.randomUUID()
                                            : r.neutralSections().get(index).id(),
                                    v.enumeration("direction", Direction.class),
                                    v.number("from"),
                                    v.number("to"),
                                    v.numbers("markers")));
            case CURVE ->
                    set(
                            b.curves,
                            index,
                            new Curve(
                                    index < 0 ? UUID.randomUUID() : r.curves().get(index).id(),
                                    v.number("from"),
                                    v.number("to"),
                                    v.number("radius"),
                                    v.bool("right")));
            case FACILITY ->
                    set(
                            b.facilities,
                            index,
                            new Facility(
                                    index < 0 ? UUID.randomUUID() : r.facilities().get(index).id(),
                                    v.enumeration("kind", FacilityKind.class),
                                    v.text("name"),
                                    v.number("from"),
                                    v.number("to")));
            case CORRECTION ->
                    set(
                            b.corrections,
                            index,
                            new Correction(
                                    index < 0 ? UUID.randomUUID() : r.corrections().get(index).id(),
                                    signal(r, v.text("signal")),
                                    v.number("at"),
                                    v.enumeration("direction", Direction.class),
                                    v.bool("automatic")));
            case COMBINATION -> {
                UUID target = v.identity("route");
                var targetRoute = p.route(target).orElseThrow(() -> new IllegalArgumentException("目标径路不存在"));
                set(b.combinations, index, new CombinedChoice(signal(r, v.text("switchSignal")),
                        v.identity("branchChoice"), v.identity("sidingChoice"), target, v.number("entryAt"), targetRoute.direction()));
            }
            case BRANCH -> {
                // Branch rows address their source stock and option by identity, so a Shift
                // selection can bind the same confirmed target to several stocks in one request.
                UUID trackId = v.identity("track");
                UUID choiceId = v.text("choice").isBlank() ? null : v.identity("choice");
                var draft =
                        new LkjBranchEdits.Draft(
                                v.text("number"),
                                v.text("journey"),
                                v.text("direction"),
                                v.text("signal").isBlank() ? null : v.identity("signal"));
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
                if (v.enumeration("kind", ChoiceKind.class) == ChoiceKind.BRANCH
                        && LkjBranches.hasStockAt(p, r, optionalSignalQuietly(r, v.text("switchSignal"))))
                    throw new IllegalArgumentException("请用支线功能为股道出站信号机建立支线");
                var choices = old == null ? List.<Choice>of() : old.choices();
                int def = v.integer("defaultNumber");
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
                                signal(r, v.text("previousSignal")),
                                signal(r, v.text("switchSignal")),
                                v.enumeration("kind", ChoiceKind.class),
                                defaultId,
                                choices));
            }
            case CHOICE -> {
                int ci = v.integer("connection") - 1;
                var connection = b.connections.get(ci);
                requireUnmanaged(p, r, connection, "支线选项");
                var choices = new ArrayList<>(connection.choices());
                int ix = index < 0 ? -1 : index % 10000;
                if (index >= 0 && index / 10000 != ci)
                    throw new IllegalArgumentException("不能移动已有选项所属分区");
                int number =
                        v.text("number").isBlank()
                                ? connection.kind() == ChoiceKind.TRANSFER ? 0
                                        : choices.stream().mapToInt(Choice::number).max().orElse(0) + 1
                                : v.integer("number");
                var targetRoute = p.route(v.identity("route"))
                        .orElseThrow(() -> new IllegalArgumentException("目标径路不存在"));
                var choice =
                        new Choice(
                                ix < 0 ? UUID.randomUUID() : choices.get(ix).id(),
                                number,
                                v.text("name"),
                                targetRoute.id(),
                                v.number("entryAt"),
                                v.enumeration("direction", Direction.class),
                                LkjSurveyEdits.target(targetRoute, v.number("entryAt"), v.text("name")));
                if (ix >= 0 && number == 0 && choices.get(ix).number() > 0 && connection.kind() == ChoiceKind.BRANCH)
                    return LkjBranchEdits.makeDefault(p, r, connection, choices.get(ix), choice);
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
                                choices, connection.leaving()));
            }
            default -> throw new IllegalArgumentException("记录类型无效");
        }
        return project(p, stations, r, b.build());
    }

    /** The switch edits this route's existing correction records, never the field equipment. */
    private static void signalCorrection(Builder b, Signal old, Signal next, boolean enabled) {
        var points = b.corrections.stream().filter(c -> c.signalId().equals(next.id())).toList();
        if (points.isEmpty()) {
            if (enabled) b.corrections.add(new Correction(UUID.randomUUID(), next.id(),
                    next.at(), next.direction(), true));
            return;
        }
        if (enabled && points.size() > 1 && points.stream().noneMatch(Correction::automatic))
            throw new IllegalArgumentException("该信号机有多个校正点，请在校正点表中选择启用项");
        b.corrections.replaceAll(c -> !c.signalId().equals(next.id()) ? c :
                new Correction(c.id(), next.id(), c.at() == old.at() ? next.at() : c.at(),
                        next.direction(), enabled && (points.size() == 1 || c.automatic())));
    }

    /** Deleting a main entry removes its sidings and paired return path, even when unnumbered. */
    public static Project delete(Project p, UUID route, Kind kind, int index) {
        if (kind == Kind.ROUTE) {
            var removed = p.routes().get(index);
            var ids = new HashSet<UUID>();
            ids.add(removed.id());
            var owner = p.journey(removed.journeyId()).orElse(null);
            if (owner != null && removed.id().equals(owner.routeId(removed.lineDirection()))) {
                // A directional entry owns its siding paths. The paired direction follows
                // the same physical track, even when the reverse is currently unnumbered.
                var pair = p.reverseOf(owner.id()).orElse(null);
                for (var path : p.routes()) {
                    if (path.journeyId().equals(owner.id()) && path.lineDirection() == removed.lineDirection()
                            || pair != null && path.journeyId().equals(pair.id())
                                    && path.lineDirection() == removed.lineDirection().opposite())
                        ids.add(path.id());
                }
            }
            var routes = p.routes().stream().filter(r -> !ids.contains(r.id())).toList();
            var journeys =
                    p.journeys().stream()
                            .map(
                                    j ->
                                            new Journey(
                                                    j.id(),
                                                    j.number(),
                                                    j.name(),
                                                    ids.contains(j.upRouteId())
                                                            ? null
                                                            : j.upRouteId(),
                                                    ids.contains(j.downRouteId())
                                                            ? null
                                                            : j.downRouteId(), j.reverseOf()))
                            .filter(j -> j.upRouteId() != null || j.downRouteId() != null)
                            .toList();
            var cleanedRoutes = new ArrayList<Route>(routes.size());
            for (var r : routes) {
                var removedChoices = new HashSet<UUID>();
                var nextConnections = new ArrayList<Connection>(r.connections().size());
                for (var c : r.connections()) {
                    var kept = new ArrayList<Choice>(c.choices().size());
                    for (var ch : c.choices()) {
                        if (ids.contains(ch.routeId())) removedChoices.add(ch.id());
                        else kept.add(ch);
                    }
                    UUID nextDefault =
                            c.defaultChoiceId() != null && !removedChoices.contains(c.defaultChoiceId())
                                    ? c.defaultChoiceId()
                                    : kept.isEmpty() ? null : kept.getFirst().id();
                    nextConnections.add(
                            new Connection(
                                    c.id(),
                                    c.previousSignalId(),
                                    c.switchSignalId(),
                                    c.kind(),
                                    nextDefault,
                                    kept, c.leaving()));
                }
                var nextCombinations =
                        r.combinations().stream()
                                .filter(
                                        comb ->
                                                !ids.contains(comb.routeId())
                                                        && !removedChoices.contains(
                                                                comb.branchChoiceId())
                                                        && !removedChoices.contains(
                                                                comb.sidingChoiceId()))
                                .toList();
                var nextTracks =
                        r.tracks().stream()
                                .map(
                                        t ->
                                                ids.contains(t.pathRouteId())
                                                        ? new Track(
                                                                t.id(),
                                                                t.stockId(),
                                                                t.stationId(),
                                                                t.number(),
                                                                t.name(),
                                                                t.mainLine(),
                                                                t.entrySignalId(),
                                                                t.exitSignalId(),
                                                                t.mainExitSignalId(),
                                                                t.entryTurnoutAt(),
                                                                t.exitTurnoutAt(),
                                                                t.entryDistance(),
                                                                t.exitDistance(),
                                                                t.correctionDistance(),
                                                                t.from(),
                                                                t.to(),
                                                                null)
                                                        : t)
                                .toList();
                var b = new Builder(r);
                b.connections.clear();
                b.connections.addAll(nextConnections);
                b.combinations.clear();
                b.combinations.addAll(nextCombinations);
                b.tracks.clear();
                b.tracks.addAll(nextTracks);
                cleanedRoutes.add(b.build());
            }
            return new Project(
                    p.id(), p.name(), p.outputDirectory(), p.stations(), cleanedRoutes, journeys,
                    p.surveyEdits().stream().filter(e -> !ids.contains(e.route())).toList(),
                    p.survey().withoutRoutes(ids));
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
            case SIGNAL -> {
                var removed = b.signals.remove(index);
                b.corrections.removeIf(c -> c.signalId().equals(removed.id()));
            }
            case BOUNDARY -> b.boundaries.remove(index);
            case NEUTRAL -> b.neutral.remove(index);
            case CURVE -> b.curves.remove(index);
            case FACILITY -> b.facilities.remove(index);
            case CORRECTION -> b.corrections.remove(index);
            case COMBINATION -> b.combinations.remove(index);
            case CONNECTION -> {
                var removed =
                        index < 0 || index >= b.connections.size()
                                ? null
                                : b.connections.get(index);
                requireUnmanaged(p, target, removed, "分支分区");
                b.connections.remove(index);
                if (removed != null) {
                    var choiceIds = new HashSet<UUID>();
                    for (var ch : removed.choices()) choiceIds.add(ch.id());
                    b.combinations.removeIf(
                            comb ->
                                    choiceIds.contains(comb.branchChoiceId())
                                            || choiceIds.contains(comb.sidingChoiceId()));
                }
            }
            case CHOICE -> {
                int ci = index / 10000;
                var c = b.connections.get(ci);
                requireUnmanaged(p, target, c, "支线选项");
                var choices = new ArrayList<>(c.choices());
                var removedChoice = choices.remove(index % 10000);
                UUID nextDefault =
                        removedChoice.id().equals(c.defaultChoiceId())
                                ? choices.isEmpty() ? null : choices.getFirst().id()
                                : c.defaultChoiceId();
                b.combinations.removeIf(
                        comb ->
                                removedChoice.id().equals(comb.branchChoiceId())
                                        || removedChoice.id().equals(comb.sidingChoiceId()));
                b.connections.set(
                        ci,
                        new Connection(
                                c.id(),
                                c.previousSignalId(),
                                c.switchSignalId(),
                                c.kind(),
                                nextDefault,
                                choices, c.leaving()));
            }
            default -> throw new IllegalArgumentException();
        }
        return project(p, p.stations(), target, b.build());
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

    private static Project project(Project p, List<Station> stations, Route before, Route after) {
        var routes = p.routes().stream().map(r -> r.id().equals(before.id()) ? after : r).toList();
        return new Project(p.id(), p.name(), p.outputDirectory(), stations, routes, p.journeys(),
                LkjSurveyEdits.changed(p, before, after), p.survey());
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
