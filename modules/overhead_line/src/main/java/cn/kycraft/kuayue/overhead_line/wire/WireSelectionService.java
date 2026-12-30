package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-authoritative first wire anchor selection. The client only renders the echoed yellow
 * box; connection decisions still validate against the live server state on the second click.
 */
@EventBusSubscriber(modid = KuaYue.MODID)
public final class WireSelectionService {
    public record Selection(OverheadLineWireKind kind, OverheadLineEndpoint endpoint,
                            net.minecraft.world.phys.Vec3 origin) {}

    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    private WireSelectionService() {}

    public static synchronized @Nullable Selection get(@Nullable Player player) {
        return player == null ? null : SELECTIONS.get(player.getUUID());
    }

    /** Returns the selection when it belongs to this wire kind, clearing a stale other kind first. */
    public static synchronized @Nullable Selection requireKind(ServerPlayer player, OverheadLineWireKind kind) {
        var selection = SELECTIONS.get(player.getUUID());
        if (selection != null && selection.kind() != kind) {
            cancel(player);
            return null;
        }
        return selection;
    }

    public static synchronized void select(ServerPlayer player, OverheadLineWireKind kind,
                                           OverheadLineEndpoint endpoint, net.minecraft.world.phys.Vec3 origin) {
        var selection = new Selection(kind, endpoint, origin);
        SELECTIONS.put(player.getUUID(), selection);
        WirePreviewNetwork.send(player, selection);
    }

    /** Clears a selection without notifying the player; callers provide their own outcome message. */
    public static synchronized void clear(ServerPlayer player) {
        var removed = SELECTIONS.remove(player.getUUID());
        if (removed != null) WirePreviewNetwork.send(player, null);
    }

    /** Clears a selection and tells the player it was cancelled; silent when nothing was selected. */
    public static synchronized boolean cancel(ServerPlayer player) {
        var removed = SELECTIONS.remove(player.getUUID());
        if (removed == null) return false;
        WirePreviewNetwork.send(player, null);
        Allwires.showMessage(player, "cancelled");
        return true;
    }

    private static synchronized void forget(Player player) {
        if (player != null) SELECTIONS.remove(player.getUUID());
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var selection = get(player);
        if (selection == null) return;
        if (!player.isAlive()) {
            clear(player);
            return;
        }
        if (!holdingKind(player, selection.kind())) cancel(player);
    }

    private static boolean holdingKind(Player player, OverheadLineWireKind kind) {
        for (var hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof Allwires wire && wire.kind() == kind && wire.acceptsItem(stack))
                return true;
        }
        return false;
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        forget(event.getEntity());
    }

    @SubscribeEvent
    public static void respawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
        else forget(event.getEntity());
    }

    @SubscribeEvent
    public static void changedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) clear(player);
        else forget(event.getEntity());
    }
}
