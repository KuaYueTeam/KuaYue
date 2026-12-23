package cn.kycraft.kuayue.storage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/** Selection and connectivity rules for signal wires and adjacent devices. */
public final class DeviceLinks {
    public static final String LINK_POS_KEY = "LinkPos";
    public static final String LINK_DIM_KEY = "LinkDim";

    public enum Outcome {
        SELECTED,
        CANCELLED,
        LINKED,
        UNLINKED,
        SAME_BLOCK,
        WRONG_DIMENSION,
        MISSING_START,
        REJECTED
    }

    public record LinkResult(Outcome outcome, String message) {}

    private DeviceLinks() {}

    public static void select(CompoundTag tag, BlockPos pos, String dimension) {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(dimension, "dimension");
        tag.putLong(LINK_POS_KEY, pos.asLong());
        tag.putString(LINK_DIM_KEY, dimension);
    }

    public static void clear(CompoundTag tag) {
        if (tag == null) return;
        tag.remove(LINK_POS_KEY);
        tag.remove(LINK_DIM_KEY);
        tag.remove("WireOrigin");
    }

    public static boolean hasSelection(CompoundTag tag) {
        return tag != null && tag.contains(LINK_POS_KEY) && tag.contains(LINK_DIM_KEY);
    }

    public static BlockPos selectedPos(CompoundTag tag) {
        return hasSelection(tag) ? BlockPos.of(tag.getLong(LINK_POS_KEY)) : null;
    }

    public static String selectedDim(CompoundTag tag) {
        return hasSelection(tag) ? tag.getString(LINK_DIM_KEY) : null;
    }

    public static Outcome validateSelection(CompoundTag tag, BlockPos targetPos, String targetDim) {
        if (!hasSelection(tag)) return Outcome.MISSING_START;
        String startDim = selectedDim(tag);
        if (!Objects.equals(startDim, targetDim)) return Outcome.WRONG_DIMENSION;
        if (Objects.equals(selectedPos(tag), targetPos)) return Outcome.SAME_BLOCK;
        return Outcome.LINKED;
    }

    /** Clear pending selection on the cable item. Returns {@code true} if a selection was cleared. */
    public static boolean cancel(ItemStack cable) {
        if (cable == null || cable.isEmpty()) return false;
        var existing = cable.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!hasSelection(existing)) return false;
        CustomData.update(DataComponents.CUSTOM_DATA, cable, DeviceLinks::clear);
        return true;
    }

    /**
     * Run a signal wire without toggling an existing connection or silently unplugging a
     * single-host peripheral. A manual connection can disambiguate two adjacent computers.
     */
    public static LinkResult connect(
            BlockPos a, DeviceLinkEndpoint first, BlockPos b, DeviceLinkEndpoint second) {
        return connect(a, first, b, second, pos -> false, pos -> null);
    }

    public static LinkResult connect(
            Level level,
            BlockPos a,
            DeviceLinkEndpoint first,
            BlockPos b,
            DeviceLinkEndpoint second) {
        if (level == null) return connect(a, first, b, second);
        return connect(
                a,
                first,
                b,
                second,
                level::hasChunkAt,
                pos ->
                        level.hasChunkAt(pos)
                                        && level.getBlockEntity(pos)
                                                instanceof DeviceLinkEndpoint found
                                ? found
                                : null);
    }

    public static LinkResult connect(
            BlockPos a,
            DeviceLinkEndpoint first,
            BlockPos b,
            DeviceLinkEndpoint second,
            Predicate<BlockPos> isLoaded,
            Function<BlockPos, DeviceLinkEndpoint> lookup) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(b, "b");
        Objects.requireNonNull(second, "second");
        Objects.requireNonNull(isLoaded, "isLoaded");
        Objects.requireNonNull(lookup, "lookup");
        BlockPos firstOrigin = first.wireOrigin(a).immutable();
        BlockPos secondOrigin = second.wireOrigin(b).immutable();
        if (firstOrigin.equals(secondOrigin)) {
            return new LinkResult(Outcome.SAME_BLOCK, "已取消选中，不能连接设备自身");
        }
        if (!first.canLinkTo(second) || !second.canLinkTo(first)) {
            return new LinkResult(
                    Outcome.REJECTED,
                    "无法连接 " + first.linkLabel() + " ↔ " + second.linkLabel());
        }
        if (first.linkedPositions().contains(secondOrigin)
                && second.linkedPositions().contains(firstOrigin)) {
            return new LinkResult(Outcome.LINKED, "已有信号线连接");
        }
        if (occupied(firstOrigin, first, secondOrigin, isLoaded, lookup)
                || occupied(secondOrigin, second, firstOrigin, isLoaded, lookup)) {
            return new LinkResult(Outcome.REJECTED, "请先用电工钳剪断外设原有的信号线");
        }
        return applyPair(firstOrigin, first, secondOrigin, second);
    }

    private static boolean occupied(
            BlockPos self,
            DeviceLinkEndpoint endpoint,
            BlockPos target,
            Predicate<BlockPos> isLoaded,
            Function<BlockPos, DeviceLinkEndpoint> lookup) {
        if (!endpoint.singleHost()) return false;
        for (BlockPos existing : List.copyOf(endpoint.linkedPositions())) {
            if (existing == null || existing.equals(self) || existing.equals(target)) continue;
            if (isLoaded.test(existing) && !isSymmetricPeer(self, endpoint, existing, lookup)) {
                endpoint.unlink(existing);
                continue;
            }
            return true;
        }
        return false;
    }

    private static boolean isSymmetricPeer(
            BlockPos self,
            DeviceLinkEndpoint endpoint,
            BlockPos otherPos,
            Function<BlockPos, DeviceLinkEndpoint> lookup) {
        var peer = lookup.apply(otherPos);
        if (peer == null) return false;
        BlockPos peerOrigin = peer.wireOrigin(otherPos).immutable();
        if (peerOrigin.equals(self)) return false;
        var canonical = peerOrigin.equals(otherPos) ? peer : lookup.apply(peerOrigin);
        if (canonical == null) canonical = peer;
        return endpoint.canLinkTo(canonical)
                && canonical.canLinkTo(endpoint)
                && canonical.linkedPositions().contains(self);
    }

    private static boolean hasActiveExplicitLink(
            BlockPos self,
            DeviceLinkEndpoint endpoint,
            Predicate<BlockPos> isLoaded,
            Function<BlockPos, DeviceLinkEndpoint> lookup) {
        for (BlockPos other : endpoint.linkedPositions()) {
            if (other == null || other.equals(self)) continue;
            if (!isLoaded.test(other)) return true;
            if (isSymmetricPeer(self, endpoint, other, lookup)) return true;
        }
        return false;
    }

    private static List<BlockPos> ports(BlockPos origin, DeviceLinkEndpoint endpoint) {
        BlockPos upper = endpoint.wireUpper(origin).immutable();
        return upper.equals(origin) ? List.of(origin) : List.of(origin, upper);
    }

    /**
     * Toggle a symmetric link between two endpoints after validating role compatibility.
     * Half-open dangling references are repaired to a clean symmetric link.
     */
    public static LinkResult applyPair(
            BlockPos firstPos,
            DeviceLinkEndpoint first,
            BlockPos secondPos,
            DeviceLinkEndpoint second) {
        Objects.requireNonNull(firstPos, "firstPos");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(secondPos, "secondPos");
        Objects.requireNonNull(second, "second");
        if (firstPos.equals(secondPos)) {
            return new LinkResult(Outcome.SAME_BLOCK, "已取消选中，不能连接设备自身");
        }
        if (!first.canLinkTo(second) || !second.canLinkTo(first)) {
            return new LinkResult(
                    Outcome.REJECTED,
                    "无法连接 " + first.linkLabel() + " ↔ " + second.linkLabel());
        }
        boolean linkedFirst = first.linkedPositions().contains(secondPos);
        boolean linkedSecond = second.linkedPositions().contains(firstPos);
        boolean created;
        if (linkedFirst && linkedSecond) {
            first.unlink(secondPos);
            second.unlink(firstPos);
            created = false;
        } else if (linkedFirst || linkedSecond) {
            if (!linkedFirst) first.toggleLink(secondPos, second);
            if (!linkedSecond) second.toggleLink(firstPos, first);
            created = true;
        } else {
            created = first.toggleLink(secondPos, second);
            if (created) {
                if (!second.linkedPositions().contains(firstPos)) {
                    second.toggleLink(firstPos, first);
                }
            } else {
                second.unlink(firstPos);
            }
        }
        return new LinkResult(
                created ? Outcome.LINKED : Outcome.UNLINKED,
                (created ? "已连接 " : "已断开 ") + first.linkLabel() + " ↔ " + second.linkLabel());
    }

    /** Notify all loaded peers to drop references to {@code self} (called when {@code self} is removed). */
    public static void unlinkAll(Level level, BlockPos self, Collection<BlockPos> linked) {
        if (level == null || level.isClientSide || linked == null || linked.isEmpty()) return;
        for (BlockPos other : List.copyOf(linked)) {
            if (level.hasChunkAt(other) && level.getBlockEntity(other) instanceof DeviceLinkEndpoint endpoint) {
                endpoint.unlink(self);
            }
        }
    }

    /**
     * Resolve all currently connected peer positions for {@code endpoint}: combines symmetric
     * explicit signal wires with automatic horizontal-adjacent connections for compatible
     * endpoints.
     */
    public static List<BlockPos> connectedPositions(
            Level level, BlockPos self, DeviceLinkEndpoint endpoint) {
        if (level == null || self == null || endpoint == null) return List.of();
        return connectedPositions(
                self,
                endpoint,
                level::hasChunkAt,
                pos ->
                        level.hasChunkAt(pos)
                                        && level.getBlockEntity(pos)
                                                instanceof DeviceLinkEndpoint found
                                ? found
                                : null);
    }

    public static List<BlockPos> connectedPositions(
            BlockPos self,
            DeviceLinkEndpoint endpoint,
            Function<BlockPos, DeviceLinkEndpoint> lookup) {
        return connectedPositions(self, endpoint, pos -> true, lookup);
    }

    public static List<BlockPos> connectedPositions(
            BlockPos self,
            DeviceLinkEndpoint endpoint,
            Predicate<BlockPos> isLoaded,
            Function<BlockPos, DeviceLinkEndpoint> lookup) {
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(isLoaded, "isLoaded");
        Objects.requireNonNull(lookup, "lookup");
        BlockPos origin = endpoint.wireOrigin(self).immutable();
        var result = new LinkedHashSet<BlockPos>();

        // 1. Explicit symmetric signal wires.
        for (BlockPos otherPos : endpoint.linkedPositions()) {
            if (otherPos == null) continue;
            var peer = lookup.apply(otherPos);
            if (peer == null) continue;
            BlockPos peerOrigin = peer.wireOrigin(otherPos).immutable();
            if (peerOrigin.equals(origin)) continue;
            var canonical = peerOrigin.equals(otherPos) ? peer : lookup.apply(peerOrigin);
            if (canonical == null) canonical = peer;
            if (endpoint.canLinkTo(canonical)
                    && canonical.canLinkTo(endpoint)
                    && canonical.linkedPositions().contains(origin)) {
                result.add(peerOrigin);
            }
        }

        // 2. Horizontal-adjacent auto-connection for compatible endpoints.
        if (endpoint.singleHost()) {
            if (!hasActiveExplicitLink(origin, endpoint, isLoaded, lookup)) {
                BlockPos unique = uniqueAdjacentCompatible(origin, endpoint, lookup);
                if (unique != null) result.add(unique);
            }
            return List.copyOf(result);
        }

        for (BlockPos port : ports(origin, endpoint)) {
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos adjPos = port.relative(dir).immutable();
                var peer = lookup.apply(adjPos);
                if (peer == null) continue;
                BlockPos peerOrigin = peer.wireOrigin(adjPos).immutable();
                if (peerOrigin.equals(origin) || result.contains(peerOrigin)) continue;
                var canonical = peerOrigin.equals(adjPos) ? peer : lookup.apply(peerOrigin);
                if (canonical == null) canonical = peer;
                if (!endpoint.canLinkTo(canonical) || !canonical.canLinkTo(endpoint)) continue;
                if (canonical.singleHost()) {
                    if (!hasActiveExplicitLink(peerOrigin, canonical, isLoaded, lookup)
                            && origin.equals(uniqueAdjacentCompatible(peerOrigin, canonical, lookup))) {
                        result.add(peerOrigin);
                    }
                } else {
                    result.add(peerOrigin);
                }
            }
        }
        return List.copyOf(result);
    }

    private static BlockPos uniqueAdjacentCompatible(
            BlockPos origin,
            DeviceLinkEndpoint endpoint,
            Function<BlockPos, DeviceLinkEndpoint> lookup) {
        var matches = new LinkedHashSet<BlockPos>(4);
        for (BlockPos port : ports(origin, endpoint)) {
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                BlockPos adjPos = port.relative(dir).immutable();
                var peer = lookup.apply(adjPos);
                if (peer == null) continue;
                BlockPos peerOrigin = peer.wireOrigin(adjPos).immutable();
                if (peerOrigin.equals(origin)) continue;
                var canonical = peerOrigin.equals(adjPos) ? peer : lookup.apply(peerOrigin);
                if (canonical == null) canonical = peer;
                if (endpoint.canLinkTo(canonical) && canonical.canLinkTo(endpoint)) {
                    matches.add(peerOrigin);
                }
            }
        }
        return matches.size() == 1 ? matches.iterator().next() : null;
    }
}
