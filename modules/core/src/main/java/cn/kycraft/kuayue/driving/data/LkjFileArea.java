package cn.kycraft.kuayue.driving.data;

import java.util.*;

/** Persistent file bytes, deliberately independent from the currently loaded runtime data. */
public final class LkjFileArea {
    public record Entry(String name, byte[] bytes, long modified) {
        public Entry {
            validName(name);
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }

        public int size() {
            return bytes.length;
        }
    }

    private final Map<String, Entry> files = new LinkedHashMap<>();

    public List<Entry> list() {
        return List.copyOf(files.values());
    }

    public Optional<Entry> read(String name) {
        return Optional.ofNullable(files.get(name));
    }

    public void put(Entry entry) {
        files.put(entry.name(), entry);
    }

    public void put(String name, byte[] bytes) {
        put(new Entry(name, bytes, System.currentTimeMillis()));
    }

    public boolean delete(String name) {
        return files.remove(name) != null;
    }

    public void clear() {
        files.clear();
    }

    public LkjFileArea copy() {
        var copy = new LkjFileArea();
        files.values().forEach(copy::put);
        return copy;
    }

    public long size() {
        return files.values().stream().mapToLong(Entry::size).sum();
    }

    public static void validName(String name) {
        if (name == null
                || name.isBlank()
                || name.contains("/")
                || name.contains("\\")
                || name.equals(".")
                || name.equals("..")) throw new IllegalArgumentException("文件名无效");
    }
}
