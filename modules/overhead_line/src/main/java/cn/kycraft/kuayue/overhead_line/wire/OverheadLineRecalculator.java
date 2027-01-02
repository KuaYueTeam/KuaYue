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
        return recalculate(links, editedPosition, editedResolver, existingResolver, existingResolver);
    }

    /**
     * @param previousResolver resolves this support's anchors before the edit, so spans on an
     *                         unchanged hanger keep their stored length (including counterweight tuning)
     */
    public static Outcome recalculate(List<OverheadLineConnection> links, BlockPos editedPosition,
                                      Resolver editedResolver, Resolver existingResolver,
                                      Resolver previousResolver) {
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
            // Only spans whose own physical anchor actually moved are rebuilt. A span attached to
            // another C/C2 hanger keeps its stored length (including counterweight-tuned rest length).
            var previousLocal = previousResolver.resolve(localEndpoint);
            if (previousLocal != null && !invalid(previousLocal) && sameAnchor(previousLocal, local)) continue;

            var remoteEndpoint = atFrom ? link.to() : link.from();
            var remote = existingResolver.resolve(remoteEndpoint);
            if (invalid(remote)) return new Outcome(List.of(), ERROR_REMOTE);

            var from = atFrom ? local : remote;
            var to = atFrom ? remote : local;
            try {
                var installation = OverheadLineAnchors.Span.between(from, to).install(link.material());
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

    private static boolean sameAnchor(Resolved first, Resolved second) {
        if (first.contactOnly() != second.contactOnly()) return false;
        if (first.primary().distanceToSqr(second.primary()) > 1.0e-12) return false;
        if (first.contact() == null || second.contact() == null)
            return first.contact() == null && second.contact() == null;
        return first.contact().distanceToSqr(second.contact()) <= 1.0e-12;
    }
}
