package cn.kycraft.kuayue.dispatch;

import cn.kycraft.kuayue.train.TrainNumber;
import cn.kycraft.kuayue.dispatch.StationFeed.Notice;

import cn.kycraft.kuayue.dispatch.DmisDiagram.Path;
import cn.kycraft.kuayue.dispatch.StationObservation.Point;
import cn.kycraft.kuayue.dispatch.StationObservation.State;

import java.util.*;

/** Station train describer. The only source of a number is a dispatcher report. */
final class DmisTracker {
    final DmisDiagram diagram;
    final List<Row> rows = new ArrayList<>();
    long revision, prunedThrough;

    private void changed(Row row) {
        row.sequence = ++revision;
    }

    String alarm() {
        return activeRows().stream().filter(r -> r.warning != null && !r.warning.isEmpty())
                .map(r -> r.number + " " + r.warning).findFirst().orElse("");
    }
    private transient Map<String, State> previous;
    private transient List<Row> active;

    List<Row> activeRows() {
        if (active == null) active = new ArrayList<>(rows.stream().filter(Row::active).toList());
        return active;
    }

    static final class Row {
        UUID registration = UUID.randomUUID();
        long sequence;
        boolean stockSeen, cancellationProved;
        String station = "", warning = "";
        String number, window;
        String entry = "", stock = "", exit = "", firstNumber = "", operator = "";
        long reported, entered, arrived, departed, left, occupiedAt;
        boolean through, check, cancelled;
        Path moving;
        int count;
        Path advised;
        String lastBody = "";
        String stockId = "", address = "";
        transient boolean watching;
        Path closing;
        Path throughExit;
        transient long nextAttempt;
        transient Path candidate;
        transient Path onward;

        boolean active() {
            return !window.isEmpty();
        }

        String state() {
            if (check) return "待核对";
            if (cancelled) return "已撤销";
            if (through) return "通过";
            if (left != 0) return "已出清";
            if (departed != 0) return "发车";
            if (arrived != 0) return "到达";
            if (entered != 0) return "接车";
            return stock.isEmpty() ? "预报" : "股道登记";
        }
    }

    DmisTracker(DmisDiagram diagram) {
        this.diagram = diagram;
    }

    boolean compatible(DmisDiagram next) {
        if (!diagram.area().equals(next.area())
                || !diagram.paths().equals(next.paths())
                || diagram.windows().size() != next.windows().size()) return false;
        for (var w : diagram.windows())
            if (next.window(w.id()) == null || !w.tracks().equals(next.window(w.id()).tracks()))
                return false;
        return true;
    }

    Row at(String window) {
        for (var row : activeRows()) if (row.window.equals(window)) return row;
        return null;
    }

    void report(long expected, String id, String number, String operator) {
        if (expected != revision) throw new IllegalArgumentException("车次窗已变化，请重新核对");
        var w = diagram.window(id);
        if (w == null) throw new IllegalArgumentException("本站没有该车次窗");
        number = TrainNumber.normalize(number);
        var row = at(id);
        if (number.isEmpty()) {
            if (row == null) throw new IllegalArgumentException("车次窗已空");
            activeRows().remove(row);
            row.cancelled = true;
            row.check = false;
            row.window = "";
        } else {
            number = TrainNumber.station(number);
            for (var other : activeRows())
                if (other != row && number.equals(other.number))
                    throw new IllegalArgumentException("本站已有该车次，请核对车次窗");
            if (row == null) {
                row = new Row();
                row.firstNumber = number;
                row.reported = cn.kycraft.kuayue.time.RailwayClock.millis();
                row.window = id;
                if (w.gate()) row.entry = w.name();
                else {
                    row.stock = w.name();
                    row.stockId = w.id();
                }
                activeRows().add(row);
                rows.add(row);
            }
            if (!number.equals(row.number)) {
                row.advised = row.closing = row.throughExit = null;
                row.nextAttempt = 0;
                row.warning = "";
                row.cancellationProved = false;
            }
            row.number = number;
        }
        row.operator = operator;
        changed(row);
    }

    // The circuit sample intentionally carries no vehicle or owner identity.
    private record Sample(
            Map<String, State> sections,
            Map<String, Point> points,
            Set<String> open,
            Set<String> unlocked) {
        boolean occupied(List<String> list) {
            return list.stream().anyMatch(s -> sections.get(s) == State.ON);
        }

        boolean known(List<String> list) {
            return list.stream()
                    .allMatch(s -> sections.getOrDefault(s, State.UNKNOWN) != State.UNKNOWN);
        }

        boolean ready(Path path, String area) {
            return open.contains(path.signal())
                    && Collections.disjoint(path.throat(), unlocked)
                    && known(path.throat())
                    && !occupied(path.throat())
                    && StationObservation.connected(path.reverse(), area, points);
        }
    }

    private Sample sample(StationObservation snap) {
        var sections = new HashMap<String, State>();
        var points = new HashMap<String, Point>();
        var open = new HashSet<String>();
        var unlocked = new HashSet<String>();
        for (var s : snap.sections())
            if (s.area().equals(diagram.area()) && s.occupancy() != State.UNKNOWN) {
                sections.put(s.sectionId(), s.occupancy());
                if (s.lock() == State.OFF) unlocked.add(s.sectionId());
            }
        for (var p : snap.points()) if (p.area().equals(diagram.area())) points.put(p.forkId(), p);
        for (var s : snap.signals())
            if (s.area().equals(diagram.area())
                    && s.opening() == State.ON
                    && !Collections.disjoint(
                            s.aspects(), List.of("L", "U", "UU", "UUS", "LU", "LL")))
                open.add(s.signalId());
        return new Sample(sections, points, open, unlocked);
    }

    private Path select(String source, Sample sample) {
        Path found = null;
        for (var p : diagram.paths()) {
            if (!p.from().equals(source) || !sample.ready(p, diagram.area())) continue;
            var stock = diagram.window(diagram.window(source).gate() ? p.to() : source);
            if (!sample.known(stock.tracks())
                    || sample.occupied(stock.tracks()) != source.equals(stock.id())) continue;
            if (found != null) return null;
            found = p;
        }
        return found;
    }

    boolean tick(StationObservation snap, long time) {
        long before = revision;
        if (snap == null || !snap.online() || snap.disconnectedAreas().contains(diagram.area())) {
            previous = null;
            for (var r : activeRows()) {
                r.candidate = r.onward = null;
                if (!r.cancellationProved) r.closing = null;
                r.watching = false;
                if (r.moving != null) uncertain(r);
            }
        } else {
            var sample = sample(snap);
            for (var row : activeRows()) if (!row.check) advance(row, sample, time);
            active.removeIf(row -> !row.active());
            previous = sample.sections();
        }
        return before != revision;
    }

    /** A proved route is an advisory only. It cannot change a window or command the plant. */
    boolean advise(
            StationObservation snap,
            long tick,
            java.util.function.BiPredicate<String, String> send) {
        return advise(snap, tick, null, n -> "", send);
    }

    interface Formatter {
        Notice format(
                String number,
                DmisDiagram.Window track,
                boolean entry,
                boolean through,
                String direction);
    }

    private boolean proved(StationObservation snap, Path path) {
        return path.throat().stream()
                .allMatch(
                        id ->
                                snap.sections().stream()
                                        .anyMatch(
                                                s ->
                                                        s.area().equals(diagram.area())
                                                                && id.equals(s.sectionId())
                                                                && s.occupancy() == State.OFF
                                                                && s.lock() == State.ON
                                                                && s.releasing() == State.OFF));
    }

    /** OFF means still locked. UNKNOWN includes loss of detection and actual train movement. */
    private State unusedAndReleased(StationObservation snap, Path path) {
        boolean released = true;
        for (String id : path.throat()) {
            var sec = snap.sections().stream()
                    .filter(s -> diagram.area().equals(s.area()) && id.equals(s.sectionId()))
                    .findFirst().orElse(null);
            if (sec == null || sec.occupancy() != State.OFF || sec.lock() == State.UNKNOWN
                    || sec.releasing() == State.UNKNOWN) return State.UNKNOWN;
            if (sec.lock() != State.OFF || sec.releasing() != State.OFF) released = false;
        }
        return released ? State.ON : State.OFF;
    }

    private boolean exitReopened(StationObservation snap, Path path) {
        return snap.signals().stream().anyMatch(s -> diagram.area().equals(s.area())
                && path.signal().equals(s.signalId()) && s.opening() == State.ON);
    }

    private boolean exitCancelled(StationObservation snap, Path exit) {
        return snap.signals().stream().anyMatch(s -> diagram.area().equals(s.area())
                        && exit.signal().equals(s.signalId()) && s.opening() == State.OFF && s.aspects().contains("H"))
                && unusedAndReleased(snap, exit) == State.ON;
    }

    boolean advise(
            StationObservation snap,
            long tick,
            Formatter format,
            java.util.function.Function<String, String> target,
            java.util.function.BiPredicate<String, String> send) {
        if (snap == null || !snap.online() || snap.disconnectedAreas().contains(diagram.area()))
            return false;
        boolean dirty = false;
        for (var row : activeRows()) {
            if (row.check || row.cancelled) continue;
            // Loss of telemetry does not re-arm a notification. Require actual signal closure.
            if (row.advised != null
                    && snap.signals().stream()
                            .anyMatch(
                                    s ->
                                            s.area().equals(diagram.area())
                                                    && s.signalId().equals(row.advised.signal())
                                                    && s.opening() == State.OFF)) {
                // A fallen signal is also the normal result of a train entering its route.
                if (format != null
                        && row.watching
                        && row.moving == null
                        && row.window.equals(row.advised.from())) row.closing = row.advised;
                row.advised = null;
                row.nextAttempt = 0;
                dirty = true;
            }
            if (row.closing != null) {
                var route = row.closing;
                var released = unusedAndReleased(snap, route);
                boolean abandon = row.moving != null || !row.window.equals(route.from())
                        || row.candidate != null || released == State.UNKNOWN || exitReopened(snap, route);
                if (!abandon && released == State.ON && tick >= row.nextAttempt) {
                    row.cancellationProved = true;
                    var address = target.apply(row.number);
                    if (!address.isEmpty() && !address.equals(row.address)) {
                        abandon = true;
                    } else {
                        String prefix = row.station.isEmpty() ? "" : row.station
                                + (row.station.endsWith("站") ? "" : "站");
                        String kind = diagram.window(route.from()).gate() ? "接车" : "发车";
                        if (!address.isEmpty() && send.test(row.number,
                                row.number + "次，" + prefix + kind + "进路已取消。")) {
                            abandon = true;
                        } else {
                            row.warning = "进路取消预告未送达";
                            row.nextAttempt = tick + 20;
                        }
                        dirty = true;
                    }
                }
                if (abandon) {
                    row.closing = row.throughExit = null;
                    row.cancellationProved = false;
                    row.warning = "";
                    row.nextAttempt = 0;
                    dirty = true;
                }
            }
            var path = row.moving == null ? row.candidate : row.onward;
            if (path == null && row.closing == null && !row.warning.isEmpty()) {
                row.warning = "";
                dirty = true;
            }
            if (path == null || tick < row.nextAttempt || path.equals(row.throughExit)) continue;
            var other = at(path.to());
            if (other != null && other != row) continue;
            if (activeRows().stream()
                    .anyMatch(
                            r ->
                                    r != row
                                            && (path.to().equals(r.window)
                                                    || r.moving != null
                                                            && path.to().equals(r.moving.to())
                                                    || r.candidate != null
                                                            && path.to().equals(r.candidate.to()))))
                continue;
            var signal =
                    snap.signals().stream()
                            .filter(
                                    s ->
                                            s.area().equals(diagram.area())
                                                    && s.signalId().equals(path.signal())
                                                    && s.opening() == State.ON)
                            .findFirst()
                            .orElse(null);
            if (signal == null
                    || !path.throat().stream()
                            .allMatch(
                                    id ->
                                            snap.sections().stream()
                                                    .anyMatch(
                                                            s ->
                                                                    s.area().equals(diagram.area())
                                                                            && id.equals(
                                                                                    s.sectionId())
                                                                            && s.occupancy() == State.OFF
                                                                            && s.lock() == State.ON
                                                                            && s.releasing() != State.ON)))
                continue;
            var from = diagram.window(path.from());
            var to = diagram.window(path.to());
            var indications = sample(snap);
            var exits =
                    diagram.paths().stream()
                            .filter(
                                    q ->
                                            q.from().equals(to.id())
                                                    && !q.to().equals(from.id())
                                                    && indications.ready(q, diagram.area())
                                                    && proved(snap, q))
                            .toList();
            boolean through = from.gate() && exits.size() == 1 && at(exits.getFirst().to()) == null;
            if (format != null && (!proved(snap, path) || !indications.ready(path, diagram.area())))
                continue;
            Notice notice = format == null
                    ? new Notice("", (from.gate() ? "接车" : "发车") + "进路已开放\n"
                            + from.name() + " → " + to.name() + "\n" + signal.name() + "  "
                            + String.join("/", signal.aspects()) + "\n请以地面信号为准", false)
                    : format.format(row.number, from.gate() ? to : from, from.gate(), through, to.direction());
            String body = notice.text();
            if (body.isBlank() || path.equals(row.advised) && body.equals(row.lastBody)) continue;
            if (path.equals(row.advised) && row.throughExit != null && !through) {
                // Loss of an exit indication alone is not proof of cancellation. Correct a
                // through notice only while the original entry is still proved, to the same cab.
                if (!exitCancelled(snap, row.throughExit)
                        || row.address.isEmpty() || !row.address.equals(target.apply(row.number)))
                    continue;
            }
            if (send.test(row.number, body)) {
                row.address = target.apply(row.number);
                row.watching = true;
                row.throughExit = through && notice.through() ? exits.getFirst() : null;
                row.station = notice.station();
                row.warning = "";
                row.lastBody = body;
                row.advised = path;
                row.nextAttempt = 0;
                dirty = true;
            } else {
                row.nextAttempt = tick + 20;
                if (format != null && row.warning.isEmpty()) {
                    row.warning = "进路预告未送达";
                    dirty = true;
                }
            }
        }
        return dirty;
    }

    private void uncertain(Row row) {
        if (!row.check) {
            row.check = true;
            row.warning = "";
            changed(row);
        }
    }

    private boolean rises(String section, Sample sample) {
        return previous != null
                && previous.get(section) == State.OFF
                && sample.sections.get(section) == State.ON;
    }

    private void advance(Row r, Sample sample, long time) {
        if (r.moving == null) {
            // Remember the last proved route. A wheel entering the throat can replace
            // the signal in the very same sample; a signal change alone never moves a number.
            var path = r.candidate;
            r.candidate = null;
            if (path == null || !rises(path.throat().getFirst(), sample)) {
                var source = diagram.window(r.window);
                if (!source.gate() && sample.known(source.tracks())) {
                    boolean occupied = sample.occupied(source.tracks());
                    if (r.stockSeen && !occupied) {
                        uncertain(r);
                        return;
                    }
                    if (occupied && !r.stockSeen) {
                        r.stockSeen = true;
                        changed(r);
                    }
                }
                r.candidate = select(r.window, sample);
                if (r.onward != null && !r.onward.equals(r.candidate)) r.onward = null;
                return;
            }
            var conflict = at(path.to());
            if (conflict != null && conflict != r) {
                uncertain(r);
                return;
            }
            start(r, path, time);
        }
        Path path = r.moving;
        var from = diagram.window(path.from());
        var to = diagram.window(path.to());
        var stock = from.gate() ? to : from;
        if (previous == null || !sample.known(path.throat()) || !sample.known(stock.tracks())) {
            uncertain(r);
            return;
        }
        var throat = path.throat();
        if (!consume(r, throat, sample)) return;
        boolean occupied = sample.occupied(stock.tracks());
        boolean clear = !sample.occupied(throat);
        if (from.gate()) {
            if (occupied && r.occupiedAt == 0) {
                if (r.count != throat.size()
                        || stock.tracks().stream().noneMatch(s -> rises(s, sample))) {
                    uncertain(r);
                    return;
                }
                r.occupiedAt = time;
                r.onward = select(stock.id(), sample);
                changed(r);
            }
            if (r.occupiedAt == 0) {
                if (clear) uncertain(r);
                return;
            }
            // Through movement is proved only when the exit was already clear
            // on entering the track and the train actually reaches that exit.
            if (r.onward != null && rises(r.onward.throat().getFirst(), sample)) {
                if (at(r.onward.to()) != null) {
                    uncertain(r);
                    return;
                }
                if (!sample.known(r.onward.throat())) {
                    uncertain(r);
                    return;
                }
                r.through = true;
                r.arrived = r.occupiedAt;
                start(r, r.onward, time);
                consume(r, r.moving.throat(), sample);
                return;
            }
            if (r.onward != null && !r.onward.equals(select(stock.id(), sample))) r.onward = null;
            if (!occupied) {
                uncertain(r);
                return;
            }
            if (clear) {
                if (at(stock.id()) != null) {
                    uncertain(r);
                    return;
                }
                r.arrived = time;
                r.stockSeen = true;
                r.window = stock.id();
                r.moving = null;
                r.candidate = select(stock.id(), sample);
                changed(r);
            }
        } else if (clear) {
            if (r.count != throat.size() || occupied) {
                uncertain(r);
                return;
            }
            r.left = time;
            r.window = "";
            r.moving = null;
            changed(r);
        }
    }

    // All paths, including the first exit sample of a long through train, consume every edge once.
    private boolean consume(Row row, List<String> throat, Sample sample) {
        for (int i = 0; i < throat.size(); i++) {
            if (!rises(throat.get(i), sample)) continue;
            if (i != row.count) {
                uncertain(row);
                return false;
            }
            row.count++;
            changed(row);
        }
        return true;
    }

    private void start(Row r, Path path, long time) {
        r.warning = "";
        var from = diagram.window(path.from());
        var to = diagram.window(path.to());
        r.moving = path;
        r.count = 0;
        if (from.gate()) {
            r.entered = time;
            r.stock = to.name();
            r.stockId = to.id();
        } else {
            r.exit = to.name();
            r.departed = time;
            r.through |= r.onward != null && path.equals(r.onward);
            r.window = to.id();
        }
        changed(r);
    }
}
