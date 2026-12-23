package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.RelayExchange.*;

import java.util.List;

/** Both samples use the same confirmed origin and are already oriented into the interval. */
final class AxleEvaluator {
    static final AxleState FAILED = new AxleState(0, 0, false, false);

    static AxleState evaluate(List<AxleReading> samples) {
        if (samples.size() != 2) return FAILED;
        var a = samples.getFirst();
        var b = samples.getLast();
        var left = a.channel().local();
        var right = b.channel().local();
        if (!a.healthy()
                || !b.healthy()
                || a.resetGen() != b.resetGen()
                || !a.channel().dimension().equals(b.channel().dimension())) return FAILED;
        if (left == null || right == null) {
            if (!a.channel().equals(b.channel())) return FAILED;
        } else if (left.port() != ChannelKey.Port.AXLE
                || right.port() != ChannelKey.Port.AXLE
                || left.direction() != ChannelKey.Direction.RX
                || right.direction() != ChannelKey.Direction.RX
                || left.terminalId().equals(right.terminalId())) return FAILED;
        long net = 0;
        try {
            for (var r : samples) {
                if (r.inAxles() < 0 || r.outAxles() < 0) return FAILED;
                net = Math.addExact(net, Math.subtractExact(r.inAxles(), r.outAxles()));
            }
        } catch (ArithmeticException overflow) {
            return FAILED;
        }
        return new AxleState(net, a.resetGen(), net == 0, net >= 0);
    }
}
