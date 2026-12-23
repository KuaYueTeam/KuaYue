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
        return LkjDataCodec.readFileArea(container(path));
    }

    private static net.minecraft.nbt.CompoundTag container(Path path) throws IOException {
        if (!Files.exists(path)) return new net.minecraft.nbt.CompoundTag();
        long size = Files.size(path);
        if (size > MAX_CARD_BYTES)
            throw new IOException("Card container exceeds limit: " + size + " > " + MAX_CARD_BYTES);
        return LkjDataCodec.decompress(Files.readAllBytes(path));
    }

    public static DutyCard readDuty(Path path) throws IOException {
        var tag = container(path);
        return tag.contains("Duty") ? DutyCard.read(tag.getCompound("Duty")) : null;
    }

    public static void writeDuty(Path path, DutyCard duty) throws IOException {
        var tag = container(path);
        tag.put("Duty", duty.save());
        commit(path, tag);
    }

    public static void erase(Path path) throws IOException {
        commit(path, LkjDataCodec.writeFileArea(new WorkFiles()));
    }

    public static void write(Path path, WorkFiles files) throws IOException {
        long rawBytes = files.size();
        if (rawBytes > MAX_CARD_BYTES)
            throw new IOException("Card data exceeds limit: " + rawBytes + " > " + MAX_CARD_BYTES);
        var tag = container(path);
        tag.put(
                "files",
                LkjDataCodec.writeFileArea(files)
                        .getList("files", net.minecraft.nbt.Tag.TAG_COMPOUND));
        commit(path, tag);
    }

    private static void commit(Path path, net.minecraft.nbt.CompoundTag tag) throws IOException {
        byte[] bytes = LkjDataCodec.compress(tag);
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
