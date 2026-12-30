package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.AxleEvaluator.FAILED;
import static cn.kycraft.kuayue.interlocking.design.RelayExchange.*;

import cn.kycraft.kuayue.interlocking.design.OutsideLines.End;
import cn.kycraft.kuayue.interlocking.signal.line.TerminalLines;
import cn.kycraft.kuayue.interlocking.signal.line.TerminalLines.Row;

import net.minecraft.nbt.CompoundTag;

import java.util.*;

/** A baseline is committed to both physical cabinets in one server-thread transaction. */
final class AxleExchange {
    private record Sample(End end, long in, long out, boolean reset) {
        static Sample read(TerminalLines.Scan lines, End e) {
            var ab = e.axle();
            if (!readable(e) || !e.wiring().sameWiring(e.row().terminal())) return null;
            var h = lines.head(e.row());
            if (h == null || !h.id.equals(ab.headId()) || h.forward() < 0 || h.reverse() < 0)
                return null;
            boolean positive = ab.intoIntervalPositive();
            boolean reset = e.plant().sim.memory.get(ab.resetCmdPage().id()) == LogicGraph.Value.ON;
            return new Sample(
                    e,
                    positive ? h.forward() : h.reverse(),
                    positive ? h.reverse() : h.forward(),
                    reset);
        }

        CompoundTag baseline(UUID peer, UUID epoch) {
            var t = new CompoundTag();
            t.putUUID("Epoch", epoch);
            t.putUUID("Peer", peer);
            t.putLong("In", in);
            t.putLong("Out", out);
            return t;
        }

        boolean continuous(CompoundTag t) {
            return t.contains("LastIn")
                    && t.contains("LastOut")
                    && t.getLong("LastIn") == in
                    && t.getLong("LastOut") == out;
        }

        AxleReading delta(CompoundTag t) {
            boolean valid =
                    t.contains("In")
                            && t.contains("Out")
                            && in >= t.getLong("LastIn")
                            && out >= t.getLong("LastOut")
                            && t.getLong("In") >= 0
                            && t.getLong("Out") >= 0;
            t.putLong("LastIn", in);
            t.putLong("LastOut", out);
            return new AxleReading(
                    end.axle().channel(),
                    in - t.getLong("In"),
                    out - t.getLong("Out"),
                    t.getUUID("Epoch").hashCode(),
                    valid);
        }
    }

    static boolean readable(End e) {
        var ab = e.axle();
        return ab != null
                && e.plant().wired(ab.deviceId())
                && e.plant().sim.island(ab.healthyPage().owner())
                        == e.plant().sim.island(ab.deviceId())
                && e.plant().plan.sockets.getOrDefault(ab.resetCmdPage(), List.of()).stream()
                        .anyMatch(
                                socket ->
                                        socket.copy() == 0
                                                && e.plant().sim.installed.get(socket.index()));
    }

    static void invalidate(TerminalLines lines, Row a, Row b) {
        lines.counter(a, new CompoundTag());
        lines.counter(b, new CompoundTag());
    }

    static AxleState exchange(
            TerminalLines lines, TerminalLines.Scan scan, End a, End b, long now, boolean resumed, AxleReset reset) {
        var l = Sample.read(scan, a);
        var r = Sample.read(scan, b);
        var x = a.row();
        var y = b.row();
        if (l == null || r == null || a.axle().headId().equals(b.axle().headId())) {
            invalidate(lines, x, y);
            return FAILED;
        }
        if (!x.sampled(now) || !y.sampled(now)) return FAILED;
        var first = x.counter();
        var second = y.counter();
        boolean valid =
                first.hasUUID("Peer")
                        && second.hasUUID("Peer")
                        && first.getUUID("Peer").equals(b.id())
                        && second.getUUID("Peer").equals(a.id())
                        && first.hasUUID("Epoch")
                        && second.hasUUID("Epoch")
                        && first.getUUID("Epoch").equals(second.getUUID("Epoch"));
        if (!valid && (!first.isEmpty() || !second.isEmpty())) {
            invalidate(lines, x, y);
            return FAILED;
        }
        if (resumed && valid && (!l.continuous(first) || !r.continuous(second))) {
            invalidate(lines, x, y);
            return FAILED;
        }
        var current = valid
                ? AxleEvaluator.evaluate(List.of(l.delta(first), r.delta(second)))
                : FAILED;
        int buttons = (l.reset ? AxleReset.LEFT : 0) | (r.reset ? AxleReset.RIGHT : 0);
        if (reset.sample(now, a.profile().automaticRequest(), buttons,
                !resumed && (!valid || current.clear()), l.in, l.out, r.in, r.out)) {
            var epoch = UUID.randomUUID();
            first = l.baseline(b.id(), epoch);
            second = r.baseline(a.id(), epoch);
            current = AxleEvaluator.evaluate(List.of(l.delta(first), r.delta(second)));
        } else if (!valid) return FAILED;
        if (!current.healthy()) {
            reset.interrupt();
            invalidate(lines, x, y);
            return FAILED;
        }
        lines.counter(x, first);
        lines.counter(y, second);
        return current;
    }
}
