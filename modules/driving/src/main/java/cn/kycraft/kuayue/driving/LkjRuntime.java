package cn.kycraft.kuayue.driving;

import cn.kycraft.kuayue.driving.data.LkjData;

import java.util.*;

/** Game route interpreter: no world coordinates, rail queries or control handles. */
public final class LkjRuntime {
    public record Piece(UUID routeId, double start, double end, double entry, int direction) {
        public double axis(double at) {
            return start + (at - entry) * direction;
        }

        public double local(double axis) {
            return entry + (axis - start) * direction;
        }

        boolean contains(double at) {
            return at >= start && at <= end;
        }
    }

    public record SignalView(
            UUID id, String number, LkjData.SignalKind kind, double at, double kilometre) {}

    public record Permission(
            UUID connectionId,
            LkjData.ChoiceKind kind,
            double openAt,
            double closeAt,
            List<LkjData.Choice> choices,
            Integer selectedNumber) {
        public Permission {
            choices = List.copyOf(choices);
        }
    }

    public record Mark(
            String kind,
            UUID id,
            String name,
            double from,
            double to,
            Double value,
            boolean incomplete) {}

    public record MileageTick(double at, double kilometre) {}

    public record Snapshot(
            boolean positioned,
            double position,
            double distanceTravelled,
            double kilometre,
            SignalView nextSignal,
            int effectiveBranch,
            int effectiveSiding,
            List<Permission> permissions,
            List<SignalView> signals,
            List<Mark> marks,
            double trainLengthMeters,
            List<MileageTick> mileageTicks) {
        public Snapshot {
            permissions = List.copyOf(permissions);
            signals = List.copyOf(signals);
            marks = List.copyOf(marks);
            mileageTicks = List.copyOf(mileageTicks);
        }
    }

    public record Result(boolean accepted, String reason) {
        public static Result yes() {
            return new Result(true, "");
        }

        public static Result no(String reason) {
            return new Result(false, reason);
        }
    }

    private final LkjData.LoadedData data;
    private LkjNotices notices = new LkjNotices(null);
    private long pathRevision;

    long pathRevision() {
        return pathRevision;
    }

    void notices(LkjNotices orders, boolean freight, java.time.LocalDateTime now) {
        notices = orders;
        orders.update(this, freight, now);
    }

    private List<SignalView> cachedSignals;
    private List<Mark> cachedMarks;
    private LkjRouteGrades cachedGrades;
    private final List<Piece> pieces = new ArrayList<>();
    private final Map<UUID, UUID> choices = new LinkedHashMap<>();
    private final Set<UUID> redSignals = new LinkedHashSet<>();
    private final Set<UUID> handledJoints = new LinkedHashSet<>();
    private final NavigableMap<Long, Double> history = new TreeMap<>();
    private UUID initialRoute, station;
    private double length = Double.NaN, position, distance, previousSpeed, lastDisplacement;
    private long previousTick = Long.MIN_VALUE;
    private boolean positioned;
    private double automaticWindow = 50, manualWindow = 300;

    public LkjRuntime(LkjData.LoadedData data) {
        this.data = Objects.requireNonNull(data);
    }

    public LkjData.LoadedData data() {
        return data;
    }

    public double position() {
        return position;
    }

    public double trainLength() {
        return length;
    }

    public boolean positioned() {
        return positioned;
    }

    public List<Piece> pieces() {
        return List.copyOf(pieces);
    }

    public Map<UUID, UUID> choices() {
        return Map.copyOf(choices);
    }

    public Set<UUID> redSignals() {
        return Set.copyOf(redSignals);
    }

    public UUID initialRoute() {
        return initialRoute;
    }

    public UUID station() {
        return station;
    }

    String departureStationName() {
        for (var stop : data.stations()) if (stop.id().equals(station)) return stop.name();
        return "";
    }

    public double distanceTravelled() {
        return distance;
    }

    public void windows(double automatic, double manual) {
        if (!Double.isFinite(automatic) || automatic < 0 || !Double.isFinite(manual) || manual < 0)
            throw new IllegalArgumentException("correction window");
        automaticWindow = automatic;
        manualWindow = manual;
    }

    public Result configure(
            int routeNumber, int stationNumber, double lengthMeters) {
        return configure(routeNumber, stationNumber, lengthMeters, null);
    }

    /** Explicit source selection; null retains the ordinary unambiguous-journey rule. */
    public Result configure(int routeNumber, int stationNumber, double lengthMeters,
            LkjData.LineDirection lineDirection) {
        var route = (lineDirection == null ? data.route(routeNumber)
                : data.route(routeNumber, lineDirection)).orElse(null);
        var st =
                data.stations().stream()
                        .filter(s -> s.number() == stationNumber)
                        .findFirst()
                        .orElse(null);
        if (route == null
                || st == null
                || route.stations().stream().noneMatch(s -> s.stationId().equals(st.id())))
            return Result.no("交路或始发站无效");
        if (!Double.isFinite(lengthMeters) || lengthMeters <= 0) return Result.no("列车长度未配置");
        boolean changed =
                !route.id().equals(initialRoute)
                        || !st.id().equals(station);
        if (changed) {
            var candidate = new LkjRuntime(data);
            candidate.initialRoute = route.id();
            candidate.station = st.id();
            try {
                candidate.build();
            } catch (RuntimeException invalid) {
                return Result.no("默认径路连接无效：" + invalid.getMessage());
            }
            initialRoute = route.id();
            station = st.id();
            positioned = false;
            pieces.clear();
            pieces.addAll(candidate.pieces);
            pathRevision++;
            cachedSignals = null;
            cachedMarks = null;
            cachedGrades = null;
            choices.clear();
            redSignals.clear();
            handledJoints.clear();
            history.clear();
            position = distance = lastDisplacement = 0;
            previousTick = Long.MIN_VALUE;
        }
        length = lengthMeters;
        return Result.yes();
    }

    /** Validate the default path using exactly the same junction traversal as the host. */
    public static void validatePath(LkjData.LoadedData data, UUID origin) {
        var candidate = new LkjRuntime(data);
        candidate.initialRoute = origin;
        candidate.build();
    }

    LkjRuntime departureCandidate() {
        var candidate = new LkjRuntime(data);
        candidate.initialRoute = initialRoute;
        candidate.station = station;
        candidate.length = length;
        candidate.choices.putAll(choices);
        candidate.redSignals.addAll(redSignals);
        candidate.pieces.addAll(pieces);
        candidate.windows(automaticWindow, manualWindow);
        candidate.pathRevision = pathRevision + 1;
        candidate.notices = notices;
        return candidate;
    }

    double departureAt() {
        var route = data.route(initialRoute).orElseThrow();
        var point =
                route.stations().stream()
                        .filter(s -> s.stationId().equals(station))
                        .findFirst()
                        .orElseThrow();
        return pieces.getFirst().axis(point.alignmentAt());
    }

    public Result start(long tick, double signedSpeed) {
        if (initialRoute == null || !Double.isFinite(length) || !Double.isFinite(signedSpeed))
            return Result.no("初始化或速度输入不可用");
        if (pieces.isEmpty()) build();
        position = departureAt();
        positioned = true;
        distance = 0;
        lastDisplacement = 0;
        previousTick = tick;
        previousSpeed = signedSpeed;
        history.clear();
        history.put(tick, position);
        return Result.yes();
    }

    /** Signed motion of the last sample pair, independent of alignment, splices and corrections. */
    double lastDisplacement() {
        return lastDisplacement;
    }

    static double displacement(long previousTick, double previousSpeed, long tick, double speed) {
        return previousTick != Long.MIN_VALUE && tick == previousTick + 1
                ? (previousSpeed + speed) * .5 / 20
                : 0;
    }

    /** Signed trapezoidal integration, exactly adjacent game ticks only. */
    public void speed(long tick, double signedMetersPerSecond) {
        if (!Double.isFinite(signedMetersPerSecond)) throw new IllegalArgumentException("speed");
        if (tick <= previousTick) return;
        lastDisplacement = displacement(previousTick, previousSpeed, tick, signedMetersPerSecond);
        if (positioned) {
            position += lastDisplacement;
            distance += Math.abs(lastDisplacement);
        }
        previousSpeed = signedMetersPerSecond;
        previousTick = tick;
        if (positioned) {
            history.put(tick, position);
            while (history.size() > 1200) history.pollFirstEntry();
        }
    }

    /**
     * A saved or transferred device resumes at its saved coordinate without catch-up integration.
     */
    public void suspendSamples() {
        previousTick = Long.MIN_VALUE;
        lastDisplacement = 0;
        history.clear();
    }

    public void missingInput() {
        suspendSamples();
        positioned = false;
    }

    boolean handledJoint(UUID event) {
        return handledJoints.contains(event);
    }

    public Result joint(UUID event, long occurredTick, int direction) {
        if (!handledJoints.add(event)) return Result.no("重复过节事件");
        while (handledJoints.size() > 4096) handledJoints.remove(handledJoints.iterator().next());
        return correct(occurredTick, true, direction);
    }

    public Result manual(long tick, int correctionDirection) {
        return correct(tick, false, correctionDirection);
    }

    private Result correct(long tick, boolean automatic, int direction) {
        if (!positioned || !history.containsKey(tick)) return Result.no("输入不可用或事件超出位置历史");
        double historical = history.get(tick), window = automatic ? automaticWindow : manualWindow;
        List<Double> matches = new ArrayList<>();
        Map<UUID, Double> contextSignals = new HashMap<>();
        SignalView previous = null;
        for (var signal : signals()) {
            if (signal.at() <= historical) previous = signal;
            else {
                // A pulse on the step that passed a signal belongs to that signal alone,
                // even if only its neighbour has automatic correction enabled.
                if (!automatic || previous == null || previous.at() <= history.getOrDefault(tick - 1, historical))
                    contextSignals.put(signal.id(), signal.at());
                break;
            }
        }
        if (previous != null) contextSignals.put(previous.id(), previous.at());
        var spliceOwners = switchSignalOwners();
        for (int pieceIndex = 0; pieceIndex < pieces.size(); pieceIndex++) {
            Piece piece = pieces.get(pieceIndex);
            for (var point : route(piece).corrections()) {
                Double axis = contextSignals.get(point.signalId());
                if (axis == null) continue;
                Integer owner = spliceOwners.get(point.signalId());
                if ((owner == null ? !piece.contains(axis) : owner != pieceIndex)
                        || point.direction().sign() != piece.direction()
                        || (automatic && !point.automatic())) continue;
                double error = axis - historical;
                if (Math.abs(error) > window) continue;
                if (automatic && direction < 0) continue;
                if (!automatic && direction != 0 && error * direction < 0) continue;
                matches.add(error);
            }
        }
        if (matches.size() != 1) return Result.no(matches.isEmpty() ? "校正条件不符" : "校正目标不唯一");
        shift(tick, matches.getFirst());
        return Result.yes();
    }

    /** Accept a matched route distance without changing wheel travel or clearing stop orders. */
    boolean alignPosition(long tick, double at) {
        if (!positioned || previousTick != tick || !Double.isFinite(at)
                || at < 0 || at > pieces.getLast().end()) return false;
        for (var signal : signals())
            if (signal.at() > position && signal.at() <= at && redSignals.contains(signal.id())) return false;
        shift(tick, at - position);
        return true;
    }

    private void shift(long tick, double offset) {
        position += offset;
        history.replaceAll((t, p) -> t >= tick ? p + offset : p);
    }

    /** At a junction the signal's settings belong to the path the driver selected. */
    private Map<UUID, Integer> switchSignalOwners() {
        Map<UUID, Integer> owners = new HashMap<>();
        for (int i = 0; i + 1 < pieces.size(); i++) {
            Piece piece = pieces.get(i);
            UUID switchSignal = null;
            for (var connection : route(piece).connections()) {
                if (connection.signalled()
                        && piece.axis(signal(route(piece), connection.switchSignalId()).at()) == piece.end())
                    switchSignal = connection.switchSignalId();
            }
            if (switchSignal != null) owners.put(switchSignal, i + 1);
        }
        return owners;
    }

    private LkjData.Route route(Piece p) {
        return data.route(p.routeId()).orElseThrow();
    }

    private void build() {
        pathRevision++;
        cachedSignals = null;
        cachedMarks = null;
        cachedGrades = null;
        pieces.clear();
        if (initialRoute == null) return;
        var route = data.route(initialRoute).orElseThrow();
        double start = 0,
                entry = route.direction() == LkjData.Direction.FORWARD ? 0 : route.length();
        int direction = route.direction().sign();
        Set<String> visited = new HashSet<>();
        for (int count = 0; count < 128; count++) {
            String key = route.id() + ":" + entry + ":" + direction;
            if (!visited.add(key)) throw new IllegalArgumentException("循环径路连接");
            double end = start + (direction == 1 ? route.length() - entry : entry);
            List<LkjData.Connection> junctions = new ArrayList<>();
            double boundary = end;
            for (var connection : route.connections()) {
                if (!connection.signalled()) continue;
                var signal = signal(route, connection.switchSignalId());
                double at = start + (signal.at() - entry) * direction;
                if (at > start && at <= boundary) {
                    if (at < boundary) junctions.clear();
                    junctions.add(connection);
                    boundary = at;
                }
            }
            pieces.add(new Piece(route.id(), start, boundary, entry, direction));
            UUID target;
            double targetEntry;
            int targetDirection;
            if (junctions.isEmpty()) {
                final int leaving = direction;
                var transfer = route.connections().stream()
                        .filter(c -> !c.signalled() && c.leaving().sign() == leaving).findFirst();
                if (transfer.isEmpty()) return;
                var choice = transfer.get().choices().getFirst();
                target = choice.routeId();
                targetEntry = choice.entryAt();
                targetDirection = choice.direction().sign();
            } else if (junctions.size() == 1) {
                var choice = selected(junctions.getFirst());
                target = choice.routeId();
                targetEntry = choice.entryAt();
                targetDirection = choice.direction().sign();
            } else {
                UUID switchSignal = junctions.getFirst().switchSignalId();
                if (junctions.size() != 2 || junctions.stream().anyMatch(j -> !j.switchSignalId().equals(switchSignal)))
                    throw new IllegalArgumentException("切换点连接不唯一");
                var branch = junctions.stream().filter(j -> j.kind() == LkjData.ChoiceKind.BRANCH).findFirst().orElseThrow();
                var other = junctions.getFirst() == branch ? junctions.getLast() : junctions.getFirst();
                var branchChoice = selected(branch);
                if (other.kind() == LkjData.ChoiceKind.TRANSFER) {
                    // 00 skips the numbered branches and falls through to the automatic transfer.
                    var choice = branchChoice.number() == 0 ? other.choices().getFirst() : branchChoice;
                    target = choice.routeId();
                    targetEntry = choice.entryAt();
                    targetDirection = choice.direction().sign();
                } else {
                    if (other.kind() != LkjData.ChoiceKind.SIDING) throw new IllegalArgumentException("支线分区重复");
                    UUID sidingChoice = selected(other).id();
                    var matches = route.combinations().stream().filter(c -> c.switchSignalId().equals(switchSignal)
                            && c.branchChoiceId().equals(branchChoice.id()) && c.sidingChoiceId().equals(sidingChoice)).toList();
                    if (matches.size() != 1) throw new IllegalArgumentException("支线与侧线组合无效");
                    var combined = matches.getFirst();
                    target = combined.routeId();
                    targetEntry = combined.entryAt();
                    targetDirection = combined.direction().sign();
                }
            }
            route = data.route(target).orElseThrow();
            entry = targetEntry;
            direction = targetDirection;
            start = boundary;
        }
        throw new IllegalArgumentException("径路连接过多");
    }

    private static LkjData.Signal signal(LkjData.Route route, UUID id) {
        return route.signals().stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    public List<Permission> permissions() {
        if (!positioned) return List.of();
        List<Permission> result = new ArrayList<>();
        for (Piece piece : pieces)
            for (var junction : route(piece).connections()) {
                if (!junction.selectable()) continue;
                double a = piece.axis(signal(route(piece), junction.previousSignalId()).at()),
                        b = piece.axis(signal(route(piece), junction.switchSignalId()).at());
                // A window belongs to the piece approaching B. The outgoing piece starts at B
                // and may repeat the same full-route connection (including the default self route).
                if (position > a && position < b && b > piece.start() && b <= piece.end()) {
                    UUID chosen = choices.getOrDefault(junction.id(), junction.defaultChoiceId());
                    Integer number =
                            junction.choices().stream()
                                    .filter(c -> c.id().equals(chosen))
                                    .map(LkjData.Choice::number)
                                    .findFirst()
                                    .orElse(null);
                    result.add(
                            new Permission(
                                    junction.id(),
                                    junction.kind(),
                                    a,
                                    b,
                                    junction.choices(),
                                    number));
                }
            }
        return List.copyOf(result);
    }

    private LkjData.Choice selected(LkjData.Connection connection) {
        UUID id = choices.getOrDefault(connection.id(), connection.defaultChoiceId());
        return connection.choices().stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    record Alternative(LkjData.ChoiceKind kind, Piece piece) {}

    /** Resolve a different number with the same 00, transfer and combination rules as driving. */
    List<Alternative> alternatives(int index) {
        var piece = pieces.get(index);
        var route = route(piece);
        var result = new ArrayList<Alternative>();
        for (var connection : route.connections()) {
            if (!connection.selectable()
                    || piece.axis(signal(route, connection.switchSignalId()).at()) != piece.end()) continue;
            var selected = selected(connection);
            for (var choice : connection.choices()) {
                if (choice.equals(selected)) continue;
                var trial = departureCandidate();
                trial.choices.put(connection.id(), choice.id());
                try {
                    trial.build();
                } catch (IllegalArgumentException invalid) {
                    // A number without a valid continuation cannot explain the observed coordinates.
                    continue;
                }
                var other = trial.pieces.get(index + 1);
                if (!other.equals(pieces.get(index + 1))) result.add(new Alternative(connection.kind(), other));
            }
        }
        return List.copyOf(result);
    }

    /** Internal single-choice entry; physical displays submit the captured connection identities. */
    public Result choose(LkjData.ChoiceKind kind, int number) {
        var allowed = permissions().stream().filter(p -> p.kind() == kind).toList();
        if (allowed.size() != 1) return Result.no("当前分区不允许此输入");
        return choose(Map.of(allowed.getFirst().connectionId(), number));
    }

    /** Validate every field against the original window, then replace the combined route atomically. */
    public Result choose(Map<UUID, Integer> requested) {
        if (requested.isEmpty()) return Result.no("进路选择为空");
        var allowed = permissions();
        Map<UUID, UUID> next = new LinkedHashMap<>(choices);
        for (var request : requested.entrySet()) {
            var permission = allowed.stream().filter(p -> p.connectionId().equals(request.getKey())).findFirst().orElse(null);
            if (permission == null) return Result.no("原分区已不允许此输入");
            var choice = permission.choices().stream().filter(c -> c.number() == request.getValue()).findFirst().orElse(null);
            if (choice == null) return Result.no("号码无效");
            next.put(permission.connectionId(), choice.id());
        }
        var previous = new LinkedHashMap<>(choices);
        choices.clear();
        choices.putAll(next);
        try {
            build();
            return Result.yes();
        } catch (RuntimeException invalid) {
            choices.clear();
            choices.putAll(previous);
            build();
            return Result.no("径路连接或支侧线组合无效");
        }
    }

    public Result signal(UUID id, boolean red, boolean valid) {
        if (!valid) return Result.no("信号来源失效");
        boolean matched = false;
        for (var piece : pieces) {
            for (var s : route(piece).signals()) {
                if (!s.equipment().equals(id) || !piece.contains(piece.axis(s.at()))
                        || piece.direction() != s.direction().sign()) continue;
                if (red) redSignals.add(s.id());
                else redSignals.remove(s.id());
                matched = true;
            }
        }
        return matched ? Result.yes() : Result.no("信号不属于所选径路");
    }

    public List<SignalView> signals() {
        if (cachedSignals != null) return cachedSignals;
        Map<UUID, SignalView> found = new LinkedHashMap<>();
        for (Piece p : pieces)
            for (var s : route(p).signals()) {
                double axis = p.axis(s.at());
                if (p.contains(axis) && s.direction().sign() == p.direction())
                    found.putIfAbsent(
                            s.id(),
                            new SignalView(
                                    s.id(),
                                    s.number(),
                                    s.kind(),
                                    axis,
                                    route(p).kilometre(s.at())));
            }
        cachedSignals =
                found.values().stream().sorted(Comparator.comparingDouble(SignalView::at)).toList();
        return cachedSignals;
    }

    SignalView nextSignal() {
        for (var signal : signals()) if (signal.at() > position) return signal;
        return null;
    }

    boolean allowsHuAdvance(SignalView target) {
        // The route end alone cannot take over the current signal's stop order.
        if (signals().getLast().at() <= target.at()) return false;
        Integer owner = switchSignalOwners().get(target.id());
        for (int i = 0; i < pieces.size(); i++) {
            var piece = pieces.get(i);
            if (owner == null ? !piece.contains(target.at()) : i != owner) continue;
            for (var signal : route(piece).signals())
                if (signal.id().equals(target.id()) && signal.direction().sign() == piece.direction())
                    return signal.allowsHuAdvance(route(piece).direction());
        }
        return false;
    }

    public double occupiedLimit() {
        if (!positioned || !Double.isFinite(length)) return LkjCurve.MAX_SPEED_KPH;
        return limitBetween(position - length, position);
    }

    double limitBetween(double low, double high) {
        double limit = notices.occupied(low, high);
        for (Piece p : pieces)
            for (var speed : route(p).limits()) {
                double a = Math.max(p.start(), Math.min(p.axis(speed.from()), p.axis(speed.to()))),
                        b = Math.min(p.end(), Math.max(p.axis(speed.from()), p.axis(speed.to())));
                if (a <= b && b >= low && a <= high) limit = Math.min(limit, speed.kmh());
            }
        return Double.isFinite(limit) ? limit : LkjCurve.MAX_SPEED_KPH;
    }

    /** Follow the spliced path to its own turnout, including a siding selected in advance. */
    double sideEnd(SignalView signal) {
        double at = signal.at();
        double last = at;
        for (var p : pieces) {
            if (!p.contains(at)) continue;
            for (var source : data.routes())
                for (var track : source.tracks()) {
                    if (track.mainLine() || !p.routeId().equals(track.pathRouteId())) continue;
                    Double turnout = signal.id().equals(track.entrySignalId()) ? track.entryTurnoutAt()
                            : signal.id().equals(track.exitSignalId()) ? track.exitTurnoutAt() : null;
                    if (turnout == null) continue;
                    double end = p.axis(turnout);
                    if (end >= at && p.contains(end)) last = Math.max(last, end);
                }
        }
        return last;
    }

    public List<LkjCurve.Target> targets() {
        return targets(null, null);
    }

    List<LkjCurve.Target> targets(LkjCurve.Target cab, LkjCurve.Target underTrain) {
        return targets(cab, underTrain, Double.POSITIVE_INFINITY);
    }

    List<LkjCurve.Target> targets(LkjCurve.Target cab, LkjCurve.Target underTrain, double horizon) {
        var result = new ArrayList<LkjCurve.Target>();
        if (cab != null) result.add(cab);
        if (underTrain != null) result.add(underTrain);
        notices.addTargets(result, position, horizon);
        for (int pieceIndex = 0; pieceIndex < pieces.size(); pieceIndex++) {
            Piece p = pieces.get(pieceIndex);
            for (var speed : route(p).limits()) {
                double a = Math.max(p.start(), Math.min(p.axis(speed.from()), p.axis(speed.to()))),
                        b = Math.min(p.end(), Math.max(p.axis(speed.from()), p.axis(speed.to())));
                if (a < b && a > position && a <= position + horizon)
                    result.add(
                            new LkjCurve.Target(
                                    "limit/" + pieceIndex + "/" + p.start() + "/" + a,
                                    a,
                                    speed.kmh(),
                                    true));
            }
        }
        for (var signal : signals())
            if (redSignals.contains(signal.id())
                    && signal.at() > position
                    && signal.at() <= position + horizon)
                result.add(new LkjCurve.Target("red/" + signal.id(), signal.at(), 0, true));
        if (!pieces.isEmpty()) {
            double routeEnd = pieces.getLast().end();
            if (routeEnd <= position + horizon)
                result.add(new LkjCurve.Target("route_end", routeEnd, 0, true));
        }
        result.sort(Comparator.comparingDouble(LkjCurve.Target::routePositionMeters));
        return List.copyOf(result);
    }

    public LkjRouteGrades grades() {
        if (cachedGrades != null) return cachedGrades;
        var result = new ArrayList<LkjRouteGrades.Segment>();
        for (Piece p : pieces) {
            var specified = new ArrayList<LkjRouteGrades.Segment>();
            for (var grade : route(p).grades()) {
                double a = Math.max(p.start(), Math.min(p.axis(grade.from()), p.axis(grade.to()))),
                        b = Math.min(p.end(), Math.max(p.axis(grade.from()), p.axis(grade.to())));
                if (b > a)
                    specified.add(new LkjRouteGrades.Segment(a, b, grade.perMille() * p.direction()));
            }
            result.addAll(LkjRouteGrades.covered(p.start(), p.end(), specified).segments());
        }
        result.sort(Comparator.comparingDouble(LkjRouteGrades.Segment::startMeters));
        cachedGrades = new LkjRouteGrades(result);
        return cachedGrades;
    }

    public Snapshot snapshot() {
        var signals = signals();
        var next = nextSignal();
        double km = kilometreAt(position);
        var mileage = new ArrayList<MileageTick>();
        if (positioned)
            for (int i = 0; i <= 2; i++) {
                double at = position + i * LkjConfig.previewDistanceMeters() / 2;
                double value = kilometreAt(at);
                if (Double.isFinite(value)) mileage.add(new MileageTick(at, value));
            }
        return new Snapshot(
                positioned,
                position,
                distance,
                km,
                next,
                effectiveNumber(LkjData.ChoiceKind.BRANCH),
                effectiveNumber(LkjData.ChoiceKind.SIDING),
                permissions(),
                signals,
                marks(),
                length,
                mileage);
    }

    /** Query the installed piece at this axis coordinate, including mileage breaks and reversal. */
    public double kilometreAt(double axis) {
        var piece = pieces.stream().filter(p -> p.contains(axis)).reduce((a, b) -> b).orElse(null);
        return piece == null ? Double.NaN : route(piece).kilometre(piece.local(axis));
    }

    private int effectiveNumber(LkjData.ChoiceKind kind) {
        int number = 0;
        double latest = Double.NEGATIVE_INFINITY;
        for (Piece piece : pieces)
            for (var connection : route(piece).connections()) {
                if (connection.kind() != kind || !connection.selectable()) continue;
                double open = piece.axis(signal(route(piece), connection.previousSignalId()).at());
                double boundary =
                        piece.axis(signal(route(piece), connection.switchSignalId()).at());
                if (open < position && piece.contains(boundary) && boundary >= latest) {
                    UUID chosen =
                            choices.getOrDefault(connection.id(), connection.defaultChoiceId());
                    number =
                            connection.choices().stream()
                                    .filter(c -> c.id().equals(chosen))
                                    .mapToInt(LkjData.Choice::number)
                                    .findFirst()
                                    .orElse(0);
                    latest = boundary;
                }
            }
        return number;
    }

    private List<Mark> marks() {
        if (cachedMarks != null) return cachedMarks;
        var marks = new ArrayList<Mark>();
        for (Piece p : pieces) {
            var r = route(p);
            // Track records live on the journey's principal route, including records whose
            // coordinates belong to a separate siding path. Only that path's current piece owns them.
            for (var source : data.routes())
                for (var track : source.tracks())
                    if (p.routeId().equals(track.pathRouteId())) {
                        if (track.entryTurnoutAt() != null)
                            addMark(marks, p, "turnout_entry", track.id(), track.name(),
                                    track.entryTurnoutAt(), track.entryTurnoutAt(), null, false);
                        if (track.exitTurnoutAt() != null)
                            addMark(marks, p, "turnout_exit", track.id(), track.name(),
                                    track.exitTurnoutAt(), track.exitTurnoutAt(), null, false);
                    }
            for (var station : r.stations())
                addMark(
                        marks,
                        p,
                        "station",
                        station.stationId(),
                        data.stations().stream()
                                .filter(s -> s.id().equals(station.stationId()))
                                .map(LkjData.Station::name)
                                .findFirst()
                                .orElse(""),
                        station.at(),
                        station.at(),
                        null,
                        false);
            for (var boundary : r.boundaries())
                if (boundary.direction().sign() == p.direction())
                    addMark(
                            marks,
                            p,
                            "boundary",
                            boundary.id(),
                            "站界",
                            boundary.at(),
                            boundary.at(),
                            null,
                            false);
            for (var neutral : r.neutralSections())
                if (neutral.direction().sign() == p.direction()) {
                    if (neutral.from() != null && neutral.to() != null)
                        addMark(
                                marks,
                                p,
                                "neutral",
                                neutral.id(),
                                "分相",
                                neutral.from(),
                                neutral.to(),
                                null,
                                false);
                    for (double at : neutral.markers())
                        addMark(
                                marks,
                                p,
                                "neutral_marker",
                                neutral.id(),
                                "分相",
                                at,
                                at,
                                null,
                                neutral.from() == null || neutral.to() == null);
                }
            for (var curve : r.curves())
                addMark(
                        marks,
                        p,
                        "curve",
                        curve.id(),
                        (curve.right() ^ (p.direction() == -1)) ? "右曲线" : "左曲线",
                        curve.from(),
                        curve.to(),
                        curve.radius(),
                        false);
            for (var facility : r.facilities())
                addMark(
                        marks,
                        p,
                        facility.kind().name().toLowerCase(Locale.ROOT),
                        facility.id(),
                        facility.name(),
                        facility.from(),
                        facility.to(),
                        null,
                        false);
        }
        // The file omits flat grades. The display, like braking, needs their known piece coverage.
        for (var grade : grades().segments())
            marks.add(new Mark("grade", initialRoute, "坡度", grade.startMeters(), grade.endMeters(),
                    grade.uphillGradePermille(), false));
        cachedMarks = List.copyOf(marks);
        return cachedMarks;
    }

    private static void addMark(
            List<Mark> marks,
            Piece p,
            String kind,
            UUID id,
            String name,
            double from,
            double to,
            Double value,
            boolean incomplete) {
        double a = Math.max(p.start(), Math.min(p.axis(from), p.axis(to))),
                b = Math.min(p.end(), Math.max(p.axis(from), p.axis(to)));
        if (a <= b) marks.add(new Mark(kind, id, name, a, b, value, incomplete));
    }

    public void restore(
            UUID routeId,
            UUID stationId,
            double length,
            double position,
            double distance,
            boolean positioned,
            Map<UUID, UUID> choices,
            Set<UUID> reds) {
        var origin = data.route(routeId).orElseThrow();
        if (!Double.isFinite(length) || length <= 0 || !Double.isFinite(position)
                || !Double.isFinite(distance) || distance < 0
                || origin.stations().stream().noneMatch(point -> point.stationId().equals(stationId)))
            throw new IllegalArgumentException("无效的保存位置或始发站");
        for (var entry : choices.entrySet())
            if (data.routes().stream().flatMap(route -> route.connections().stream())
                    .noneMatch(c -> c.id().equals(entry.getKey()) && c.choices().stream()
                            .anyMatch(option -> option.id().equals(entry.getValue()))))
                throw new IllegalArgumentException("无效的径路选择");
        for (var red : reds)
            if (data.routes().stream().flatMap(route -> route.signals().stream())
                    .noneMatch(signal -> signal.id().equals(red)))
                throw new IllegalArgumentException("无效的红灯信号机");
        this.initialRoute = routeId;
        this.station = stationId;
        this.length = length;
        this.position = position;
        this.distance = distance;
        this.positioned = positioned;
        this.choices.clear();
        this.choices.putAll(choices);
        this.redSignals.clear();
        this.redSignals.addAll(reds);
        build();
        suspendSamples();
    }
}
