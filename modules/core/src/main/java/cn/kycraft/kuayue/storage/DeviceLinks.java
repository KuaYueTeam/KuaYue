package cn.kycraft.kuayue.storage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** Shared point-to-point void linking logic for the device data cable. */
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

    /** Perform a point-A to point-B select/link/unlink interaction with a {@link DeviceLinkEndpoint}. */
    public static String interact(ServerPlayer player, ItemStack cable, BlockPos pos) {
        Level level = player.level();
        if (!level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof DeviceLinkEndpoint target)) {
            return "该方块不支持数据线缆连接";
        }
        String dim = level.dimension().location().toString();
        CompoundTag tag = cable.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!hasSelection(tag)) {
            CustomData.update(DataComponents.CUSTOM_DATA, cable, t -> select(t, pos, dim));
            return "已选中 " + target.linkLabel() + "，请右击目标设备连接；潜行右击空气取消";
        }
        BlockPos startPos = selectedPos(tag);
        Outcome check = validateSelection(tag, pos, dim);
        CustomData.update(DataComponents.CUSTOM_DATA, cable, DeviceLinks::clear);
        if (check == Outcome.WRONG_DIMENSION) {
            return "不能跨维度连接设备，已取消选中";
        }
        if (check == Outcome.SAME_BLOCK) {
            return "已取消选中，不能连接设备自身";
        }
        if (!level.hasChunkAt(startPos) || !(level.getBlockEntity(startPos) instanceof DeviceLinkEndpoint start)) {
            return "起点设备已移除或未加载，已取消选中";
        }
        return applyPair(startPos.immutable(), start, pos.immutable(), target).message();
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
     * explicit void-cable links with automatic horizontal-adjacent connections for compatible
     * endpoints.
     */
    public static List<BlockPos> connectedPositions(
            Level level, BlockPos self, DeviceLinkEndpoint endpoint) {
        if (level == null || self == null || endpoint == null) return List.of();
        return connectedPositions(
                self,
                endpoint,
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
        Objects.requireNonNull(self, "self");
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(lookup, "lookup");
        BlockPos origin = self.immutable();
        var result = new LinkedHashSet<BlockPos>();

        // 1. Explicit symmetric void-cable links.
        for (BlockPos otherPos : endpoint.linkedPositions()) {
            if (otherPos == null || otherPos.equals(origin)) continue;
            var peer = lookup.apply(otherPos);
            if (peer != null
                    && endpoint.canLinkTo(peer)
                    && peer.canLinkTo(endpoint)
                    && peer.linkedPositions().contains(origin)) {
                result.add(otherPos.immutable());
            }
        }

        // 2. Horizontal-adjacent auto-connection for compatible endpoints.
        if (endpoint.singleHost()) {
            if (endpoint.linkedPositions().isEmpty()) {
                BlockPos unique = uniqueAdjacentCompatible(origin, endpoint, lookup);
                if (unique != null) result.add(unique);
            }
            return List.copyOf(result);
        }

        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos adjPos = origin.relative(dir).immutable();
            if (result.contains(adjPos)) continue;
            var peer = lookup.apply(adjPos);
            if (peer == null || !endpoint.canLinkTo(peer) || !peer.canLinkTo(endpoint)) continue;
            if (peer.singleHost()) {
                if (peer.linkedPositions().isEmpty()
                        && origin.equals(uniqueAdjacentCompatible(adjPos, peer, lookup))) {
                    result.add(adjPos);
                }
            } else {
                result.add(adjPos);
            }
        }
        return List.copyOf(result);
    }

    private static BlockPos uniqueAdjacentCompatible(
            BlockPos self,
            DeviceLinkEndpoint endpoint,
            Function<BlockPos, DeviceLinkEndpoint> lookup) {
        var matches = new ArrayList<BlockPos>(4);
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos adjPos = self.relative(dir).immutable();
            var peer = lookup.apply(adjPos);
            if (peer != null && endpoint.canLinkTo(peer) && peer.canLinkTo(endpoint)) {
                matches.add(adjPos);
            }
        }
        return matches.size() == 1 ? matches.getFirst() : null;
    }
}
