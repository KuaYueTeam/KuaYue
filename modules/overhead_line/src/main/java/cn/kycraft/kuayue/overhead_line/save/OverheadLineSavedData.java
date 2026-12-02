package cn.kycraft.kuayue.overhead_line.save;

import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Dropper;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import com.mojang.logging.LogUtils;
import lib.kasuga.inject.auto_configure.Saved;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

public final class OverheadLineSavedData extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int LEGACY_VERSION = 1;
    private static final int SCHEMA_VERSION = 2;
    public static final Saved.Impl<OverheadLineSavedData> STORAGE = new Saved.Impl<>(
            "kuayue_overhead_line", new Factory<>(OverheadLineSavedData::new, OverheadLineSavedData::load));

    public enum AddResult {
        ADDED, DUPLICATE, SAME_SUPPORT, FROM_FULL, TO_FULL, BOTH_FULL, STORAGE_UNAVAILABLE
    }

    // This data is stored per dimension. Use a placeholder dimension until the caller restores it.
    private final Map<ConnectionKey, OverheadLineConnection> connections = new LinkedHashMap<>();
    private CompoundTag unreadableData;

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (unreadableData != null) return unreadableData.copy();
        tag.putInt("schema_version", SCHEMA_VERSION);
        var list = new ListTag();
        for (var link : connections.values()) list.add(writeConnection(link));
        tag.put("connections", list);
        return tag;
    }

    private static CompoundTag writeConnection(OverheadLineConnection link) {
        var entry = new CompoundTag();
        entry.putString("wire", link.kind().id());
        var installation = link.installation();
        entry.putBoolean("installed", installation != null);
        writeEndpoint(entry, "from", link.from());
        writeEndpoint(entry, "to", link.to());
        if (installation != null) {
            entry.putString("material", link.material().id());
            entry.putBoolean("straight", link.straight());
            entry.putDouble("primary_length", installation.primaryLength());
            entry.putDouble("contact_length", installation.contactLength());
            var droppers = new ListTag();
            for (var dropper : installation.droppers()) {
                var tag = new CompoundTag();
                tag.putDouble("station", dropper.station());
                tag.putDouble("length", dropper.length());
                droppers.add(tag);
            }
            entry.put("droppers", droppers);
        }
        return entry;
    }

    private static void writeEndpoint(CompoundTag entry, String prefix, OverheadLineEndpoint endpoint) {
        entry.putLong(prefix + "_pos", endpoint.blockPos().asLong());
        if (endpoint.bone() == null) {
            entry.putInt(prefix + "_index", endpoint.pointIndex());
        } else {
            entry.putString(prefix + "_bone", endpoint.bone());
            if (endpoint.contactBone() != null) entry.putString(prefix + "_contact_bone", endpoint.contactBone());
        }
    }

    public static OverheadLineSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new OverheadLineSavedData();
        try {
            requireType(tag, "schema_version", Tag.TAG_INT);
            int version = tag.getInt("schema_version");
            if (version != LEGACY_VERSION && version != SCHEMA_VERSION) {
                throw new IllegalArgumentException("unsupported schema_version: " + version);
            }
            if (!(tag.get("connections") instanceof ListTag list)) {
                throw new IllegalArgumentException("missing connections list");
            }
            for (Tag item : list) {
                if (!(item instanceof CompoundTag entry)) throw new IllegalArgumentException("invalid connection record");
                var link = readConnection(entry, version);
                data.connections.putIfAbsent(ConnectionKey.of(link), link);
            }
        } catch (IllegalArgumentException error) {
            LOGGER.error("Unable to load overhead line data. Editing this dimension's connections is disabled.", error);
            data.connections.clear();
            data.unreadableData = tag.copy();
        }
        return data;
    }

    private static OverheadLineConnection readConnection(CompoundTag entry, int version) {
        var kind = OverheadLineWireKind.byId(entry.getString("wire"));
        boolean installed = false;
        if (version == SCHEMA_VERSION) {
            requireType(entry, "installed", Tag.TAG_BYTE);
            installed = entry.getBoolean("installed");
        }
        var from = readEndpoint(entry, "from", installed);
        var to = readEndpoint(entry, "to", installed);
        if (from.blockPos().equals(to.blockPos())) throw new IllegalArgumentException("connection to the same support");
        if (!installed) return new OverheadLineConnection(from, to, kind);

        var material = OverheadLineMaterial.byId(entry.getString("material"));
        requireType(entry, "straight", Tag.TAG_BYTE);
        requireType(entry, "primary_length", Tag.TAG_DOUBLE);
        requireType(entry, "contact_length", Tag.TAG_DOUBLE);
        if (!(entry.get("droppers") instanceof ListTag list) || list.size() > WireSpanSimulation.MAX_DROPPERS) {
            throw new IllegalArgumentException("invalid droppers list");
        }
        var droppers = new ArrayList<Dropper>(list.size());
        for (Tag item : list) {
            if (!(item instanceof CompoundTag dropper)) throw new IllegalArgumentException("invalid dropper record");
            requireType(dropper, "station", Tag.TAG_DOUBLE);
            requireType(dropper, "length", Tag.TAG_DOUBLE);
            droppers.add(new Dropper(dropper.getDouble("station"), dropper.getDouble("length")));
        }
        return new OverheadLineConnection(from, to, kind, material, entry.getBoolean("straight"),
                new Installation(entry.getDouble("primary_length"), entry.getDouble("contact_length"), droppers));
    }

    private static OverheadLineEndpoint readEndpoint(CompoundTag entry, String prefix, boolean installed) {
        requireType(entry, prefix + "_pos", Tag.TAG_LONG);
        var pos = BlockPos.of(entry.getLong(prefix + "_pos"));
        if (!installed) {
            requireType(entry, prefix + "_index", Tag.TAG_INT);
            return new OverheadLineEndpoint(Level.OVERWORLD, pos, entry.getInt(prefix + "_index"));
        }
        requireType(entry, prefix + "_bone", Tag.TAG_STRING);
        String contactKey = prefix + "_contact_bone";
        String contact = null;
        if (entry.contains(contactKey)) {
            requireType(entry, contactKey, Tag.TAG_STRING);
            contact = entry.getString(contactKey);
        }
        return new OverheadLineEndpoint(Level.OVERWORLD, pos, entry.getString(prefix + "_bone"), contact);
    }

    private static void requireType(CompoundTag tag, String key, int type) {
        if (!tag.contains(key, type)) throw new IllegalArgumentException("missing or invalid " + key);
    }

    public AddResult add(OverheadLineConnection link, int fromMax, int toMax) {
        if (unreadableData != null) return AddResult.STORAGE_UNAVAILABLE;
        var stored = link.inDimension(Level.OVERWORLD);
        var key = ConnectionKey.of(stored);
        var from = key.from.blockPos();
        var to = key.to.blockPos();
        if (from.equals(to)) return AddResult.SAME_SUPPORT;
        if (connections.containsKey(key)) return AddResult.DUPLICATE;

        int fromCount = 0;
        int toCount = 0;
        for (var existing : connections.keySet()) {
            if (existing.touches(from)) fromCount++;
            if (existing.touches(to)) toCount++;
        }
        if (fromCount >= fromMax && toCount >= toMax) return AddResult.BOTH_FULL;
        if (fromCount >= fromMax) return AddResult.FROM_FULL;
        if (toCount >= toMax) return AddResult.TO_FULL;
        connections.put(key, stored);
        setDirty();
        return AddResult.ADDED;
    }

    public List<OverheadLineConnection> removeAt(ResourceKey<Level> dimension, BlockPos pos) {
        if (unreadableData != null) return List.of();
        var removed = new ArrayList<OverheadLineConnection>();
        for (var iterator = connections.entrySet().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            if (entry.getKey().touches(pos)) {
                removed.add(entry.getValue().inDimension(dimension));
                iterator.remove();
            }
        }
        if (!removed.isEmpty()) setDirty();
        return removed;
    }

    public Stream<OverheadLineConnection> connections(ResourceKey<Level> dimension) {
        return connections.values().stream().map(connection -> connection.inDimension(dimension));
    }

    private record ConnectionKey(OverheadLineEndpoint from, OverheadLineEndpoint to, OverheadLineWireKind kind) {
        static ConnectionKey of(OverheadLineConnection link) {
            return new ConnectionKey(link.from(), link.to(), link.kind());
        }

        boolean touches(BlockPos pos) {
            return from.blockPos().equals(pos) || to.blockPos().equals(pos);
        }
    }
}
