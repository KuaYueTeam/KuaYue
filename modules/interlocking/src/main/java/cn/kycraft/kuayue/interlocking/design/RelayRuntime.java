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
    private final Set<Page> explicitUnknown = new HashSet<>();
    final Map<String, Value> memory = new HashMap<>();

    final Map<String, LogicExecution.Pending> pending = new HashMap<>();
    final Map<String, Map<String, String>> lamps = new HashMap<>(), codes = new HashMap<>();
    final Map<String, OutputTypes.Command> outputs = new HashMap<>();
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
        explicitUnknown.remove(key);
        Value old = value == UNKNOWN ? inputs.remove(key) : inputs.put(key, value);
        if ((old == null ? UNKNOWN : old) != value) wake();
    }

    void deliverExternal(Page key, Value value) {
        if (value == UNKNOWN) explicitUnknown.add(key);
        else explicitUnknown.remove(key);
        Value old = value == UNKNOWN ? inputs.remove(key) : inputs.put(key, value);
        if ((old == null ? UNKNOWN : old) != value) wake();
    }

    void disconnect(String owner) {
        endpoints.remove(owner);
        inputs.keySet().removeIf(k -> k.owner().equals(owner));
        explicitUnknown.removeIf(k -> k.owner().equals(owner));
        wake();
    }

    void insert(Socket s, boolean present) {
        installed.set(s.index(), present);
        if (s.copy() == 0 && !present) {
            var w = plan.coils.get(s.page());
            var kind = w == null ? RelayKind.NEUTRAL_COIL : w.out().relayKind(s.page());
            if (kind != RelayKind.LATCH_COIL) memory.put(s.page().id(), OFF);
            pending.remove(s.page().id());
        }
        wake();
    }

    int island(String owner) {
        var i = plan.rackOf.get(owner);
        return i != null ? islands[i] : endpoints.getOrDefault(owner, -1);
    }

    int writeIsland(ExternalWrite write) {
        String owner = write.sourceOwner();
        if (plan.rackOf.containsKey(owner)
                || plan.terminals.contains(owner)
                || plan.panelElements.containsKey(owner)) {
            return island(owner);
        }
        int referenced = findExprIsland(write.expr());
        if (referenced != Integer.MIN_VALUE) return referenced;
        for (int part : islands) if (part >= 0) return part;
        return -1;
    }

    private int findExprIsland(Expr e) {
        if (e.ref() != null) {
            String owner = e.ref().owner();
            int found = island(owner);
            if (found >= 0) return found;
            if (plan.rackOf.containsKey(owner)
                    || plan.terminals.contains(owner)
                    || plan.panelElements.containsKey(owner)) {
                return -1;
            }
        }
        for (var part : e.parts()) {
            int found = findExprIsland(part);
            if (found != Integer.MIN_VALUE) return found;
        }
        return Integer.MIN_VALUE;
    }

    Value evaluateExternal(ExternalWrite write) {
        int part = writeIsland(write);
        if (part < 0) return UNKNOWN;
        try {
            return new Frame(part).eval(write.expr());
        } catch (IllegalStateException | IllegalArgumentException invalid) {
            return UNKNOWN;
        }
    }

    private final class Frame {
        final int island;
        final Map<Page, Value> cache = new HashMap<>(), taps = new HashMap<>();
        final Set<Page> busy = new HashSet<>();
        final Map<CircuitNetwork.Source, Value> drives = new HashMap<>();
        final Set<CircuitNetwork.Source> activeDrives = new HashSet<>();
        boolean sawCycle;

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
            var settled = drives.get(source);
            if (settled != null) return settled;
            if (!activeDrives.add(source)) {
                sawCycle = true;
                return UNKNOWN;
            }
            boolean outerCycle = sawCycle;
            sawCycle = false;
            Value value;
            try {
                value = connected(source.owner()) ? eval(plan.supply.get(source)) : UNKNOWN;
            } finally {
                activeDrives.remove(source);
            }
            boolean selfCycled = sawCycle;
            sawCycle = outerCycle || selfCycled;
            if (!selfCycled) drives.put(source, value);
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
                        "电路循环 " + plan.name(k.owner()) + " · " + plan.title(k));
            Value value;
            var w = plan.coils.get(k);
            if (w != null)
                value =
                        w.out().op() == Op.STATE
                                ? memory.getOrDefault(k.id(), Value.of(w.out().initial()))
                                : eval(w.rows().getFirst());
            else if (plan.logic.containsKey(k)) {
                value = eval(plan.logic.get(k));
                if (value == UNKNOWN
                        && ("@red".equals(k.member()) || "@local".equals(k.member())))
                    value = ON;
            } else if (CircuitBoard.isTap(k.member())) {
                value = taps.get(k);
                if (value == null) {
                    boolean outerCycle = sawCycle;
                    sawCycle = false;
                    var localTaps = new HashMap<Page, Value>();
                    value = plan.network.solve(k, this::drive, localTaps, this::connected);
                    if (!sawCycle) taps.putAll(localTaps);
                    sawCycle |= outerCycle;
                }
            } else {
                String observed = InterlockingProject.observedPort(k.member());
                if (observed != null) {
                    value = Value.of(inputs.containsKey(new Page(k.owner(), observed)));
                } else {
                    value = inputs.getOrDefault(k, UNKNOWN);
                    if (value == UNKNOWN && !explicitUnknown.contains(k)) {
                        var ext = plan.externalReads.get(k);
                        if (ext != null && !ext.requireLinked()) value = Value.of(ext.initial());
                    }
                }
            }
            busy.remove(k);
            if (activeDrives.isEmpty() && !sawCycle) cache.put(k, value);
            return value;
        }

        Value eval(Expr e) {
            return e.op() == Op.READ
                    ? e.ref() == null ? UNKNOWN : read(e.ref(), e.group())
                    : LogicExecution.evaluate(
                            e.op(), e.parts().size(), i -> eval(e.parts().get(i)));
        }

        boolean on(String owner, String port) {
            return read(new Page(owner, port), 0) == ON;
        }

        void output(Winding w) {
            var n = w.out();
            String owner = w.page().owner();
            if (n.op() == Op.POINTS) {
                points.put(
                        owner,
                        LogicExecution.pointMask(
                                4,
                                i -> eval(w.rows().get(i)),
                                i -> w.rows().get(i).op() != Op.FALSE));
            } else if (n.op().rules()) {
                var bands = n.select(i -> eval(w.rows().get(i)));
                var command = n.outputType().command(plan.schemas.get(owner), bands);
                outputs.put(owner, command);
                if (n.op() == Op.LAMP) lamps.put(owner, command.fields());
                if (n.op() == Op.CODE)
                    for (String track : plan.recipients.getOrDefault(owner, List.of()))
                        if (island(track) == island) codes.put(track, command.fields());
            }
        }
    }

    boolean tick(long now) {
        if (now < due) return false;
        evaluations++;
        due = Long.MAX_VALUE;
        fault = "";
        outputs.clear();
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
        for (int part : endpoints.values()) if (part >= 0) frames.computeIfAbsent(part, Frame::new);
        var changes = new HashMap<String, Value>();
        var next = new HashMap<String, LogicExecution.Pending>();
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
                if (old == UNKNOWN || n.op() != Op.STATE) continue;
                var result =
                        LogicExecution.transition(
                                now,
                                old,
                                f.eval(w.rows().get(0)),
                                f.eval(w.rows().get(1)),
                                n.conflict(),
                                n.relayKind(k),
                                n.setDelayTicks(),
                                n.resetDelayTicks(),
                                pending.get(k.id()));
                if (result.pending() != null) {
                    next.put(k.id(), result.pending());
                    due = Math.min(due, result.pending().due());
                }
                if (result.value() != old) {
                    changes.put(k.id(), result.value());
                    due = Math.min(due, now + 1);
                }
            }
            for (var w : plan.outputs.values()) {
                String owner = w.page().owner();
                if (w.out().op() == Op.CODE) {
                    var parts = new HashSet<Integer>();
                    for (String id : plan.recipients.getOrDefault(owner, List.of()))
                        parts.add(island(id));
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
            for (String owner : plan.panelElements.keySet()) {
                var f = frames.get(island(owner));
                if (f == null) continue;
                if (endpoints.containsKey(owner) && f.on(owner, RailwayPorts.BELL))
                    ringing.add(owner);
                var redPage = new Page(owner, RailwayPorts.RED_BAND);
                Value redVal = f.read(redPage, 0);
                boolean hasRed =
                        plan.logic.containsKey(redPage) || plan.coils.containsKey(redPage);
                boolean red = redVal == ON || (redVal == UNKNOWN && hasRed);
                if (red
                        || f.on(owner, RailwayPorts.WHITE_BAND)
                        || f.on(owner, RailwayPorts.LIT_LAMP))
                    panel.put(
                            owner,
                            (red ? 3 : 1) + (f.on(owner, RailwayPorts.FLASH_LAMP) ? 1 : 0));
            }
            pending.clear();
            pending.putAll(next);
            memory.putAll(changes);
        } catch (IllegalStateException | IllegalArgumentException invalid) {
            fault = invalid.getMessage();
            outputs.clear();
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
