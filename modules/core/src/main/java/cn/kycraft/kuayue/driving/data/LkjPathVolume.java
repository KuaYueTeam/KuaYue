package cn.kycraft.kuayue.driving.data;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class LkjPathVolume implements LkjVolume {
    private final UUID id;
    private final Path root;

    public LkjPathVolume(UUID id, Path root) {
        this.id = id;
        this.root = root.toAbsolutePath().normalize();
    }

    public UUID id() {
        return id;
    }

    private Path resolve(String relative) throws IOException {
        if (relative == null || relative.isBlank() || Path.of(relative).isAbsolute())
            throw new IOException("请选择盘内相对路径");
        var path = root.resolve(relative).normalize();
        if (!path.startsWith(root) || path.equals(root)) throw new IOException("路径超出工作盘");
        for (Path p = path; p != null && p.startsWith(root); p = p.getParent())
            if (Files.isSymbolicLink(p)) throw new IOException("工作盘不支持符号链接");
        return path;
    }

    public byte[] read(String path) throws IOException {
        return Files.readAllBytes(resolve(path));
    }

    public void write(String path, byte[] bytes) throws IOException {
        atomicWrite(resolve(path), bytes);
    }

    public void delete(String path) throws IOException {
        Files.deleteIfExists(resolve(path));
    }

    public List<LkjFileArea.Entry> list(String directory) throws IOException {
        Path dir = resolve(directory);
        if (!Files.exists(dir)) return List.of();
        try (var stream = Files.list(dir)) {
            var result = new ArrayList<LkjFileArea.Entry>();
            for (var p : stream.sorted().toList())
                if (Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    result.add(
                            new LkjFileArea.Entry(
                                    p.getFileName().toString(),
                                    read(directory + "/" + p.getFileName()),
                                    Files.getLastModifiedTime(p).toMillis()));
            return List.copyOf(result);
        }
    }

    public void publish(String directory, LkjFileArea files) throws IOException {
        Path target = resolve(directory);
        Files.createDirectories(target.getParent());
        Path stage = Files.createTempDirectory(target.getParent(), ".lkj-output-"),
                backup = target.resolveSibling(".lkj-backup-" + UUID.randomUUID());
        boolean moved = false;
        try {
            if (Files.exists(target)) {
                try (var existing = Files.walk(target)) {
                    for (var old : existing.toList()) {
                        if (Files.isSymbolicLink(old)) throw new IOException("输出目录不支持符号链接");
                        var copied = stage.resolve(target.relativize(old));
                        if (Files.isDirectory(old)) Files.createDirectories(copied);
                        else Files.copy(old, copied);
                    }
                }
            }
            for (var entry : files.list()) Files.write(stage.resolve(entry.name()), entry.bytes());
            if (Files.exists(target)) {
                Files.move(target, backup, StandardCopyOption.ATOMIC_MOVE);
                moved = true;
            }
            try {
                Files.move(stage, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException failure) {
                if (moved) Files.move(backup, target, StandardCopyOption.ATOMIC_MOVE);
                throw failure;
            }
        } finally {
            removeTree(stage);
        }
        if (moved) {
            try {
                removeTree(backup);
            } catch (IOException cleanup) {
                java.util.logging.Logger.getLogger(LkjPathVolume.class.getName())
                        .warning("编译已发布，旧备份清理失败: " + cleanup.getMessage());
            }
        }
    }

    private static void removeTree(Path path) throws IOException {
        if (!Files.exists(path)) return;
        try (var stream = Files.walk(path)) {
            for (var p : stream.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }

    public static void atomicWrite(Path target, byte[] bytes) throws IOException {
        Files.createDirectories(target.getParent());
        Path tmp = Files.createTempFile(target.getParent(), ".lkj-", ".tmp");
        try {
            Files.write(tmp, bytes);
            Files.move(
                    tmp,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
