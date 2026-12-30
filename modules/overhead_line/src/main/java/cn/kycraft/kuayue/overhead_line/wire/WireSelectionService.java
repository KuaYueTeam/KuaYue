package cn.kycraft.kuayue.overhead_line.wire;

import cn.kycraft.kuayue.KuaYue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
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
    /** Retains the exact wire variant and world-space aim used to rank the first anchor. */
    public record Selection(Allwires item, OverheadLineEndpoint endpoint, Vec3 origin) {
        OverheadLineWireKind kind() { return item.kind(); }
    }

    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    private WireSelectionService() {}

    public static synchronized @Nullable Selection get(@Nullable Player player) {
        return player == null ? null : SELECTIONS.get(player.getUUID());
    }

    /** Returns the selection for this exact item, clearing any other variant first. */
    public static synchronized @Nullable Selection requireItem(ServerPlayer player, Allwires item) {
        var selection = SELECTIONS.get(player.getUUID());
        if (selection != null && selection.item() != item) {
            cancel(player);
            return null;
        }
        return selection;
    }

    /** Saves the original aim for revalidation and echoes the physical wire kind for preview. */
    public static synchronized void select(ServerPlayer player, Allwires item,
                                           OverheadLineEndpoint endpoint, Vec3 origin) {
        var selection = new Selection(item, endpoint, origin);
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
        if (!holdingItem(player, selection.item())) cancel(player);
    }

    private static boolean holdingItem(Player player, Allwires item) {
        for (var hand : InteractionHand.values()) {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.is(item) && item.acceptsItem(stack))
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
