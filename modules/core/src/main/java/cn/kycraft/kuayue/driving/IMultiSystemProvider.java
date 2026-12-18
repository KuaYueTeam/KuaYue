package cn.kycraft.kuayue.driving;

import net.minecraft.nbt.CompoundTag;

import java.util.List;
import java.util.UUID;

/**
 * Fixed modules expose capabilities to the existing system-side scanner. NBT is persistence only.
 */
public interface IMultiSystemProvider {
    record Module(UUID id, MonitorEquipmentBlock.Kind kind, CompoundTag data, int slot) {}

    List<Module> modules();
}
