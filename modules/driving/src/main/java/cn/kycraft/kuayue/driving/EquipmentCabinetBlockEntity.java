package cn.kycraft.kuayue.driving;

import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.*;

/** Four physical module slots. Module identity and data follow the item when removed. */
public final class EquipmentCabinetBlockEntity extends BlockEntity implements IMultiSystemProvider {
    public static final int SLOTS = 4;
    public static final String MODULES = "CabinetModules";
    private final List<Module> modules = new ArrayList<>();

    public EquipmentCabinetBlockEntity(BlockPos pos, BlockState state) {
        super(MonitorModule.CABINET_ENTITY.get(), pos, state);
    }

    public void restoreModules(CompoundTag tag) {
        modules.clear();
        modules.addAll(decode(tag));
    }

    public CompoundTag moduleData() {
        var tag = new CompoundTag();
        encode(tag, modules);
        return tag;
    }

    @Override
    public List<Module> modules() {
        return List.copyOf(modules);
    }

    public String exchange(Player player, int slot) {
        if (slot < 0 || slot >= SLOTS) return "无效槽位";
        var old = modules.stream().filter(m -> m.slot() == slot).findFirst();
        if (old.isPresent()) {
            Module module = old.get();
            ItemStack item = new ItemStack(MonitorModule.blockFor(module.kind()).asItem());
            var tag = module.data().copy();
            tag.putUUID("DeviceId", module.id());
            tag.putString("id", "kuayue:monitor_equipment");
            item.set(DataComponents.BLOCK_ENTITY_DATA, CustomData.of(tag));
            if (!player.getInventory().add(item)) return "背包已满，未卸载模块";
            modules.remove(module);
            setChanged();
            return "已卸载，身份和设备数据保留";
        }
        var held = player.getMainHandItem();
        if (!(held.getItem() instanceof BlockItem blockItem)
                || !(blockItem.getBlock() instanceof MonitorEquipmentBlock block))
            return "请手持主机或采集箱模块";
        var data = held.getOrDefault(DataComponents.BLOCK_ENTITY_DATA, CustomData.EMPTY).copyTag();
        UUID id = data.hasUUID("DeviceId") ? data.getUUID("DeviceId") : UUID.randomUUID();
        if (modules.stream().anyMatch(m -> m.id().equals(id))) return "模块身份已安装";
        data.putUUID("DeviceId", id);
        modules.add(new Module(id, block.kind(), data, slot));
        held.shrink(1);
        setChanged();
        return "已插入模块";
    }

    public static List<Module> decode(CompoundTag tag) {
        var result = new ArrayList<Module>();
        var ids = new HashSet<UUID>();
        var slots = new HashSet<Integer>();
        for (var raw : tag.getList(MODULES, Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            try {
                int slot = row.getInt("Slot");
                UUID id = row.getUUID("Id");
                if (slot < 0 || slot >= SLOTS || !ids.add(id) || !slots.add(slot)) continue;
                result.add(
                        new Module(
                                id,
                                MonitorEquipmentBlock.Kind.valueOf(row.getString("Kind")),
                                row.getCompound("Data").copy(),
                                slot));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return List.copyOf(result);
    }

    public static void encode(CompoundTag tag, List<Module> modules) {
        var list = new ListTag();
        for (var module : modules) {
            var row = new CompoundTag();
            row.putInt("Slot", module.slot());
            row.putUUID("Id", module.id());
            row.putString("Kind", module.kind().name());
            row.put("Data", module.data().copy());
            list.add(row);
        }
        tag.put(MODULES, list);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        encode(tag, modules);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        modules.clear();
        modules.addAll(decode(tag));
    }
}
