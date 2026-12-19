package cn.kycraft.kuayue.storage;

import cn.kycraft.lattice.core.vfs.*;

import java.io.IOException;
import java.util.*;

/** Work-disk identity and compiler publication adapted to an externally owned VFS mount. */
public class VfsWorkVolume implements WorkVolume {
    private final UUID id;
    private final VirtualFileSystem files;

    public VfsWorkVolume(UUID id, VirtualFileSystem files) {
        this.id = Objects.requireNonNull(id);
        this.files = Objects.requireNonNull(files);
    }

    public UUID id() {
        return id;
    }

    private static VfsPath path(String value) throws IOException {
        try {
            if (value == null || value.isBlank() || value.startsWith("/"))
                throw new VfsInvalidPathException("A work-disk path must be relative");
            var path = VfsPath.of(value).requirePortable();
            if (path.isRoot())
                throw new VfsInvalidPathException("A work-disk path must identify an entry");
            return path;
        } catch (IllegalArgumentException invalid) {
            throw new IOException(invalid.getMessage(), invalid);
        }
    }

    public byte[] read(String path) throws IOException {
        return io(() -> files.readBytes(path(path)));
    }

    public void write(String path, byte[] bytes) throws IOException {
        io(
                () -> {
                    files.writeBytes(path(path), bytes);
                    return null;
                });
    }

    public void delete(String path) throws IOException {
        io(() -> files.delete(path(path)));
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
        io(
                () -> {
                    var dir = path(directory);
                    try (var transaction = files.beginTransaction()) {
                        transaction.mkdirs(dir);
                        for (var entry : generated.list())
                            transaction.putBytes(dir.resolve(entry.name()), entry.bytes());
                        transaction.commit();
                    }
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
