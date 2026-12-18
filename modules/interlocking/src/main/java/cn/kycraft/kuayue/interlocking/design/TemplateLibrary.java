package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;

import cn.kycraft.kuayue.storage.WorkVolume;

import net.minecraft.nbt.*;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.*;
import java.nio.charset.StandardCharsets;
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

    record CatalogData(
            Map<String, String> builtin,
            Map<String, String> personal,
            Map<String, String> exchange) {}

    private static Map<String, String> packData(Map<String, Pack> packs) {
        var result = new LinkedHashMap<String, String>();
        packs.forEach(
                (id, pack) ->
                        result.put(
                                id,
                                Base64.getEncoder().encodeToString(AuthoringCodec.template(pack))));
        return result;
    }

    private static Map<String, Pack> packModels(Map<String, String> packs) {
        var result = new LinkedHashMap<String, Pack>();
        packs.forEach(
                (id, bytes) ->
                        result.put(id, AuthoringCodec.template(Base64.getDecoder().decode(bytes))));
        return result;
    }

    static byte[] encode(Object object) {
        if (object instanceof Pack pack) return AuthoringCodec.template(pack);
        var catalog = (Catalog) object;
        return JSON.toJson(
                        new CatalogData(
                                packData(catalog.builtin()),
                                packData(catalog.personal()),
                                packData(catalog.exchange())))
                .getBytes(StandardCharsets.UTF_8);
    }

    static <T> T decode(byte[] bytes, Class<T> type) {
        if (type == Pack.class) return type.cast(AuthoringCodec.template(bytes));
        if (type != Catalog.class)
            throw new IllegalArgumentException("Unsupported library snapshot");
        var data = JSON.fromJson(new String(bytes, StandardCharsets.UTF_8), CatalogData.class);
        return type.cast(
                new Catalog(
                        packModels(data.builtin),
                        packModels(data.personal),
                        packModels(data.exchange)));
    }

    public static CombinationTemplate readTemplate(java.io.Reader reader) {
        return AuthoringCodec.template(reader).toModel();
    }

    public static Map<String, Pack> builtin(ResourceManager resources) throws IOException {
        var definitions = new LinkedHashMap<String, CombinationTemplate>();
        for (var entry :
                resources
                        .listResources(
                                "interlocking/templates", id -> id.getPath().endsWith(".json"))
                        .entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                var t = readTemplate(reader);
                definitions.put(t.uuid, t);
            }
        }
        var result = new LinkedHashMap<String, Pack>();
        for (String id : definitions.keySet()) result.put(id, collect(id, definitions));
        return result;
    }

    public Map<String, Pack> list(boolean exchange) throws IOException {
        var result = new LinkedHashMap<String, Pack>();
        for (var file : volume.list(exchange ? EXCHANGE : PERSONAL)) {
            if (!file.name().endsWith(".nbt")) continue;
            try {
                var tag =
                        NbtIo.readCompressed(
                                new ByteArrayInputStream(file.bytes()),
                                NbtAccounter.create(32L << 20));
                var pack = decode(tag.getByteArray("Combination"), Pack.class).checked();
                result.put(pack.root(), pack);
            } catch (RuntimeException | IOException ex) {
                org.slf4j.LoggerFactory.getLogger(TemplateLibrary.class)
                        .warn("忽略损坏的组合模板 {}", file.name(), ex);
            }
        }
        return result;
    }

    public void save(Pack pack, boolean exchange) throws IOException {
        var checked = pack.checked();
        CombinationTemplate.edit(checked);
        CompoundTag tag = new CompoundTag();
        tag.putByteArray("Combination", encode(checked));
        var bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, bytes);
        volume.write(
                (exchange ? EXCHANGE : PERSONAL) + "/" + UUID.fromString(pack.root()) + ".nbt",
                bytes.toByteArray());
    }

    public void delete(String id) throws IOException {
        volume.delete(PERSONAL + "/" + UUID.fromString(id) + ".nbt");
    }
}
