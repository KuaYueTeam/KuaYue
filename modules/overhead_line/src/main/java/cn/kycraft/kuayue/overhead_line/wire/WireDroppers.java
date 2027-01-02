package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * Samples the vertical/slanted dropper segments between one paired messenger curve and contact
 * curve. Both curves are sampled at the same material station, so cross-arm spans (whose curves
 * are laterally offset) get droppers joining the two actual curves instead of an assumed shared
 * X/Z line.
 */
public final class WireDroppers {
    private WireDroppers() {}

    public static List<WireSpanSimulation.Segment> segments(List<Vec3> messenger, List<Vec3> contact) {
        if (messenger.size() < 2 || contact.size() < 2) return List.of();
        var pins = new WireSpanSimulation.Endpoints(messenger.getFirst(), messenger.getLast(),
                contact.getFirst(), contact.getLast());
        var segments = new ArrayList<WireSpanSimulation.Segment>();
        for (double station : WireSpanSimulation.dropperStations(pins)) {
            var start = sample(messenger, station);
            var end = sample(contact, station);
            if (start.distanceToSqr(end) > 1.0e-8) {
                segments.add(new WireSpanSimulation.Segment(start, end));
            }
        }
        return List.copyOf(segments);
    }

    /** Sample by normalized curve station; both simulations use the same station parameter. */
    public static Vec3 sample(List<Vec3> points, double station) {
        if (points.isEmpty()) return Vec3.ZERO;
        if (points.size() == 1) return points.getFirst();
        double clamped = Math.clamp(station, 0.0, 1.0);
        double index = clamped * (points.size() - 1);
        int left = Math.min((int) index, points.size() - 2);
        return points.get(left).lerp(points.get(left + 1), index - left);
    }
}
