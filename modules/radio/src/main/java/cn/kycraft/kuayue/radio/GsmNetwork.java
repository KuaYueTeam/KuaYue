package cn.kycraft.kuayue.radio;

import cn.kycraft.kuayue.storage.RailwayNbt;

import cn.kycraft.kuayue.train.TrainNumber;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;
import java.util.function.*;

/** Server-thread data service. A save owns its numbering plan, including across dimensions. */
public final class GsmNetwork extends SavedData {
    /** A terminal stays at its block. A moving radio can temporarily have no world position. */
    public enum LocationKind { FIXED, MOBILE, UNKNOWN }

    /** Coverage providers never receive a null coordinate masquerading as a fixed site. */
    public record Site(LocationKind kind, Optional<BlockPos> position) {
        public Site {
            Objects.requireNonNull(kind);
            position = position.map(BlockPos::immutable);
            if ((kind == LocationKind.UNKNOWN) != position.isEmpty())
                throw new IllegalArgumentException("Inconsistent GSM-R location");
        }
    }

    /** A coverage extension runs synchronously on the server thread. */
    public interface Coverage {
        boolean available(int exchanges, ServerLevel level, Site site, int channel);
    }

    private static final Coverage SIMPLE = (count, level, at, channel) -> count > 0;
    private final Coverage coverage;
    private final Thread owner = Thread.currentThread();

    private void checkThread() {
        if (Thread.currentThread() != owner)
            throw new IllegalStateException("GSM-R operations require the server thread");
    }

    void expire() {
        checkThread();
        for (var port : List.copyOf(online.values())) port.attached();
    }
    private final Set<String> exchanges = new HashSet<>();
    private final Map<UUID, String> numbers = new HashMap<>();
    private final Map<String, Port> online = new HashMap<>();

    private record Address(int channel, String function) {}

    private final Map<Address, Port> functions = new HashMap<>();
    public static final int DEFAULT = 1, NAME_LIMIT = 24;

    public record Channel(int id, String name) {}

    private final Map<Integer, Channel> channels = new LinkedHashMap<>();
    private int nextChannel = DEFAULT + 1;

    List<Channel> channels() {
        checkThread();
        return List.copyOf(channels.values());
    }

    Channel create(String text) {
        checkThread();
        String name = text.strip();
        if (name.isEmpty()
                || name.length() > NAME_LIMIT
                || name.chars().anyMatch(c -> c == '§' || Character.isISOControl(c)))
            throw new IllegalArgumentException("频道名称须为 1 至 24 个可见字符");
        if (channels.values().stream().anyMatch(c -> c.name.equalsIgnoreCase(name)))
            throw new IllegalArgumentException("已有同名频道");
        if (channels.size() >= 256) throw new IllegalArgumentException("频道数量已达上限");
        var channel = new Channel(nextChannel++, name);
        channels.put(channel.id, channel);
        setDirty();
        return channel;
    }

    void delete(int id) {
        checkThread();
        if (id == DEFAULT) throw new IllegalArgumentException("全路频道不可删除");
        if (channels.remove(id) == null) throw new IllegalArgumentException("该频道已删除");
        for (var port : online.values()) if (port.channel == id) port.release();
        setDirty();
    }

    private int next = 1000001;
    public static final int MAX_PAYLOAD = 32768;

    GsmNetwork() {
        this(SIMPLE);
    }

    GsmNetwork(Coverage coverage) {
        this.coverage = coverage;
        channels.put(DEFAULT, new Channel(DEFAULT, "全路"));
    }

    /** The registry belongs to the overworld, so no global server state survives a world change. */
    public static GsmNetwork get(ServerLevel level) {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("Not the server thread");
        return level.getServer()
                .overworld()
                .getDataStorage()
                .computeIfAbsent(new Factory<>(GsmNetwork::new, GsmNetwork::load), "kuayue_gsmr");
    }

    void exchange(String site, boolean present) {
        checkThread();
        if (present ? exchanges.add(site) : exchanges.remove(site)) setDirty();
    }

    public int exchangeCount() {
        checkThread();
        return exchanges.size();
    }

    /** Open a hardware endpoint. A second live copy of the same device cannot take its place. */
    public Port attach(
            UUID device,
            ServerLevel level,
            Supplier<BlockPos> position,
            BooleanSupplier connected) {
        return attach(device, level, position, connected, DEFAULT);
    }

    /**
     * Restore the selected ID, including a deleted one. Never silently fall back to another
     * channel.
     */
    public Port attach(
            UUID device,
            ServerLevel level,
            Supplier<BlockPos> position,
            BooleanSupplier connected,
            int selected) {
        return attach(device, level, position, connected, selected, false);
    }

    /** Register a cab whose current position is sampled in world coordinates. */
    public Port attachMobile(UUID device, ServerLevel level, Supplier<BlockPos> position,
            BooleanSupplier connected, int selected) {
        return attach(device, level, position, connected, selected, true);
    }

    private Port attach(UUID device, ServerLevel level, Supplier<BlockPos> position,
            BooleanSupplier connected, int selected, boolean mobile) {
        checkThread();
        var number =
                numbers.computeIfAbsent(
                        device,
                        id -> {
                            setDirty();
                            return Integer.toString(next++);
                        });
        var previous = online.get(number);
        if (previous != null && previous.attached()) return null;
        var port = new Port(number, level, position, connected, mobile);
        port.channel = selected;
        online.put(number, port);
        return port;
    }

    Port installed(UUID device, ServerLevel level, BlockPos pos) {
        checkThread();
        var port = online.get(numbers.get(device));
        return port != null && !port.mobile && port.level == level && port.attached() && pos.equals(port.position.get())
                ? port : null;
    }

    /** Returning true accepts the datagram. A higher-level read receipt is a separate message. */
    @FunctionalInterface
    public interface Receiver {
        boolean receive(String origin, byte[] data);
    }

    /** An attached device can multiplex independent, namespaced binary channels on one G number. */
    public final class Port implements AutoCloseable {
        private final String number;
        private final ServerLevel level;
        private final net.minecraft.server.MinecraftServer server;
        private final Supplier<BlockPos> position;
        private final boolean mobile;
        private final BooleanSupplier connected;
        private final Map<ResourceLocation, Receiver> handlers = new HashMap<>();
        private String engine = "";
        private int role = 1;

        public String engine() {
            checkThread();
            return engine;
        }

        public int role() {
            checkThread();
            return role;
        }

        private String train = "";
        private int channel;

        public int channel() {
            checkThread();
            return channel;
        }

        public String channelName() {
            checkThread();
            return channels.containsKey(channel) ? channels.get(channel).name : "频道已删除";
        }

        public boolean channelExists() {
            checkThread();
            return channels.containsKey(channel);
        }

        /** Read a live location on the server thread. A lost carrier never appears at the origin. */
        public Site site() {
            checkThread();
            var at = Optional.ofNullable(position.get());
            return new Site(at.isEmpty() ? LocationKind.UNKNOWN
                    : mobile ? LocationKind.MOBILE : LocationKind.FIXED, at);
        }

        private boolean covered(int id) {
            try {
                return coverage.available(exchanges.size(), level, site(), id);
            } catch (RuntimeException failure) {
                com.mojang.logging.LogUtils.getLogger().warn("GSM-R coverage failed for {}", number, failure);
                return false;
            }
        }

        public List<Channel> discover() {
            if (!attached()) return List.of();
            return channels.values().stream().filter(c -> covered(c.id)).toList();
        }

        /**
         * An attached port keeps both registrations on the same channel or a failed selection.
         * A successful change releases both the train and locomotive numbers on the old channel.
         * The mobile terminal may subsequently register its locomotive on the new channel.
         * @return whether this port is attached and the requested channel is available
         */
        public boolean tune(int id) {
            if (!attached() || !channels.containsKey(id) || !covered(id)) return false;
            if (channel != id) {
                release();
                channel = id;
            }
            return true;
        }

        private Port(
                String number,
                ServerLevel level,
                Supplier<BlockPos> position,
                BooleanSupplier connected, boolean mobile) {
            this.mobile = mobile;
            this.number = number;
            this.level = level;
            this.server = level == null ? null : level.getServer();
            this.position = position;
            this.connected = connected;
        }

        public String number() {
            return number;
        }

        public String train() {
            checkThread();
            return train;
        }

        public boolean attached() {
            checkThread();
            if (online.get(number) != this) return false;
            try {
                if (connected.getAsBoolean()) return true;
            } catch (RuntimeException failure) {
                com.mojang.logging.LogUtils.getLogger().warn("GSM-R endpoint {} disconnected", number, failure);
            }
            close();
            return false;
        }

        public boolean available() {
            return attached() && channelExists() && covered(channel);
        }

        private boolean claim(String previous, String next) {
            if (!next.isEmpty()) {
                if (!available()) return false;
                var address = new Address(channel, next);
                var owner = functions.get(address);
                if (owner != null && owner != this && owner.attached()) return false;
                functions.put(address, this);
            }
            if (!previous.isEmpty() && !previous.equals(next))
                functions.remove(new Address(channel, previous), this);
            return true;
        }

        /** The equipment identity survives a change or cancellation of the train journey. */
        public boolean registerEngine(String locomotive) {
            checkThread();
            String fn = FunctionalNumbers.engine(locomotive);
            if (!locomotive.isEmpty() && fn.isEmpty()
                    || !claim(FunctionalNumbers.engine(engine), fn)) return false;
            engine = locomotive;
            return true;
        }

        /** Claim the driver's trip alias only. A failed change leaves the previous alias intact. */
        public boolean registerTrain(String requested, int driver) {
            checkThread();
            if (requested == null) return false;
            requested = TrainNumber.normalize(requested);
            String fn = FunctionalNumbers.train(requested, driver);
            if (!requested.isEmpty() && fn.isEmpty()
                    || !claim(FunctionalNumbers.train(train, role), fn)) return false;
            train = requested;
            role = driver;
            return true;
        }

        private void release() {
            registerTrain("", 1);
            registerEngine("");
        }

        /**
         * Bind a single handler per channel. The returned subscription removes just this handler.
         */
        public Runnable listen(ResourceLocation channel, Receiver sink) {
            if (!attached()) throw new IllegalStateException("GSM-R 端口已关闭");
            if (handlers.putIfAbsent(Objects.requireNonNull(channel), Objects.requireNonNull(sink)) != null)
                throw new IllegalArgumentException("重复的数据通道 " + channel);
            return () -> {
                checkThread();
                handlers.remove(channel, sink);
            };
        }

        /** Resolve either a numeric TFN or EFN within the currently selected channel. */
        public Optional<String> resolveFunction(String function) {
            checkThread();
            var peer = functions.get(new Address(channel, function));
            return available() && peer != null && peer.available()
                    ? Optional.of(peer.number)
                    : Optional.empty();
        }

        public Optional<String> resolve(String trainNumber) {
            return resolve(trainNumber, "");
        }

        /** Train alone targets the lead cab. An engine qualifier must match the same trip. */
        public Optional<String> resolve(String trainNumber, String locomotive) {
            if (trainNumber == null || trainNumber.isEmpty() || locomotive == null)
                return Optional.empty();
            String normalized = TrainNumber.normalize(trainNumber);
            if (normalized.isEmpty()) return Optional.empty();
            if (locomotive.isEmpty())
                return resolveFunction(FunctionalNumbers.train(normalized, 1));
            return resolveFunction(FunctionalNumbers.engine(locomotive))
                    .filter(n -> normalized.equals(online.get(n).train));
        }

        /** Deliver to a permanent number. Origin is always assigned by this port. */
        public boolean send(String target, ResourceLocation channel, byte[] data) {
            if (data.length > MAX_PAYLOAD || !available()) return false;
            var peer = online.get(target);
            if (peer == null || peer.channel != this.channel || !peer.available()) return false;
            var handler = peer.handlers.get(channel);
            if (handler == null) return false;
            try {
                return handler.receive(number, data.clone());
            } catch (RuntimeException failure) {
                com.mojang.logging.LogUtils.getLogger().warn("GSM-R receiver {} on {} failed", target, channel, failure);
                return false;
            }
        }

        /** Copies a datagram on the caller thread. The server rechecks both ports at delivery. */
        public java.util.concurrent.CompletableFuture<Boolean> sendAsync(
                String target, ResourceLocation channel, byte[] data) {
            if (data.length > MAX_PAYLOAD) return java.util.concurrent.CompletableFuture.completedFuture(false);
            byte[] payload = data.clone();
            if (server != null) return server.submit(() -> send(target, channel, payload));
            checkThread();
            return java.util.concurrent.CompletableFuture.completedFuture(send(target, channel, payload));
        }

        @Override
        public void close() {
            checkThread();
            release();
            online.remove(number, this);
            handlers.clear();
        }
    }

    static GsmNetwork load(CompoundTag t, HolderLookup.Provider provider) {
        RailwayNbt.check(t);
        var network = new GsmNetwork();
        network.nextChannel = Math.max(network.nextChannel, t.getInt("NextChannel"));
        for (var item : t.getList("Channels", Tag.TAG_COMPOUND)) {
            var c = (CompoundTag) item;
            network.channels.put(c.getInt("Id"), new Channel(c.getInt("Id"), c.getString("Name")));
        }
        network.next = Math.max(network.next, t.getInt("Next"));
        for (var item : t.getList("Exchanges", Tag.TAG_STRING))
            network.exchanges.add(item.getAsString());
        var ids = t.getCompound("Numbers");
        for (var id : ids.getAllKeys()) network.numbers.put(UUID.fromString(id), ids.getString(id));
        return network;
    }

    @Override
    public CompoundTag save(CompoundTag t, HolderLookup.Provider provider) {
        RailwayNbt.stamp(t);
        t.putInt("NextChannel", nextChannel);
        var frequencies = new ListTag();
        for (var c : channels.values()) {
            var row = new CompoundTag();
            row.putInt("Id", c.id);
            row.putString("Name", c.name);
            frequencies.add(row);
        }
        t.put("Channels", frequencies);
        t.putInt("Next", next);
        var sites = new ListTag();
        for (var site : exchanges) sites.add(StringTag.valueOf(site));
        t.put("Exchanges", sites);
        var ids = new CompoundTag();
        numbers.forEach((id, no) -> ids.putString(id.toString(), no));
        t.put("Numbers", ids);
        return t;
    }
}
