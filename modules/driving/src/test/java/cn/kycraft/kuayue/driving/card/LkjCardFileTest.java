package cn.kycraft.kuayue.driving.card;
import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.kuayue.storage.WorkFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.file.*;
class LkjCardFileTest {
    @TempDir Path root;
    @Test void cardRemainsOneIndependentFileWithTheExistingCompressedFormat() throws Exception {
        var path = root.resolve("cards/one.nbt"); assertTrue(LkjCardFile.read(path).list().isEmpty());
        var files = new WorkFiles(); files.put("a.dat", new byte[]{1, 2}); files.put("b.dat", new byte[]{3});
        LkjCardFile.write(path, files);
        assertArrayEquals(new byte[]{1, 2}, LkjDataCodec.readFileArea(LkjDataCodec.decompress(Files.readAllBytes(path))).read("a.dat").orElseThrow().bytes());
        var second = root.resolve("elsewhere/two.nbt"); Files.createDirectories(second.getParent()); Files.copy(path, second);
        assertArrayEquals(new byte[]{3}, LkjCardFile.read(second).read("b.dat").orElseThrow().bytes());
        files.delete("a.dat"); LkjCardFile.write(path, files);
        assertTrue(LkjCardFile.read(path).read("a.dat").isEmpty()); assertTrue(LkjCardFile.read(second).read("a.dat").isPresent());
        try (var children = Files.list(path.getParent())) { assertEquals(1, children.count()); }
    }
    @Test void failedReplacementLeavesTheExistingCardEntryAndNoTemporaryFiles() throws Exception {
        var path = Files.createDirectory(root.resolve("card.nbt")); Files.write(path.resolve("keep"), new byte[]{9});
        assertThrows(IOException.class, () -> LkjCardFile.write(path, new WorkFiles()));
        assertArrayEquals(new byte[]{9}, Files.readAllBytes(path.resolve("keep")));
        try (var children = Files.list(root)) { assertEquals(1, children.count()); }
    }
}
