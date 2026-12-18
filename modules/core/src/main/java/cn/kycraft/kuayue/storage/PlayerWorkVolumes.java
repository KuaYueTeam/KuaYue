package cn.kycraft.kuayue.storage;

import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import java.util.UUID;

public final class PlayerWorkVolumes {
    private PlayerWorkVolumes() {}

    public static WorkVolume open(MinecraftServer server, UUID player) {
        return new PathWorkVolume(player,
                server.getWorldPath(LevelResource.ROOT).resolve("kuayue_fs/player/" + player));
    }
}
