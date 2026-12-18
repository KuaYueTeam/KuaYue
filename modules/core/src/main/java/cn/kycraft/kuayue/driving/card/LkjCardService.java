package cn.kycraft.kuayue.driving.card;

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

    public static LkjFileArea open(MinecraftServer server, BoundItemSlot slot) throws IOException {
        var p = path(server, slot);
        return Files.exists(p)
                ? LkjDataCodec.readFileArea(LkjDataCodec.decompress(Files.readAllBytes(p)))
                : new LkjFileArea();
    }

    private static void save(MinecraftServer server, BoundItemSlot slot, LkjFileArea area)
            throws IOException {
        var bytes = LkjDataCodec.compress(LkjDataCodec.writeFileArea(area));
        LkjPathVolume.atomicWrite(path(server, slot), bytes);
    }

    public static void writeFile(
            MinecraftServer server, BoundItemSlot slot, LkjFileArea.Entry entry)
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
        save(server, slot, new LkjFileArea());
    }

    public static long containerSize(MinecraftServer server, BoundItemSlot slot)
            throws IOException {
        var p = path(server, slot);
        return Files.exists(p) ? Files.size(p) : 0;
    }

    public static LkjVolume playerVolume(MinecraftServer server, UUID player) {
        //@TODO: Replacing with computer block
        return new LkjPathVolume(
                player,
                server.getWorldPath(LevelResource.ROOT).resolve("kuayue_fs/player/" + player));
    }
}
