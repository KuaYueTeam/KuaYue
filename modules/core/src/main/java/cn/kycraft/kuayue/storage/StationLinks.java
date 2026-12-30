package cn.kycraft.kuayue.storage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.function.Supplier;

/**
 * The installed station equipment of a dimension. Chunk unload is not a disconnection.
 * Only physical installation, cabling and application selection are persisted here.
 * Live indications are always read from the running service.
 */
public final class StationLinks extends SavedData {
    /** Device identity, installation and hand-wired peers. An STPC selection belongs to its disk. */
    public record Node(UUID id, DeviceLinkEndpoint.Role role, Set<BlockPos> wires,
                       UUID stpc, boolean dispatch, int channel) {
        public Node {
            wires = Collections.unmodifiableSet(new LinkedHashSet<>(wires));
        }
    }

    private final Map<BlockPos, Node> nodes = new HashMap<>();

    /** One service directory per dimension, available before the first station chunk loads. */
    public static StationLinks get(ServerLevel world) {
        return world.getDataStorage().computeIfAbsent(
                new Factory<>(StationLinks::new, StationLinks::load), "kuayue_station_links");
    }

    /** Restore background applications without loading the station blocks. */
    public void forEach(DeviceLinkEndpoint.Role role, java.util.function.BiConsumer<BlockPos, Node> action) {
        nodes.forEach((pos, node) -> {
            if (role == node.role()) action.accept(pos, node);
        });
    }

    /** Return the current physical installation, including sleeping chunks. */
    public Node at(BlockPos pos) {
        return nodes.get(pos);
    }

    /** Publish from a block entity after placement or a change to its connections. */
    public void put(BlockPos pos, Node node) {
        if (!node.equals(nodes.put(pos.immutable(), node))) setDirty();
    }

    /** Called on destruction, never from BlockEntity.setRemoved or chunk unload. */
    public void remove(BlockPos pos) {
        if (nodes.remove(pos) != null) setDirty();
    }

    /** Only reciprocal wires and horizontal contacts carry traffic. */
    public List<BlockPos> peers(BlockPos pos) {
        var source = nodes.get(pos);
        if (source == null) return List.of();
        var result = new LinkedHashSet<BlockPos>();
        for (var target : source.wires()) {
            var other = nodes.get(target);
            if (other != null && other.wires().contains(pos) && compatible(source, other)) result.add(target);
        }
        for (var direction : Direction.Plane.HORIZONTAL) {
            var target = pos.relative(direction);
            var other = nodes.get(target);
            if (other != null && compatible(source, other)) result.add(target);
        }
        return List.copyOf(result);
    }

    private static boolean compatible(Node a, Node b) {
        return (a.role() == DeviceLinkEndpoint.Role.COMPUTER) != (b.role() == DeviceLinkEndpoint.Role.COMPUTER);
    }

    /** Background services can read the desk's connections, never impersonate a player or access media. */
    public Workstation station(ServerLevel world, BlockPos pos, UUID disk, UUID rack) {
        var node = at(pos);
        if (node == null || node.role() != DeviceLinkEndpoint.Role.COMPUTER
                || !disk.equals(node.id()) || !rack.equals(node.stpc())) return null;
        return new Background(world, pos.immutable(), node);
    }

    private record Background(ServerLevel world, BlockPos position, Node node) implements Workstation {
        @Override public UUID diskId() { return node.id(); }
        @Override public UUID selectedRack() { return node.stpc(); }
        @Override public boolean connected() { return node.equals(get(world).at(position)); }
        @Override public List<ServerRacks.Rack> racks() {
            return connected() ? ServerRacks.get(world).connected(position, node.wires()) : List.of();
        }
        @Override public List<BlockPos> linkedEndpoints() {
            return connected() ? get(world).peers(position) : List.of();
        }
        @Override public boolean valid(ServerPlayer player) { return false; }
        @Override public WorkVolume volume() { throw new UnsupportedOperationException(); }
        @Override public byte[] scan() { throw new UnsupportedOperationException(); }
        @Override public List<String> scans() { return List.of(); }
        @Override public String selectedScan() { return ""; }
        @Override public void selectScan(String path) { throw new UnsupportedOperationException(); }
        @Override public Reader reader() { return null; }
        @Override public void printSheets(int n, Supplier<List<ItemStack>> job) { throw new UnsupportedOperationException(); }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registry) {
        RailwayNbt.stamp(tag);
        var entries = new ListTag();
        nodes.forEach((pos, n) -> {
            var t = new CompoundTag();
            t.putLong("Pos", pos.asLong());
            t.putUUID("Id", n.id());
            t.putString("Role", n.role().name());
            t.putLongArray("Wires", n.wires().stream().mapToLong(BlockPos::asLong).toArray());
            if (n.stpc() != null) t.putUUID("STPC", n.stpc());
            t.putBoolean("Dispatch", n.dispatch());
            t.putInt("Channel", n.channel());
            entries.add(t);
        });
        tag.put("Nodes", entries);
        return tag;
    }

    static StationLinks load(CompoundTag tag, HolderLookup.Provider registry) {
        RailwayNbt.check(tag);
        var data = new StationLinks();
        for (var raw : tag.getList("Nodes", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) raw;
            var wires = new LinkedHashSet<BlockPos>();
            for (long v : t.getLongArray("Wires")) wires.add(BlockPos.of(v));
            data.nodes.put(BlockPos.of(t.getLong("Pos")), new Node(t.getUUID("Id"),
                    DeviceLinkEndpoint.Role.valueOf(t.getString("Role")), wires,
                    t.hasUUID("STPC") ? t.getUUID("STPC") : null,
                    t.getBoolean("Dispatch"), t.getInt("Channel")));
        }
        return data;
    }
}
