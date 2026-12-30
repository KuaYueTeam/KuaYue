package cn.kycraft.kuayue.driving.card;

import cn.kycraft.kuayue.storage.WorkFiles;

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
        return LkjCardFile.read(path(server, slot));
    }

    private static void save(MinecraftServer server, BoundItemSlot slot, WorkFiles area)
            throws IOException {
        LkjCardFile.write(path(server, slot), area);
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
        deleteFiles(server, slot, Set.of(name));
    }

    /** Validate the bound slot once and commit the complete selection together on the server thread. */
    public static void deleteFiles(MinecraftServer server, BoundItemSlot slot, Set<String> names)
            throws IOException {
        LkjCardFile.delete(path(server, slot), names);
    }

    public static void erase(MinecraftServer server, BoundItemSlot slot) throws IOException {
        LkjCardFile.erase(path(server, slot));
    }

    public static void writeDuty(MinecraftServer server, BoundItemSlot slot, DutyCard duty)
            throws IOException {
        LkjCardFile.writeDuty(path(server, slot), duty);
    }

    public static DutyCard readDuty(MinecraftServer server, BoundItemSlot slot) throws IOException {
        return LkjCardFile.readDuty(path(server, slot));
    }

    public static long containerSize(MinecraftServer server, BoundItemSlot slot)
            throws IOException {
        var p = path(server, slot);
        return Files.exists(p) ? Files.size(p) : 0;
    }
}
