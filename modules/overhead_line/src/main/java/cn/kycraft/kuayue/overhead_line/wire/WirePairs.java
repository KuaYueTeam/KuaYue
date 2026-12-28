package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.block.support.OverheadSupportType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineAnchors.*;
import static cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind.*;

/**
 * Matches original messenger and electric links without synthesizing a connection.
 *
 * <p>Composite C/C2 supports expose one anchor pair per hanger, named with the arm suffix
 * ({@code overheadlinewirepoint_left}/{@code contactwirepoint_left} and the same for
 * {@code _right}); ordinary supports use the bare names. A messenger span pairs with the contact
 * span at the same block positions. Exact same-arm pairs always win first; remaining spans on
 * the same support pair are paired cross-arm (one-to-one) using the most matching arm suffixes and
 * the closest resolved anchors. Spans from different support pairs never pair, and combined
 * messenger+contact spans keep rendering their own cables and droppers.</p>
 */
public final class WirePairs {
    private WirePairs() {}

    /** Resolves an endpoint to its world anchor; used only to break equal suffix matches by distance. */
    @FunctionalInterface
    public interface AnchorResolver {
        @Nullable Vec3 resolve(OverheadLineEndpoint endpoint, OverheadLineWireKind kind);
    }

    private record Span(OverheadLineEndpoint from, OverheadLineEndpoint to) {}

    /** Canonical endpoint order for comparing or grouping two connections with the same support pair. */
    private record Oriented(OverheadLineEndpoint from, OverheadLineEndpoint to) {
        static Oriented of(OverheadLineConnection link) {
            if (Long.compare(link.from().blockPos().asLong(), link.to().blockPos().asLong()) <= 0) {
                return new Oriented(link.from(), link.to());
            }
            return new Oriented(link.to(), link.from());
        }
    }

    private record PairKey(ResourceKey<Level> dimension, BlockPos first, BlockPos second) {
        static PairKey of(OverheadLineConnection link) {
            var oriented = Oriented.of(link);
            return new PairKey(oriented.from.dimension(), oriented.from.blockPos(), oriented.to.blockPos());
        }
    }

    private record ArmPair(String from, String to) {}

    private static final Comparator<OverheadLineConnection> ENDPOINT_ORDER = Comparator
            .comparingLong((OverheadLineConnection link) -> Oriented.of(link).from.blockPos().asLong())
            .thenComparing(link -> Oriented.of(link).from.bone(), Comparator.nullsFirst(String::compareTo))
            .thenComparingLong(link -> Oriented.of(link).to.blockPos().asLong())
            .thenComparing(link -> Oriented.of(link).to.bone(), Comparator.nullsFirst(String::compareTo))
            .thenComparing(link -> link.kind().id());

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

    private static boolean messenger(OverheadLineConnection wire) {
        return wire.kind() == OVERHEAD_LINE_WIRE
                && wire.from().contactBone() == null && wire.to().contactBone() == null
                && messengerArmPair(wire) != null;
    }

    private static ArmPair messengerArmPair(OverheadLineConnection wire) {
        var oriented = Oriented.of(wire);
        if (oriented.from.bone() == null || oriented.to.bone() == null) return null;
        String from = armSuffix(oriented.from.bone(), MESSENGER_BONE);
        String to = armSuffix(oriented.to.bone(), MESSENGER_BONE);
        return from == null || to == null ? null : new ArmPair(from, to);
    }

    private static ArmPair contactArmPair(OverheadLineConnection wire) {
        var oriented = Oriented.of(wire);
        if (oriented.from.bone() == null || oriented.to.bone() == null) return null;
        String from = armSuffix(oriented.from.bone(), CONTACT_BONE);
        String to = armSuffix(oriented.to.bone(), CONTACT_BONE);
        return from == null || to == null ? null : new ArmPair(from, to);
    }

    /**
     * Matches messenger spans to contact spans on the same support pair. Exact same-arm pairs are
     * assigned first; remaining spans on that same pair fall back to a one-to-one cross-arm
     * matching ordered by matching-arm count and then resolved anchor distance.
     */
    public static Map<OverheadLineConnection, OverheadLineConnection> match(Collection<OverheadLineConnection> links) {
        return match(links, null);
    }

    public static Map<OverheadLineConnection, OverheadLineConnection> match(
            Collection<OverheadLineConnection> links, @Nullable AnchorResolver anchorResolver) {
        var result = new LinkedHashMap<OverheadLineConnection, OverheadLineConnection>();
        if (links == null || links.isEmpty()) return result;
        var contactsByPair = new HashMap<PairKey, List<OverheadLineConnection>>();
        var messengersByPair = new HashMap<PairKey, List<OverheadLineConnection>>();
        for (var wire : links) {
            if (contact(wire)) {
                contactsByPair.computeIfAbsent(PairKey.of(wire), ignored -> new ArrayList<>()).add(wire);
            } else if (messenger(wire)) {
                messengersByPair.computeIfAbsent(PairKey.of(wire), ignored -> new ArrayList<>()).add(wire);
            }
        }
        for (var entry : messengersByPair.entrySet()) {
            var tops = new ArrayList<>(entry.getValue());
            tops.sort(ENDPOINT_ORDER);
            var bottoms = new ArrayList<>(contactsByPair.getOrDefault(entry.getKey(), List.of()));
            bottoms.sort(ENDPOINT_ORDER);
            if (bottoms.isEmpty()) continue;

            // 1. Exact same-arm matches always win (left/left with left/left, right/right with right/right).
            var matchedTop = new HashSet<OverheadLineConnection>();
            var matchedBottom = new HashSet<OverheadLineConnection>();
            for (var top : tops) {
                var topArms = messengerArmPair(top);
                for (var bottom : bottoms) {
                    if (matchedBottom.contains(bottom)) continue;
                    if (topArms.equals(contactArmPair(bottom))) {
                        result.put(top, bottom);
                        matchedTop.add(top);
                        matchedBottom.add(bottom);
                        break;
                    }
                }
            }

            // 2. Cross-arm fallback on the same support pair: one-to-one, preferred by suffix match count
            // and then the closest anchor positions.
            var remainingTops = new ArrayList<OverheadLineConnection>();
            for (var top : tops) if (!matchedTop.contains(top)) remainingTops.add(top);
            var remainingBottoms = new ArrayList<OverheadLineConnection>();
            for (var bottom : bottoms) if (!matchedBottom.contains(bottom)) remainingBottoms.add(bottom);
            if (remainingTops.isEmpty() || remainingBottoms.isEmpty()) continue;
            result.putAll(matchFallback(remainingTops, remainingBottoms, anchorResolver));
        }
        return result;
    }

    private static Map<OverheadLineConnection, OverheadLineConnection> matchFallback(
            List<OverheadLineConnection> tops, List<OverheadLineConnection> bottoms,
            @Nullable AnchorResolver anchorResolver) {
        int topCount = tops.size();
        int bottomCount = bottoms.size();
        boolean topsAreRows = topCount <= bottomCount;
        int rows = topsAreRows ? topCount : bottomCount;
        int columns = topsAreRows ? bottomCount : topCount;
        int[][] score = new int[rows][columns];
        double[][] distance = new double[rows][columns];
        var anchorCache = new HashMap<OverheadLineEndpoint, Vec3>();
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                var top = topsAreRows ? tops.get(row) : tops.get(column);
                var bottom = topsAreRows ? bottoms.get(column) : bottoms.get(row);
                var topArms = messengerArmPair(top);
                var bottomArms = contactArmPair(bottom);
                score[row][column] = (topArms.from().equals(bottomArms.from()) ? 1 : 0)
                        + (topArms.to().equals(bottomArms.to()) ? 1 : 0);
                distance[row][column] = anchorDistance(top, bottom, anchorResolver, anchorCache);
            }
        }

        // Small rectangular assignment: every row must be paired with a distinct column. Maximize
        // the total matching-arm count, then minimize the total squared anchor distance.
        int[] parentMask = new int[1 << columns];
        int[] parentColumn = new int[1 << columns];
        Arrays.fill(parentMask, -1);
        Arrays.fill(parentColumn, -1);
        int[] bestScore = new int[1 << columns];
        double[] bestDistance = new double[1 << columns];
        Arrays.fill(bestScore, Integer.MIN_VALUE);
        Arrays.fill(bestDistance, Double.POSITIVE_INFINITY);
        bestScore[0] = 0;
        bestDistance[0] = 0;
        for (int mask = 0; mask < (1 << columns); mask++) {
            if (bestScore[mask] == Integer.MIN_VALUE) continue;
            int row = Integer.bitCount(mask);
            if (row >= rows) continue;
            for (int column = 0; column < columns; column++) {
                if ((mask & (1 << column)) != 0) continue;
                int nextMask = mask | (1 << column);
                int nextScore = bestScore[mask] + score[row][column];
                double nextDistance = bestDistance[mask] + distance[row][column];
                if (better(nextScore, nextDistance, bestScore[nextMask], bestDistance[nextMask])) {
                    bestScore[nextMask] = nextScore;
                    bestDistance[nextMask] = nextDistance;
                    parentMask[nextMask] = mask;
                    parentColumn[nextMask] = column;
                }
            }
        }
        int finalMask = -1;
        for (int mask = 0; mask < (1 << columns); mask++) {
            if (Integer.bitCount(mask) != rows || bestScore[mask] == Integer.MIN_VALUE) continue;
            if (finalMask == -1 || better(bestScore[mask], bestDistance[mask], bestScore[finalMask], bestDistance[finalMask])) {
                finalMask = mask;
            }
        }
        if (finalMask == -1) return Map.of();
        int[] chosen = new int[rows];
        int cursor = finalMask;
        for (int row = rows - 1; row >= 0; row--) {
            chosen[row] = parentColumn[cursor];
            cursor = parentMask[cursor];
        }
        var result = new LinkedHashMap<OverheadLineConnection, OverheadLineConnection>();
        for (int row = 0; row < rows; row++) {
            int column = chosen[row];
            if (topsAreRows) result.put(tops.get(row), bottoms.get(column));
            else result.put(tops.get(column), bottoms.get(row));
        }
        return result;
    }

    private static boolean better(int score, double distance, int otherScore, double otherDistance) {
        if (score != otherScore) return score > otherScore;
        if (Double.isFinite(distance) && Double.isFinite(otherDistance)) return distance < otherDistance;
        return distance < otherDistance;
    }

    private static double anchorDistance(OverheadLineConnection top, OverheadLineConnection bottom,
                                         @Nullable AnchorResolver anchorResolver,
                                         HashMap<OverheadLineEndpoint, Vec3> anchorCache) {
        if (anchorResolver == null) return 0;
        var topOriented = Oriented.of(top);
        var bottomOriented = Oriented.of(bottom);
        Vec3 topFrom = anchor(topOriented.from, top.kind(), anchorResolver, anchorCache);
        Vec3 topTo = anchor(topOriented.to, top.kind(), anchorResolver, anchorCache);
        Vec3 bottomFrom = anchor(bottomOriented.from, bottom.kind(), anchorResolver, anchorCache);
        Vec3 bottomTo = anchor(bottomOriented.to, bottom.kind(), anchorResolver, anchorCache);
        if (topFrom == null || topTo == null || bottomFrom == null || bottomTo == null) {
            return Double.POSITIVE_INFINITY;
        }
        return topFrom.distanceToSqr(bottomFrom) + topTo.distanceToSqr(bottomTo);
    }

    private static @Nullable Vec3 anchor(OverheadLineEndpoint endpoint, OverheadLineWireKind kind,
                                         AnchorResolver anchorResolver,
                                         HashMap<OverheadLineEndpoint, Vec3> anchorCache) {
        if (!anchorCache.containsKey(endpoint)) {
            anchorCache.put(endpoint, anchorResolver.resolve(endpoint, kind));
        }
        return anchorCache.get(endpoint);
    }
}
