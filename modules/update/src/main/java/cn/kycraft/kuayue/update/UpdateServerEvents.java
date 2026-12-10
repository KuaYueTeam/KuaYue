package cn.kycraft.kuayue.update;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Triggers KuaYue 1.0 -> 2.0 data model upgrades on server lifecycle hooks.
 */
public final class UpdateServerEvents {

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        UpdateManager.getInstance().runServerUpgrades(event.getServer());
    }
}
