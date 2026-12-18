package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.Resolved;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Recomputes the stored {@link WireSpanSimulation.Installation} of every span attached to an
 * edited support using the same rules as installation. The calculation is pure: the caller
 * resolves the edited end with its pending pose and the other end from the current world, and
 * nothing is written until every affected span has been validated.
 */
public final class OverheadLineRecalculator {
    public static final String ERROR_ANCHOR = "wire_anchor";
    public static final String ERROR_REMOTE = "wire_remote";
    public static final String ERROR_LENGTH = "wire_length";

    private OverheadLineRecalculator() {}

    @FunctionalInterface
    public interface Resolver {
        @Nullable Resolved resolve(OverheadLineEndpoint endpoint);
    }

    public record Replacement(OverheadLineConnection previous, OverheadLineConnection replacement) {
        public Replacement {
            if (previous == null || replacement == null) {
                throw new IllegalArgumentException("Replacement requires both connections");
            }
        }
    }

    public record Outcome(List<Replacement> replacements, @Nullable String error) {
        public Outcome {
            replacements = List.copyOf(replacements);
        }

        public boolean failed() {
            return error != null;
        }
    }

    /**
     * @param links            stored connections touching {@code editedPosition}
     * @param editedPosition   block position of the support being adjusted
     * @param editedResolver   resolves the edited support's anchors using its pending state
     * @param existingResolver resolves the opposite support's anchors from its current state
     */
    public static Outcome recalculate(List<OverheadLineConnection> links, BlockPos editedPosition,
                                      Resolver editedResolver, Resolver existingResolver) {
        List<Replacement> replacements = new ArrayList<>(links.size());
        for (var link : links) {
            boolean atFrom = link.from().blockPos().equals(editedPosition);
            boolean atTo = link.to().blockPos().equals(editedPosition);
            if (!atFrom && !atTo) return new Outcome(List.of(), ERROR_ANCHOR);

            var localEndpoint = atFrom ? link.from() : link.to();
            var local = editedResolver.resolve(localEndpoint);
            if (invalid(local)) return new Outcome(List.of(), ERROR_ANCHOR);
            // Pre-simulation / straight electronic wires without an installation keep their
            // original record unchanged; only the local anchor check above still applies.
            if (link.installation() == null) continue;

            var remoteEndpoint = atFrom ? link.to() : link.from();
            var remote = existingResolver.resolve(remoteEndpoint);
            if (invalid(remote)) return new Outcome(List.of(), ERROR_REMOTE);

            var from = atFrom ? local : remote;
            var to = atFrom ? remote : local;
            try {
                var endpoints = new WireSpanSimulation.Endpoints(from.primary(), to.primary(),
                        from.contact(), to.contact());
                var installation = WireSpanSimulation.install(endpoints, link.material());
                var replacement = new OverheadLineConnection(link.from(), link.to(), link.kind(),
                        link.material(), link.straight(), link.wireDia(), installation);
                replacements.add(new Replacement(link, replacement));
            } catch (IllegalArgumentException invalidSpan) {
                return new Outcome(List.of(), ERROR_LENGTH);
            }
        }
        return new Outcome(replacements, null);
    }

    private static boolean invalid(@Nullable Resolved resolved) {
        return resolved == null || resolved.primary() == null;
    }
}
