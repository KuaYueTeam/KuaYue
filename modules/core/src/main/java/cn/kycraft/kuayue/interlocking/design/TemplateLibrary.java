package cn.kycraft.kuayue.interlocking.design;

import static cn.kycraft.kuayue.interlocking.design.CombinationTemplate.*;

import cn.kycraft.kuayue.driving.data.LkjVolume;

import net.minecraft.nbt.*;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Portable packages include only reachable definitions; neither worlds nor running State. */
public final class TemplateLibrary {
    private static final String PERSONAL = "组合模板", EXCHANGE = "组合交换";
    private final LkjVolume volume;

    public TemplateLibrary(LkjVolume volume) {
        this.volume = volume;
    }

    public record Catalog(
            Map<String, Pack> builtin, Map<String, Pack> personal, Map<String, Pack> exchange) {
        public static Catalog empty() {
            return new Catalog(Map.of(), Map.of(), Map.of());
        }
    }

    static byte[] encode(Object object) {
        return JSON.toJson(object).getBytes(StandardCharsets.UTF_8);
    }

    static <T> T decode(byte[] data, Class<T> type) {
        return JSON.fromJson(new String(data, StandardCharsets.UTF_8), type);
    }

    public static Map<String, Pack> builtin(ResourceManager resources) throws IOException {
        var definitions = new LinkedHashMap<String, CombinationTemplate>();
        for (var entry :
                resources
                        .listResources(
                                "interlocking/templates", id -> id.getPath().endsWith(".json"))
                        .entrySet()) {
            try (var reader = entry.getValue().openAsReader()) {
                var t = JSON.fromJson(reader, CombinationTemplate.class);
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
