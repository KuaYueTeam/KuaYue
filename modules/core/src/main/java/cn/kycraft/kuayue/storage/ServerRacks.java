package cn.kycraft.kuayue.storage;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Persistent, server-only catalogue of installed applications. A rack remains available when its
 * chunk sleeps. Its physical location and both wire ends are authoritative.
 */
public final class ServerRacks extends SavedData {
    private static final List<BiConsumer<ServerLevel, UUID>> PURGE_LISTENERS =
            new CopyOnWriteArrayList<>();

    public static ServerRacks get(ServerLevel level) {
        var data =
                level.getDataStorage()
                        .computeIfAbsent(
                                new Factory<>(ServerRacks::new, ServerRacks::load),
                                "kuayue_server_racks");
        data.level = level;
        return data;
    }

    /** Register a callback invoked after a rack is permanently purged. Returns an unregister hook. */
    public static Runnable onPurge(BiConsumer<ServerLevel, UUID> listener) {
        Objects.requireNonNull(listener, "listener");
        PURGE_LISTENERS.add(listener);
        return () -> PURGE_LISTENERS.remove(listener);
    }

    /** A service owns its schema and validation. The cabinet only stores snapshots. */
    public interface Database {
        CompoundTag snapshot();
    }

    private final Map<UUID, Rack> racks = new LinkedHashMap<>();
    private final Map<Long, Rack> placed = new HashMap<>();
    private transient ServerLevel level;

    /** Identity kept in a dropped machine. A move token can only be consumed once. */
    public record Transfer(UUID id, UUID token) {}

    public final class Rack {
        private final UUID id;
        private UUID owner;
        private final Map<String, Set<UUID>> grants = new TreeMap<>();
        private final Map<String, Service> apps = new TreeMap<>();
        private final Set<Long> peers = new LinkedHashSet<>();
        private String name = "服务器机柜";
        private BlockPos base;
        private UUID token = UUID.randomUUID();
        private long generation;
        private long activity = Long.MIN_VALUE;

        private Rack(UUID id, UUID owner) {
            this.id = id;
            this.owner = owner;
        }

        public UUID id() {
            return id;
        }

        public UUID owner() {
            return owner;
        }

        public Transfer transfer() {
            return new Transfer(id, token);
        }

        public String name() {
            return name;
        }

        public BlockPos position() {
            return base;
        }

        public long generation() {
            return generation;
        }

        public boolean present() {
            return base != null;
        }

        public void rename(String value) {
            if (value == null || value.isBlank() || value.length() > 48)
                throw new IllegalArgumentException("机柜名称须为 1 至 48 个字");
            name = value.strip();
            changed();
        }

        public boolean permits(UUID player, String role) {
            return owner.equals(player)
                    || grants.getOrDefault("admin", Set.of()).contains(player)
                    || grants.getOrDefault(role, Set.of()).contains(player);
        }

        public void grant(UUID player, String role, boolean allow) {
            if (allow) grants.computeIfAbsent(role, r -> new LinkedHashSet<>()).add(player);
            else if (grants.containsKey(role)) grants.get(role).remove(player);
            changed();
        }

        public void changed() {
            setDirty();
        }

        public void traffic(long tick) {
            activity = tick;
        }

        public boolean busy(long tick) {
            return activity > tick - 10;
        }

        public Set<String> installed() {
            var result = new TreeSet<String>();
            apps.forEach(
                    (k, v) -> {
                        if (v.installed) result.add(k);
                    });
            return Collections.unmodifiableSet(result);
        }

        public boolean running(String app) {
            Service s = apps.get(app);
            return present() && s != null && s.installed && s.on;
        }

        public void install(String app) {
            Service s = apps.computeIfAbsent(app, key -> new Service());
            if (!s.installed) {
                s.installed = true;
                powerChanged();
            }
        }

        public void power(String app, boolean on) {
            Service s = require(app);
            if (s.on == on) return;
            s.on = on;
            powerChanged();
        }

        public void uninstall(String app) {
            Service s = require(app);
            s.on = false;
            s.installed = false;
            powerChanged();
        }

        private void powerChanged() {
            generation++;
            changed();
        }

        private Service require(String app) {
            Service s = apps.get(app);
            if (s == null || !s.installed) throw new IllegalArgumentException("机柜未安装相应服务");
            return s;
        }

        /** Only trusted service code registers a decoder. Never resolve a class from the wire. */
        public <T extends Database> T database(
                String app, Class<T> type, Function<CompoundTag, T> read) {
            var s = require(app);
            if (s.database == null) s.database = read.apply(s.data.copy());
            return type.cast(s.database);
        }

        public void backup(String app) {
            var s = require(app);
            s.backup = s.snapshot().copy();
            changed();
        }

        public boolean hasBackup(String app) {
            return require(app).backup != null;
        }

        public void restore(String app, Function<CompoundTag, ? extends Database> read) {
            var s = require(app);
            if (s.on || s.backup == null) throw new IllegalArgumentException("请先停机并核对备份");
            var recovered = Objects.requireNonNull(read.apply(s.backup.copy()));
            s.database = recovered;
            powerChanged();
        }

        public void wire(BlockPos peer, boolean add) {
            if (add ? peers.add(peer.asLong()) : peers.remove(peer.asLong())) changed();
        }

        public Collection<BlockPos> wires() {
            return peers.stream().map(BlockPos::of).toList();
        }

        public boolean linked(BlockPos computer, Collection<BlockPos> wires) {
            if (base == null) return false;
            for (var port : List.of(base, base.above())) {
                if (computer.getY() == port.getY() && computer.distManhattan(port) == 1)
                    return true;
            }
            return peers.contains(computer.asLong()) && wires.contains(base);
        }
    }

    private static final class Service {
        boolean installed, on;
        CompoundTag data = new CompoundTag(), backup;
        Database database;

        CompoundTag snapshot() {
            return database == null ? data : database.snapshot();
        }
    }

    private final ListTag quarantined = new ListTag();

    /** Number of original records isolated during load, including both sides of a collision. */
    public int conflicts() { return quarantined.size(); }

    public Rack at(BlockPos pos) {
        return placed.get(pos.asLong());
    }

    /** Only the server can look up a machine by its internal identity. */
    public Rack find(UUID id) {
        return racks.get(id);
    }

    public Rack place(BlockPos base, UUID owner, Transfer transfer) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(owner, "owner");
        BlockPos imm = base.immutable();
        if (at(imm) != null || at(imm.above()) != null)
            throw new IllegalStateException("机柜位置已占用");
        Rack rack =
                transfer != null && transfer.id != null && transfer.token != null
                        ? racks.get(transfer.id)
                        : null;
        if (rack == null || rack.present() || !rack.token.equals(transfer.token)) {
            rack = new Rack(UUID.randomUUID(), owner);
            racks.put(rack.id, rack);
        }
        rack.token = UUID.randomUUID();
        attach(rack, imm);
        rack.powerChanged();
        return rack;
    }

    private void attach(Rack rack, BlockPos base) {
        if (at(base) != null || at(base.above()) != null)
            throw new IllegalStateException("机柜位置已占用");
        rack.base = base.immutable();
        placed.put(base.asLong(), rack);
        placed.put(base.above().asLong(), rack);
    }

    public void remove(Rack rack) {
        if (rack == null || !rack.present()) return;
        placed.remove(rack.base.asLong());
        placed.remove(rack.base.above().asLong());
        rack.base = null;
        rack.peers.clear();
        rack.powerChanged();
    }

    /** Permanently delete a rack record and all of its stored snapshots (e.g. creative break). */
    public void purge(Rack rack) {
        purge(level, rack);
    }

    /** Permanently delete a rack record and notify purge listeners with the owning level. */
    public void purge(ServerLevel world, Rack rack) {
        if (rack == null) return;
        remove(rack);
        if (racks.remove(rack.id) != null) {
            setDirty();
            for (var listener : PURGE_LISTENERS) listener.accept(world, rack.id);
        }
    }

    /**
     * Search the physical peers only, including adjacent racks across a sleeping chunk boundary.
     */
    public List<Rack> connected(BlockPos computer, Collection<BlockPos> wires) {
        var found = new LinkedHashSet<Rack>();
        for (var pos : wires) {
            var rack = at(pos);
            if (rack != null && rack.linked(computer, wires)) found.add(rack);
        }
        for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var rack = at(computer.relative(dir));
            if (rack != null) found.add(rack);
        }
        return List.copyOf(found);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        RailwayNbt.stamp(tag);
        var list = new ListTag();
        for (var r : racks.values()) {
            var t = new CompoundTag();
            t.putUUID("Id", r.id);
            t.putUUID("Owner", r.owner);
            t.putUUID("Token", r.token);
            t.putString("Name", r.name);
            t.putLong("Generation", r.generation);
            if (r.present()) t.putLong("Base", r.base.asLong());
            t.putLongArray("Links", new ArrayList<>(r.peers));
            var grants = new CompoundTag();
            r.grants.forEach(
                    (role, ids) -> {
                        var players = new ListTag();
                        ids.forEach(id -> players.add(NbtUtils.createUUID(id)));
                        grants.put(role, players);
                    });
            t.put("Grants", grants);
            var apps = new CompoundTag();
            r.apps.forEach(
                    (name, s) -> {
                        var entry = new CompoundTag();
                        entry.putBoolean("On", s.on);
                        entry.putBoolean("Installed", s.installed);
                        entry.put("Data", s.snapshot());
                        if (s.backup != null) entry.put("Backup", s.backup);
                        apps.put(name, entry);
                    });
            t.put("Apps", apps);
            list.add(t);
        }
        tag.put("Racks", list);
        if (!quarantined.isEmpty()) tag.put("Quarantined", quarantined.copy());
        return tag;
    }

    static ServerRacks load(CompoundTag tag, HolderLookup.Provider provider) {
        RailwayNbt.check(tag);
        var data = new ServerRacks();
        data.quarantined.addAll(tag.getList("Quarantined", Tag.TAG_COMPOUND).copy());
        var ids = new HashMap<UUID, Integer>();
        var positions = new HashMap<Long, Integer>();
        var list = tag.getList("Racks", Tag.TAG_COMPOUND);
        for (Tag raw : list) {
            var t = (CompoundTag) raw;
            if (t.hasUUID("Id")) ids.merge(t.getUUID("Id"), 1, Integer::sum);
            if (t.contains("Base", Tag.TAG_LONG)) {
                var pos = BlockPos.of(t.getLong("Base"));
                positions.merge(pos.asLong(), 1, Integer::sum);
                positions.merge(pos.above().asLong(), 1, Integer::sum);
            }
        }
        for (Tag raw : list) {
            var t = (CompoundTag) raw;
            if (!t.hasUUID("Owner") || !t.hasUUID("Token") || !t.hasUUID("Id")
                    || ids.get(t.getUUID("Id")) > 1
                    || t.contains("Base") && (!t.contains("Base", Tag.TAG_LONG)
                            || positions.get(t.getLong("Base")) > 1
                            || positions.get(BlockPos.of(t.getLong("Base")).above().asLong()) > 1)) {
                data.quarantined.add(t.copy());
                continue;
            }
            var r = data.new Rack(t.getUUID("Id"), t.getUUID("Owner"));
            r.token = t.getUUID("Token");
            r.name = t.getString("Name");
            r.generation = t.getLong("Generation");
            if (t.contains("Base")) data.attach(r, BlockPos.of(t.getLong("Base")));
            for (long pos : t.getLongArray("Links")) r.peers.add(pos);
            var grants = t.getCompound("Grants");
            for (var key : grants.getAllKeys()) {
                for (Tag id : grants.getList(key, Tag.TAG_INT_ARRAY))
                    r.grants
                            .computeIfAbsent(key, k -> new LinkedHashSet<>())
                            .add(NbtUtils.loadUUID(id));
            }
            var apps = t.getCompound("Apps");
            for (var key : apps.getAllKeys()) {
                var entry = apps.getCompound(key);
                var s = new Service();
                s.installed = entry.getBoolean("Installed");
                s.on = entry.getBoolean("On");
                s.data = entry.getCompound("Data");
                if (entry.contains("Backup")) s.backup = entry.getCompound("Backup");
                r.apps.put(key, s);
            }
            data.racks.put(r.id, r);
        }
        if (data.conflicts() > 0) com.mojang.logging.LogUtils.getLogger()
                .warn("已隔离 {} 条身份或位置异常的服务器机柜记录，保留原数据", data.conflicts());
        return data;
    }
}
