package cn.kycraft.kuayue.radio;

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
    /** Replaceable admission policy for future base stations and radio coverage. */
    public interface Coverage {
        boolean available(int exchanges, ServerLevel level, BlockPos at, int channel);
    }

    private static final Coverage SIMPLE = (count, level, at, channel) -> count > 0;
    private final Coverage coverage;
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
        return List.copyOf(channels.values());
    }

    Channel create(String text) {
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
        return level.getServer()
                .overworld()
                .getDataStorage()
                .computeIfAbsent(new Factory<>(GsmNetwork::new, GsmNetwork::load), "kuayue_gsmr");
    }

    void exchange(String site, boolean present) {
        if (present ? exchanges.add(site) : exchanges.remove(site)) setDirty();
    }

    public int exchangeCount() {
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
        var number =
                numbers.computeIfAbsent(
                        device,
                        id -> {
                            setDirty();
                            return Integer.toString(next++);
                        });
        var previous = online.get(number);
        if (previous != null && previous.attached()) return null;
        var port = new Port(number, level, position, connected);
        port.channel = selected;
        online.put(number, port);
        return port;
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
        private final Supplier<BlockPos> position;
        private final BooleanSupplier connected;
        private final Map<ResourceLocation, Receiver> handlers = new HashMap<>();
        private String engine = "";
        private int role = 1;

        public String engine() {
            return engine;
        }

        public int role() {
            return role;
        }

        private String train = "";
        private int channel;

        public int channel() {
            return channel;
        }

        public String channelName() {
            return channels.containsKey(channel) ? channels.get(channel).name : "频道已删除";
        }

        public boolean channelExists() {
            return channels.containsKey(channel);
        }

        private boolean covered(int id) {
            return coverage.available(exchanges.size(), level, position.get(), id);
        }

        public List<Channel> discover() {
            if (!attached()) return List.of();
            return channels.values().stream().filter(c -> covered(c.id)).toList();
        }

        /** Retuning always relinquishes the previous functional number. */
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
                BooleanSupplier connected) {
            this.number = number;
            this.level = level;
            this.position = position;
            this.connected = connected;
        }

        public String number() {
            return number;
        }

        public String train() {
            return train;
        }

        public boolean attached() {
            if (online.get(number) != this) return false;
            if (connected.getAsBoolean()) return true;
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
            String fn = FunctionalNumbers.engine(locomotive);
            if (!locomotive.isEmpty() && fn.isEmpty()
                    || !claim(FunctionalNumbers.engine(engine), fn)) return false;
            engine = locomotive;
            return true;
        }

        /** Claim the driver's trip alias only. A failed change leaves the previous alias intact. */
        public boolean registerTrain(String requested, int driver) {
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
            if (handlers.putIfAbsent(channel, Objects.requireNonNull(sink)) != null)
                throw new IllegalArgumentException("重复的数据通道 " + channel);
            return () -> handlers.remove(channel, sink);
        }

        /** Resolve either a numeric TFN or EFN within the currently selected channel. */
        public Optional<String> resolveFunction(String function) {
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
            if (locomotive.isEmpty())
                return resolveFunction(FunctionalNumbers.train(trainNumber, 1));
            return resolveFunction(FunctionalNumbers.engine(locomotive))
                    .filter(n -> trainNumber.equals(online.get(n).train));
        }

        /** Deliver to a permanent number. Origin is always assigned by this port. */
        public boolean send(String target, ResourceLocation channel, byte[] data) {
            if (data.length > MAX_PAYLOAD || !available()) return false;
            var peer = online.get(target);
            if (peer == null || peer.channel != this.channel || !peer.available()) return false;
            var handler = peer.handlers.get(channel);
            return handler != null && handler.receive(number, data.clone());
        }

        @Override
        public void close() {
            release();
            online.remove(number, this);
            handlers.clear();
        }
    }

    static GsmNetwork load(CompoundTag t, HolderLookup.Provider provider) {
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
