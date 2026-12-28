package cn.kycraft.kuayue.driving;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** A key is a physical stack. Preserve its components across assembly, saves and driver changes. */
final class DriverKey {
    private DriverKey() {}

    static ItemStack stack(CabState state, HolderLookup.Provider registries) {
        return state.keyed() ? ItemStack.parseOptional(registries, state.key).copyWithCount(1) : ItemStack.EMPTY;
    }

    static void exchange(ServerPlayer player, CabState state, boolean insert, boolean occupied, Runnable save) {
        if (player.isSpectator() || state == null) return;
        if (!state.acceptsKey(insert, occupied)) {
            if (insert && occupied) player.displayClientMessage(Component.translatable("gui.kuayue.duplicate_driver_key"), true);
            return;
        }
        var inventory = player.getInventory();
        if (!insert) {
            var removed = stack(state, player.registryAccess());
            if (removed.isEmpty()) return;
            state.key = null;
            save.run();
            inventory.placeItemBackInInventory(removed);
            return;
        }
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var item = inventory.getItem(slot);
            if (!item.is(CabModule.KEY.get())) continue;
            state.key = (CompoundTag) item.copyWithCount(1).save(player.registryAccess());
            save.run();
            inventory.removeItem(slot, 1);
            inventory.setChanged();
            return;
        }
        player.displayClientMessage(Component.translatable("gui.kuayue.no_driver_key"), true);
    }
}
