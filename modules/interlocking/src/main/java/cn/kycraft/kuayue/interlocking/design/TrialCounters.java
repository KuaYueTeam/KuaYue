package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.RelayExchange.*;

import java.util.*;

/** Two virtual heads for a single-station trial. Only a confirmed reset establishes an origin. */
final class TrialCounters {
    private final ChannelKey local;
    private final ChannelKey remote;
    private final long[] counts = new long[4];
    private long[] origin;
    private final AxleReset relay = new AxleReset();
    private final long[] confirmedUntil = {-1, -1};
    private int simulated;
    private final boolean dual;
    private int generation;

    TrialCounters(ChannelKey channel) {
        this(channel, UUID.randomUUID(), false);
    }

    TrialCounters(ChannelKey channel, UUID peer, boolean dual) {
        this.dual = dual;
        local = channel;
        remote =
                ChannelKey.terminal(
                        channel.dimension(), peer, ChannelKey.Port.AXLE, ChannelKey.Direction.RX);
    }

    record View(AxleState state, String left, String right, int end, boolean confirmed, boolean dual) {
        String totals(int index) { return index == 0 ? left : right; }
    }

    View view(ChannelKey ch, long step) {
        int end = end(ch);
        return new View(evaluate(), totals(0), totals(1), end, confirmed(step, end), dual);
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
        Arrays.fill(confirmedUntil, -1);
    }

    void confirm(long step) {
        confirm(step, 0);
    }

    void confirm(long step, int end) {
        var state = evaluate();
        if (!state.healthy() || state.clear()) confirmedUntil[end] = step + 200;
    }

    void simulatePeer(long step) {
        confirm(step, 1);
        simulated = AxleReset.RIGHT;
    }

    boolean dual() {
        return dual;
    }

    void fault() {
        origin = null;
        simulated = 0;
        relay.interrupt();
        Arrays.fill(confirmedUntil, -1);
    }

    boolean confirmed(long step) {
        return confirmed(step, 0);
    }

    boolean confirmed(long step, int end) {
        return step < confirmedUntil[end];
    }

    AxleState sample(long step, boolean reset) {
        return sample(step, reset ? AxleReset.LEFT : 0);
    }

    AxleState sample(long step, int buttons) {
        buttons |= simulated;
        simulated = 0;
        for (int end = 0; end < 2; end++) {
            if (!confirmed(step, end)) buttons &= ~(1 << end);
            if ((buttons & (1 << end)) != 0) confirmedUntil[end] = -1;
        }
        var state = evaluate();
        if (relay.sample(step, dual, buttons, origin == null || state.clear(),
                counts[0], counts[1], counts[2], counts[3])) {
            origin = counts.clone();
            generation++;
            return evaluate();
        }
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
