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
        static Sample read(TerminalLines lines, End e) {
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
        a.consume();
        b.consume();
    }

    static AxleState exchange(
            TerminalLines lines, End a, End b, long now, boolean resumed, Set<UUID> held) {
        var l = Sample.read(lines, a);
        var r = Sample.read(lines, b);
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
        if (!l.reset) held.remove(a.id());
        if (!r.reset) held.remove(b.id());
        boolean left = l.reset && held.add(a.id());
        boolean right = r.reset && held.add(b.id());
        boolean reset =
                !resumed && (left && lines.unchanged(x, now) || right && lines.unchanged(y, now));
        if (left || right) {
            x.consume();
            y.consume();
        }
        if (reset) {
            if (valid) {
                var current =
                        AxleEvaluator.evaluate(
                                List.of(l.delta(first.copy()), r.delta(second.copy())));
                if (current.healthy() && !current.clear()) return current;
            }
            var epoch = UUID.randomUUID();
            first = l.baseline(b.id(), epoch);
            second = r.baseline(a.id(), epoch);
        } else if (!valid) return FAILED;
        var result = AxleEvaluator.evaluate(List.of(l.delta(first), r.delta(second)));
        if (!result.healthy()) {
            invalidate(lines, x, y);
            return FAILED;
        }
        lines.counter(x, first);
        lines.counter(y, second);
        return result;
    }
}
