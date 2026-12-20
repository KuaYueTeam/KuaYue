package cn.kycraft.kuayue.driving;

import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

import java.util.function.Consumer;

/** One currently loaded container, stationary or moving, with a write-through item inventory. */
public record DeviceAccess(DeviceInventory inventory, Consumer<DeviceInventory> save) {
    public static DeviceAccess find(Player player, BlockPos pos, int entity) {
        if (entity < 0) {
            var be = player.level().getBlockEntity(pos);
            if (!(be instanceof DeviceContainerEntity container)) return null;
            return new DeviceAccess(container.devices(), value -> container.devicesChanged());
        }
        if (!(player.level().getEntity(entity) instanceof CarriageContraptionEntity carriage)
                || carriage.getContraption() == null) return null;
        var info = carriage.getContraption().getBlocks().get(pos);
        if (info == null || !(info.state().getBlock() instanceof DeviceContainer layout))
            return null;
        var root = info.nbt() == null ? new CompoundTag() : info.nbt().copy();
        var inventory = layout.inventory();
        inventory.read(layout.controls() ? root.getCompound("Cab") : root, player.registryAccess());
        return new DeviceAccess(
                inventory,
                value -> {
                    var current = carriage.getContraption().getBlocks().get(pos);
                    if (current == null || current.state().getBlock() != info.state().getBlock())
                        throw new IllegalArgumentException("设备容器已变化");
                    var tag = current.nbt() == null ? new CompoundTag() : current.nbt().copy();
                    if (layout.controls()) {
                        var cab = tag.getCompound("Cab");
                        value.write(cab, player.registryAccess());
                        tag.put("Cab", cab);
                    } else value.write(tag, player.registryAccess());
                    carriage.getContraption()
                            .getBlocks()
                            .put(pos, new StructureBlockInfo(pos, current.state(), tag));
                });
    }
}
