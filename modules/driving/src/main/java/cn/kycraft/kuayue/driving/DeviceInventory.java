package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.content.equipment.DeviceStack;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** The same inventory is used by the cab save format, mounted devices and stationary racks. */
public final class DeviceInventory extends cn.kycraft.lattice.content.equipment.DeviceInventory {
    private final List<ItemStack> loose = new ArrayList<>();
    // The catch belongs to the mount. It must never travel on a loose device.
    private final BitSet unlocked = new BitSet();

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
                else {
                    converted.insert(slot, stack);
                    if (row.getBoolean("Unlocked")) converted.setLocked(slot, false);
                }
            }
            root = new CompoundTag();
            converted.write(root, registries);
        }
        super.read(root, registries);
        unlocked.clear();
        if (layout().fixed() == null) {
            for (var raw : root.getList(KEY, Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) raw;
                if (row.getBoolean("Unlocked")) unlocked.set(row.getInt("Slot"));
            }
        }
        loose.clear();
        loose.addAll(recovery);
    }

    @Override
    public void write(CompoundTag root, HolderLookup.Provider registries) {
        super.write(root, registries);
        if (!unlocked.isEmpty()) {
            for (var raw : root.getList(KEY, Tag.TAG_COMPOUND)) {
                var row = (CompoundTag) raw;
                if (unlocked.get(row.getInt("Slot"))) row.putBoolean("Unlocked", true);
            }
        }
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
        packed.unlocked.or(unlocked);
        packed.write(root, registries);
    }

    /** Every installation engages the catch, including a device just removed from another rack. */
    @Override
    public void insert(int slot, ItemStack stack) {
        super.insert(slot, stack);
        unlocked.clear(slot);
    }

    /** Both rows under a tall device operate the same catch. A fixed mount cannot be released. */
    public boolean locked(int slot) {
        return occupied(slot) && !unlocked.get(origin(slot));
    }

    boolean setLocked(int slot, boolean lock) {
        if (!occupied(slot) || layout().fixed() != null || locked(slot) == lock) return false;
        unlocked.set(origin(slot), !lock);
        return true;
    }

    void install(int slot, ItemStack source) {
        if (layout().fixed() != null) throw new IllegalArgumentException("请拆下整台设备");
        insert(slot, source.copyWithCount(1));
        source.shrink(1);
    }

    /** Hardware teardown bypasses the catch and returns an unpowered device for dropping. */
    @Override
    public ItemStack remove(int slot) {
        unlocked.clear(origin(slot));
        return disconnected(super.remove(slot));
    }

    /**
     * Installs one main-hand device even in creative mode, or moves an unlocked unit to a free
     * personal slot. A full inventory or a closed catch leaves the unit installed.
     */
    @Override
    public String exchange(net.minecraft.world.entity.player.Player player, int slot) {
        if (layout().fixed() != null) throw new IllegalArgumentException("请拆下整台设备");
        if (occupied(slot)) {
            if (locked(slot)) return "请先解锁设备";
            int free = player.getInventory().getFreeSlot();
            if (free < 0) return "背包已满，未卸载设备";
            player.getInventory().setItem(free, remove(slot));
            return "已卸载，身份和设备数据保留";
        }
        var held = player.getMainHandItem();
        if (held.isEmpty()) return "请手持设备物品";
        install(slot, held);
        return "已安装设备";
    }

    List<ItemStack> takeLoose() {
        var copy = List.copyOf(loose);
        loose.clear();
        return copy;
    }
}
