package cn.kycraft.kuayue.driving;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Fixed physical slots. No implicit devices are manufactured by a host block. */
public final class DeviceInventory {
    public static final String KEY = "Devices";

    public record Entry(int slot, UUID id, DeviceType type, CompoundTag data) {
        public Entry {
            data = data.copy();
        }

        @Override
        public CompoundTag data() {
            return data.copy();
        }
    }

    private final ItemStack[] stacks;
    private final DeviceType.Role role;

    private record Runtime(DeviceType type, DeviceRuntime device) {}

    private final Map<UUID, Runtime> stationary = new HashMap<>();

    /** Shared by all menus observing this stationary container. Moving devices belong to TDS. */
    public DeviceRuntime stationaryRuntime(UUID id) {
        var entry =
                entries().stream()
                        .filter(e -> e.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("设备已卸载"));
        return stationary
                .computeIfAbsent(
                        id,
                        key ->
                                new Runtime(
                                        entry.type(),
                                        entry.type().factory().apply(key, entry.data())))
                .device();
    }

    public void closeRuntimes() {
        stationary.forEach(
                (id, runtime) -> {
                    state(id, runtime.device().save());
                    runtime.device().close();
                });
        stationary.clear();
    }

    public DeviceInventory(int slots, DeviceType.Role role) {
        this.role = role;
        stacks = new ItemStack[slots];
    }

    public int size() {
        return stacks.length;
    }

    public ItemStack item(int slot) {
        check(slot);
        return stacks[slot] == null ? ItemStack.EMPTY : stacks[slot].copy();
    }

    public List<Entry> entries() {
        var result = new ArrayList<Entry>();
        for (int i = 0; i < stacks.length; i++)
            if (stacks[i] != null && stacks[i].getItem() instanceof DeviceItem item)
                result.add(
                        new Entry(
                                i,
                                DeviceItem.identity(stacks[i]),
                                item.type(),
                                DeviceItem.state(stacks[i])));
        return List.copyOf(result);
    }

    public void insert(int slot, ItemStack stack) {
        check(slot);
        if (stacks[slot] != null && !stacks[slot].isEmpty())
            throw new IllegalArgumentException("槽位已占用");
        if (!(stack.getItem() instanceof DeviceItem item)
                || item.type().role() != role
                || stack.getCount() != 1) throw new IllegalArgumentException("设备类型与槽位不匹配");
        var copy = stack.copy();
        var id = DeviceItem.identity(copy);
        if (entries().stream().anyMatch(e -> e.id().equals(id)))
            throw new IllegalArgumentException("设备身份已安装");
        stacks[slot] = copy;
    }

    public ItemStack remove(int slot) {
        check(slot);
        var item = stacks[slot];
        if (item == null) return ItemStack.EMPTY;
        var runtime = stationary.remove(DeviceItem.identity(item));
        if (runtime != null) {
            DeviceItem.state(item, runtime.device().save());
            runtime.device().removed();
        }
        stacks[slot] = null;
        return item;
    }

    public void state(UUID id, CompoundTag value) {
        for (var stack : stacks)
            if (stack != null && !stack.isEmpty() && DeviceItem.identity(stack).equals(id)) {
                DeviceItem.state(stack, value);
                return;
            }
        throw new IllegalArgumentException("设备已卸载");
    }

    public UUID reissueId(int slot) {
        check(slot);
        var stack = stacks[slot];
        if (stack == null || stack.isEmpty())
            throw new IllegalArgumentException("槽位为空");
        var fresh = UUID.randomUUID();
        DeviceItem.identity(stack, fresh);
        return fresh;
    }

    public String exchange(Player player, int slot) {
        check(slot);
        if (stacks[slot] != null && !stacks[slot].isEmpty()) {
            flushStationary();
            var copy = stacks[slot].copy();
            if (!player.getInventory().add(copy)) return "背包已满，未卸载设备";
            remove(slot);
            return "已卸载，身份和设备数据保留";
        }
        var held = player.getMainHandItem();
        if (held.isEmpty()) return "请手持设备物品";
        var one = held.copyWithCount(1);
        insert(slot, one);
        held.shrink(1);
        return "已安装设备";
    }

    private void flushStationary() {
        stationary.forEach((id, runtime) -> state(id, runtime.device().save()));
    }

    public void write(CompoundTag root, HolderLookup.Provider registries) {
        flushStationary();
        var list = new ListTag();
        for (int i = 0; i < stacks.length; i++)
            if (stacks[i] != null && !stacks[i].isEmpty()) {
                var row = new CompoundTag();
                row.putInt("Slot", i);
                row.put("Item", stacks[i].save(registries));
                list.add(row);
            }
        root.put(KEY, list);
    }

    public void read(CompoundTag root, HolderLookup.Provider registries) {
        var next = new DeviceInventory(size(), role);
        for (var raw : root.getList(KEY, Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            var item =
                    ItemStack.parse(registries, row.getCompound("Item"))
                            .orElseThrow(() -> new IllegalArgumentException("无效设备物品"));
            next.insert(row.getInt("Slot"), item);
        }
        var present = next.entries();
        var runtimes = stationary.entrySet().iterator();
        while (runtimes.hasNext()) {
            var current = runtimes.next();
            if (present.stream()
                    .noneMatch(
                            e ->
                                    e.id().equals(current.getKey())
                                            && e.type() == current.getValue().type())) {
                current.getValue().device().removed();
                runtimes.remove();
            }
        }
        System.arraycopy(next.stacks, 0, stacks, 0, stacks.length);
    }

    private void check(int slot) {
        if (slot < 0 || slot >= size()) throw new IllegalArgumentException("无效槽位");
    }
}
