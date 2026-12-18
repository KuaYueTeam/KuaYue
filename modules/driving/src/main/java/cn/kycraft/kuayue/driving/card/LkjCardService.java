package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.storage.WorkFiles;

import cn.kycraft.kuayue.storage.PathWorkVolume;

import cn.kycraft.kuayue.storage.WorkVolume;

import cn.kycraft.kuayue.driving.data.*;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Server-side card storage. Every completed file is committed independently. */
public final class LkjCardService {
    private LkjCardService() {}

    private static Path path(MinecraftServer server, BoundItemSlot slot) {
        slot.validate(server);
        return server.getWorldPath(LevelResource.ROOT)
                .resolve("kuayue_fs/lkj_card/" + slot.cardId() + ".nbt");
    }

    public static WorkFiles open(MinecraftServer server, BoundItemSlot slot) throws IOException {
        var p = path(server, slot);
        return Files.exists(p)
                ? LkjDataCodec.readFileArea(LkjDataCodec.decompress(Files.readAllBytes(p)))
                : new WorkFiles();
    }

    private static void save(MinecraftServer server, BoundItemSlot slot, WorkFiles area)
            throws IOException {
        var bytes = LkjDataCodec.compress(LkjDataCodec.writeFileArea(area));
        PathWorkVolume.atomicWrite(path(server, slot), bytes);
    }

    public static void writeFile(
            MinecraftServer server, BoundItemSlot slot, WorkFiles.Entry entry)
            throws IOException {
        var area = open(server, slot);
        area.put(entry);
        save(server, slot, area);
    }

    public static void deleteFile(MinecraftServer server, BoundItemSlot slot, String name)
            throws IOException {
        var area = open(server, slot);
        area.delete(name);
        save(server, slot, area);
    }

    public static void erase(MinecraftServer server, BoundItemSlot slot) throws IOException {
        save(server, slot, new WorkFiles());
    }

    public static long containerSize(MinecraftServer server, BoundItemSlot slot)
            throws IOException {
        var p = path(server, slot);
        return Files.exists(p) ? Files.size(p) : 0;
    }

    public static WorkVolume playerVolume(MinecraftServer server, UUID player) {
        return cn.kycraft.kuayue.storage.PlayerWorkVolumes.open(server, player);
    }
}
