package cn.kycraft.kuayue.storage;
import org.junit.jupiter.api.Assumptions;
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
        var link = mount.resolve("link");
        try (var files = new DirectoryVfs("test:directory", mount)) {
            createDirectoryLinkOrSkip(link, outside);
            var volume = new VfsWorkVolume(UUID.randomUUID(), files);
            assertThrows(IOException.class, () -> volume.read("link/secret"));
            assertThrows(IOException.class, () -> volume.write("link/secret", new byte[]{1}));
            assertArrayEquals(new byte[]{5}, Files.readAllBytes(outside.resolve("secret")));
        } finally {
            Files.deleteIfExists(link);
        }
    }

    private static void createDirectoryLinkOrSkip(Path link, Path target) throws InterruptedException {
        try {
            Files.createSymbolicLink(link, target);
            return;
        } catch (UnsupportedOperationException | IOException symlinkFailure) {
            if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
                Assumptions.assumeTrue(false, "Symbolic links are unavailable: " + symlinkFailure);
                return;
            }
            // Standard Windows users cannot create symlinks without Developer Mode / SeCreateSymbolicLinkPrivilege,
            // but NTFS directory junctions require no elevation and still exercise DirectoryVfs's real-path escape check.
            try {
                Process process = new ProcessBuilder(
                        "cmd.exe", "/c", "mklink", "/J",
                        link.toAbsolutePath().toString(),
                        target.toAbsolutePath().toString()
                ).redirectErrorStream(true).start();
                String output = new String(process.getInputStream().readAllBytes());
                int exit = process.waitFor();
                if (exit != 0 || !Files.exists(link, LinkOption.NOFOLLOW_LINKS)) {
                    Assumptions.assumeTrue(false, "Neither symlinks nor NTFS junctions are available: " + symlinkFailure
                            + " / mklink exit=" + exit + " (" + output.trim() + ")");
                }
            } catch (IOException junctionFailure) {
                Assumptions.assumeTrue(false, "Neither symlinks nor NTFS junctions are available: " + junctionFailure);
            }
        }
    }

    @Test void listMetaDoesNotReadFileBytesAndPlayerCacheReusesAndClosesVolumes() throws Exception {
        try (var memory = new InMemoryVfs("test:meta")) {
            var readCount = new int[1];
            VirtualFileSystem spy =
                    (VirtualFileSystem)
                            java.lang.reflect.Proxy.newProxyInstance(
                                    VirtualFileSystem.class.getClassLoader(),
                                    new Class<?>[] {VirtualFileSystem.class},
                                    (proxy, method, args) -> {
                                        if (method.getName().equals("readBytes")) readCount[0]++;
                                        return method.invoke(memory, args);
                                    });
            var volume = new VfsWorkVolume(UUID.randomUUID(), spy);
            volume.write("out/first.nbt", new byte[] {1, 2, 3});
            volume.write("out/second.nbt", new byte[] {4, 5});

            var meta = volume.listMeta("out");
            assertEquals(List.of("first.nbt", "second.nbt"), meta.stream().map(WorkFiles.Meta::name).toList());
            assertEquals(List.of(3L, 2L), meta.stream().map(WorkFiles.Meta::size).toList());
            assertEquals(0, readCount[0], "listMeta must not read file contents");
        }

        Object serverA = new Object();
        Object serverB = new Object();
        UUID player = UUID.randomUUID();
        var dirA = Files.createDirectory(root.resolve("serverA"));
        var dirB = Files.createDirectory(root.resolve("serverB"));
        var first = PlayerWorkVolumes.openCached(serverA, player, dirA);
        var second = PlayerWorkVolumes.openCached(serverA, player, dirA);
        var otherServer = PlayerWorkVolumes.openCached(serverB, player, dirB);
        assertSame(first, second);
        assertNotSame(first, otherServer);

        first.write("a.txt", new byte[] {7});
        PlayerWorkVolumes.closeAll(serverA);
        assertThrows(IOException.class, () -> first.read("a.txt"), "closed volume must close DirectoryVfs");
        var reopened = PlayerWorkVolumes.openCached(serverA, player, dirA);
        assertNotSame(first, reopened);
        assertArrayEquals(new byte[] {7}, reopened.read("a.txt"));
        PlayerWorkVolumes.closeAll(serverA);
        PlayerWorkVolumes.closeAll(serverB);
    }
}
