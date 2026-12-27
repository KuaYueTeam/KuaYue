package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import org.jetbrains.annotations.Nullable;

/**
 * Pure rendering plan for one stored connection. Built independently of {@link WirePairs}:
 * pairing only decides whether two existing spans receive vertical droppers, never whether a
 * span itself is simulated and rendered. This keeps a messenger span visible even when its
 * contact wire is attached to another C/C2 hanger and therefore intentionally does not pair.
 */
public record OverheadLineWirePlan(OverheadLineAnchors.Resolved from, OverheadLineAnchors.Resolved to,
                                   WireSpanSimulation.Endpoints pins, OverheadLineMaterial material,
                                   WireSpanSimulation.Installation installation) {
    public static @Nullable OverheadLineWirePlan of(@Nullable OverheadLineConnection link,
                                                    @Nullable OverheadLineAnchors.Resolved from,
                                                    @Nullable OverheadLineAnchors.Resolved to) {
        if (link == null || link.installation() == null || from == null || to == null) return null;
        try {
            var layout = OverheadLineAnchors.Span.between(from, to);
            return new OverheadLineWirePlan(from, to, layout.pins(),
                    layout.material(link.material()), layout.restore(link.installation()));
        } catch (IllegalArgumentException invalidSpan) {
            return null;
        }
    }
}
