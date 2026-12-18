package cn.kycraft.kuayue.storage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.lattice.core.vfs.*;
import cn.kycraft.lattice.core.vfs.backend.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
class VfsWorkVolumeTest {
    @TempDir Path root;
    @Test void memoryAndDirectoryMountsExposeTheSameWorkDiskContract() throws Exception {
        try (var memory = new InMemoryVfs("test:memory"); var directory = new DirectoryVfs("test:directory", root)) {
            for (var files : List.<VirtualFileSystem>of(memory, directory)) {
                UUID id = UUID.randomUUID(); var volume = new VfsWorkVolume(id, files);
                assertEquals(id, volume.id()); assertTrue(volume.list("missing").isEmpty());
                volume.write("out/keep.txt", new byte[]{9}); volume.write("out/nested/keep.txt", new byte[]{8});
                var generated = new WorkFiles(); generated.put("a.dat", new byte[]{1}); generated.put("b.dat", new byte[]{2});
                volume.publish("out", generated);
                assertEquals(List.of("a.dat", "b.dat", "keep.txt"), volume.list("out").stream().map(WorkFiles.Entry::name).toList());
                assertArrayEquals(new byte[]{8}, volume.read("out/nested/keep.txt"));
                assertArrayEquals(new byte[]{1}, files.readBytes(VfsPath.of("out/a.dat")));
                files.writeBytes(VfsPath.of("out/direct.dat"), new byte[]{3});
                assertArrayEquals(new byte[]{3}, volume.read("out/direct.dat"));
                volume.delete("out/direct.dat"); volume.delete("out/absent.dat");
                assertFalse(files.exists(VfsPath.of("out/direct.dat")));
                files.writeBytes(VfsPath.of("still-open"), new byte[]{4});
            }
        }
    }
    @Test void transactionFailurePreservesOldOutputAndUnrelatedEntries() throws Exception {
        try (var memory = new InMemoryVfs("test:memory"); var directory = new DirectoryVfs("test:directory", root)) {
            for (var files : List.<VirtualFileSystem>of(memory, directory)) {
                var volume = new VfsWorkVolume(UUID.randomUUID(), files);
                volume.write("out/a.dat", new byte[]{7}); files.mkdirs(VfsPath.of("out/b.dat"));
                var generated = new WorkFiles(); generated.put("a.dat", new byte[]{1}); generated.put("b.dat", new byte[]{2});
                assertThrows(IOException.class, () -> volume.publish("out", generated));
                assertArrayEquals(new byte[]{7}, volume.read("out/a.dat"));
                assertTrue(files.isDirectory(VfsPath.of("out/b.dat")));
            }
        }
    }
    @Test void invalidPathsAreRejectedBeforeEitherBackendCanNormalizeThem() throws Exception {
        try (var memory = new InMemoryVfs("test:memory"); var directory = new DirectoryVfs("test:directory", root)) {
            for (var files : List.<VirtualFileSystem>of(memory, directory)) {
                var volume = new VfsWorkVolume(UUID.randomUUID(), files);
                for (String path : List.of("/escape", "../escape", "dir/../escape", "C:/escape", "a\\b", "", ".", "CON")) {
                    assertThrows(IOException.class, () -> volume.write(path, new byte[]{1}), path);
                    assertThrows(IOException.class, () -> volume.read(path), path);
                    assertThrows(IOException.class, () -> volume.list(path), path);
                    assertThrows(IOException.class, () -> volume.delete(path), path);
                    assertThrows(IOException.class, () -> volume.publish(path, new WorkFiles()), path);
                }
            }
        }
    }
    @Test void directoryMountRejectsLinksOutsideItsRoot() throws Exception {
        var outside = Files.createDirectory(root.resolve("outside"));
        Files.write(outside.resolve("secret"), new byte[]{5});
        var mount = Files.createDirectory(root.resolve("disk"));
        try (var files = new DirectoryVfs("test:directory", mount)) {
            Files.createSymbolicLink(mount.resolve("link"), outside);
            var volume = new VfsWorkVolume(UUID.randomUUID(), files);
            assertThrows(IOException.class, () -> volume.read("link/secret"));
            assertThrows(IOException.class, () -> volume.write("link/secret", new byte[]{1}));
            assertArrayEquals(new byte[]{5}, Files.readAllBytes(outside.resolve("secret")));
        }
    }
}
