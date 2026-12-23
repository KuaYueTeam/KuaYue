package cn.kycraft.kuayue.content.scheduling.diagram.client;

import static cn.kycraft.kuayue.time.RailwayClock.SECONDS_PER_SIM_SECOND;

import java.util.Locale;

/** The secondary axis is a fixed conversion, including when the server is lagging. */
final class RailwayPace {
    private RailwayPace() {}

    static String seconds(long railwaySeconds) {
        return seconds(railwaySeconds, SECONDS_PER_SIM_SECOND);
    }

    static String seconds(long railwaySeconds, int scale) {
        return railwaySeconds % scale == 0
                ? Long.toString(railwaySeconds / scale)
                : String.format(Locale.ROOT, "%.2f", (double) railwaySeconds / scale);
    }

    static String elapsed(long railwaySeconds) {
        long real = railwaySeconds / SECONDS_PER_SIM_SECOND;
        return String.format(
                Locale.ROOT,
                "%s%02d:%02d",
                real < 0 ? "-" : "",
                Math.abs(real / 60),
                Math.abs(real % 60));
    }

    static String relative(long delta) {
        if (delta == 0) return "现在";
        return (delta > 0 ? "还需 " : "已过 ") + seconds(Math.abs(delta)) + " 现实秒";
    }
}
