package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Physical equipment above the player's normal inventory. Installed stacks stay in the host. */
public final class EquipmentContainer extends AbstractContainerMenu {
    /** Rack rows, individual dashboard positions and a single fixed unit. */
    public enum Form { RACK, CAB, FIXED }

    final EquipmentMenu session;
    final CabMenu controller;
    /** Physical arrangement sent when the container opens. */
    public final Form form;
    /** Number of mount positions, including all rows covered by a multi-unit device. */
    public final int capacity;
    private final SimpleContainer icons;

    static void open(ServerPlayer player, EquipmentMenu session, DeviceContainerReg layout) {
        var form = layout.fixed() != null ? Form.FIXED
                : layout.role() == DeviceReg.Role.INSTRUMENT ? Form.CAB : Form.RACK;
        var title = switch (form) {
            case RACK -> Component.translatable("block.kuayue.equipment_cabinet");
            case CAB -> Component.translatable("block.kuayue.internal_combustion_drive_controller");
            case FIXED -> Component.translatable("gui.kuayue.vehicle_equipment");
        };
        boolean hasController = layout.fixed() == BuiltinDevices.CONTROLLER;
        player.openMenu(new SimpleMenuProvider(
                (id, inv, p) -> new EquipmentContainer(id, inv, session, form, layout.capacity(), hasController), title),
                b -> b.writeEnum(form).writeVarInt(layout.capacity()).writeBoolean(hasController));
    }

    EquipmentContainer(int id, Inventory inventory, RegistryFriendlyByteBuf data) {
        this(id, inventory, new EquipmentMenu(inventory.player),
                data.readEnum(Form.class), data.readVarInt(), data.readBoolean());
    }

    private EquipmentContainer(int id, Inventory inventory, EquipmentMenu session,
            Form form, int capacity, boolean hasController) {
        super(CabModule.EQUIPMENT.get(), id);
        this.session = session;
        this.controller = hasController ? session.controllerSession() : null;
        this.form = form;
        this.capacity = capacity;
        icons = new SimpleContainer(capacity);
        for (int i = 0; i < capacity; i++) {
            int x = form == Form.CAB ? 26 + 110 * (i % 2) : 25;
            int y = form == Form.CAB ? 34 + 42 * (i / 2) : 15 + i * 18;
            addSlot(new MountSlot(i, x, y));
        }
        int x = (width() - 162) / 2 + 1;
        int y = inventoryY();
        for (int i = 0; i < 27; i++)
            addSlot(new Slot(inventory, 9 + i, x + 18 * (i % 9), y + 18 * (i / 9)));
        for (int i = 0; i < 9; i++)
            addSlot(new Slot(inventory, i, x + 18 * i, y + 58));
    }

    /** Width of the native inventory panel in scaled GUI pixels. */
    public int width() { return form == Form.CAB ? 228 : 206; }

    /** Top of the first player inventory item, relative to the panel in scaled GUI pixels. */
    public int inventoryY() {
        return switch (form) {
            case RACK -> 18 + capacity * 18;
            case CAB -> 110;
            case FIXED -> 52;
        };
    }

    /** Height of the panel including the hotbar in scaled GUI pixels. */
    public int height() { return inventoryY() + 78; }

    /** Last server view of the shared hardware. Each player's cursor belongs to their own menu. */
    public EquipmentPackets.State view() { return session.view; }

    /** State of the fixed locomotive controller, or null for all other mounts. */
    public CabPackets.View controllerView() { return controller == null ? null : controller.view; }

    /** Continuation rows have no independent controls or item. */
    public EquipmentPackets.Slot row(int slot) {
        for (var row : session.view.slots()) if (row.slot() == slot) return row;
        return null;
    }

    /** Tests the highlighted starting position and its span. The host checks again on insertion. */
    public boolean fits(int slot, ItemStack stack) {
        if (form == Form.FIXED || !(stack.getItem() instanceof DeviceReg.Carrier device)) return false;
        var type = device.type();
        if (type.role() != (form == Form.CAB ? DeviceReg.Role.INSTRUMENT : DeviceReg.Role.EQUIPMENT))
            return false;
        for (int i = slot; i < slot + type.units(); i++) {
            var row = row(i);
            if (row == null || row.device() != null) return false;
        }
        return true;
    }

    // Never expose the live device state to vanilla cloning, drag redistribution or
    // client prediction. Only transfer() can turn a mounted unit into a carried item.
    private final class MountSlot extends Slot {
        MountSlot(int index, int x, int y) { super(icons, index, x, y); }
        @Override public boolean isActive() { return row(index) != null; }
        @Override public boolean mayPlace(ItemStack stack) { return fits(index, stack); }
        @Override public int getMaxStackSize() { return 1; }
        @Override public boolean mayPickup(Player player) {
            var current = row(index);
            return form != Form.FIXED && current != null && !current.locked();
        }
    }

    private static boolean physical(ItemStack stack) {
        return stack.getItem() instanceof DeviceReg.Carrier || stack.is(MonitorModule.CABINET_ITEM.get());
    }

    @Override public boolean canDragTo(Slot slot) {
        // Creative middle-drag would paint copies of one identified device into several bag slots.
        return slot.container != icons && !physical(getCarried());
    }
    @Override public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) { return slot.container != icons; }
    @Override public boolean stillValid(Player player) { return session.isStillValid(player); }

    @Override
    public void broadcastChanges() {
        refresh();
        super.broadcastChanges();
    }

    @Override
    public void broadcastFullState() {
        refresh();
        super.broadcastFullState();
    }

    private void refresh() {
        if (!(session.owner instanceof ServerPlayer player) || player.containerMenu != this
                || !stillValid(player)) return;
        var access = session.devices();
        if (access == null) return;
        var next = session.snapshot(access);
        if (next.equals(session.view)) return;
        session.view = next;
        for (int i = 0; i < capacity; i++) {
            var row = row(i);
            if (row == null || row.device() == null) {
                icons.setItem(i, ItemStack.EMPTY);
                continue;
            }
            var item = access.inventory().item(i);
            var icon = new ItemStack(item.getItem());
            icon.set(DataComponents.CUSTOM_NAME, item.get(DataComponents.CUSTOM_NAME));
            icons.setItem(i, icon);
        }
        PacketDistributor.sendToPlayer(player, new EquipmentPackets.View(containerId, next));
    }

    /** Only the server may move a physical device. Normal inventory slots retain vanilla clicks. */
    @Override
    public void clicked(int slot, int button, ClickType type, Player player) {
        if (slot < 0 || slot >= slots.size()) {
            super.clicked(slot, button, type, player);
            return;
        }
        if (slot >= capacity) {
            // Creative middle click must not copy an identified device back into a mount.
            var item = getSlot(slot).getItem();
            if (type == ClickType.CLONE && physical(item)) return;
            super.clicked(slot, button, type, player);
            return;
        }
        if (!(player instanceof ServerPlayer) || form == Form.FIXED) return;
        var row = row(slot);
        if (row == null || row.locked()) return;
        switch (type) {
            case QUICK_MOVE -> {
                quickMoveStack(player, slot);
                return;
            }
            case PICKUP -> {
                if (button != 0 && button != 1) return;
                var taken = session.transfer(slot, row.device(), getCarried());
                if (taken != null && !taken.isEmpty()) setCarried(taken);
            }
            case SWAP -> {
                if (!Inventory.isHotbarSlot(button) && button != Inventory.SLOT_OFFHAND) return;
                var bag = player.getInventory();
                var taken = session.transfer(slot, row.device(), bag.getItem(button));
                if (taken == null) return;
                if (!taken.isEmpty()) bag.setItem(button, taken);
                if (button == Inventory.SLOT_OFFHAND) player.inventoryMenu.broadcastChanges();
            }
            case THROW -> {
                if (getCarried().isEmpty() && row.device() != null) {
                    var taken = session.transfer(slot, row.device(), ItemStack.EMPTY);
                    if (taken != null) player.drop(taken, true);
                }
            }
            default -> { return; }
        }
        refresh();
    }

    /** Shift-click mounts into the first compatible span or takes an unlocked device into a free slot. */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!(player instanceof ServerPlayer) || index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        var slot = getSlot(index);
        var source = slot.getItem();
        if (source.isEmpty()) return ItemStack.EMPTY;
        var copy = source.copy();
        if (index < capacity) {
            var row = row(index);
            int free = player.getInventory().getFreeSlot();
            if (free < 0 || row == null || row.device() == null || row.locked()) return ItemStack.EMPTY;
            var taken = session.transfer(index, row.device(), ItemStack.EMPTY);
            if (taken == null) return ItemStack.EMPTY;
            player.getInventory().setItem(free, taken);
        } else {
            int dest = 0;
            while (dest < capacity && !fits(dest, source)) dest++;
            if (dest < capacity) {
                if (session.transfer(dest, null, source) == null) return ItemStack.EMPTY;
            } else {
                int hotbar = capacity + 27;
                if (!(index < hotbar ? moveItemStackTo(source, hotbar, slots.size(), false)
                        : moveItemStackTo(source, capacity, hotbar, false))) return ItemStack.EMPTY;
            }
            if (source.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
            else slot.setChanged();
        }
        refresh();
        return copy;
    }
}
