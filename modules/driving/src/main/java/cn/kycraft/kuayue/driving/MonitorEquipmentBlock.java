package cn.kycraft.kuayue.driving;

import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class MonitorEquipmentBlock extends EquipmentBlock {
    public enum Kind {
        HOST,
        GPS,
        CREATE,
        LATTICE,
        LOCONAUTICS,
        SIMURAIL
    }

    private final Kind kind;

    public MonitorEquipmentBlock(Properties properties, Kind kind, DeviceContainerReg layout) {
        super(properties, layout);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MonitorEquipmentBlockEntity(pos, state);
    }
}
