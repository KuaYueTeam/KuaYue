package cn.kycraft.kuayue.interlocking.design;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;

import java.util.*;

/** Dimension-wide manual connections and physical frame identities survive chunk unload. */
public final class WireIndex {
    private final Map<BlockPos, Set<BlockPos>> ends = new HashMap<>();
    private final Map<BlockPos, Set<BlockPos>> hosts = new HashMap<>();

    private final Map<BlockPos, UUID> frames = new HashMap<>();
    private final Map<BlockPos, UUID> hostIds = new HashMap<>();
    private final Map<BlockPos, Map<BlockPos, UUID>> targetIds = new HashMap<>();
    private final Map<BlockPos, InterfaceCabinet6502.Bridge> bridges = new HashMap<>();

    WireIndex() {}

    /** Register a physical frame even if no design has been plugged into it. */
    static void frame(ServerLevel level, BlockPos pos, UUID id) {
        var world = RelayWorld.get(level);
        if (world.wires.registerFrame(pos, id)) world.setDirty();
    }

    /** Also needed during the placement tick, before the first block entity onLoad. */
    public static void ensureFrame(ServerLevel level, BlockPos pos) {
        if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof RelayTile tile
                && tile.getBlockState().getBlock() instanceof RelayEquipment.Cabinet cabinet
                && cabinet.kind == RelayPlant.Kind.FRAME)
            frame(level, pos, new SignalWiring.End(pos, tile, null, null).remember());
    }

    boolean registerFrame(BlockPos pos, UUID id) {
        if (id.equals(frames.get(pos))) return false;
        if (frames.containsKey(pos)) removeTarget(pos);
        frames.put(pos.immutable(), id);
        return true;
    }

    void removeTarget(BlockPos pos) {
        frames.remove(pos);
        for (var host : Set.copyOf(hostsAt(pos))) {
            var remaining = new LinkedHashSet<>(ends.get(host));
            remaining.remove(pos);
            replace(host, remaining);
            bridges.remove(host);
            var pins = targetIds.get(host);
            if (pins != null) pins.remove(pos);
        }
    }

    /** Physical host replacement invalidates old wires, even at identical coordinates. */
    public static UUID registerHost(ServerLevel level, net.minecraft.world.level.block.entity.BlockEntity tile) {
        var pos = tile.getBlockPos();
        UUID id = new SignalWiring.End(pos, tile, null, null).remember();
        var world = RelayWorld.get(level);
        var index = world.wires;
        if (!id.equals(index.hostIds.put(pos, id))) {
            index.replace(pos, Set.of());
            index.targetIds.remove(pos);
            index.bridges.remove(pos);
            world.setDirty();
        }
        return id;
    }

    /** Forget the physical host only when the block is actually removed. */
    public static void removeHost(ServerLevel level, BlockPos pos) {
        var world = RelayWorld.get(level);
        var index = world.wires;
        index.replace(pos, Set.of());
        index.hostIds.remove(pos);
        index.targetIds.remove(pos);
        index.bridges.remove(pos);
        cn.kycraft.kuayue.storage.StationLinks.get(level).remove(pos);
        world.setDirty();
    }

    /** Manual contacts refer to the physical UUID at the far end. */
    public static Set<BlockPos> wired(ServerLevel level, BlockPos host) {
        return RelayWorld.get(level).wires.ends.getOrDefault(host, Set.of());
    }

    /** Resolve frame wiring and implicit neighbours without requesting any chunks. */
    public static Set<BlockPos> frames(ServerLevel level, BlockPos host) {
        return RelayWorld.get(level).wires.framesAt(host);
    }

    Set<BlockPos> framesAt(BlockPos host) {
        var result = new LinkedHashSet<BlockPos>();
        var pins = targetIds.getOrDefault(host, Map.of());
        for (var pos : ends.getOrDefault(host, Set.of()))
            if (pins.containsKey(pos) && pins.get(pos).equals(frames.get(pos))) result.add(pos);
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var pos = host.relative(side);
            if (frames.containsKey(pos)) result.add(pos);
        }
        return result;
    }

    /** Resolve the same installed logic from a loaded or sleeping station. */
    static InterlockingHostEndpoint resolve(ServerLevel level, BlockPos pos) {
        if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof InterlockingHostEndpoint device)
            return device.currentInstallation();
        var cbi = cn.kycraft.kuayue.interlocking.cbi.CbiWorld.get(level).plantAt(pos);
        if (cbi != null) return cbi;
        var world = RelayWorld.get(level);
        var index = world.wires;
        var node = cn.kycraft.kuayue.storage.StationLinks.get(level).at(pos);
        if (node == null || node.role() != cn.kycraft.kuayue.storage.DeviceLinkEndpoint.Role.INTERFACE_CABINET)
            return null;
        var saved = index.bridges.get(pos);
        if (saved != null) return saved;
        for (var row : index.targetIds.getOrDefault(pos, Map.of()).entrySet()) {
            var plant = world.at(row.getKey());
            if (plant == null || !plant.units.containsKey(row.getValue())) continue;
            var bridge = new InterfaceCabinet6502.Bridge(node.id(), "6502 接口柜", () -> plant);
            bridge.restoreBinding(plant.id, row.getValue(), true);
            bridge.ensureAttached();
            index.bridges.put(pos, bridge);
            return bridge;
        }
        return null;
    }

    /** Publish this host's complete set of manual connections, or an empty set on removal. */
    public static void update(ServerLevel level, BlockPos host, Set<BlockPos> targets) {
        var world = RelayWorld.get(level);
        var index = world.wires;
        var pins = new HashMap<BlockPos, UUID>();
        var previous = index.targetIds.getOrDefault(host, Map.of());
        for (var target : targets) {
            var id = previous.get(target);
            if (id == null) id = index.frames.get(target);
            if (id == null) {
                var plant = world.at(target);
                if (plant != null) id = plant.tiles.get(target).id();
            }
            if (id != null) pins.put(target, id);
        }
        if (index.replacePinned(host, pins)) world.setDirty();
    }

    boolean replacePinned(BlockPos host, Map<BlockPos, UUID> pins) {
        if (!replace(host, pins.keySet()) && targetIds.getOrDefault(host, Map.of()).equals(pins)) return false;
        bridges.remove(host);
        if (pins.isEmpty()) targetIds.remove(host);
        else targetIds.put(host.immutable(), new HashMap<>(pins));
        return true;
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
        for (var raw : tag.getList("WireHardware", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            (row.getBoolean("Frame") ? frames : hostIds).put(BlockPos.of(row.getLong("Pos")), row.getUUID("Id"));
        }
        for (var entry : tag.getList("SignalWireIndex", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) entry;
            var targets = new HashSet<BlockPos>();
            for (long value : row.getLongArray("Ends")) targets.add(BlockPos.of(value));
            var host = BlockPos.of(row.getLong("Host"));
            var pins = new HashMap<BlockPos, UUID>();
            for (var target : targets) {
                String key = Long.toString(target.asLong());
                if (row.hasUUID(key)) pins.put(target, row.getUUID(key));
            }
            targetIds.put(host, pins);
            replace(host, targets);
        }
    }

    void save(CompoundTag tag) {
        var hardware = new ListTag();
        for (var map : List.of(frames, hostIds)) map.forEach((pos, id) -> {
            var row = new CompoundTag();
            row.putLong("Pos", pos.asLong());
            row.putUUID("Id", id);
            row.putBoolean("Frame", map == frames);
            hardware.add(row);
        });
        tag.put("WireHardware", hardware);
        var list = new ListTag();
        ends.forEach(
                (host, targets) -> {
                    var row = new CompoundTag();
                    row.putLong("Host", host.asLong());
                    row.putLongArray(
                            "Ends", targets.stream().mapToLong(BlockPos::asLong).toArray());
                    targetIds.getOrDefault(host, Map.of()).forEach((target, id) ->
                            row.putUUID(Long.toString(target.asLong()), id));
                    list.add(row);
                });
        tag.put("SignalWireIndex", list);
    }
}
