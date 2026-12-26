package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.content.equipment.DeviceStack;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** The same inventory is used by the cab save format, mounted devices and stationary racks. */
public final class DeviceInventory extends cn.kycraft.lattice.content.equipment.DeviceInventory {
    private final List<ItemStack> loose = new ArrayList<>();

    public DeviceInventory(DeviceContainerReg layout) {
        super(layout);
    }

    public DeviceInventory(int size, DeviceType.Role role) {
        this(new DeviceContainerReg(size, role, null));
    }

    // Old enclosures accepted four interchangeable boards. A standalone device can now
    // run only one matching unit. Keep surplus boards for recovery when dismantling.
    @Override
    public void read(CompoundTag root, HolderLookup.Provider registries) {
        var rows = root.getList(KEY, Tag.TAG_COMPOUND);
        var recovery = new ArrayList<ItemStack>();
        for (var tag : root.getList("Unmounted", Tag.TAG_COMPOUND))
            ItemStack.parse(registries, tag).ifPresent(recovery::add);
        if (layout().role() == DeviceReg.Role.EQUIPMENT
                && rows.stream()
                        .anyMatch(
                                raw ->
                                        MonitorModule.boardReplacement(
                                                        ((CompoundTag) raw)
                                                                .getCompound("Item")
                                                                .getString("id"))
                                                != null)) {
            var converted = new DeviceInventory(layout());
            for (var raw : rows) {
                var row = (CompoundTag) raw;
                var tag = row.getCompound("Item");
                var stack = ItemStack.parse(registries, tag).orElseThrow();
                var item = MonitorModule.boardReplacement(tag.getString("id"));
                if (item != null) stack = stack.transmuteCopy(item, 1);
                var type = ((DeviceReg.Carrier) stack.getItem()).type();
                int slot = layout().fixed() == null ? row.getInt("Slot") : 0;
                if (!converted.fits(slot, type)) {
                    slot = 0;
                    while (slot < size() && !converted.fits(slot, type)) slot++;
                }
                if (slot == size()) recovery.add(stack);
                else converted.insert(slot, stack);
            }
            root = new CompoundTag();
            converted.write(root, registries);
        }
        super.read(root, registries);
        loose.clear();
        loose.addAll(recovery);
    }

    @Override
    public void write(CompoundTag root, HolderLookup.Provider registries) {
        super.write(root, registries);
        if (loose.isEmpty()) root.remove("Unmounted");
        else {
            var list = new ListTag();
            loose.forEach(stack -> list.add(stack.save(registries)));
            root.put("Unmounted", list);
        }
    }

    // A world snapshot is an installed device. Only a successful physical extraction
    // produces an unpowered item. Never mutate a running device on a full backpack.
    private static ItemStack disconnected(ItemStack stack) {
        if (stack.getItem() instanceof DeviceReg.Carrier item && item.type() instanceof DeviceType type) {
            var data = DeviceStack.state(stack);
            var saved = type.itemState(data);
            if (saved != data)
                DeviceStack.state(stack, saved);
        }
        return stack;
    }

    // Packing a whole rack into one item disconnects every board too. Write into a
    // detached inventory first so an unsuccessful serialization leaves the live rack intact.
    void writeDisconnected(CompoundTag root, HolderLookup.Provider registries) {
        var packed = new DeviceInventory(layout());
        for (var entry : entries()) packed.insert(entry.slot(), disconnected(item(entry.slot())));
        for (var stack : loose) packed.loose.add(disconnected(stack.copy()));
        packed.write(root, registries);
    }

    @Override
    public ItemStack remove(int slot) {
        return disconnected(super.remove(slot));
    }

    @Override
    public String exchange(net.minecraft.world.entity.player.Player player, int slot) {
        if (layout().fixed() != null || !occupied(slot)) return super.exchange(player, slot);
        write(new CompoundTag(), player.registryAccess()); // flush running instruments before copying
        var copy = item(slot);
        if (!player.getInventory().add(disconnected(copy))) return "背包已满，未卸载设备";
        super.remove(slot);
        return "已卸载，身份和设备数据保留";
    }

    List<ItemStack> takeLoose() {
        var copy = List.copyOf(loose);
        loose.clear();
        return copy;
    }
}
