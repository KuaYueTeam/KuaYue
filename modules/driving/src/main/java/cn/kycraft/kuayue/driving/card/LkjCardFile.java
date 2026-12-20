package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.kuayue.storage.WorkFiles;

import java.io.IOException;
import java.nio.file.*;

/** A card is one independent compressed file containing its own file area. */
public final class LkjCardFile {
    public static final long MAX_CARD_BYTES = 8L * 1024 * 1024;

    private LkjCardFile() {}

    public static WorkFiles read(Path path) throws IOException {
        if (!Files.exists(path)) return new WorkFiles();
        long size = Files.size(path);
        if (size > MAX_CARD_BYTES)
            throw new IOException("Card container exceeds limit: " + size + " > " + MAX_CARD_BYTES);
        return LkjDataCodec.readFileArea(LkjDataCodec.decompress(Files.readAllBytes(path)));
    }

    public static void write(Path path, WorkFiles files) throws IOException {
        long rawBytes = files.size();
        if (rawBytes > MAX_CARD_BYTES)
            throw new IOException("Card data exceeds limit: " + rawBytes + " > " + MAX_CARD_BYTES);
        byte[] bytes = LkjDataCodec.compress(LkjDataCodec.writeFileArea(files));
        if (bytes.length > MAX_CARD_BYTES)
            throw new IOException(
                    "Compressed card container exceeds limit: "
                            + bytes.length
                            + " > "
                            + MAX_CARD_BYTES);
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
