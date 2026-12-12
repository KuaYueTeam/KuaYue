package cn.kycraft.kuayue.update;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Triggers KuaYue 1.0 -> 2.0 data model upgrades on server, reload, tick, and player lifecycle hooks.
 */
public final class UpdateServerEvents {

    @SubscribeEvent
    public void onAddReloadListeners(AddReloadListenerEvent event) {
        event.addListener(UpdateManager.getInstance().bogeyReloadListener());
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        UpdateManager.getInstance().runServerUpgrades(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopped(ServerStoppedEvent event) {
        UpdateManager.getInstance().onServerStopped();
    }

    @SubscribeEvent
    public void onServerTickPost(ServerTickEvent.Post event) {
        UpdateManager.getInstance().onServerTick(event.getServer());
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            UpdateManager.getInstance().migratePlayerTechTreeOnLogin(serverPlayer);
        }
    }
}
