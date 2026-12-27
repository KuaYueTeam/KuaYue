package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.*;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.*;

/**
 * Matches original messenger and electric links without synthesizing a connection.
 *
 * <p>Composite C/C2 supports expose one anchor pair per hanger, named with the arm suffix
 * ({@code overheadlinewirepoint_left}/{@code contactwirepoint_left} and the same for
 * {@code _right}); ordinary supports use the bare names. A messenger span pairs with the contact
 * span at the same block positions that keeps the same arm suffix at each end, so the two hangers
 * never cross-pair and mixed bare/suffixed spans pair on the arm actually selected at the C end.</p>
 */
public final class WirePairs {
    private WirePairs() {}

    private record Span(OverheadLineEndpoint from, OverheadLineEndpoint to) {}

    private static OverheadLineEndpoint anchor(OverheadLineEndpoint e, String bone, String secondary) {
        return new OverheadLineEndpoint(e.dimension(), e.blockPos(), bone, secondary);
    }

    /** Returns the arm suffix (empty for bare anchors) when {@code bone} is {@code base + suffix}. */
    private static String armSuffix(String bone, String base) {
        if (base.equals(bone)) return "";
        if ((base + OverheadSupportType.LEFT_SUFFIX).equals(bone)) return OverheadSupportType.LEFT_SUFFIX;
        if ((base + OverheadSupportType.RIGHT_SUFFIX).equals(bone)) return OverheadSupportType.RIGHT_SUFFIX;
        return null;
    }

    private static boolean contactAnchor(OverheadLineEndpoint endpoint) {
        return endpoint.bone() != null && armSuffix(endpoint.bone(), CONTACT_BONE) != null;
    }

    /** Contact counterpart of a messenger endpoint on the same support and same hanger arm. */
    private static OverheadLineEndpoint contactCounterpart(OverheadLineEndpoint endpoint) {
        if (endpoint.bone() == null) return null;
        String suffix = armSuffix(endpoint.bone(), MESSENGER_BONE);
        return suffix == null ? null : anchor(endpoint, CONTACT_BONE + suffix, null);
    }

    public static boolean contact(OverheadLineConnection wire) {
        return wire.kind() == ELECTRONIC_WIRE
                && contactAnchor(wire.from()) && contactAnchor(wire.to());
    }

    public static Map<OverheadLineConnection, OverheadLineConnection> match(Collection<OverheadLineConnection> links) {
        var result = new HashMap<OverheadLineConnection, OverheadLineConnection>();
        var lower = new HashMap<Span, OverheadLineConnection>();
        for (var wire : links) {
            if (contact(wire)) lower.put(new Span(wire.from(), wire.to()), wire);
        }
        for (var top : links) {
            if (top.kind() != OVERHEAD_LINE_WIRE || top.from().contactBone() != null
                    || top.to().contactBone() != null) continue;
            var fromContact = contactCounterpart(top.from());
            var toContact = contactCounterpart(top.to());
            if (fromContact == null || toContact == null) continue;
            var bottom = lower.get(new Span(fromContact, toContact));
            if (bottom == null) continue;
            result.put(top, bottom);
        }
        return result;
    }
}
