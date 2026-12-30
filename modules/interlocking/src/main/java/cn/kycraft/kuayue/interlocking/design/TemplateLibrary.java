package cn.kycraft.kuayue.interlocking.design;

import cn.kycraft.kuayue.storage.RailwayNbt;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;

import cn.kycraft.kuayue.storage.WorkVolume;

import net.minecraft.nbt.*;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.*;
import java.util.*;

/** Portable packages include only reachable definitions; neither worlds nor running State. */
public final class TemplateLibrary {
    private static final String PERSONAL = "组合模板", EXCHANGE = "组合交换";
    private final WorkVolume volume;

    public TemplateLibrary(WorkVolume volume) {
        this.volume = volume;
    }

    public record Catalog(
            Map<String, Pack> builtin, Map<String, Pack> personal, Map<String, Pack> exchange) {
        public static Catalog empty() {
            return new Catalog(Map.of(), Map.of(), Map.of());
        }
    }

    private static ListTag packData(Map<String, Pack> packs) {
        var result = new ListTag();
        packs.forEach((id, pack) -> {
            var row = new CompoundTag();
            row.putString("Id", id);
            row.put("Pack", AuthoringCodec.templateTag(pack));
            result.add(row);
        });
        return result;
    }

    private static Map<String, Pack> packModels(CompoundTag root, String name) {
        var result = new LinkedHashMap<String, Pack>();
        for (var item : root.getList(name,Tag.TAG_COMPOUND)) {
            var row = (CompoundTag)item;
            result.put(row.getString("Id"), AuthoringCodec.template(row.getCompound("Pack")));
        }
        return result;
    }

    static byte[] encode(Object object) {
        if (object instanceof Pack pack) return AuthoringCodec.template(pack);
        var catalog = (Catalog) object;
        var root = new CompoundTag();
        RailwayNbt.stamp(root);
        root.put("Builtin", packData(catalog.builtin()));
        root.put("Personal", packData(catalog.personal()));
        root.put("Exchange", packData(catalog.exchange()));
        return RailwayNbt.write(root);
    }

    static <T> T decode(byte[] bytes, Class<T> type) {
        if (type == Pack.class) return type.cast(AuthoringCodec.template(bytes));
        if (type != Catalog.class)
            throw new IllegalArgumentException("Unsupported library snapshot");
        var root = RailwayNbt.read(bytes);
        RailwayNbt.check(root);
        return type.cast(new Catalog(packModels(root, "Builtin"),
                packModels(root, "Personal"), packModels(root, "Exchange")));
    }

    public static CombinationTemplate readTemplate(java.io.Reader reader) {
        return AuthoringCodec.template(reader).toModel();
    }

    public static Map<String, Pack> builtin(ResourceManager resources) throws IOException {
        var definitions = new LinkedHashMap<String, CombinationTemplate>();
        var origins = new HashMap<String,String>();
        for (var entry :
                resources
                        .listResources(
                                "interlocking/templates", id -> id.getPath().endsWith(".json"))
                        .entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                var t = readTemplate(reader);
                // A manual placement from the standard palette and an automatic
                // placement should start from exactly the same definition.
                if (entry.getKey().getNamespace().equals("kuayue")
                        && entry.getKey().getPath().startsWith("interlocking/templates/standard/")) {
                    SharedReads.combine(t);
                    RelayRows.arrange(t.board);
                }
                var prior = definitions.putIfAbsent(t.uuid, t);
                if (prior != null && !sameDefinition(prior, t))
                    throw new IllegalArgumentException("模板 ID 重复 " + origins.get(t.uuid) + " / " + entry.getKey());
                origins.putIfAbsent(t.uuid, entry.getKey().toString());
            }
        }
        var result = new LinkedHashMap<String, Pack>();
        for (String id : definitions.keySet()) result.put(id, collect(id, definitions));
        return result;
    }

    private record Cached(cn.kycraft.kuayue.storage.WorkFiles.Meta meta, Pack pack) {}
    private final Map<String, Cached> cache = new HashMap<>();

    static boolean inLibrary(String path) {
        return path.startsWith(PERSONAL + "/") || path.startsWith(EXCHANGE + "/");
    }

    void invalidate() { cache.clear(); }

    static Pack read(WorkVolume volume, String path) throws IOException {
        var tag = NbtIo.readCompressed(new ByteArrayInputStream(volume.read(path)),
                NbtAccounter.create(32L << 20));
        return AuthoringCodec.template(tag);
    }

    public Map<String, Pack> list(boolean exchange) throws IOException {
        var result = new LinkedHashMap<String, Pack>();
        var names = new HashMap<String, String>();
        var dir = exchange ? EXCHANGE : PERSONAL;
        var seen = new HashSet<String>();
        for (var file : volume.listMeta(dir)) {
            if (!file.name().endsWith(".nbt")) continue;
            String path = dir + "/" + file.name();
            seen.add(path);
            Pack pack;
            try {
                var known = cache.get(path);
                pack = known != null && known.meta().equals(file) ? known.pack() : read(volume, path);
                cache.put(path, new Cached(file, pack));
            } catch (RuntimeException | IOException ex) {
                org.slf4j.LoggerFactory.getLogger(TemplateLibrary.class).warn("忽略损坏的组合模板 {}", file.name(), ex);
                continue;
            }
            var first = result.putIfAbsent(pack.root(), pack);
            if (first != null && !Arrays.equals(encode(first), encode(pack)))
                throw new IllegalArgumentException("组合模板 ID 冲突 " + names.get(pack.root()) + " / " + path);
            names.putIfAbsent(pack.root(), path);
        }
        cache.keySet().removeIf(path -> path.startsWith(dir + "/") && !seen.contains(path));
        return result;
    }

    public void save(Pack pack, boolean exchange) throws IOException {
        var path = (exchange ? EXCHANGE : PERSONAL) + "/" + UUID.fromString(pack.root()) + ".nbt";
        write(volume, path, pack);
        cache.remove(path);
    }

    static void write(WorkVolume volume, String path, Pack pack) throws IOException {
        var checked = pack.checked();
        CombinationTemplate.edit(checked);
        var tag = AuthoringCodec.templateTag(checked);
        var bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, bytes);
        volume.write(path, bytes.toByteArray());
    }

    public void delete(String id) throws IOException {
        volume.delete(PERSONAL + "/" + UUID.fromString(id) + ".nbt");
    }
}
