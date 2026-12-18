package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.InterlockingProject.Page;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;
import static cn.kycraft.kuayue.interlocking.design.RelayPlan.*;

import java.util.*;

/** Server-side electrical state. Neither editor switches nor chunk ticks enter this class. */
final class RelayRuntime {
    final RelayPlan plan;
    final BitSet installed = new BitSet(), up = new BitSet();
    final int[] islands;
    final Map<String, Integer> endpoints = new HashMap<>();
    final Map<Page, Value> inputs = new HashMap<>();
    final Map<String, Value> memory = new HashMap<>();

    record Delay(boolean set, long due) {}

    final Map<String, Delay> pending = new HashMap<>();
    final Map<String, Map<String, String>> lamps = new HashMap<>(), codes = new HashMap<>();
    final Map<String, DepartureDisplay.Selection> departures = new HashMap<>();
    final Map<String, Integer> selections = new HashMap<>();
    final Map<String, Integer> points = new HashMap<>(), panel = new HashMap<>();
    final Set<String> ringing = new HashSet<>();
    long due = 0, evaluations;
    String fault = "";

    RelayRuntime(RelayPlan plan) {
        this.plan = plan;
        islands = new int[plan.racks];
        Arrays.fill(islands, -1);
    }

    void wake() {
        due = 0;
    }

    void input(String owner, String port, Value value) {
        var key = new Page(owner, port);
        Value old = value == UNKNOWN ? inputs.remove(key) : inputs.put(key, value);
        if ((old == null ? UNKNOWN : old) != value) wake();
    }

    void disconnect(String owner) {
        endpoints.remove(owner);
        inputs.keySet().removeIf(k -> k.owner().equals(owner));
        wake();
    }

    void insert(Socket s, boolean present) {
        installed.set(s.index(), present);
        if (s.copy() == 0 && !present) {
            memory.remove(s.page().id());
            pending.remove(s.page().id());
        }
        wake();
    }

    int island(String owner) {
        var i = plan.rackOf.get(owner);
        return i != null ? islands[i] : endpoints.getOrDefault(owner, -1);
    }

    private final class Frame {
        final int island;
        final Map<Page, Value> cache = new HashMap<>(), taps = new HashMap<>();
        final Set<Page> busy = new HashSet<>();
        final Map<CircuitNetwork.Source, Value> drives = new HashMap<>();

        Frame(int island) {
            this.island = island;
        }

        boolean connected(String owner) {
            var rack = plan.rackOf.get(owner);
            if (rack != null) return islands[rack] == island;
            var endpoint = endpoints.get(owner);
            return endpoint == null || endpoint == island;
        }

        Value drive(CircuitNetwork.Source source) {
            var old = drives.get(source);
            if (old != null) return old;
            drives.put(source, UNKNOWN);
            var value = connected(source.owner()) ? eval(plan.supply.get(source)) : UNKNOWN;
            drives.put(source, value);
            return value;
        }

        Value read(Page k, int group) {
            if (!connected(k.owner())) return UNKNOWN;
            var sockets = plan.sockets.get(k);
            if (sockets != null) {
                int bank = bank(group, sockets.size());
                for (int i = 0; i <= bank; i++)
                    if (!installed.get(sockets.get(i).index())) return UNKNOWN;
            }
            var old = cache.get(k);
            if (old != null) return old;
            if (!busy.add(k))
                throw new IllegalStateException(
                        "电路循环 " + plan.project.name(k.owner()) + " · " + plan.title(k));
            Value value;
            var w = plan.coils.get(k);
            if (w != null)
                value =
                        w.out().op == Op.STATE
                                ? memory.getOrDefault(k.id(), Value.of(w.out().initial))
                                : eval(w.rows().getFirst());
            else if (plan.logic.containsKey(k)) value = eval(plan.logic.get(k));
            else if (CircuitBoard.isTap(k.member())) {
                value = taps.get(k);
                if (value == null)
                    value = plan.project.bus.network.solve(k, this::drive, taps, this::connected);
            } else {
                String observed = InterlockingProject.observedPort(k.member());
                value =
                        observed == null
                                ? inputs.getOrDefault(k, UNKNOWN)
                                : Value.of(inputs.containsKey(new Page(k.owner(), observed)));
            }
            busy.remove(k);
            cache.put(k, value);
            return value;
        }

        Value eval(Expr e) {
            return switch (e.op()) {
                case READ -> e.ref() == null ? UNKNOWN : read(e.ref(), e.group());
                case NOT -> eval(e.parts().getFirst()).inverse();
                case TRUE -> ON;
                case FALSE -> OFF;
                case AND, OR, XOR -> {
                    Value result = e.op() == Op.AND ? ON : OFF;
                    for (var child : e.parts()) {
                        Value v = eval(child);
                        if (v == OFF && e.op() == Op.AND || v == ON && e.op() == Op.OR) {
                            result = v;
                            break;
                        }
                        if (v == UNKNOWN) result = UNKNOWN;
                        else if (e.op() == Op.XOR && v == ON) result = result.inverse();
                    }
                    yield result;
                }
                default -> UNKNOWN;
            };
        }

        boolean on(String owner, String port) {
            return read(new Page(owner, port), 0) == ON;
        }

        void output(Winding w) {
            var n = w.out();
            String owner = w.page().owner();
            if (n.op == Op.POINTS) {
                int mask = 0;
                for (int i = 0; i < 4; i++) if (eval(w.rows().get(i)) == ON) mask |= 1 << i;
                points.put(owner, mask);
            } else if (n.op.rules()) {
                var bands = new LinkedHashMap<String, String>();
                n.ruleGroups()
                        .forEach(
                                (band, rows) -> {
                                    String code = n.op == Op.LAMP ? "灭" : "无码";
                                    for (int row : rows)
                                        if (eval(w.rows().get(row)) == ON) {
                                            code = n.rows.get(row).code();
                                            break;
                                        }
                                    if (n.op == Op.LAMP)
                                        lamps.put(
                                                owner,
                                                plan.project
                                                        .schema(owner)
                                                        .resolveLamps(code)
                                                        .orElse(Map.of()));
                                    else bands.put(band, code);
                                });
                if (n.op == Op.CODE)
                    for (String track : plan.project.codeRecipients(owner))
                        if (island(track) == island) codes.put(track, bands);
            }
        }
    }

    boolean tick(long now) {
        if (now < due) return false;
        evaluations++;
        due = Long.MAX_VALUE;
        fault = "";
        lamps.clear();
        selections.clear();
        departures.clear();
        points.clear();
        codes.clear();
        panel.clear();
        ringing.clear();
        up.clear();
        var frames = new HashMap<Integer, Frame>();
        // A rack carrying direct contacts may legitimately have no independent coils.
        for (int part : islands) if (part >= 0) frames.computeIfAbsent(part, Frame::new);
        var changes = new HashMap<String, Value>();
        var next = new HashMap<String, Delay>();
        try {
            for (var entry : plan.sockets.entrySet()) {
                var k = entry.getKey();
                int part = island(k.owner());
                if (part < 0) continue;
                var f = frames.computeIfAbsent(part, Frame::new);
                var old = f.read(k, 0);
                if (old == ON)
                    for (var socket : entry.getValue()) {
                        if (!installed.get(socket.index())) break;
                        up.set(socket.index());
                    }
                var w = plan.coils.get(k);
                var n = w.out();
                if (old == UNKNOWN || n.op != Op.STATE) continue;
                var value = n.conflict.next(old, f.eval(w.rows().get(0)), f.eval(w.rows().get(1)));
                if (value == old) continue;
                int delay = value == ON ? n.setDelayTicks : n.resetDelayTicks;
                var wait = pending.get(k.id());
                if (wait == null || wait.set != (value == ON))
                    wait = new Delay(value == ON, now + delay - 1);
                if (now >= wait.due) {
                    changes.put(k.id(), value);
                    due = now + 1;
                } else {
                    next.put(k.id(), wait);
                    due = Math.min(due, wait.due);
                }
            }
            for (var w : plan.outputs.values()) {
                String owner = w.page().owner();
                if (w.out().op == Op.CODE) {
                    var parts = new HashSet<Integer>();
                    for (String id : plan.project.codeRecipients(owner)) parts.add(island(id));
                    for (int part : parts) if (frames.containsKey(part)) frames.get(part).output(w);
                } else if (frames.containsKey(island(owner))) frames.get(island(owner)).output(w);
            }
            plan.departures.forEach(
                    (owner, display) -> {
                        if (!endpoints.containsKey(owner)) return;
                        var f = frames.get(island(owner));
                        if (f == null) return;
                        var pick = display.select(page -> f.on(owner, page.member()));
                        if (pick != DepartureDisplay.Selection.NONE) departures.put(owner, pick);
                        if (pick.selected() != 0) selections.put(owner, pick.selected());
                    });
            for (String owner : plan.project.panelElements.keySet()) {
                var f = frames.get(island(owner));
                if (f == null) continue;
                if (plan.project.panelElements.get(owner).maintained()
                        && endpoints.containsKey(owner)
                        && f.on(owner, "鸣铃")) ringing.add(owner);
                boolean red = f.on(owner, "红光");
                if (red || f.on(owner, "白光") || f.on(owner, "点亮"))
                    panel.put(owner, (red ? 3 : 1) + (f.on(owner, "闪光") ? 1 : 0));
            }
            pending.clear();
            pending.putAll(next);
            memory.putAll(changes);
        } catch (IllegalStateException invalid) {
            fault = invalid.getMessage();
            lamps.clear();
            selections.clear();
            departures.clear();
            points.clear();
            codes.clear();
            panel.clear();
            ringing.clear();
            up.clear();
            pending.clear();
            due = Long.MAX_VALUE;
        }
        return true;
    }
}
