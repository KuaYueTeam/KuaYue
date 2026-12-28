package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static cn.kycraft.kuayue.overhead_line.save.OverheadLineSavedData.AddResult.ADDED;

/**
 * Pure client-side placement-hint logic shared with the real two-click connection rules:
 * candidate lists come from {@link OverheadLineAnchors}, slot selection from
 * {@link OverheadLineAnchors#retainOrAvailable}, and green/red validation from
 * {@link WireConnectionRules#checkAdd}. No packet or input decision is made here.
 */
public final class WirePlacementPreview {
    private WirePlacementPreview() {}

    public enum Color { GREEN, RED, YELLOW }

    public record Marker(OverheadLineEndpoint endpoint, Vec3 point, Color color) {}

    /** Server-authoritative first selection echoed to the client. */
    public record Selection(OverheadLineWireKind kind, OverheadLineEndpoint endpoint) {}

    @FunctionalInterface
    public interface Resolver {
        @Nullable OverheadLineAnchors.Resolved resolve(OverheadLineEndpoint endpoint);
    }

    public record Request(
            OverheadLineWireKind kind,
            boolean itemUsable,
            boolean straight,
            @Nullable BlockPos aimedPos,
            boolean aimedCompatible,
            List<OverheadLineEndpoint> aimedCandidates,
            boolean aimedExclusive,
            @Nullable Selection first,
            boolean firstCompatible,
            List<OverheadLineEndpoint> firstCandidates,
            boolean firstExclusive,
            WireConnectionRules.Index existing,
            Resolver resolver) {
        public Request {
            Objects.requireNonNull(kind, "kind");
            aimedCandidates = List.copyOf(aimedCandidates);
            firstCandidates = List.copyOf(firstCandidates);
            Objects.requireNonNull(existing, "existing");
            Objects.requireNonNull(resolver, "resolver");
        }
    }

    public static List<Marker> markers(Request request) {
        if (!request.itemUsable()) return List.of();
        var markers = new ArrayList<Marker>(2);
        var first = request.first();
        OverheadLineEndpoint firstEndpoint = first != null && first.kind() == request.kind()
                ? first.endpoint() : null;
        if (firstEndpoint != null) {
            var resolved = request.resolver().resolve(firstEndpoint);
            if (resolved != null && resolved.primary() != null)
                markers.add(new Marker(firstEndpoint, resolved.primary(), Color.YELLOW));
        }
        if (request.aimedPos() == null || request.aimedCandidates().isEmpty()) return List.copyOf(markers);

        if (firstEndpoint == null) {
            var focused = OverheadLineAnchors.retainOrAvailable(null, request.aimedCandidates(),
                    request.kind(), request.existing(), request.aimedExclusive());
            var resolved = request.resolver().resolve(focused);
            if (resolved == null || resolved.primary() == null) return List.copyOf(markers);
            boolean connectable = request.aimedCompatible()
                    && WireConnectionRules.canAcceptAnchor(request.existing(), focused, request.kind(),
                            resolved.connectionMax(), request.aimedExclusive());
            markers.add(new Marker(focused, resolved.primary(), connectable ? Color.GREEN : Color.RED));
            return List.copyOf(markers);
        }

        boolean sameSupport = request.aimedPos().equals(firstEndpoint.blockPos());
        var aimedCandidate = request.aimedCandidates().getFirst();
        var firstChosen = request.firstCandidates().isEmpty() ? firstEndpoint
                : OverheadLineAnchors.retainOrAvailable(firstEndpoint, request.firstCandidates(),
                        request.kind(), request.existing(), request.firstExclusive());
        var aimedChosen = OverheadLineAnchors.retainOrAvailable(aimedCandidate, request.aimedCandidates(),
                request.kind(), request.existing(), request.aimedExclusive());
        var aimedResolved = request.resolver().resolve(aimedChosen);
        boolean connectable = false;
        if (!sameSupport && request.aimedCompatible() && request.firstCompatible()
                && aimedResolved != null && aimedResolved.primary() != null) {
            var firstResolved = request.resolver().resolve(firstChosen);
            if (firstResolved != null && firstResolved.primary() != null)
                connectable = validConnection(request, firstChosen, aimedChosen, firstResolved, aimedResolved);
        }
        if (aimedResolved != null && aimedResolved.primary() != null
                && !(sameSupport && aimedChosen.equals(firstEndpoint))) {
            markers.add(new Marker(aimedChosen, aimedResolved.primary(), connectable ? Color.GREEN : Color.RED));
        }
        return List.copyOf(markers);
    }

    private static boolean validConnection(Request request, OverheadLineEndpoint first,
                                           OverheadLineEndpoint aimed, OverheadLineAnchors.Resolved firstResolved,
                                           OverheadLineAnchors.Resolved aimedResolved) {
        if (first.blockPos().equals(aimed.blockPos())) return false;
        try {
            boolean firstIsFrom = Long.compare(first.blockPos().asLong(), aimed.blockPos().asLong()) < 0;
            var fromEndpoint = firstIsFrom ? first : aimed;
            var toEndpoint = firstIsFrom ? aimed : first;
            var fromResolved = firstIsFrom ? firstResolved : aimedResolved;
            var toResolved = firstIsFrom ? aimedResolved : firstResolved;
            var material = request.kind().primaryMaterial();
            var installation = OverheadLineAnchors.Span.between(fromResolved, toResolved).install(material);
            var link = new OverheadLineConnection(fromEndpoint, toEndpoint, request.kind(), material,
                    request.straight(), WireDiameter.DEFAULT, installation);
            boolean electronic = request.kind() == OverheadLineWireKind.ELECTRONIC_WIRE;
            boolean fromExclusive = electronic && (firstIsFrom ? request.firstExclusive() : request.aimedExclusive());
            boolean toExclusive = electronic && (firstIsFrom ? request.aimedExclusive() : request.firstExclusive());
            return WireConnectionRules.checkAdd(request.existing(), link,
                    fromResolved.connectionMax(), toResolved.connectionMax(),
                    fromExclusive, toExclusive) == ADDED;
        } catch (IllegalArgumentException invalidSpan) {
            return false;
        }
    }
}
