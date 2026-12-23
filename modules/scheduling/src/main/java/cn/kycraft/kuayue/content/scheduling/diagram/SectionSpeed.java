package cn.kycraft.kuayue.content.scheduling.diagram;

import static cn.kycraft.kuayue.content.scheduling.diagram.Timetable.*;
import static cn.kycraft.kuayue.time.RailwayClock.SECONDS_PER_SIM_SECOND;

import java.util.List;

/**
 * A leg of one service. Use the directed survey length, never the ordinate on the printed graph.
 */
public record SectionSpeed(String label, double metres, double limit) {
    public static SectionSpeed of(List<Route> routes, Rules rules, Request train, int index) {
        var leg = train.legs().get(index);
        var line = routes.get(leg.route()).line();
        String label =
                leg.number()
                        + " "
                        + line.stations().get(leg.from()).name()
                        + "—"
                        + line.stations().get(leg.to()).name();
        return new SectionSpeed(
                label, leg.metres(line), Math.min(train.stock().speed(), rules.speed(leg.route())));
    }

    public double average(int railwaySeconds) {
        return metres * 3.6 * SECONDS_PER_SIM_SECOND / railwaySeconds;
    }

    public int seconds(double kmh) {
        check(kmh > 0 && Double.isFinite(kmh), label + " 均速须大于零");
        check(kmh <= limit, label + " 均速不得超过 " + limit + " km/h");
        return railwaySeconds(metres, kmh);
    }

    static int railwaySeconds(double metres, double kmh) {
        double time = metres * 3.6 * SECONDS_PER_SIM_SECOND / kmh;
        check(time > 0 && time <= Interval.MAX + 1e-8, "区间运行时分超出范围");
        // Round up to a full railway second. Allow an inverse of a dragged integral duration.
        return Math.max(1, (int) Math.ceil(time - 1e-8));
    }
}
