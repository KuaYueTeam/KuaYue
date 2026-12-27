package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.storage.RailwayNbt;
import cn.kycraft.kuayue.driving.data.LkjDataCodec;
import cn.kycraft.kuayue.storage.WorkFiles;

import java.io.IOException;
import java.nio.file.*;

/** A card is one independent compressed file containing its own file area. */
public final class LkjCardFile {
    public static final long MAX_CARD_BYTES = 8L * 1024 * 1024;

    private static final int VERSION = 1;

    private LkjCardFile() {}

    public static WorkFiles read(Path path) throws IOException {
        var tag = container(path);
        if (!tag.contains("files") && tag.contains("Duty")) return new WorkFiles();
        return LkjDataCodec.readFileArea(tag);
    }

    private static net.minecraft.nbt.CompoundTag container(Path path) throws IOException {
        if (!Files.exists(path)) return new net.minecraft.nbt.CompoundTag();
        long size = Files.size(path);
        if (size > MAX_CARD_BYTES)
            throw new IOException("Card container exceeds limit: " + size + " > " + MAX_CARD_BYTES);
        var tag = LkjDataCodec.decompress(Files.readAllBytes(path));
        if (!RailwayNbt.isVersion(tag, VERSION)) throw new IOException("IC 卡格式版本不支持");
        if (!tag.contains("files") && !tag.contains("Duty")) throw new IOException("IC 卡缺少文件区");
        return tag;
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

    /** Remove one selection with one atomic replacement, preserving duty data. */
    static void delete(Path path, java.util.Set<String> selection) throws IOException {
        var tag = container(path);
        var files = LkjDataCodec.readFileArea(tag);
        for (String name : selection)
            if (!files.delete(name)) throw new IOException("所选文件已改变：" + name);
        replace(path, tag, files);
    }

    public static void write(Path path, WorkFiles files) throws IOException {
        replace(path, container(path), files);
    }

    private static void replace(Path path, net.minecraft.nbt.CompoundTag tag, WorkFiles files) throws IOException {
        long rawBytes = files.size();
        if (rawBytes > MAX_CARD_BYTES)
            throw new IOException("Card data exceeds limit: " + rawBytes + " > " + MAX_CARD_BYTES);
        tag.put(
                "files",
                LkjDataCodec.writeFileArea(files)
                        .getList("files", net.minecraft.nbt.Tag.TAG_COMPOUND));
        commit(path, tag);
    }

    private static void commit(Path path, net.minecraft.nbt.CompoundTag tag) throws IOException {
        RailwayNbt.stamp(tag, VERSION);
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
