package cn.kycraft.kuayue.notice;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Dedicated-server login hook that announces nightly servers to each joining player. */
public final class NightlyNoticeServerEvents {
    private NightlyNoticeServerEvents() {
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        MinecraftServer server = player.getServer();
        if (server == null || !server.isDedicatedServer()) return;
        boolean nightly = NightlyNotice.isNightlyBuild();
        NightlyNoticeNetwork.sendStatus(player, nightly);
        if (nightly) {
            player.sendSystemMessage(NightlyNotice.serverWarning());
        }
    }
}
