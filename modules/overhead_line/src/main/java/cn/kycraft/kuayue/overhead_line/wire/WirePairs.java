package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.*;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.*;

/** Matches original messenger and electric links without synthesizing a connection. */
public final class WirePairs {
    private WirePairs() {}

    private record Span(OverheadLineEndpoint from, OverheadLineEndpoint to) {}

    private static OverheadLineEndpoint anchor(OverheadLineEndpoint e, String bone, String secondary) {
        return new OverheadLineEndpoint(e.dimension(), e.blockPos(), bone, secondary);
    }

    public static boolean contact(OverheadLineConnection wire) {
        return wire.kind() == ELECTRONIC_WIRE && CONTACT_BONE.equals(wire.from().bone())
                && CONTACT_BONE.equals(wire.to().bone());
    }

    public static Map<OverheadLineConnection, OverheadLineConnection> match(Collection<OverheadLineConnection> links) {
        var result = new HashMap<OverheadLineConnection, OverheadLineConnection>();
        var lower = new HashMap<Span, OverheadLineConnection>();
        for (var wire : links) {
            if (contact(wire)) lower.put(new Span(wire.from(), wire.to()), wire);
        }
        for (var top : links) {
            if (top.kind() != OVERHEAD_LINE_WIRE || top.from().contactBone() != null
                    || !MESSENGER_BONE.equals(top.from().bone()) || !MESSENGER_BONE.equals(top.to().bone())) continue;
            var bottom = lower.get(new Span(anchor(top.from(), CONTACT_BONE, null),
                    anchor(top.to(), CONTACT_BONE, null)));
            if (bottom == null) continue;
            result.put(top, bottom);
        }
        return result;
    }
}
