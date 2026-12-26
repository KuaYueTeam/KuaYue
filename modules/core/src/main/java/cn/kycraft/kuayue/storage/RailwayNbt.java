package cn.kycraft.kuayue.storage;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import net.minecraft.nbt.*;

import java.io.*;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

/**
 * Typed railway data in binary NBT. Object adapters map records, enums and domain keys to a
 * field tree in memory. The disk contains native compounds, lists and scalars, never JSON text.
 */
public final class RailwayNbt {
    private static final Gson MODEL = builder().create();

    /** Maps use ordered lists. Compound field iteration cannot preserve panel or relay order. */
    public static GsonBuilder builder() {
        return new GsonBuilder().enableComplexMapKeySerialization()
                .registerTypeAdapterFactory(new OrderedMaps());
    }

    private static final class OrderedMaps implements TypeAdapterFactory {
        @Override
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            if (!Map.class.isAssignableFrom(type.getRawType())) return null;
            var delegate = gson.getDelegateAdapter(this, type);
            var tree = gson.getAdapter(JsonElement.class);
            return new TypeAdapter<T>() {
                @Override
                public void write(JsonWriter out, T value) throws IOException {
                    var map = delegate.toJsonTree(value);
                    out.beginArray();
                    if (map.isJsonObject()) {
                        for (var e : map.getAsJsonObject().entrySet()) {
                            out.beginObject().name("key").value(e.getKey()).name("value");
                            tree.write(out, e.getValue());
                            out.endObject();
                        }
                    } else {
                        for (var item : map.getAsJsonArray()) {
                            var pair = item.getAsJsonArray();
                            out.beginObject().name("key");
                            tree.write(out, pair.get(0));
                            out.name("value");
                            tree.write(out, pair.get(1));
                            out.endObject();
                        }
                    }
                    out.endArray();
                }

                @Override
                public T read(JsonReader in) throws IOException {
                    var pairs = new JsonArray();
                    in.beginArray();
                    while (in.hasNext()) {
                        var item = tree.read(in).getAsJsonObject();
                        var pair = new JsonArray(2);
                        pair.add(item.get("key"));
                        pair.add(item.get("value"));
                        pairs.add(pair);
                    }
                    in.endArray();
                    return delegate.fromJsonTree(pairs);
                }
            }.nullSafe();
        }
    }
    private static final String VERSION = "SchemaVersion";
    private static final String ITEMS = "\0Items";
    private static final String NULL = "\0Null";
    private static final String VALUE = "\0Value";

    private RailwayNbt() {}

    /** Stamp a current world record. */
    public static void stamp(CompoundTag root) {
        stamp(root, 1);
    }

    /** Write the document's own version as an INT, independent of model number conversion. */
    public static void stamp(CompoundTag root, int version) {
        root.putInt(VERSION, version);
    }

    /** NBT numeric accessors coerce doubles and longs. File versions must be native INT tags. */
    public static boolean isVersion(CompoundTag root, int expected) {
        return root.contains(VERSION, Tag.TAG_INT) && root.getInt(VERSION) == expected;
    }

    /** Require the exact schema before reading any records or updating indexes. */
    public static void check(CompoundTag root) {
        if (!isVersion(root, 1))
            throw new IllegalArgumentException("铁路资料版本不符，需重新生成");
    }

    /** Encode the supplied object's named fields as a compound. */
    public static CompoundTag fields(Object source) {
        if (tag(MODEL.toJsonTree(source)) instanceof CompoundTag result) return result;
        throw new IllegalArgumentException("需要有字段名的记录");
    }

    /** Reconstruct the requested record from native NBT fields. */
    public static <T> T model(Tag value, Class<T> type) {
        return Objects.requireNonNull(MODEL.fromJson(tree(value), type), "缺少铁路资料");
    }

    /** Use a module's domain adapters for parameterized models such as a layout element map. */
    public static Tag fields(Gson codec, Object value, Type type) {
        return tag(codec.toJsonTree(value, type));
    }

    /** Decode a typed field with the same domain adapters used to write it. */
    public static <T> T model(Gson codec, Tag value, Type type) {
        return codec.fromJson(tree(value), type);
    }

    /** Write a versioned exchange document with an application-specific format identifier. */
    public static byte[] encode(String format, Object value) {
        return write(document(format, value));
    }

    /** A native document, also usable inside a catalog or a compressed file. */
    public static CompoundTag document(String format, Object value) {
        var root = new CompoundTag();
        stamp(root);
        root.putString("Format", format);
        root.put("Data", fields(value));
        return root;
    }

    /** Reject other document kinds, missing fields and unsupported versions. */
    public static <T> T decode(byte[] bytes, String format, Class<T> type) {
        return decode(read(bytes), format, type);
    }

    /** Decode a native document after the caller unpacked the container. */
    public static <T> T decode(CompoundTag root, String format, Class<T> type) {
        check(root);
        if (!format.equals(root.getString("Format")) || !root.contains("Data", Tag.TAG_COMPOUND))
            throw new IllegalArgumentException("文件类型不符，应为 " + format);
        try {
            return model(root.get("Data"), type);
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("无效的铁路资料 " + format, invalid);
        }
    }

    /** Serialize one named root without compression for use in bounded messages or files. */
    public static byte[] write(CompoundTag root) {
        try (var bytes = new ByteArrayOutputStream(); var output = new DataOutputStream(bytes)) {
            NbtIo.write(root, output);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalArgumentException("铁路资料无法写入", e);
        }
    }

    /** Read exactly one root with a 64 MiB NBT allocation budget. */
    public static CompoundTag read(byte[] bytes) {
        try (var input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            var result = NbtIo.read(input, NbtAccounter.create(64L << 20));
            if (result == null || input.available() != 0) throw new IOException("无效的 NBT 边界");
            return result;
        } catch (IOException | RuntimeException invalid) {
            throw new IllegalArgumentException("铁路资料不是有效的二进制 NBT", invalid);
        }
    }

    private static Tag tag(JsonElement element) {
        if (element.isJsonObject()) {
            var fields = new CompoundTag();
            element.getAsJsonObject().entrySet().forEach(e -> {
                String name = e.getKey();
                if (name.length() > 21845) throw new IllegalArgumentException("字段名称过长");
                fields.put(name.startsWith("\0") ? "\0" + name : name, tag(e.getValue()));
            });
            return fields;
        }
        if (element.isJsonArray()) {
            var list = new ListTag();
            var array = element.getAsJsonArray();
            for (var item : array) {
                var child = tag(item);
                if (list.addTag(list.size(), child)) continue;
                // Mixed tuple types need a uniform compound wrapper for each list element.
                var mixed = new CompoundTag();
                var entries = new ListTag();
                for (var part : array) {
                    var entry = new CompoundTag();
                    entry.put(VALUE, tag(part));
                    entries.add(entry);
                }
                mixed.put(ITEMS, entries);
                return mixed;
            }
            return list;
        }
        if (element.isJsonNull()) {
            var missing = new CompoundTag();
            missing.putBoolean(NULL, true);
            return missing;
        }
        var scalar = element.getAsJsonPrimitive();
        if (scalar.isBoolean()) return ByteTag.valueOf(scalar.getAsBoolean());
        if (scalar.isString()) {
            var text = scalar.getAsString();
            return text.length() > 21845 ? new ByteArrayTag(text.getBytes(StandardCharsets.UTF_8))
                    : StringTag.valueOf(text);
        }
        var n = scalar.getAsNumber();
        if (n instanceof Float f) return FloatTag.valueOf(f);
        if (n instanceof Double d) return DoubleTag.valueOf(d);
        if (n instanceof Long l) return LongTag.valueOf(l);
        if (n instanceof Integer || n instanceof Byte || n instanceof Short) return IntTag.valueOf(n.intValue());
        try { return LongTag.valueOf(Long.parseLong(n.toString())); }
        catch (NumberFormatException decimal) { return DoubleTag.valueOf(n.doubleValue()); }
    }

    private static JsonElement tree(Tag value) {
        if (value instanceof CompoundTag fields) {
            if (fields.contains(NULL)) return JsonNull.INSTANCE;
            if (fields.contains(ITEMS)) {
                var array = new JsonArray();
                for (var e : fields.getList(ITEMS, Tag.TAG_COMPOUND)) array.add(tree(((CompoundTag)e).get(VALUE)));
                return array;
            }
            var object = new JsonObject();
            for (var name : fields.getAllKeys())
                object.add(name.startsWith("\0\0") ? name.substring(1) : name, tree(fields.get(name)));
            return object;
        }
        if (value instanceof ListTag list) {
            var array = new JsonArray(list.size());
            for (var child : list) array.add(tree(child));
            return array;
        }
        if (value instanceof ByteTag flag) return new JsonPrimitive(flag.getAsByte() != 0);
        if (value instanceof NumericTag n) return new JsonPrimitive(n.getAsNumber());
        if (value instanceof StringTag s) return new JsonPrimitive(s.getAsString());
        if (value instanceof ByteArrayTag bytes)
            return new JsonPrimitive(new String(bytes.getAsByteArray(), StandardCharsets.UTF_8));
        throw new IllegalArgumentException("缺少或无法识别的 NBT 字段");
    }
}
