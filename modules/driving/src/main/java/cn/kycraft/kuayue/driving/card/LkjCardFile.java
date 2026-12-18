package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.kuayue.storage.WorkFiles;

import java.io.IOException;
import java.nio.file.*;

/** A card is one independent compressed file containing its own file area. */
public final class LkjCardFile {
    private LkjCardFile() {}

    public static WorkFiles read(Path path) throws IOException {
        return Files.exists(path)
                ? LkjDataCodec.readFileArea(LkjDataCodec.decompress(Files.readAllBytes(path)))
                : new WorkFiles();
    }

    public static void write(Path path, WorkFiles files) throws IOException {
        byte[] bytes = LkjDataCodec.compress(LkjDataCodec.writeFileArea(files));
        Files.createDirectories(path.getParent());
        Path temporary = Files.createTempFile(path.getParent(), ".lkj-", ".tmp");
        try {
            Files.write(temporary, bytes);
            Files.move(
                    temporary,
                    path,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
