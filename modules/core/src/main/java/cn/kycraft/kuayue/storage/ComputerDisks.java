package cn.kycraft.kuayue.storage;

import com.mojang.logging.LogUtils;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = "kuayue")
public final class ComputerDisks {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<Object, ConcurrentHashMap<UUID, PathWorkVolume>> CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private static final ModConfigSpec.IntValue CAPACITY_MIB;
    /** World configuration for server-owned disks, synchronized to connected clients. */
    public static final ModConfigSpec CONFIG;

    static {
        var builder = new ModConfigSpec.Builder();
        CAPACITY_MIB = builder.comment("Capacity per computer disk or USB drive in MiB. Zero disables the limit.")
                .defineInRange("diskCapacityMiB", 50 * 1024, 0, Integer.MAX_VALUE);
        CONFIG = builder.build();
    }

    /** Configured size per hard disk or USB drive, or zero for unlimited storage. */
    public static long capacityBytes() {
        return (long) (CONFIG.isLoaded() ? CAPACITY_MIB.getAsInt() : CAPACITY_MIB.getDefault()) << 20;
    }

    private ComputerDisks() {}

    public static PathWorkVolume open(MinecraftServer server, UUID disk) {
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(disk, "disk");
        Path root = server.getWorldPath(LevelResource.ROOT).resolve("kuayue_fs/disk/" + disk);
        return openCached(server, disk, root);
    }

    static PathWorkVolume openCached(Object ownerKey, UUID disk, Path root) {
        Objects.requireNonNull(ownerKey, "ownerKey");
        Objects.requireNonNull(disk, "disk");
        ConcurrentHashMap<UUID, PathWorkVolume> byDisk;
        synchronized (CACHE) {
            byDisk = CACHE.computeIfAbsent(ownerKey, ignored -> new ConcurrentHashMap<>());
        }
        return byDisk.computeIfAbsent(disk, id -> new PathWorkVolume(id, root, ComputerDisks::capacityBytes));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        closeAll(event.getServer());
    }

    public static void closeAll(Object server) {
        if (server == null) return;
        ConcurrentHashMap<UUID, PathWorkVolume> byDisk;
        synchronized (CACHE) {
            byDisk = CACHE.remove(server);
        }
        if (byDisk == null) return;
        for (var volume : byDisk.values()) {
            try {
                volume.close();
            } catch (Exception e) {
                LOGGER.warn("Failed to close disk work volume {}", volume.id(), e);
            }
        }
    }
}
