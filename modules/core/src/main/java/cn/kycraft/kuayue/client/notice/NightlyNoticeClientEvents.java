package cn.kycraft.kuayue.client.notice;

import cn.kycraft.kuayue.notice.NightlyNotice;
import cn.kycraft.kuayue.notice.NightlyNoticeNetwork;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Shows the client nightly warning unless a dedicated server already handles it. */
public final class NightlyNoticeClientEvents {
    static final int SERVER_STATUS_TIMEOUT_TICKS = 40;
    private static boolean installed;
    private static boolean pendingServerStatus;
    private static int ticksWaiting;

    private NightlyNoticeClientEvents() {
    }

    public static synchronized void install() {
        if (installed) return;
        installed = true;
        NightlyNoticeNetwork.setClientStatusHandler(NightlyNoticeClientEvents::onServerStatus);
        NeoForge.EVENT_BUS.addListener(NightlyNoticeClientEvents::onLoggingIn);
        NeoForge.EVENT_BUS.addListener(NightlyNoticeClientEvents::onLoggingOut);
        NeoForge.EVENT_BUS.addListener(NightlyNoticeClientEvents::onClientTick);
    }

    private static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        reset();
        if (!NightlyNotice.isNightlyBuild()) return;
        if (Minecraft.getInstance().hasSingleplayerServer()) {
            showClientWarning(event.getPlayer());
            return;
        }
        pendingServerStatus = true;
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        reset();
    }

    private static void onServerStatus(boolean serverIsNightly) {
        if (!pendingServerStatus) return;
        pendingServerStatus = false;
        if (serverIsNightly) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) showClientWarning(player);
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        if (!pendingServerStatus) return;
        ticksWaiting++;
        if (ticksWaiting < SERVER_STATUS_TIMEOUT_TICKS) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        pendingServerStatus = false;
        showClientWarning(player);
    }

    private static void showClientWarning(LocalPlayer player) {
        player.displayClientMessage(NightlyNotice.clientWarning(), false);
    }

    private static void reset() {
        pendingServerStatus = false;
        ticksWaiting = 0;
    }
}
