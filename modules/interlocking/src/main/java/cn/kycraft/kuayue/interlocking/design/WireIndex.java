package cn.kycraft.kuayue.interlocking.design;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;

import java.util.*;

/**
 * Reverse lookup for the two historically one-sided connections, interface cabinet to rack and CBI
 * host to frame. The host block entity remains authoritative. Rebuilt on host load (including old
 * saves) and kept across chunk unloads so a nameplate never loads a chunk.
 */
public final class WireIndex {
    private final Map<BlockPos, Set<BlockPos>> ends = new HashMap<>();
    private final Map<BlockPos, Set<BlockPos>> hosts = new HashMap<>();

    WireIndex() {}

    /** Publish this host's complete set of manual connections, or an empty set on removal. */
    public static void update(ServerLevel level, BlockPos host, Set<BlockPos> targets) {
        var world = RelayWorld.get(level);
        if (world.wires.replace(host, targets)) world.setDirty();
    }

    boolean replace(BlockPos host, Set<BlockPos> targets) {
        Set<BlockPos> previous = ends.getOrDefault(host, Set.of());
        if (previous.equals(targets)) return false;
        for (var pos : previous) {
            var owners = hosts.get(pos);
            owners.remove(host);
            if (owners.isEmpty()) hosts.remove(pos);
        }
        ends.remove(host);
        if (!targets.isEmpty()) {
            ends.put(host, Set.copyOf(targets));
            for (var pos : targets) hosts.computeIfAbsent(pos, p -> new HashSet<>()).add(host);
        }
        return true;
    }

    Set<BlockPos> hostsAt(BlockPos pos) {
        return hosts.getOrDefault(pos, Set.of());
    }

    void load(CompoundTag tag) {
        for (var entry : tag.getList("SignalWireIndex", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            var targets = new HashSet<BlockPos>();
            for (long value : row.getLongArray("Ends")) targets.add(BlockPos.of(value));
            replace(BlockPos.of(row.getLong("Host")), targets);
        }
    }

    void save(CompoundTag tag) {
        var list = new ListTag();
        ends.forEach(
                (host, targets) -> {
                    var row = new CompoundTag();
                    row.putLong("Host", host.asLong());
                    row.putLongArray(
                            "Ends", targets.stream().mapToLong(BlockPos::asLong).toArray());
                    list.add(row);
                });
        tag.put("SignalWireIndex", list);
    }
}
