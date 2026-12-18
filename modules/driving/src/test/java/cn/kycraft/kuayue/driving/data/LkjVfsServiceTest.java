package cn.kycraft.kuayue.driving.data;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import cn.kycraft.kuayue.storage.*;
import cn.kycraft.lattice.core.vfs.*;
import cn.kycraft.lattice.core.vfs.backend.*;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
class LkjVfsServiceTest {
    @TempDir Path root;
    @Test void sameDocumentServiceSavesCompilesAndReopensBothMounts() throws Exception {
        try (var memory = new InMemoryVfs("test:memory"); var directory = new DirectoryVfs("test:directory", root)) {
            for (var files : List.<VirtualFileSystem>of(memory, directory)) {
                UUID id = UUID.randomUUID(); var volume = new VfsWorkVolume(id, files); var service = new LkjProjectService(volume);
                var p = LkjFilePipelineTest.project(); service.save("project.nbt", p);
                assertEquals(p, service.open("project.nbt")); assertTrue(service.compile("project.nbt", p).published());
                var outputs = new WorkFiles(); for (var entry : volume.list(p.outputDirectory())) outputs.put(entry);
                assertTrue(LkjDataCodec.load(outputs).valid());
                assertEquals(p, new LkjProjectService(new VfsWorkVolume(id, files)).open("project.nbt"));
                var broken = LkjProjectEdits.delete(p, p.routes().getFirst().id(), LkjProjectEdits.Kind.LIMIT, 1);
                var previous = volume.read(p.outputDirectory() + "/2KDATA.DAT");
                assertFalse(service.compile("project.nbt", broken).published()); assertEquals(broken, service.open("project.nbt"));
                assertArrayEquals(previous, volume.read(p.outputDirectory() + "/2KDATA.DAT"));
            }
        }
    }
    @Test void publicationFailureRetainsPreviousBytesAndTheNewSavedProject() throws Exception {
        try (var memory = new InMemoryVfs("test:memory"); var directory = new DirectoryVfs("test:directory", root)) {
            for (var files : List.<VirtualFileSystem>of(memory, directory)) {
                var volume = new VfsWorkVolume(UUID.randomUUID(), files); var service = new LkjProjectService(volume);
                var p = LkjFilePipelineTest.project(); volume.write(p.outputDirectory() + "/2KDATA.ZMB", new byte[]{7});
                files.mkdirs(VfsPath.of(p.outputDirectory() + "/2KDATA.DAT"));
                assertThrows(IOException.class, () -> service.compile("project.nbt", p)); assertEquals(p, service.open("project.nbt"));
                assertArrayEquals(new byte[]{7}, volume.read(p.outputDirectory() + "/2KDATA.ZMB"));
            }
        }
    }
}
