package cn.kycraft.kuayue.overhead_line.save;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.kuayue.overhead_line.block.line.OverheadLineConnection;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Dropper;
import cn.kycraft.kuayue.overhead_line.physics.WireSpanSimulation.Installation;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineEndpoint;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineMaterial;
import cn.kycraft.kuayue.overhead_line.wire.OverheadLineWireKind;
import cn.kycraft.kuayue.overhead_line.wire.WireDiameter;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.DataResult;
import cn.kycraft.lattice.inject.auto_configure.Saved;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

public final class OverheadLineSavedData extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int LEGACY_VERSION = 1;
    private static final int INSTALLED_VERSION = 2;
    private static final int WIRE_DIA_VERSION = 4;
    // Schema 3 briefly stored "cube_size"; schema 4 stores only "wire_dia"; schema 5 additionally
    // stores the exact single ItemStack each connection was installed with under "refund_stack".
    private static final int REFUND_VERSION = 5;
    private static final int SCHEMA_VERSION = REFUND_VERSION;
    private long lineRevision;

    /** Invalidates cached pantograph samples after adding, editing or removing spans. */
    public long lineRevision() {
        return lineRevision;
    }

    private void linesChanged() {
        lineRevision++;
        cn.kycraft.kuayue.overhead_line.block.support.EndWeight.invalidate();
        setDirty();
    }

    public static final Saved.Impl<OverheadLineSavedData> STORAGE = new Saved.Impl<>(
            "kuayue_overhead_line", new Factory<>(OverheadLineSavedData::new, OverheadLineSavedData::load));

    public enum AddResult {
        ADDED, DUPLICATE, SAME_SUPPORT, FROM_FULL, TO_FULL, BOTH_FULL, STORAGE_UNAVAILABLE
    }

    /**
     * One stored connection plus the exact item that is returned when the connection is removed.
     * The refund is a server-side concern only: client-side connection objects stay free of mutable
     * item state so their equality and set behaviour remain stable.
     */
    public record StoredConnection(OverheadLineConnection connection, ItemStack refundStack) {
        public StoredConnection {
            connection = Objects.requireNonNull(connection, "connection");
            refundStack = normalizeRefund(refundStack);
        }

        /** Defensive copy so callers can never mutate the stored snapshot. */
        @Override
        public ItemStack refundStack() {
            return refundStack.copy();
        }
    }

    /** A connection removed from the FIFO head, together with the item to give back. */
    public record RemovedConnection(OverheadLineConnection connection, ItemStack refundStack) {
        public RemovedConnection {
            connection = Objects.requireNonNull(connection, "connection");
            refundStack = normalizeRefund(refundStack);
        }

        @Override
        public ItemStack refundStack() {
            return refundStack.copy();
        }
    }

    // This data is stored per dimension. Use a placeholder dimension until the caller restores it.
    // A LinkedHashMap keeps FIFO order: the first inserted connection is the first one removed.
    private final Map<ConnectionKey, StoredConnection> connections = new LinkedHashMap<>();
    private CompoundTag unreadableData;
    private cn.kycraft.kuayue.overhead_line.wire.WireConnectionRules.Index cachedIndex;
    private long cachedIndexRevision = -1;

    private cn.kycraft.kuayue.overhead_line.wire.WireConnectionRules.Index index() {
        if (cachedIndex == null || cachedIndexRevision != lineRevision) {
            cachedIndex = new cn.kycraft.kuayue.overhead_line.wire.WireConnectionRules.Index(
                    connections.values().stream().map(StoredConnection::connection).toList());
            cachedIndexRevision = lineRevision;
        }
        return cachedIndex;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        if (unreadableData != null) return unreadableData.copy();
        tag.putInt("schema_version", SCHEMA_VERSION);
        var list = new ListTag();
        for (var stored : connections.values()) {
            list.add(writeConnection(stored.connection(), stored.refundStack(), registries));
        }
        tag.put("connections", list);
        return tag;
    }

    private static CompoundTag writeConnection(OverheadLineConnection link, ItemStack refundStack,
                                               HolderLookup.Provider registries) {
        var entry = new CompoundTag();
        entry.putString("wire", link.kind().id());
        var installation = link.installation();
        entry.putBoolean("installed", installation != null);
        writeEndpoint(entry, "from", link.from());
        writeEndpoint(entry, "to", link.to());
        if (installation != null) {
            entry.putString("material", link.material().id());
            entry.putBoolean("straight", link.straight());
            entry.putDouble("wire_dia", link.wireDia());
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
        entry.put("refund_stack", writeRefund(refundStack, registries));
        return entry;
    }

    /**
     * Writes the refund snapshot with the standard ItemStack format so data components survive a
     * round trip. An explicitly installed-with-nothing connection (creative mode) stores an empty
     * compound, which stays distinguishable from a schema 4 record that has no field at all.
     */
    private static CompoundTag writeRefund(ItemStack refundStack, HolderLookup.Provider registries) {
        if (refundStack.isEmpty()) return new CompoundTag();
        try {
            return (CompoundTag) refundStack.save(provider(registries), new CompoundTag());
        } catch (RuntimeException error) {
            LOGGER.error("Unable to encode the refund item for an overhead line connection.", error);
            return new CompoundTag();
        }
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
            if (version < LEGACY_VERSION || version > SCHEMA_VERSION) {
                throw new IllegalArgumentException("unsupported schema_version: " + version);
            }
            if (!(tag.get("connections") instanceof ListTag list)) {
                throw new IllegalArgumentException("missing connections list");
            }
            for (Tag item : list) {
                if (!(item instanceof CompoundTag entry)) throw new IllegalArgumentException("invalid connection record");
                var stored = readStoredConnection(entry, version, registries);
                data.connections.putIfAbsent(ConnectionKey.of(stored.connection()), stored);
            }
        } catch (IllegalArgumentException error) {
            LOGGER.error("Unable to load overhead line data. Editing this dimension's connections is disabled.", error);
            data.connections.clear();
            data.unreadableData = tag.copy();
        }
        return data;
    }

    /**
     * Reads one record. Versions before {@link #REFUND_VERSION} predate the refund snapshot, so
     * they fall back to a kind-based base item; from schema 5 on, the item field is mandatory and a
     * missing or malformed field makes the whole dimension's data unreadable instead of guessing.
     */
    private static StoredConnection readStoredConnection(CompoundTag entry, int version,
                                                         HolderLookup.Provider registries) {
        var link = readConnection(entry, version);
        var refund = version >= REFUND_VERSION ? readRefund(entry, registries) : legacyRefund(link.kind());
        return new StoredConnection(link, refund);
    }

    private static ItemStack readRefund(CompoundTag entry, HolderLookup.Provider registries) {
        requireType(entry, "refund_stack", Tag.TAG_COMPOUND);
        var refundTag = entry.getCompound("refund_stack");
        if (refundTag.isEmpty()) return ItemStack.EMPTY;
        var parsed = ItemStack.CODEC.parse(provider(registries).createSerializationContext(NbtOps.INSTANCE), refundTag);
        var stack = parsed.result().orElse(null);
        if (stack == null) {
            throw new IllegalArgumentException("invalid refund_stack: "
                    + parsed.error().map(DataResult.Error::message).orElse("unknown"));
        }
        return stack;
    }

    /**
     * Compatibility refund for connections saved before the installation item was tracked. Those
     * records only carry a kind, so only the base wire item can be restored; new connections always
     * use the actual installation snapshot. Unresolvable ids refund nothing rather than a wrong item.
     */
    private static ItemStack legacyRefund(OverheadLineWireKind kind) {
        ResourceLocation id = switch (kind) {
            case OVERHEAD_LINE_WIRE -> ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "overhead_line_wire");
            case ELECTRONIC_WIRE -> ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "electronic_wire");
            case STEEL_STRING -> ResourceLocation.fromNamespaceAndPath(KuaYue.MODID, "steel_string");
        };
        var item = BuiltInRegistries.ITEM.getOptional(id).orElse(null);
        if (item == null) {
            LOGGER.warn("Cannot resolve legacy refund item {} for an existing {} connection; "
                    + "removing it will not return an item.", id, kind.id());
            return ItemStack.EMPTY;
        }
        return new ItemStack(item);
    }

    private static ItemStack normalizeRefund(ItemStack refundStack) {
        if (refundStack == null || refundStack.isEmpty()) return ItemStack.EMPTY;
        return refundStack.copyWithCount(1);
    }

    private static HolderLookup.Provider provider(HolderLookup.Provider registries) {
        return registries != null ? registries : RegistryAccess.EMPTY;
    }

    private static OverheadLineConnection readConnection(CompoundTag entry, int version) {
        var kind = OverheadLineWireKind.byId(entry.getString("wire"));
        boolean installed = false;
        if (version >= INSTALLED_VERSION) {
            requireType(entry, "installed", Tag.TAG_BYTE);
            installed = entry.getBoolean("installed");
        }
        var from = readEndpoint(entry, "from", installed);
        var to = readEndpoint(entry, "to", installed);
        if (from.blockPos().equals(to.blockPos())) throw new IllegalArgumentException("connection to the same support");
        if (!installed) return new OverheadLineConnection(from, to, kind);

        var material = OverheadLineMaterial.byId(entry.getString("material"));
        // Existing steel_string installations used the messenger preset. Migrate them to the
        // shared steel-rope preset so saved spans agree with newly placed steel string and droppers.
        if (kind == OverheadLineWireKind.STEEL_STRING) {
            material = OverheadLineMaterial.STEEL_WIRE;
        }
        requireType(entry, "straight", Tag.TAG_BYTE);
        double wireDia = WireDiameter.DEFAULT;
        if (version >= WIRE_DIA_VERSION) {
            // The transitional schema 3 "cube_size" field is intentionally not read.
            requireType(entry, "wire_dia", Tag.TAG_DOUBLE);
            wireDia = entry.getDouble("wire_dia");
        }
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
        return new OverheadLineConnection(from, to, kind, material, entry.getBoolean("straight"), wireDia,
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
        return add(link, ItemStack.EMPTY, fromMax, toMax);
    }

    /**
     * Stores one connection together with the exact stack a player used to install it. The stack is
     * snapshotted with a count of one; empty means removing the connection returns no item.
     */
    public AddResult add(OverheadLineConnection link, ItemStack refundStack, int fromMax, int toMax) {
        return add(link, refundStack, fromMax, toMax, false, false);
    }

    /**
     * Independently slotted electronic anchors accept one span each. The flags describe the
     * canonical from/to endpoints of {@code link}; ordinary single-anchor supports keep their
     * existing block-wide capacity. Check again here so a stale selection cannot overlap a slot.
     */
    public AddResult add(OverheadLineConnection link, ItemStack refundStack, int fromMax, int toMax,
                         boolean fromExclusive, boolean toExclusive) {
        return add(link, refundStack, fromMax, toMax, fromExclusive, toExclusive, () -> {});
    }

    /** Runs the server carrier installation once after capacity checks and before publishing the span. */
    public AddResult add(OverheadLineConnection link, ItemStack refundStack, int fromMax, int toMax,
                         boolean fromExclusive, boolean toExclusive, Runnable installCarrier) {
        if (unreadableData != null) return AddResult.STORAGE_UNAVAILABLE;
        var stored = link.inDimension(Level.OVERWORLD);
        var result = cn.kycraft.kuayue.overhead_line.wire.WireConnectionRules.checkAdd(index(), stored,
                fromMax, toMax, fromExclusive, toExclusive);
        if (result != AddResult.ADDED) return result;
        installCarrier.run();
        connections.put(ConnectionKey.of(stored), new StoredConnection(stored, refundStack));
        linesChanged();
        return AddResult.ADDED;
    }

    /**
     * Replaces only the {@link Installation} of existing connections, matching each replacement by
     * its original {@link ConnectionKey}. Identity, material, wire diameter, straight mode, refund
     * snapshot and insertion order are kept from the stored record so editing a hanger never
     * changes the material transaction. The whole batch is validated before any record is changed:
     * an unknown key, a duplicate key, missing installation or unreadable data leaves the table
     * untouched and returns false.
     */
    public boolean replaceInstallations(List<OverheadLineConnection> replacements) {
        return replaceInstallations(replacements, () -> {});
    }

    /** Updates the carrier curves only after validating all stored connections in the batch. */
    public boolean replaceInstallations(List<OverheadLineConnection> replacements, Runnable updateCarriers) {
        if (unreadableData != null) return false;
        var plan = new ArrayList<Map.Entry<ConnectionKey, Installation>>(replacements.size());
        Set<ConnectionKey> seen = new HashSet<>();
        for (var replacement : replacements) {
            if (replacement == null || replacement.installation() == null) return false;
            var stored = replacement.inDimension(Level.OVERWORLD);
            var key = ConnectionKey.of(stored);
            if (!connections.containsKey(key) || !seen.add(key)) return false;
            plan.add(Map.entry(key, replacement.installation()));
        }
        updateCarriers.run();
        for (var step : plan) {
            var existing = connections.get(step.getKey());
            var connection = existing.connection();
            var updated = new OverheadLineConnection(connection.from(), connection.to(), connection.kind(),
                    connection.material(), connection.straight(), connection.wireDia(), step.getValue());
            connections.put(step.getKey(), new StoredConnection(updated, existing.refundStack()));
        }
        if (!plan.isEmpty()) linesChanged();
        return true;
    }

    /**
     * Reads occupancy from stored spans, not from loaded neighbour chunks or a separate counter.
     * Positions and canonical bone names are dimension-local: stored endpoints use OVERWORLD as a
     * placeholder even when callers query a Nether attachment point. Unreadable data fails closed.
     */
    public boolean isAnchorOccupied(OverheadLineEndpoint endpoint, OverheadLineWireKind kind) {
        if (unreadableData != null) return true;
        return cn.kycraft.kuayue.overhead_line.wire.WireConnectionRules.isAnchorOccupied(
                index(), endpoint, kind);
    }

    /** False when the stored NBT could not be parsed; editing is disabled in that state. */
    public boolean isReadable() {
        return unreadableData == null;
    }

    /**
     * Whether any stored connection has an endpoint at {@code pos}.
     * Returns false while the data is unreadable, so callers must check {@link #isReadable()} first.
     */
    public boolean hasConnectionsAt(BlockPos pos) {
        if (unreadableData != null) return false;
        return index().touches(pos);
    }

    /**
     * Removes every stored connection that touches {@code pos}. Used when a support is genuinely
     * destroyed or replaced, so no connection is left dangling.
     */
    public List<OverheadLineConnection> removeAt(ResourceKey<Level> dimension, BlockPos pos) {
        if (unreadableData != null) return List.of();
        var removed = new ArrayList<OverheadLineConnection>();
        for (var iterator = connections.entrySet().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            if (entry.getKey().touches(pos)) {
                removed.add(entry.getValue().connection().inDimension(dimension));
                iterator.remove();
            }
        }
        if (!removed.isEmpty()) linesChanged();
        return removed;
    }

    /**
     * Removes only the oldest (first-inserted) stored connection that touches {@code pos}, following
     * the insertion order preserved by the {@link LinkedHashMap}. Returns empty when the data is
     * unreadable or nothing touches {@code pos}; callers must check {@link #isReadable()} first.
     */
    public Optional<RemovedConnection> removeOldestAt(ResourceKey<Level> dimension, BlockPos pos) {
        if (unreadableData != null) return Optional.empty();
        for (var iterator = connections.entrySet().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            if (!entry.getKey().touches(pos)) continue;
            var stored = entry.getValue();
            iterator.remove();
            linesChanged();
            return Optional.of(new RemovedConnection(stored.connection().inDimension(dimension), stored.refundStack()));
        }
        return Optional.empty();
    }

    public Stream<OverheadLineConnection> connections(ResourceKey<Level> dimension) {
        return connections.values().stream().map(stored -> stored.connection().inDimension(dimension));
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
