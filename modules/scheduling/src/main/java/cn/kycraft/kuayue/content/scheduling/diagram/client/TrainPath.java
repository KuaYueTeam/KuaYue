package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;

import cn.kycraft.kuayue.content.scheduling.diagram.SectionSpeed;

import java.util.*;

/** The editor indexes visits in travel order, never by a row shared between different surveys. */
final class TrainPath {
    record Exit(int route, int row, boolean up) {
        int step() {
            return up ? -1 : 1;
        }

        int next() {
            return row + step();
        }
    }

    static final class Visit {
        final int row;
        final Station station;
        int track;
        final PlanTimeField run = new PlanTimeField(0);
        final PlanTimeField acc = new PlanTimeField(0);
        final PlanTimeField brake = new PlanTimeField(0);
        final PlanTimeField dwell = new PlanTimeField(0);
        Exit exit;
        String number = "";
        // Only the editor keeps unfinished speed input. A stop always stores time.
        private String speedInput;
        private int beforeSpeed;

        Visit(Line line, int row, boolean up) {
            this.row = row;
            this.station = line.stations().get(row);
            track = station.main(up);
        }

        Stop stop(boolean first, boolean last) {
            Standard standard = null;
            if (!first) {
                if (run.seconds() > 0)
                    standard =
                            new Standard(
                                    new Interval(run.seconds()),
                                    new Interval(acc.seconds()),
                                    new Interval(brake.seconds()));
                else if (acc.seconds() > 0 || brake.seconds() > 0)
                    throw new IllegalArgumentException(station.name() + " 请填写纯运行时间");
            }
            return new Stop(
                    row, track, new Interval(first || last ? 0 : dwell.seconds()), standard);
        }
    }

    private final List<Route> routes;
    private final List<Visit> visits = new ArrayList<>();

    TrainPath(List<Route> routes, int route, Request old) {
        this.routes = routes;
        if (old == null) {
            boolean preferUp = routes.get(route).primary() == Primary.DECREASING;
            direct(route, line(route).available(preferUp) ? preferUp : !preferUp);
            return;
        }
        String previous = old.number();
        for (int i = 0; i < old.stops().size(); i++) {
            var stop = old.stops().get(i);
            var in = old.legs().get(Math.max(0, i - 1));
            var v = new Visit(line(in.route()), stop.row(), in.up());
            v.track = stop.track();
            v.dwell.derive(stop.dwell().railwaySeconds());
            if (stop.standard() != null) {
                v.run.derive(stop.standard().through().railwaySeconds());
                v.acc.derive(stop.standard().startExtra().railwaySeconds());
                v.brake.derive(stop.standard().stopExtra().railwaySeconds());
            }
            if (i < old.legs().size()) {
                var out = old.legs().get(i);
                v.exit = new Exit(out.route(), out.from(), out.up());
                if (!previous.equals(out.number())) v.number = out.number();
                previous = out.number();
            }
            visits.add(v);
        }
    }

    // A path is one ordered edit. A station shared by two lines keeps its arrival
    // platform, even when its exit belongs to another physical line.
    private static final int COLUMNS = 9;

    void capture(net.minecraft.nbt.CompoundTag tag) {
        int[] data = new int[visits.size() * COLUMNS];
        var text = new net.minecraft.nbt.ListTag();
        int n = 0;
        for (var stop : visits) {
            var e = stop.exit;
            data[n++] = e == null ? -1 : e.route;
            data[n++] = e == null ? -1 : e.row;
            data[n++] = e != null && e.up ? 1 : 0;
            data[n++] = stop.track;
            data[n++] = stop.run.seconds();
            data[n++] = stop.acc.seconds();
            data[n++] = stop.brake.seconds();
            data[n++] = stop.dwell.seconds();
            data[n++] = stop.speedInput == null ? -1 : stop.beforeSpeed;
            text.add(net.minecraft.nbt.StringTag.valueOf(stop.number));
            text.add(net.minecraft.nbt.StringTag.valueOf(stop.speedInput == null ? "" : stop.speedInput));
        }
        tag.putIntArray("form.visits", data);
        tag.put("form.visitText", text);
    }

    boolean restore(net.minecraft.nbt.CompoundTag tag) {
        int[] data = tag.getIntArray("form.visits");
        var text = tag.getList("form.visitText", net.minecraft.nbt.Tag.TAG_STRING);
        int size = data.length / COLUMNS;
        if (size < 2 || data.length != size * COLUMNS || text.size() != size * 2) return false;
        var next = new ArrayList<Visit>(size);
        Exit incoming = null;
        for (int i = 0; i < size; i++) {
            int n = i * COLUMNS;
            Exit e = null;
            if (i + 1 < size) {
                int route = data[n], row = data[n + 1];
                if (route < 0 || route >= routes.size()) return false;
                e = new Exit(route, row, data[n + 2] != 0);
                var line = line(route);
                if (!line.available(e.up) || row < 0 || row >= line.stations().size() || e.next() < 0
                        || e.next() >= line.stations().size()) return false;
                if (incoming != null && incoming.route == route
                        && (incoming.next() != row || incoming.up != e.up)) return false;
            } else if (data[n] != -1) return false;
            var stop = incoming == null ? new Visit(line(e.route), e.row, e.up)
                    : new Visit(line(incoming.route), incoming.next(), incoming.up);
            if (e != null && !stop.station.id().equals(line(e.route).stations().get(e.row).id())) return false;
            stop.exit = e;
            stop.track = data[n + 3];
            if (stop.track < 0 || stop.track >= stop.station.tracks().size()) return false;
            for (int k = 4; k <= 8; k++)
                if (data[n + k] < (k == 8 ? -1 : 0) || data[n + k] > Interval.MAX) return false;
            stop.run.derive(data[n + 4]);
            stop.acc.derive(data[n + 5]);
            stop.brake.derive(data[n + 6]);
            stop.dwell.derive(data[n + 7]);
            stop.number = text.getString(i * 2);
            if (data[n + 8] != -1) {
                stop.beforeSpeed = data[n + 8];
                stop.speedInput = text.getString(i * 2 + 1);
            }
            next.add(stop);
            incoming = e;
        }
        visits.clear();
        visits.addAll(next);
        return true;
    }

    private Line line(int route) {
        return routes.get(route).line();
    }

    int size() {
        return visits.size();
    }

    Visit at(int index) {
        return visits.get(index);
    }

    private SectionSpeed interval(int index) {
        var e = at(index - 1).exit;
        var section = line(e.route).sections().get(Math.min(e.row, e.next()));
        return new SectionSpeed(at(index).station.name(), section.metres(e.up), Double.MAX_VALUE);
    }

    String speedText(int index) {
        var v = at(index);
        if (v.speedInput != null) return v.speedInput;
        if (v.run.seconds() == 0) return "";
        return String.format(Locale.ROOT, "%.2f", interval(index).average(v.run.seconds()));
    }

    void speedInput(int index, String text) {
        var v = at(index);
        if (v.speedInput == null) v.beforeSpeed = v.run.seconds();
        v.speedInput = text;
        if (text.isBlank()) {
            v.run.derive(v.beforeSpeed);
            return;
        }
        try {
            v.run.derive(interval(index).seconds(Double.parseDouble(text)));
        } catch (IllegalArgumentException partial) {
            v.run.derive(v.beforeSpeed);
        }
    }

    void timeInput(int index) {
        at(index).speedInput = null;
    }

    void validateSpeeds(Request request, Rules rules) {
        for (int i = 1; i < size(); i++) {
            String text = at(i).speedInput;
            if (text != null && !text.isBlank()) {
                SectionSpeed.of(routes, rules, request, i - 1).seconds(Double.parseDouble(text));
            }
        }
    }

    private int limit(Exit e) {
        return e.up ? 0 : line(e.route).stations().size() - 1;
    }

    private void extend(Exit e, int end) {
        var line = line(e.route);
        for (int row = e.row; row != end; row += e.step()) {
            visits.getLast().exit = new Exit(e.route, row, e.up);
            visits.add(new Visit(line, row + e.step(), e.up));
        }
    }

    void direct(int route, boolean up) {
        var line = line(route);
        var before = List.copyOf(visits);
        int from = up ? line.stations().size() - 1 : 0;
        int to = up ? 0 : line.stations().size() - 1;
        if (!before.isEmpty()) {
            int a = indexOf(line, before.getFirst().station.id());
            int b = indexOf(line, before.getLast().station.id());
            if (a >= 0 && b >= 0 && a != b) {
                from = up ? Math.max(a, b) : Math.min(a, b);
                to = up ? Math.min(a, b) : Math.max(a, b);
            }
        }
        visits.clear();
        visits.add(new Visit(line, from, up));
        extend(new Exit(route, from, up), to);
        var dwell = new HashMap<UUID, Integer>();
        for (var v : before) dwell.put(v.station.id(), v.dwell.seconds());
        for (var v : visits) v.dwell.derive(dwell.getOrDefault(v.station.id(), 0));
    }

    private static int indexOf(Line line, UUID station) {
        for (int i = 0; i < line.stations().size(); i++)
            if (line.stations().get(i).id().equals(station)) return i;
        return -1;
    }

    List<Exit> choices(int index) {
        var incoming = index == 0 ? null : at(index - 1).exit;
        var station = at(index).station.id();
        var options = new ArrayList<Exit>();
        for (int r = 0; r < routes.size(); r++) {
            var line = line(r);
            for (int row = 0; row < line.stations().size(); row++) {
                if (!line.stations().get(row).id().equals(station)) continue;
                for (boolean up : new boolean[] {false, true}) {
                    if (incoming != null
                            && r == incoming.route
                            && (up != incoming.up || row != incoming.next())) continue;
                    var option = new Exit(r, row, up);
                    if (row != limit(option) && line.available(up)) options.add(option);
                }
            }
        }
        return List.copyOf(options);
    }

    /** Keep the approach standard, dwell and platform. Only a new exit replaces the suffix. */
    void onward(int index, Exit exit) {
        var here = at(index);
        if (exit != null && !choices(index).contains(exit))
            throw new IllegalArgumentException("该站没有此发出方向");
        if (Objects.equals(here.exit, exit)) return;
        if (index == 0) {
            if (exit == null) throw new IllegalArgumentException("首站须选择发出经由");
            visits.set(0, firstVisit(here, exit));
        }
        visits.subList(index + 1, size()).clear();
        if (exit == null) here.number = "";
        here.exit = null;
        if (exit != null) extend(exit, limit(exit));
    }

    /** A junction's incoming and outgoing surveys may order their platforms differently. */
    private Visit firstVisit(Visit old, Exit exit) {
        var first = new Visit(line(exit.route), exit.row, exit.up);
        first.exit = exit;
        var id = old.station.tracks().get(old.track).id();
        for (int i = 0; i < first.station.tracks().size(); i++)
            if (first.station.tracks().get(i).id().equals(id)) first.track = i;
        return first;
    }

    /**
     * Indices are in travel order. Negative indices extend the first line backwards. Indices beyond
     * the last call continue along the last line.
     */
    int earliest() {
        var e = at(0).exit;
        return e.up ? e.row - line(e.route).stations().size() + 1 : -e.row;
    }

    int latest() {
        var e = at(size() - 2).exit;
        return size() - 1 + Math.abs(limit(e) - e.next());
    }

    Station endpoint(int i) {
        if (i >= 0 && i < size()) return at(i).station;
        int base = i < 0 ? 0 : size() - 2;
        var e = at(base).exit;
        return line(e.route).stations().get(e.row + (i - base) * e.step());
    }

    String startAt(int index, String initial) {
        if (index < earliest() || index >= size() - 1) throw new IllegalArgumentException("起点超出范围");
        if (index > 0) {
            String number = numberAt(index, initial);
            var first = firstVisit(at(index), at(index).exit);
            visits.subList(0, index).clear();
            visits.set(0, first);
            return number;
        }
        var e = at(0).exit;
        var prefix = new ArrayList<Visit>();
        for (int i = index; i < 0; i++) {
            int row = e.row + i * e.step();
            var v = new Visit(line(e.route), row, e.up);
            v.exit = new Exit(e.route, row, e.up);
            prefix.add(v);
        }
        visits.addAll(0, prefix);
        return initial;
    }

    void endAt(int index) {
        if (index < 1 || index > latest()) throw new IllegalArgumentException("终点超出范围");
        if (index < size()) {
            visits.subList(index + 1, size()).clear();
            visits.getLast().exit = null;
            visits.getLast().number = "";
        } else {
            var e = at(size() - 2).exit;
            extend(new Exit(e.route, e.next(), e.up), e.row + (index - size() + 2) * e.step());
        }
    }

    String numberAt(int index, String initial) {
        for (int i = index; i > 0; i--) if (!at(i).number.isBlank()) return at(i).number.strip();
        return initial;
    }

    List<Leg> legs(String initial) {
        var out = new ArrayList<Leg>();
        String number = initial;
        for (var v : visits) {
            if (v.exit == null) break;
            if (!v.number.isBlank()) number = v.number.strip();
            var e = v.exit;
            out.add(new Leg(e.route, e.row, e.next(), number));
        }
        return out;
    }

    List<Stop> stops() {
        var out = new ArrayList<Stop>();
        for (int i = 0; i < size(); i++) out.add(at(i).stop(i == 0, i == size() - 1));
        return out;
    }
}
