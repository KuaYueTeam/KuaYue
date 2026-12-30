package cn.kycraft.kuayue.storage;

import cn.kycraft.lattice.core.vfs.*;

import java.io.IOException;
import java.util.*;
import java.util.function.LongSupplier;

/** Work-disk identity and compiler publication adapted to an externally owned VFS mount. */
public class VfsWorkVolume implements WorkVolume {
    private final UUID id;
    private final VirtualFileSystem files;

    private final Set<String> reserved;

    public VfsWorkVolume(UUID id, VirtualFileSystem files) {
        this(id, files, () -> 0L);
    }

    VfsWorkVolume(UUID id, VirtualFileSystem files, LongSupplier capacity) {
        this(id, files, Set.of(), new Usage(capacity));
    }

    /** The requested net increase would exceed this disk's configured capacity. */
    public static final class Full extends IOException {
        Full() { super("磁盘空间不足，请清理文件或选择其他磁盘"); }
    }

    // A mount and all of its restricted views share the same accounting and write lock.
    private static final class Usage {
        final LongSupplier capacity;
        long used = -1;

        Usage(LongSupplier capacity) { this.capacity = capacity; }
    }

    private final Usage usage;

    private VfsWorkVolume(UUID id, VirtualFileSystem files, Set<String> reserved, Usage usage) {
        this.usage = usage;
        this.reserved = reserved;
        this.id = Objects.requireNonNull(id);
        this.files = Objects.requireNonNull(files);
    }

    public UUID id() {
        return id;
    }

    /** Borrow the disk without giving applications access to system files or ownership of the mount. */
    public WorkVolume excludingRoots(String... names) {
        var blocked = new HashSet<>(reserved);
        Collections.addAll(blocked, names);
        return new VfsWorkVolume(id, files, Set.copyOf(blocked), usage) {
            @Override public void close() {}
        };
    }

    private boolean visible(VfsPath path) {
        return path.isRoot() || !reserved.contains(path.segments().getFirst());
    }

    private VfsPath path(String value) throws IOException {
        try {
            if (value == null || value.isBlank() || value.startsWith("/"))
                throw new VfsInvalidPathException("A work-disk path must be relative");
            var path = VfsPath.of(value).requirePortable();
            if (path.isRoot())
                throw new VfsInvalidPathException("A work-disk path must identify an entry");
            if (!visible(path)) throw new IOException("此目录由电脑管理，请选择其他目录");
            return path;
        } catch (IllegalArgumentException invalid) {
            throw new IOException(invalid.getMessage(), invalid);
        }
    }

    @Override
    public List<String> paths() throws IOException {
        return io(() -> files.walk(VfsPath.ROOT).stream().filter(this::visible).filter(files::isRegularFile)
                .map(VfsPath::toString).sorted().toList());
    }

    @Override
    public List<String> entries() throws IOException {
        return io(() -> files.walk(VfsPath.ROOT).stream().filter(this::visible).filter(p -> !p.isRoot())
                .map(p -> p.toString() + (files.isRegularFile(p) ? "" : "/")).sorted().toList());
    }

    @Override
    public byte[] readIfPresent(String path) throws IOException {
        return io(() -> {
            var selected = path(path);
            return files.exists(selected) ? files.readBytes(selected) : null;
        });
    }

    public byte[] read(String path) throws IOException {
        return io(() -> files.readBytes(path(path)));
    }

    private long size(VfsPath path) throws IOException {
        return files.isRegularFile(path) ? files.stat(path).size() : 0L;
    }

    /** Occupied bytes for the physical disk, including files hidden from application views. */
    public long usedBytes() throws IOException {
        synchronized (usage) {
            if (usage.used < 0) {
                long total = 0;
                for (var path : files.walk(VfsPath.ROOT)) total += size(path);
                usage.used = total;
            }
            return usage.used;
        }
    }

    private void commit(Map<VfsPath, byte[]> writes, IoAction<Void> action) throws IOException {
        synchronized (usage) {
            long limit = usage.capacity.getAsLong();
            long next = -1;
            if (limit > 0) {
                next = usedBytes();
                for (var entry : writes.entrySet())
                    next += entry.getValue().length - size(entry.getKey());
                if (next > limit && next > usage.used) throw new Full();
            }
            usage.used = -1; // Recount after failed I/O or writes during an unlimited period.
            action.run();
            usage.used = next;
        }
    }

    public void write(String path, byte[] bytes) throws IOException {
        io(() -> {
            var target = path(path);
            commit(Map.of(target, bytes), () -> {
                files.writeBytes(target, bytes);
                return null;
            });
            return null;
        });
    }

    public void delete(String path) throws IOException {
        synchronized (usage) {
            usage.used = -1;
            io(() -> files.delete(path(path)));
        }
    }

    public List<WorkFiles.Entry> list(String directory) throws IOException {
        return io(
                () -> {
                    var dir = path(directory);
                    if (!files.exists(dir)) return List.of();
                    var result = new ArrayList<WorkFiles.Entry>();
                    for (var name : files.list(dir).stream().sorted().toList()) {
                        var child = dir.resolve(name);
                        var stat = files.stat(child);
                        if (stat.isFile())
                            result.add(
                                    new WorkFiles.Entry(
                                            name,
                                            files.readBytes(child),
                                            stat.lastModifiedMillis()));
                    }
                    return List.copyOf(result);
                });
    }

    @Override
    public List<WorkFiles.Meta> listMeta(String directory) throws IOException {
        return io(
                () -> {
                    var dir = path(directory);
                    if (!files.exists(dir)) return List.of();
                    var result = new ArrayList<WorkFiles.Meta>();
                    for (var name : files.list(dir).stream().sorted().toList()) {
                        var child = dir.resolve(name);
                        var stat = files.stat(child);
                        if (stat.isFile())
                            result.add(
                                    new WorkFiles.Meta(
                                            name, stat.size(), stat.lastModifiedMillis()));
                    }
                    return List.copyOf(result);
                });
    }

    public void publish(String directory, WorkFiles generated) throws IOException {
        io(() -> {
            var dir = path(directory);
            var writes = new LinkedHashMap<VfsPath, byte[]>();
            for (var entry : generated.list()) writes.put(dir.resolve(entry.name()), entry.bytes());
            commit(writes, () -> {
                try (var transaction = files.beginTransaction()) {
                    transaction.mkdirs(dir);
                    for (var entry : writes.entrySet())
                        transaction.putBytes(entry.getKey(), entry.getValue());
                    transaction.commit();
                }
                return null;
            });
            return null;
        });
    }

    @Override
    public void close() throws IOException {
        try {
            files.close();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Failed to close work volume " + id, e);
        }
    }

    @FunctionalInterface
    private interface IoAction<T> {
        T run() throws IOException;
    }

    private static <T> T io(IoAction<T> action) throws IOException {
        try {
            return action.run();
        } catch (IllegalArgumentException invalid) {
            throw new IOException(invalid.getMessage(), invalid);
        }
    }
}
