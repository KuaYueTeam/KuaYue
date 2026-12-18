package cn.kycraft.kuayue.interlocking.design;
import cn.kycraft.kuayue.interlocking.survey.*;
import cn.kycraft.kuayue.storage.*;
import cn.kycraft.lattice.core.vfs.*;
import cn.kycraft.lattice.core.vfs.backend.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import java.util.*;
class DesignVfsFilesTest {
    @TempDir Path root;
    @Test void designDocumentServiceWorksOnBothMemoryAndDirectoryMounts() throws Exception {
        try (var memory = new InMemoryVfs("test:memory"); var directory = new DirectoryVfs("test:directory", root)) {
            for (var files : List.<VirtualFileSystem>of(memory, directory)) {
                UUID id = UUID.randomUUID(); var volume = new VfsWorkVolume(id, files);
                var project = new InterlockingProject(List.of(SurveyFixtures.station()), new InterlockingProject.Edits());
                var service = new DesignFiles(volume); service.save("Test", project);
                assertEquals(List.of("Test"), service.list());
                var reopened = new DesignFiles(new VfsWorkVolume(id, files)).open("Test");
                assertEquals(DesignFiles.encode(project), DesignFiles.encode(reopened));
                assertTrue(files.isRegularFile(VfsPath.of(DesignFiles.path("Test"))));
            }
        }
    }
}
