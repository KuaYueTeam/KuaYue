package cn.kycraft.kuayue.storage;

import com.mojang.logging.LogUtils;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = "kuayue")
public final class PlayerWorkVolumes {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<Object, ConcurrentHashMap<UUID, PathWorkVolume>> CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private PlayerWorkVolumes() {}

    public static WorkVolume open(MinecraftServer server, UUID player) {
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(player, "player");
        Path root = server.getWorldPath(LevelResource.ROOT).resolve("kuayue_fs/player/" + player);
        return openCached(server, player, root);
    }

    static PathWorkVolume openCached(Object ownerKey, UUID player, Path root) {
        Objects.requireNonNull(ownerKey, "ownerKey");
        Objects.requireNonNull(player, "player");
        ConcurrentHashMap<UUID, PathWorkVolume> byPlayer;
        synchronized (CACHE) {
            byPlayer = CACHE.computeIfAbsent(ownerKey, ignored -> new ConcurrentHashMap<>());
        }
        return byPlayer.computeIfAbsent(player, id -> new PathWorkVolume(id, root));
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        closeAll(event.getServer());
    }

    public static void closeAll(Object server) {
        if (server == null) return;
        ConcurrentHashMap<UUID, PathWorkVolume> byPlayer;
        synchronized (CACHE) {
            byPlayer = CACHE.remove(server);
        }
        if (byPlayer == null) return;
        for (var volume : byPlayer.values()) {
            try {
                volume.close();
            } catch (Exception e) {
                LOGGER.warn("Failed to close player work volume {}", volume.id(), e);
            }
        }
    }
}
