package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.KuaYue;
import cn.kycraft.lattice.content.line.Line;
import cn.kycraft.lattice.content.line.LineNetwork;
import cn.kycraft.lattice.content.line.LinePath;
import cn.kycraft.lattice.content.line.Section;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** Dimension-local ice on physical contact spans. Only nonzero words persist across chunk unloads. */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class ContactIce extends SavedData {
    private static final Factory<ContactIce> FACTORY = new Factory<>(ContactIce::new, ContactIce::load);
    private final Map<Long, Map<UUID, Integer>> words = new HashMap<>();
    private final Map<Long, Map<UUID, IceUpdate.Entry>> changes = new HashMap<>();
    private final LongOpenHashSet loaded = new LongOpenHashSet();
    private final Map<Long, Map<UUID, IceStrip>> active = new HashMap<>();
    private final Map<UUID, List<IceStrip>> bySpan = new HashMap<>();
    private LineNetwork network;

    /** Gets this dimension's ice on the server thread and follows edits to its carrier geometry. */
    public static ContactIce get(ServerLevel level) {
        var data = level.getDataStorage().computeIfAbsent(FACTORY, "kuayue_contact_ice");
        if (data.network == null) data.bind(LineNetwork.get(level));
        return data;
    }

    void bind(LineNetwork net) {
        network = net;
        net.observe(change -> {
            for (var old : change.before()) {
                if (!old.type().equals(ContactLines.CARRIER)) continue;
                var current = net.find(old.id());
                if (current.isPresent() && current.get().route().equals(old.route())) continue;
                // A contact carrier consists of one physical run. Removing its insert leaves this run intact.
                var path = new LinePath(((Section.Run) old.route().getFirst()).points());
                for (var part : path.chunkIntervals()) {
                    deactivate(part.chunk(), old.id());
                    update(part.chunk(), old.id(), 0, 0);
                }
            }
            for (var line : change.after()) {
                if (!line.type().equals(ContactLines.CARRIER)) continue;
                var path = net.path(line.id());
                for (var part : path.chunkIntervals()) {
                    if (loaded.contains(part.chunk())) activate(line, path, part);
                    int word = word(part.chunk(), line.id());
                    if (word == 0 || line.attachments().isEmpty()) continue;
                    // Placing a runner replaces this part of the exposed wire, even across a chunk edge.
                    for (var site : IceStrip.of(line.id(), path, part).sites()) {
                        if (PhaseInsulator.at(line, site.distance()).isPresent()) word = site.withGrade(word, 0);
                    }
                    update(part.chunk(), line.id(), word, 0);
                }
            }
        });
    }

    private void activate(Line line, LinePath path, LinePath.ChunkInterval part) {
        var spans = active.computeIfAbsent(part.chunk(), key -> new HashMap<>());
        spans.computeIfAbsent(line.id(), id -> {
            var strip = IceStrip.of(id, path, part);
            bySpan.computeIfAbsent(id, key -> new ArrayList<>()).add(strip);
            return strip;
        });
    }

    private void deactivate(long chunk, UUID id) {
        var spans = active.get(chunk);
        if (spans == null) return;
        var strip = spans.remove(id);
        if (strip == null) return;
        if (spans.isEmpty()) active.remove(chunk);
        var list = bySpan.get(id);
        list.remove(strip);
        if (list.isEmpty()) bySpan.remove(id);
    }

    void enter(long chunk) {
        if (!loaded.add(chunk)) return;
        for (var id : network.linesInChunk(chunk)) {
            var line = network.line(id);
            if (!line.type().equals(ContactLines.CARRIER)) continue;
            var path = network.path(id);
            for (var part : path.chunkIntervals()) if (part.chunk() == chunk) activate(line, path, part);
        }
    }

    void leave(long chunk) {
        loaded.remove(chunk);
        var spans = active.get(chunk);
        if (spans != null) for (var id : List.copyOf(spans.keySet())) deactivate(chunk, id);
    }

    int word(long chunk, UUID id) {
        var spans = words.get(chunk);
        return spans == null ? 0 : spans.getOrDefault(id, 0);
    }

    private void update(long chunk, UUID id, int word, int broken) {
        if (word(chunk, id) == word) return;
        if (word == 0) {
            var spans = words.get(chunk);
            spans.remove(id);
            if (spans.isEmpty()) words.remove(chunk);
        } else words.computeIfAbsent(chunk, key -> new HashMap<>()).put(id, word);
        var pending = changes.computeIfAbsent(chunk, key -> new HashMap<>());
        var before = pending.get(id);
        pending.put(id, new IceUpdate.Entry(id, word, broken | (before == null ? 0 : before.broken())));
        setDirty();
    }

    void weather(long time, boolean raining, Predicate<Vec3> snow) {
        if (!raining && words.isEmpty()) return;
        active.forEach((chunk, spans) -> {
            if (((time + Long.hashCode(chunk)) & 31) != 0) return;
            var pending = changes.get(chunk);
            spans.forEach((id, strip) -> {
                int before = word(chunk, id);
                if (!raining && before == 0) return;
                var line = network.line(id);
                // A bow may already have cleared this root earlier in the same tick.
                var change = pending == null ? null : pending.get(id);
                int broken = change == null ? 0 : change.broken();
                int next = strip.weather(before, time >> 5, site -> raining
                        && (broken & (1 << site.slot())) == 0
                        && (line.attachments().isEmpty() || PhaseInsulator.at(line, site.distance()).isEmpty())
                        && snow.test(site.point()));
                update(chunk, id, next, 0);
            });
        });
    }

    /** Clears crossed roots in either direction. Returns the sum of grades before this pass for arc probability. */
    public int sweep(String reference, Vec3 from, Vec3 to) {
        var id = ContactLines.carrierId(reference);
        var strips = bySpan.get(id);
        if (strips == null || words.isEmpty()) return 0;
        var path = network.path(id);
        double radius = network.line(id).radius();
        double start = path.project(from.add(0, radius, 0));
        double end = path.project(to.add(0, radius, 0));
        if (Math.abs(end - start) < 1e-7) return 0;
        int severity = 0;
        for (var strip : strips) {
            int word = word(strip.chunk(), id);
            if (word == 0) continue;
            int broken = 0;
            for (var site : strip.sites()) {
                if (site.distance() < Math.min(start, end) || site.distance() > Math.max(start, end)) continue;
                int grade = site.grade(word);
                if (grade == 0) continue;
                severity += grade;
                word = site.withGrade(word, 0);
                broken |= 1 << site.slot();
            }
            if (broken != 0) update(strip.chunk(), id, word, broken);
        }
        return severity;
    }

    /** Activates only spans indexed in the chunk that just loaded. */
    @SubscribeEvent
    public static void loadChunk(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level)
            get(level).enter(event.getChunk().getPos().toLong());
    }

    /** Releases the computed geometry while retaining the chunk's packed grades. */
    @SubscribeEvent
    public static void unloadChunk(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level)
            get(level).leave(event.getChunk().getPos().toLong());
    }

    List<IceUpdate.Entry> snapshot(long chunk) {
        var spans = words.get(chunk);
        if (spans == null) return List.of();
        var entries = new ArrayList<IceUpdate.Entry>(spans.size());
        spans.forEach((id, word) -> entries.add(new IceUpdate.Entry(id, word, 0)));
        return entries;
    }

    /** Sends current grades once the corresponding vanilla chunk has been sent. */
    @SubscribeEvent
    public static void sent(ChunkWatchEvent.Sent event) {
        long chunk = event.getPos().toLong();
        var entries = get(event.getLevel()).snapshot(chunk);
        if (!entries.isEmpty()) PacketDistributor.sendToPlayer(event.getPlayer(),
                new IceUpdate(event.getLevel().dimension().location(), chunk, entries));
    }

    /** Weather and all pantographs share one outgoing batch per changed chunk and tick. */
    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.tickRateManager().runsNormally()) return;
        var data = get(level);
        data.weather(level.getGameTime(), level.isRaining(), point -> WireWeather.snowing(level, BlockPos.containing(point)));
        data.flush((chunk, entries) -> PacketDistributor.sendToPlayersTrackingChunk(level, new ChunkPos(chunk),
                new IceUpdate(level.dimension().location(), chunk, entries)));
    }

    void flush(BiConsumer<Long, List<IceUpdate.Entry>> send) {
        changes.forEach((chunk, spans) -> send.accept(chunk, List.copyOf(spans.values())));
        changes.clear();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        var list = new ListTag();
        words.forEach((chunk, spans) -> {
            var entry = new CompoundTag();
            entry.putLong("chunk", chunk);
            spans.forEach((id, word) -> entry.putInt(id.toString(), word));
            list.add(entry);
        });
        tag.put("ice", list);
        return tag;
    }

    static ContactIce load(CompoundTag tag, HolderLookup.Provider provider) {
        var data = new ContactIce();
        for (var item : tag.getList("ice", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) item;
            var spans = new HashMap<UUID, Integer>();
            for (String key : entry.getAllKeys()) {
                if (!key.equals("chunk")) spans.put(UUID.fromString(key), entry.getInt(key));
            }
            data.words.put(entry.getLong("chunk"), spans);
        }
        return data;
    }
}
