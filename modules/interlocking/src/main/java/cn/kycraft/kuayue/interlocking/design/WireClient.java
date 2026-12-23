package cn.kycraft.kuayue.interlocking.design;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

/** Client aim, scroll selection and tracking. A pinned view never switches to a passing device. */
@EventBusSubscriber(modid = "kuayue", value = Dist.CLIENT)
public final class WireClient {
    private static ClientLevel level;
    private static BlockPos hit;
    private static int refresh;
    private static boolean used;
    private static UUID chosen = WirePackets.NONE;
    static WirePackets.View view;
    static boolean pinned;

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        WirePackets.display = WireClient::receive;
        WirePackets.lock = WireClient::toggle;
    }

    static WirePoint selected() {
        if (view != null) for (var peer : view.peers()) if (peer.id().equals(chosen)) return peer;
        return null;
    }

    static boolean activeLoaded(WirePoint active) {
        if (active == null) return false;
        if (active.loaded()) return true;
        var mc = Minecraft.getInstance();
        return pinned && mc.level != null && mc.level.hasChunkAt(active.pos());
    }

    static boolean visible() {
        var mc = Minecraft.getInstance();
        return view != null
                && mc.player != null
                && mc.screen == null
                && !mc.options.hideGui
                && SignalTool.holding(mc.player)
                && !mc.player.isSpectator();
    }

    static boolean pliers() {
        var player = Minecraft.getInstance().player;
        if (player.getMainHandItem().getItem() instanceof SignalTool tool) return tool.pliers;
        return player.getOffhandItem().is(RelayEquipment.pliers);
    }

    private static void clear() {
        clear(false);
    }

    private static void clear(boolean notifyServer) {
        boolean wasPinned = pinned;
        hit = null;
        view = null;
        chosen = WirePackets.NONE;
        pinned = false;
        refresh = 0;
        if (notifyServer && wasPinned && Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(
                    new WirePackets.Inspect(
                            BlockPos.ZERO, WirePackets.UNLOCK, WirePackets.UNLOCK, false));
        }
    }

    private static void poll() {
        if (hit == null) return;
        PacketDistributor.sendToServer(
                new WirePackets.Inspect(
                        hit, view == null ? WirePackets.NONE : view.source().id(), chosen, pinned));
        refresh = 10;
    }

    private static void receive(WirePackets.View next) {
        if (!next.hit().equals(hit)) return;
        var old = selected();
        view = next;
        if (selected() == null) {
            if (pinned) {
                // Preserve a lock through a chunk transition, never a list reordering.
                if (old != null)
                    for (var peer : next.peers()) {
                        if (old.pos().equals(peer.pos()) && old.loaded() != peer.loaded()) {
                            chosen = peer.id();
                            return;
                        }
                    }
                clear(true);
                return;
            }
            if (next.peers().isEmpty()) {
                chosen = WirePackets.NONE;
                return;
            }
            // When a chunk loads, follow its device at the same coordinate.
            var first = next.peers().getFirst();
            if (old != null)
                for (var peer : next.peers()) {
                    if (old.pos().equals(peer.pos()) && (!old.loaded() || !peer.loaded()))
                        first = peer;
                }
            chosen = first.id();
            poll();
        }
    }

    private static boolean toggle() {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        if (pinned) {
            clear(true);
            mc.player.displayClientMessage(Component.literal("已取消定位"), true);
            return true;
        } else if (selected() != null) {
            pinned = true;
            poll();
            return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!mc.options.keyUse.isDown()) used = false;
        if (level != mc.level) {
            clear();
            level = mc.level;
        }
        if (level == null
                || mc.player == null
                || !SignalTool.holding(mc.player)
                || mc.player.isSpectator()) {
            clear(level != null && mc.player != null);
            return;
        }
        if (mc.screen != null) return;
        if (pinned && level.hasChunkAt(hit) && !SignalWiring.supported(level, hit)) clear(true);
        if (!pinned) {
            var aimed =
                    mc.hitResult instanceof BlockHitResult b
                                    && b.getType() == HitResult.Type.BLOCK
                                    && SignalWiring.supported(level, b.getBlockPos())
                            ? b.getBlockPos()
                            : null;
            if (!Objects.equals(aimed, hit)) {
                if (view == null || !view.source().contains(aimed)) clear();
                hit = aimed;
                refresh = 0;
            }
        }
        if (hit != null && --refresh <= 0) poll();
    }

    // Holding the use button must never walk through a list cutting multiple wires.
    @SubscribeEvent
    public static void use(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        if (!event.isUseItem()
                || mc.player == null
                || !(mc.player.getItemInHand(event.getHand()).getItem() instanceof SignalTool))
            return;
        if (used) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
        used = true;
    }

    @SubscribeEvent
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (!visible() || pinned || event.getScrollDeltaY() == 0 || view.peers().size() < 2) return;
        var peers = view.peers();
        int next = peers.indexOf(selected()) + (event.getScrollDeltaY() > 0 ? -1 : 1);
        chosen = peers.get(Math.floorMod(next, peers.size())).id();
        poll();
        event.setCanceled(true);
    }
}
