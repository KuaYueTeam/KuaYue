package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.RelayExchange.*;

import java.util.*;

/** Two virtual heads for a single-station trial. Only a confirmed reset establishes an origin. */
final class TrialCounters {
    private final ChannelKey local;
    private final ChannelKey remote;
    private final long[] counts = new long[4];
    private long[] origin;
    private boolean held;
    private long confirmedUntil = -1;
    private int generation;

    TrialCounters(ChannelKey channel) {
        this(channel, UUID.randomUUID());
    }

    TrialCounters(ChannelKey channel, UUID peer) {
        local = channel;
        remote =
                ChannelKey.terminal(
                        channel.dimension(), peer, ChannelKey.Port.AXLE, ChannelKey.Direction.RX);
    }

    int end(ChannelKey ch) {
        return local.equals(ch) ? 0 : 1;
    }

    String totals(int end) {
        return "入 " + counts[2 * end] + "  出 " + counts[2 * end + 1];
    }

    void pass(int index, long amount) {
        if (amount <= 0) throw new IllegalArgumentException("计轴增量须为正");
        counts[index] = Math.addExact(counts[index], amount);
        confirmedUntil = -1;
    }

    void confirm(long step) {
        var state = evaluate();
        if (!state.healthy() || state.clear()) confirmedUntil = step + 200;
    }

    void fault() {
        origin = null;
        confirmedUntil = -1;
    }

    boolean confirmed(long step) {
        return step < confirmedUntil;
    }

    AxleState sample(long step, boolean reset) {
        if (reset && !held && confirmed(step)) {
            origin = counts.clone();
            generation++;
            confirmedUntil = -1;
        }
        held = reset;
        var state = evaluate();
        if (!state.healthy() && origin != null) fault();
        return state;
    }

    AxleState evaluate() {
        if (origin == null) return AxleEvaluator.FAILED;
        return AxleEvaluator.evaluate(
                List.of(
                        new AxleReading(
                                local,
                                counts[0] - origin[0],
                                counts[1] - origin[1],
                                generation,
                                true),
                        new AxleReading(
                                remote,
                                counts[2] - origin[2],
                                counts[3] - origin[3],
                                generation,
                                true)));
    }
}
