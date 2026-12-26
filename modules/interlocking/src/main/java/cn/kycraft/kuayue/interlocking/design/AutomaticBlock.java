package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.ChannelKey.Port.*;
import static cn.kycraft.kuayue.interlocking.design.LogicGraph.Value.*;

import cn.kycraft.kuayue.interlocking.design.ChannelKey.Port;
import cn.kycraft.kuayue.interlocking.design.LogicGraph.Value;
import cn.kycraft.kuayue.interlocking.design.RelayExchange.Cut;
import cn.kycraft.kuayue.interlocking.design.RelayExchange.LineTerminal;

import java.util.*;

/** One direction circuit per physical line, hosted by the interval, never by either station. */
final class AutomaticBlock {
    interface Interval extends RelayExchange.Endpoint {
        List<AutomaticBlock> circuits();
    }

    private final LinePorts.Link line;
    private final Cut west, east;
    private final Controls a = new Controls(), b = new Controls();
    private LineTerminal lastA, lastB;
    private Controls sending;

    AutomaticBlock(LinePorts.Link line) {
        this.line = line;
        west = new Cut(line.dimension(), line.a());
        east = new Cut(line.dimension(), line.b());
    }

    private record End(LineTerminal terminal, Map<ChannelKey, List<Value>> signals) {
        ChannelKey key(Port port) {
            return ChannelKey.terminal(terminal.cut().dimension(), terminal.terminal(), port, ChannelKey.Direction.RX);
        }

        Value read(Port port) {
            var values = signals.get(key(port));
            if (values == null || values.isEmpty()) return UNKNOWN;
            if (!LinePorts.intervalOutput(port) && values.size() != 1) return UNKNOWN;
            return RelayExchange.aggregate(values, false, false, true);
        }

        void set(Port port, Value value) {
            signals.put(key(port), List.of(value));
        }

        // A short interval repeats the entry indication. Missing indications can never
        // promote yellow to green. Never infer the presence of another block from a wire.
        void distances(int count, End far) {
            boolean second = count == 1 ? far != null && far.read(ASP_OPEN) == ON
                    : count > 1 && read(LQ2) == OFF && read(NEXT_OPEN) == ON;
            boolean third = second && switch (count) {
                case 0 -> false;
                case 1 -> far != null && (far.read(ASP_L) == ON || far.read(ASP_LU) == ON);
                case 2 -> far != null && far.read(ASP_OPEN) == ON && read(NEXT_ADVANCE) == ON;
                default -> read(LQ3) == OFF && read(NEXT_ADVANCE) == ON;
            };
            set(CLEAR2, Value.of(second));
            set(CLEAR3, Value.of(third));
        }

        boolean clear(int count) {
            return count > 0 && read(LQ1) == OFF && (count < 2 || read(LQ2) == OFF)
                    && (count < 3 || read(LQ3) == OFF) && (count < 4 || read(LQ_REST) == OFF);
        }
    }

    // A normal request is a new departure selection, never a standing request
    // to reverse as soon as the opposing train clears. Auxiliary contacts last 25 s.
    private static final class Controls {
        boolean idle, previousReceive, previousSend;
        int receive, send;

        void reset() {
            idle = false;
            previousReceive = previousSend = true;
            receive = send = 0;
        }

        boolean sample(End end) {
            // A relay station uses the route-lock pickup. CBI additionally drives
            // FAJ for three seconds. A held pulse cannot re-submit a rejected route.
            boolean request = idle && end.read(FSJ) == OFF
                    && (!end.terminal.requiresFaj() || end.read(FAJ) == ON);
            idle = end.read(FSJ) == ON;
            boolean total = end.read(TOTAL_AUX) == ON;
            boolean r = end.read(RECEIVE_AUX) == ON, s = end.read(SEND_AUX) == ON;
            receive = pulse(total, r && !previousReceive, receive);
            send = pulse(total, s && !previousSend, send);
            previousReceive = r;
            previousSend = s;
            return request && (!end.terminal.profile().reverseDeparture() || end.read(ALLOW_CHANGE) == ON);
        }

        private static int pulse(boolean total, boolean pressed, int time) {
            return !total ? 0 : pressed ? 500 : Math.max(0, time - 1);
        }
    }

    private void disconnect() {
        lastA = lastB = null;
        a.reset();
        b.reset();
        sending = null;
    }

    private void step(End left, End right) {
        if (left != null && right != null) {
            var p = left.terminal.profile();
            var q = right.terminal.profile();
            // Two fixed senders would otherwise both see the same clear first block.
            if (p.equipment().automatic() && q.equipment().automatic()
                    && (p.directionCircuit() != q.directionCircuit()
                        || !p.directionCircuit() && p.use() == q.use()
                        || p.equipment() != q.equipment() || p.layout() != q.layout())) {
                disconnect();
                for (var end : List.of(left, right)) {
                    if (end.read(LQ1) == OFF) end.set(LQ1, UNKNOWN);
                    end.set(DIR, UNKNOWN);
                }
                return;
            }
        }
        if (left != null) left.distances(line.forward(), right);
        if (right != null) right.distances(line.reverse(), left);
        if (left == null || right == null || left.terminal.terminal().equals(right.terminal.terminal())
                || line.reverse() == 0) {
            disconnect();
            return;
        }
        var p = left.terminal.profile();
        var q = right.terminal.profile();
        if (!p.directionCircuit() || !q.directionCircuit() || !p.problem().isEmpty()
                || !q.problem().isEmpty()
                || left.read(FSJ) == UNKNOWN || right.read(FSJ) == UNKNOWN) {
            disconnect();
            return;
        }
        if (!left.terminal.equals(lastA) || !right.terminal.equals(lastB)) {
            disconnect();
            lastA = left.terminal;
            lastB = right.terminal;
        }
        boolean requestA = a.sample(left), requestB = b.sample(right);
        boolean clear = left.clear(line.forward()) && right.clear(line.reverse());
        boolean aux = a.send + b.send + a.receive + b.receive != 0;
        if (aux) {
            // Both operators must agree on complementary roles. A rejected or
            // interrupted pair is consumed, never queued behind a running train.
            if (a.send + a.receive != 0 && b.send + b.receive != 0) {
                if (clear && a.idle && b.idle) {
                    if (a.send > 0 && b.receive > 0 && a.receive == 0 && b.send == 0) sending = a;
                    if (b.send > 0 && a.receive > 0 && b.receive == 0 && a.send == 0) sending = b;
                }
                a.send = a.receive = b.send = b.receive = 0;
            }
        } else if (clear && requestA != requestB) {
            if (requestA && b.idle) sending = a;
            if (requestB && a.idle) sending = b;
        }
        boolean supervised = clear && a.idle && b.idle && !aux;
        indicate(left, a, supervised);
        indicate(right, b, supervised);
    }

    private void indicate(End end, Controls here, boolean supervised) {
        end.set(SUPERVISION, Value.of(supervised));
        end.set(KXJ, Value.of(sending == here && !here.idle));
        end.set(RECEIVE, Value.of(sending != null && sending != here));
        end.set(SEND, Value.of(sending == here));
        // The interval reads both FJ repeaters from the very same exchange.
        end.set(DIR, sending == null ? UNKNOWN : Value.of(sending != here));
    }

    static void invalidate(LineTerminal station, Map<ChannelKey, List<Value>> signals) {
        var end = new End(station, signals);
        for (var port : Port.values())
            if (LinePorts.intervalOutput(port) || port == DIR) end.set(port, UNKNOWN);
    }

    static void transfer(Collection<? extends RelayExchange.Endpoint> active,
                         Map<Cut, LineTerminal> stations, Map<ChannelKey, List<Value>> signals) {
        var count = new HashMap<Cut, Integer>();
        var circuits = new ArrayList<AutomaticBlock>();
        for (var endpoint : active) {
            if (!(endpoint instanceof Interval interval)) continue;
            for (var circuit : interval.circuits()) {
                circuits.add(circuit);
                count.merge(circuit.west, 1, Integer::sum);
                count.merge(circuit.east, 1, Integer::sum);
            }
        }
        for (var circuit : circuits) {
            var left = stations.get(circuit.west);
            var right = stations.get(circuit.east);
            if (count.get(circuit.west) != 1 || count.get(circuit.east) != 1) {
                circuit.disconnect();
                for (var cut : List.of(circuit.west, circuit.east)) {
                    var station = stations.get(cut);
                    if (station != null) invalidate(station, signals);
                }
                continue;
            }
            circuit.step(left == null ? null : new End(left, signals),
                    right == null ? null : new End(right, signals));
        }
    }
}
